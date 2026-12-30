package com.example.demo.rag;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.ObjectMapper;

@TestConfiguration(proxyBeanMethods = false)
@Import(OllamaRagSearch.class)
public class RagTestConfiguration {
    @Bean
    JdbcTemplate ragDatabase() {
        var db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:rag-" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));
        db.execute("CREATE TABLE rag_knowledge_base(id BIGINT PRIMARY KEY,code VARCHAR(64),enabled BOOLEAN)");
        db.execute("CREATE TABLE rag_document(id BIGINT PRIMARY KEY,knowledge_base_id BIGINT,source_key VARCHAR(191),title VARCHAR(500),version INT,status VARCHAR(16),source_uri VARCHAR(500),metadata VARCHAR(4000))");
        db.execute("CREATE TABLE rag_chunk(id BIGINT PRIMARY KEY,document_id BIGINT,content VARCHAR(4000))");
        db.execute("CREATE TABLE rag_embedding(chunk_id BIGINT,provider VARCHAR(32),model_digest VARCHAR(128),preprocessing_version VARCHAR(64),dimensions INT,embedding VARCHAR(1000))");
        db.update("INSERT INTO rag_knowledge_base VALUES (1,'eth2-teaching',TRUE),(2,'other-private',TRUE),(3,'disabled',FALSE)");
        // All excluded rows would tie the correct document if scope/status/model filtering were missing.
        for (int id = 1; id <= 7; id++) {
            int kb = id == 3 ? 2 : id == 4 ? 3 : 1;
            String state = id == 5 ? "ARCHIVED" : "READY";
            String digest = id == 6 ? "b".repeat(64) : "7907646426070047a77226ac3e684fbbe8410524f7b4a74d02837e43f2146bab";
            db.update("INSERT INTO rag_document VALUES (?,?,?,?,1,?,?,?)", id, kb,
                    id == 1 ? "eth2-017" : "excluded-" + id, id == 1 ? "Gas Limit與Gas Used" : "Should not match " + id,
                    state, "file:///documents/" + id + ".md", "{\"source_urls\":[\"https://ethereum.org/developers/docs/gas/\"]}");
            db.update("INSERT INTO rag_chunk VALUES (?,?,?)", id, id, "Gas limit 是上限，gas used 是實際消耗量。");
            db.update("INSERT INTO rag_embedding VALUES (?,'ollama',?,?,3,?)", id, digest,
                    id == 7 ? "wrong-preprocessing" : OllamaRagSearch.PREPROCESSING, id == 2 ? "[0,1,0]" : "[1,0,0]");
        }
        return db;
    }

    /** Same request/response fixtures as the Postman member; no actual model reasoning is performed. */
    public static void structuredRagProvider(HttpExchange exchange, ObjectMapper json, tools.jackson.databind.JsonNode request) throws IOException {
        var fixtures = json.readTree(Files.readString(Path.of("postman/mocks/ollama-router/rag-cases.json")));
        var messages = request.path("messages");
        var input = json.readTree(messages.get(messages.size() - 1).path("content").asText());
        boolean resolving = request.path("format").path("properties").has("referents");
        boolean tracking = request.path("format").path("properties").has("people");
        boolean rewriting = !resolving && request.path("format").path("properties").has("searchQuery");
        var fixture = tracking ? focusFixture(fixtures, input, json) : resolving ? contextFixture(fixtures, input, json) : fixtures.path(rewriting ? "rewrites" : "answers").path(input.path("question").asText());
        int status = fixture.path("httpStatus").asInt(200);
        if (fixture.isMissingNode() || (!tracking && !rewriting && !resolving && input.path("sources").isEmpty())) status = 501;
        if (fixture.has("delayMs")) try { Thread.sleep(fixture.path("delayMs").asInt()); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        var generated = !rewriting && !resolving && input.has("interpretedQuestion") && fixture.path("byInterpretation").has(input.path("interpretedQuestion").asText())
                ? fixture.path("byInterpretation").path(input.path("interpretedQuestion").asText())
                : !rewriting && input.has("interpretedQuestion") && fixture.has("afterRewrite") ? fixture.path("afterRewrite") : fixture.path("result");
        String payload = fixture.has("raw") ? fixture.path("raw").asText()
                : json.writeValueAsString(Map.of("message", Map.of("role", "assistant", "content", json.writeValueAsString(generated)),
                    "done", true, "done_reason", "stop"));
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        try {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        } finally { exchange.close(); }
    }

    private static tools.jackson.databind.JsonNode contextFixture(tools.jackson.databind.JsonNode fixtures,
            tools.jackson.databind.JsonNode input, ObjectMapper json) {
        var fixture = fixtures.path("resolutions").path(input.path("originalQuestion").asText(input.path("question").asText()));
        if (fixture.has("requiresTopic") && !fixture.path("requiresTopic").asText().equals(input.path("focus").path("question").asText()))
            return json.valueToTree(Map.of("httpStatus", 501, "result", Map.of()));
        if (fixture.has("focusCases")) {
            for (var candidate : fixture.path("focusCases")) if (input.path("question").asText().contains(candidate.path("when").asText()))
                return json.valueToTree(Map.of("result", candidate.path("result")));
            var history = input.path("history");
            for (int i = history.size() - 1; i >= 0; i--) {
                if (!"user".equals(history.get(i).path("role").asText())) continue;
                String text = history.get(i).path("content").asText();
                for (var candidate : fixture.path("focusCases")) if (text.contains(candidate.path("when").asText()))
                    return json.valueToTree(Map.of("result", candidate.path("result")));
            }
        }
        if (!fixture.isMissingNode()) return fixture;
        if (fixtures.path("queries").has(input.path("question").asText()))
            return json.valueToTree(Map.of("result", Map.of("searchQuery", input.path("question").asText(), "referents", List.of())));
        return fixture;
    }

    private static tools.jackson.databind.JsonNode focusFixture(tools.jackson.databind.JsonNode fixtures,
            tools.jackson.databind.JsonNode input, ObjectMapper json) {
        var entry = fixtures.path("focusUpdates").path(input.path("question").asText());
        return entry.isMissingNode() ? json.valueToTree(Map.of("result", Map.of("action", "keep", "people", List.of()))) : entry;
    }

    public static void installPeople(JdbcTemplate db, ObjectMapper json) throws IOException {
        var fixtures = json.readTree(Files.readString(Path.of("postman/mocks/ollama-router/rag-cases.json")));
        for (var person : fixtures.path("people")) {
            int id = person.path("id").asInt();
            db.update("INSERT INTO rag_document VALUES (?,?,?, ?,1,'READY',?,?)", id, 1,
                    person.path("sourceKey").asText(), person.path("name").asText(), "file:///fixture/" + id + ".md", "{}");
            db.update("INSERT INTO rag_chunk VALUES (?,?,?)", id, id, person.path("content").asText());
            db.update("INSERT INTO rag_embedding VALUES (?,'ollama',?,?,3,?)", id, fixtures.path("digest").asText(),
                    OllamaRagSearch.PREPROCESSING, person.path("vector").toString());
        }
    }

    public static void removePeople(JdbcTemplate db) {
        db.update("DELETE FROM rag_embedding WHERE chunk_id IN (101,102)");
        db.update("DELETE FROM rag_chunk WHERE id IN (101,102)");
        db.update("DELETE FROM rag_document WHERE id IN (101,102)");
    }

    public static void installDirectory(JdbcTemplate db, ObjectMapper json) throws IOException {
        installPeople(db, json);
        var fixtures = json.readTree(Files.readString(Path.of("postman/mocks/ollama-router/rag-cases.json")));
        var directory = fixtures.path("directory");
        db.update("INSERT INTO rag_document VALUES (103,1,?,?,1,'READY','file:///fixture/directory.md','{}')",
                directory.path("sourceKey").asText(), directory.path("title").asText());
        db.update("INSERT INTO rag_chunk VALUES (103,103,?)", directory.path("content").asText());
        db.update("INSERT INTO rag_embedding VALUES (103,'ollama',?,?,3,'[0,0,1]')", fixtures.path("digest").asText(), OllamaRagSearch.PREPROCESSING);
    }

    public static void removeDirectory(JdbcTemplate db) {
        db.update("DELETE FROM rag_embedding WHERE chunk_id=103");
        db.update("DELETE FROM rag_chunk WHERE id=103");
        db.update("DELETE FROM rag_document WHERE id=103");
        removePeople(db);
    }

    public static void installOwnership(JdbcTemplate db, ObjectMapper json) throws IOException {
        installPeople(db, json);
        var fixtures = json.readTree(Files.readString(Path.of("postman/mocks/ollama-router/rag-cases.json")));
        var owner = fixtures.path("ownership");
        db.update("INSERT INTO rag_document VALUES (104,1,?,?,1,'READY','file:///fixture/ownership.md','{}')",
                owner.path("sourceKey").asText(), owner.path("title").asText());
        db.update("INSERT INTO rag_chunk VALUES (104,104,?)", owner.path("content").asText());
        db.update("INSERT INTO rag_embedding VALUES (104,'ollama',?,?,3,'[0,0,1]')", fixtures.path("digest").asText(), OllamaRagSearch.PREPROCESSING);
    }

    public static void removeOwnership(JdbcTemplate db) {
        db.update("DELETE FROM rag_embedding WHERE chunk_id=104");
        db.update("DELETE FROM rag_chunk WHERE id=104");
        db.update("DELETE FROM rag_document WHERE id=104");
        removePeople(db);
    }

    /** Same embedding fixtures as the Postman member. */
    public static void embeddingProvider(HttpExchange exchange, ObjectMapper json) throws IOException {
        var fixtures = json.readTree(Files.readString(Path.of("postman/mocks/ollama-router/rag-cases.json")));
        Object result;
        int status = 200;
        if (exchange.getRequestURI().getPath().equals("/api/tags") && exchange.getRequestMethod().equals("GET")) {
            result = Map.of("models", List.of(Map.of("name", fixtures.path("model").asText(), "digest", fixtures.path("digest").asText())));
        } else {
            var input = json.readTree(exchange.getRequestBody().readAllBytes());
            var fixture = fixtures.path("queries").path(input.path("input").asText());
            if (!exchange.getRequestMethod().equals("POST") || fixture.isMissingNode()
                    || !fixtures.path("model").asText().equals(input.path("model").asText())
                    || !input.has("truncate") || input.path("truncate").asBoolean()) {
                result = Map.of("error", "Embedding fixture or contract not modeled");
                status = 501;
            } else {
                if (fixture.has("delayMs")) try { Thread.sleep(fixture.path("delayMs").asInt()); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                status = fixture.path("httpStatus").asInt(200);
                result = fixture.has("error") ? Map.of("error", fixture.path("error").asText())
                        : Map.of("model", fixtures.path("model").asText(), "embeddings", List.of(fixture.path("vector")), "prompt_eval_count", 12);
            }
        }
        byte[] bytes = json.writeValueAsString(result).getBytes(StandardCharsets.UTF_8);
        try {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        } finally { exchange.close(); }
    }
}
