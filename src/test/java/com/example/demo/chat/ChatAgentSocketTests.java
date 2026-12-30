package com.example.demo.chat;

import com.example.demo.agent.AgentHarnessConfiguration;
import com.example.demo.common.CommonFunctions;
import com.example.demo.rag.RagTestConfiguration;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ChatAgentSocketTests {
    record MemoryStore(JdbcTemplate db, DataSourceTransactionManager tx) { }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration(excludeName = "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")
    @Import({com.example.demo.common.response.ResponseCodes.class, ChatSocketConfig.class, ChatSocketHandler.class, AgentHarnessConfiguration.class, CommonFunctions.class, RagTestConfiguration.class})
    static class TestApplication {
        @Bean MemoryStore memoryStore() {
            var source = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
            var db = new JdbcTemplate(source);
            db.execute("CREATE TABLE chat_memory_conversation(id VARCHAR(36) PRIMARY KEY,owner_key VARCHAR(64),account VARCHAR(64),title VARCHAR(160),category VARCHAR(32),primary_index VARCHAR(191),focus_json VARCHAR(16000),created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            db.execute("CREATE TABLE chat_memory_message(sequence_id BIGINT AUTO_INCREMENT PRIMARY KEY,id VARCHAR(36) UNIQUE,conversation_id VARCHAR(36) REFERENCES chat_memory_conversation(id),role VARCHAR(16),content MEDIUMTEXT,category VARCHAR(32),primary_index VARCHAR(191),status VARCHAR(16),created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            return new MemoryStore(db, new DataSourceTransactionManager(source));
        }
        @Bean InMemoryChatMemoryStore shortTermStore() { return new InMemoryChatMemoryStore(); }
        @Bean ChatMemoryService memory(MemoryStore store, ObjectMapper json, InMemoryChatMemoryStore shortTerm) {
            return new ChatMemoryService(store.db(), store.tx(), json, true, shortTerm, 1800000);
        }
    }

    private final ObjectMapper json = new ObjectMapper();
    private ConfigurableApplicationContext app;
    private HttpServer provider;
    private java.util.concurrent.ExecutorService providerWorkers;
    private String socketUrl;
    private JdbcTemplate db;

    private JdbcTemplate flushedDb() {
        // SQL assertions observe the new periodic write-back boundary explicitly.
        app.getBean(ChatMemoryService.class).flushAll();
        return db;
    }

    @BeforeAll
    void start() throws Exception {
        String url = System.getProperty("agent.simulation.url");
        if (url == null) {
            var fixtures = json.readTree(Files.readString(Path.of("postman/mocks/ollama-router/cases.json")));
            provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            providerWorkers = java.util.concurrent.Executors.newCachedThreadPool();
            provider.setExecutor(providerWorkers);
            provider.createContext("/api/tags", exchange -> RagTestConfiguration.embeddingProvider(exchange, json));
            provider.createContext("/api/embed", exchange -> RagTestConfiguration.embeddingProvider(exchange, json));
            provider.createContext("/api/chat", exchange -> {
                var request = json.readTree(exchange.getRequestBody().readAllBytes());
                if (request.path("format").path("properties").has("people") || request.path("format").path("properties").has("answerable")
                        || request.path("format").path("properties").has("searchQuery")) {
                    RagTestConfiguration.structuredRagProvider(exchange, json, request);
                    return;
                }
                var history = request.path("messages");
                String content = history.get(history.size() - 1).path("content").asText();
                boolean streaming = request.path("stream").asBoolean();
                var fixture = fixtures.path(streaming ? content : json.readTree(content).path("message").asText());
                if (fixture.has("delayMs")) {
                    try { Thread.sleep(fixture.path("delayMs").asInt()); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                }
                String payload = streaming ? json.writeValueAsString(Map.of("message", Map.of("content", fixture.path("chat").asText()), "done", true)) + "\n"
                        : json.writeValueAsString(Map.of("message", Map.of("role", "assistant", "content", json.writeValueAsString(fixture.path("classification"))), "done", true));
                byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
                try {
                    exchange.getResponseHeaders().add("Content-Type", streaming ? "application/x-ndjson" : "application/json");
                    exchange.sendResponseHeaders(fixture.path("httpStatus").asInt(200), bytes.length);
                    exchange.getResponseBody().write(bytes);
                } finally { exchange.close(); }
            });
            provider.start();
            url = "http://127.0.0.1:" + provider.getAddress().getPort();
        }
        app = new SpringApplication(TestApplication.class).run("--server.port=0",
                "--spring.config.location=optional:classpath:/agent-socket-test-empty.properties",
                "--chat.ollama-url=" + url, "--chat.model=test-router", "--agent.harness.model-timeout=500ms",
                "--agent.harness.run-timeout=5s", "--rag.dimensions=3", "--logging.level.root=WARN");
        socketUrl = "ws://127.0.0.1:" + ((WebServerApplicationContext) app).getWebServer().getPort() + "/ws/chat";
        db = app.getBean(MemoryStore.class).db();
    }

    @AfterAll
    void stop() {
        if (app != null) app.close();
        if (provider != null) provider.stop(0);
        if (providerWorkers != null) providerWorkers.shutdownNow();
    }

    private class Client implements AutoCloseable {
        final List<JsonNode> events = new ArrayList<>();
        final WebSocket socket;
        final String conversationId;
        final String account;
        Client() throws Exception { this(1); }
        Client(Integer level) throws Exception {
            this(level, "agent-" + UUID.randomUUID());
        }
        Client(Integer level, String account) throws Exception {
            this.account = account;
            socket = HttpClient.newHttpClient().newWebSocketBuilder().header("Origin", "http://localhost:3000")
                    .buildAsync(URI.create(socketUrl), new WebSocket.Listener() {
                        final StringBuilder buffer = new StringBuilder();
                        public void onOpen(WebSocket socket) { socket.request(1); }
                        public java.util.concurrent.CompletionStage<?> onText(WebSocket socket, CharSequence text, boolean last) {
                            buffer.append(text);
                            if (last) {
                                synchronized (events) {
                                    events.add(json.readTree(buffer.toString()));
                                    events.notifyAll();
                                }
                                buffer.setLength(0);
                            }
                            socket.request(1);
                            return null;
                        }
                    }).get(5, TimeUnit.SECONDS);
            var profile = new java.util.LinkedHashMap<String, Object>();
            profile.put("account", account);
            profile.put("walletAddress", "0x" + "1".repeat(40));
            profile.put("isConnected", true);
            profile.put("level", level);
            send(Map.of("type", "memory.open", "id", "open", "deviceKey", "a".repeat(64), "userContext", profile));
            var opened = await("open", "memory").get(0).path("data");
            conversationId = (opened.has("current") ? opened.path("current") : opened).path("conversationId").asText();
            assertFalse(conversationId.isBlank());
        }
        void send(Map<String, Object> payload) throws Exception {
            socket.sendText(json.writeValueAsString(payload), true).get(5, TimeUnit.SECONDS);
        }
        JsonNode rag(String id, String question) throws Exception {
            send(Map.of("type", "chat", "id", id, "businessType", "其他業務", "message", question));
            return plan(await(id, "done"));
        }
        List<JsonNode> await(String id, String terminal) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            synchronized (events) {
                while (events.stream().noneMatch(event -> id.equals(event.path("id").asText()) && terminal.equals(event.path("type").asText()))) {
                    long remaining = deadline - System.nanoTime();
                    assertTrue(remaining > 0, "No " + terminal + " frame for " + id + ": " + events);
                    events.wait(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
                }
                return events.stream().filter(event -> id.equals(event.path("id").asText())).toList();
            }
        }
        public void close() throws Exception { socket.sendClose(1000, "test complete").get(5, TimeUnit.SECONDS); }
    }

    private JsonNode plan(List<JsonNode> events) {
        return events.stream().filter(event -> "agent.result".equals(event.path("type").asText())).findFirst().orElseThrow().path("data");
    }

    @Test
    void ragUsesSelectedConversationForPronounsAndKeepsTopicAndSessionIsolation() throws Exception {
        var knowledge = app.getBean("ragDatabase", JdbcTemplate.class);
        RagTestConfiguration.installPeople(knowledge, json);
        String account;
        try {
            try (var client = new Client()) {
                account = client.account;
                client.send(Map.of("type", "chat", "id", "person-leo", "businessType", "其他業務", "message", "介紹 Leo 工程師"));
                assertEquals("RAG_FOUND", plan(client.await("person-leo", "done")).path("status").asText());
                client.send(Map.of("type", "chat", "id", "address-leo", "businessType", "其他業務", "message", "他的住址是什麼？",
                        "messages", List.of(Map.of("role", "user", "content", "Tim"))));
                var answer = plan(client.await("address-leo", "done"));
                assertEquals("RAG_FOUND", answer.path("status").asText());
                assertTrue(answer.path("reply").asText().contains("示範甲路"), "Use server memory, not supplied client history");
                assertEquals("person-leo", answer.path("sources").get(0).path("sourceKey").asText());
                assertEquals(0, flushedDb().queryForObject("SELECT COUNT(*) FROM chat_memory_message WHERE conversation_id=? AND role='user' AND content=?",
                        Integer.class, client.conversationId, "Leo 工程師的住址是什麼？"), "Persist original questions");
                try (var separate = new Client()) {
                    separate.send(Map.of("type", "chat", "id", "no-context", "businessType", "其他業務", "message", "他的住址是什麼？"));
                    assertEquals("NEEDS_INPUT", plan(separate.await("no-context", "done")).path("status").asText());
                }
            }
            try (var restored = new Client(1, account)) {
                restored.send(Map.of("type", "chat", "id", "restored", "businessType", "其他業務", "message", "他的住址是什麼？"));
                assertTrue(plan(restored.await("restored", "done")).path("reply").asText().contains("示範甲路"));
                restored.send(Map.of("type", "chat", "id", "person-tim", "businessType", "其他業務", "message", "介紹 Tim 工程師"));
                assertEquals("RAG_FOUND", plan(restored.await("person-tim", "done")).path("status").asText());
                restored.send(Map.of("type", "chat", "id", "address-tim", "businessType", "其他業務", "message", "他的住址是什麼？"));
                var tim = plan(restored.await("address-tim", "done"));
                assertTrue(tim.path("reply").asText().contains("示範乙路"));
                assertEquals("person-tim", tim.path("sources").get(0).path("sourceKey").asText());
                restored.send(Map.of("type", "chat", "id", "both", "businessType", "其他業務", "message", "介紹 Leo 和 Tim"));
                restored.await("both", "done");
                restored.send(Map.of("type", "chat", "id", "ambiguous", "businessType", "其他業務", "message", "他的住址是什麼？"));
                var ambiguous = plan(restored.await("ambiguous", "done"));
                assertEquals("NEEDS_INPUT", ambiguous.path("status").asText());
                assertTrue(ambiguous.path("sources").isEmpty());
                restored.send(Map.of("type", "memory.new", "id", "new-topic"));
                restored.await("new-topic", "memory");
                restored.send(Map.of("type", "chat", "id", "new-empty", "businessType", "其他業務", "message", "他的住址是什麼？"));
                assertEquals("NEEDS_INPUT", plan(restored.await("new-empty", "done")).path("status").asText());
            }
        } finally { RagTestConfiguration.removePeople(knowledge); }
    }

    @Test
    void personFocusFollowsAttributesThenChangesOnlyWhenANewPersonIsIntroduced() throws Exception {
        var knowledge = app.getBean(JdbcTemplate.class);
        RagTestConfiguration.installDirectory(knowledge, json);
        try (var client = new Client()) {
            int turn = 0;
            for (String person : List.of("Leo", "Tim")) {
                assertEquals("RAG_FOUND", client.rag("intro-" + turn++, "介紹 " + person + " 工程師").path("status").asText());
                var phone = client.rag("phone-" + turn++, "他的電話");
                assertEquals("RAG_FOUND", phone.path("status").asText());
                assertTrue(phone.path("reply").asText().contains(person.equals("Leo") ? "00123" : "00456"));
                assertTrue(client.rag("address-" + turn++, "他的住址是什麼？").path("reply").asText().contains(person.equals("Leo") ? "示範甲路333號" : "示範乙路333"));
                assertTrue(client.rag("skills-" + turn++, "他的專長").path("reply").asText().contains(person.equals("Leo") ? "全端開發" : "系統維運"));
            }
        } finally { RagTestConfiguration.removeDirectory(knowledge); }
    }

    @Test
    void topicFollowUpsAndPersonFocusSurviveTheHistoryWindowAndConversationReload() throws Exception {
        var knowledge = app.getBean(JdbcTemplate.class);
        RagTestConfiguration.installDirectory(knowledge, json);
        String account;
        try {
            try (var client = new Client()) {
                account = client.account;
                assertEquals("RAG_FOUND", client.rag("projects", "Leo 的專案有哪些？").path("status").asText());
                assertTrue(client.rag("tim-next", "那Tim呢").path("reply").asText().contains("Tim 的專案"));
                for (int i = 0; i < 6; i++) {
                    String reply = client.rag("new-topic-" + i, "Gas limit 和 gas used 有何差別？").path("reply").asText();
                    assertTrue(reply.contains("gas used")); assertFalse(reply.contains("Tim"));
                }
                assertTrue(client.rag("topic-follow-up", "那它的實際消耗呢").path("reply").asText().contains("gas used"));
                assertTrue(client.rag("person-after-window", "他的電話").path("reply").asText().contains("00456"));
                client.send(Map.of("type", "memory.logout", "id", "save-focus"));
                assertTrue(client.await("save-focus", "memory").get(0).path("data").path("saved").asBoolean());
            }
            try (var restored = new Client(1, account)) {
                assertTrue(restored.rag("restored-phone", "他的電話").path("reply").asText().contains("00456"));
                restored.send(Map.of("type", "memory.new", "id", "clear-topic")); restored.await("clear-topic", "memory");
                assertEquals("NEEDS_INPUT", restored.rag("new-person-unknown", "他的電話").path("status").asText());
            }
        } finally { RagTestConfiguration.removeDirectory(knowledge); }
    }

    @Test
    void ownershipTyposAfterDiscussingPeopleSearchCorrectedQueriesAndKeepOriginalMessages() throws Exception {
        var knowledge = app.getBean(JdbcTemplate.class);
        RagTestConfiguration.installOwnership(knowledge, json);
        try (var client = new Client()) {
            client.send(Map.of("type", "chat", "id", "people", "businessType", "其他業務", "message", "介紹 Leo 和 Tim"));
            client.await("people", "done");
            int sequence = 0;
            for (String question : List.of("那現在這區塊鏈系統是由誰主導凱發的", "塊鏈系統是由誰主導開發的")) {
                String id = "ownership-typo-" + sequence++;
                client.send(Map.of("type", "chat", "id", id, "businessType", "其他業務", "message", question));
                var result = plan(client.await(id, "done"));
                assertEquals("RAG_FOUND", result.path("status").asText());
                assertEquals("project-ownership", result.path("sources").get(0).path("sourceKey").asText());
                assertTrue(result.path("reply").asText().contains("Leo 主導開發"));
                assertEquals(1, flushedDb().queryForObject("SELECT COUNT(*) FROM chat_memory_message WHERE conversation_id=? AND role='user' AND content=?",
                        Integer.class, client.conversationId, question));
            }
        } finally { RagTestConfiguration.removeOwnership(knowledge); }
    }

    @Test
    void askingForAllDevelopersAfterLeoIncludesTimAndStoresBothRows() throws Exception {
        var knowledge = app.getBean(JdbcTemplate.class);
        RagTestConfiguration.installDirectory(knowledge, json);
        try (var client = new Client()) {
            client.send(Map.of("type", "chat", "id", "focus-leo", "businessType", "其他業務", "message", "介紹 Leo 工程師"));
            client.await("focus-leo", "done");
            client.send(Map.of("type", "chat", "id", "all-people", "businessType", "其他業務", "message", "我想知道所有開發人員資料"));
            var result = plan(client.await("all-people", "done"));
            assertEquals("RAG_FOUND", result.path("status").asText());
            String reply = result.path("reply").asText();
            assertTrue(reply.contains("共 2 位"));
            assertTrue(reply.contains("| Leo | 00123 |"));
            assertTrue(reply.contains("| Tim | 00456 |"));
            assertEquals(1, flushedDb().queryForObject("SELECT COUNT(*) FROM chat_memory_message WHERE conversation_id=? AND content=? AND status='COMPLETE'",
                    Integer.class, client.conversationId, reply));
        } finally { RagTestConfiguration.removeDirectory(knowledge); }
    }

    @Test
    void otherBusinessReturnsRagSourcesAndPersistsReadableText() throws Exception {
        try (var client = new Client()) {
            client.send(Map.of("type", "chat", "id", "rag", "businessType", "其他業務", "message", "Gas limit 和 gas used 有何差別？"));
            var events = client.await("rag", "done");
            assertEquals(List.of("agent.result", "delta", "done"), events.stream().map(e -> e.path("type").asText()).toList());
            assertEquals("RAG_FOUND", plan(events).path("status").asText());
            assertEquals(17100, events.get(0).path("responseCode").asInt());
            assertEquals("eth2-017", plan(events).path("sources").get(0).path("sourceKey").asText());
            String stored = flushedDb().queryForObject("SELECT content FROM chat_memory_message WHERE conversation_id=? AND role='assistant'", String.class, client.conversationId);
            assertTrue(stored.contains("gas used"));
            assertTrue(stored.contains("預算"), "Store the generated answer rather than raw search passages");
            assertTrue(stored.contains("參考來源："));
            assertEquals(plan(events).path("reply").asText(), stored);
            assertFalse(stored.contains("API：null"));
            assertFalse(stored.contains("建議功能"));
            client.send(Map.of("type", "agent", "id", "rag-empty", "businessType", "其他業務", "message", "RAG找不到資料"));
            assertEquals("RAG_NOT_FOUND", plan(client.await("rag-empty", "done")).path("status").asText());
            client.send(Map.of("type", "chat", "id", "rag-insufficient", "businessType", "其他業務", "message", "RAG整理資料不足"));
            var insufficient = plan(client.await("rag-insufficient", "done"));
            assertEquals("RAG_INSUFFICIENT", insufficient.path("status").asText());
            assertFalse(insufficient.path("sources").isEmpty());
            assertTrue(insufficient.path("reply").asText().contains("已找到相關資料"));
        }
    }

    @Test
    void socketRejectsInvalidBusinessTypeAndRecoversAfterRagFailure() throws Exception {
        try (var client = new Client()) {
            for (Object value : List.of("unknown", true)) {
                String id = "invalid-" + value;
                client.send(Map.of("type", "chat", "id", id, "businessType", value, "message", "你好"));
                assertEquals(1, client.await(id, "error").size());
            }
            client.send(Map.of("type", "chat", "id", "rag-failed", "businessType", "其他業務", "message", "RAG上游錯誤"));
            var error = client.await("rag-failed", "error");
            assertEquals(1, error.size());
            assertEquals(502, error.get(0).path("code").asInt());
            client.send(Map.of("type", "chat", "id", "rag-generation-failed", "businessType", "其他業務", "message", "RAG整理錯誤"));
            var generationError = client.await("rag-generation-failed", "error");
            assertEquals(1, generationError.size());
            assertEquals(502, generationError.get(0).path("code").asInt());
            client.send(Map.of("type", "chat", "id", "rag-recover", "businessType", "其他業務", "message", "Gas limit 和 gas used 有何差別？"));
            assertEquals("RAG_FOUND", plan(client.await("rag-recover", "done")).path("status").asText());
        }
    }

    @Test
    void colloquialRagQuestionIsRetriedAndOriginalQuestionIsSaved() throws Exception {
        try (var client = new Client()) {
            client.send(Map.of("type", "chat", "id", "rag-colloquial", "businessType", "其他業務", "message", "那個Gas用量跟上限有啥不同"));
            var events = client.await("rag-colloquial", "done");
            assertEquals("RAG_FOUND", plan(events).path("status").asText());
            assertEquals("eth2-017", plan(events).path("sources").get(0).path("sourceKey").asText());
            String question = flushedDb().queryForObject("SELECT content FROM chat_memory_message WHERE conversation_id=? AND role='user'", String.class, client.conversationId);
            assertEquals("那個Gas用量跟上限有啥不同", question);
            String answer = flushedDb().queryForObject("SELECT content FROM chat_memory_message WHERE conversation_id=? AND role='assistant'", String.class, client.conversationId);
            assertEquals(plan(events).path("reply").asText(), answer);
            client.send(Map.of("type", "chat", "id", "rag-typo", "businessType", "其他業務", "message", "那個Gas上限系甚麼"));
            assertEquals("RAG_FOUND", plan(client.await("rag-typo", "done")).path("status").asText());
        }
    }

    @Test
    void chatAutomaticallyRoutesAndSavesReadableSuggestion() throws Exception {
        try (var client = new Client()) {
            client.send(Map.of("type", "chat", "id", "route", "message", "我想知道現在的 Gas 費用"));
            var events = client.await("route", "done");
            assertEquals(List.of("agent.result", "delta", "done"), events.stream().map(event -> event.path("type").asText()).toList());
            assertEquals("Client", plan(events).path("role").asText());
            assertEquals("gas_estimate", plan(events).path("operation").asText());
            assertFalse(plan(events).path("executed").asBoolean(true));
            String stored = flushedDb().queryForObject("SELECT content FROM chat_memory_message WHERE conversation_id=? AND role='assistant'", String.class, client.conversationId);
            assertTrue(stored.contains("/eth/client/api/gas/estimate"));
            assertEquals(2, flushedDb().queryForObject("SELECT COUNT(*) FROM chat_memory_message WHERE conversation_id=? AND status='COMPLETE'", Integer.class, client.conversationId));
        }
    }

    @Test
    void explicitAgentReturnsMissingFieldsAndAcceptsExplicitContext() throws Exception {
        try (var client = new Client()) {
            client.send(Map.of("type", "agent", "id", "missing", "role", "Client", "message", "查詢使用者資料"));
            var missing = plan(client.await("missing", "done"));
            assertEquals("NEEDS_INPUT", missing.path("status").asText());
            assertEquals("userId", missing.path("missingFields").get(0).asText());
            client.send(Map.of("type", "chat", "id", "with-context", "message", "查詢這個使用者", "context", Map.of("userId", 12)));
            assertEquals(12, plan(client.await("with-context", "done")).path("parameters").path("userId").asInt());
        }
    }

    @Test
    void ordinaryConversationFallsBackToExistingChatStream() throws Exception {
        try (var client = new Client()) {
            client.send(Map.of("type", "chat", "id", "hello", "message", "你好"));
            var events = client.await("hello", "done");
            assertEquals(List.of("delta", "done"), events.stream().map(event -> event.path("type").asText()).toList());
            assertTrue(events.get(0).path("content").asText().contains("你好"));
        }
    }

    @Test
    void explicitUnsupportedAgentDoesNotFallBackToChat() throws Exception {
        try (var client = new Client()) {
            client.send(Map.of("type", "agent", "id", "unsupported", "message", "你好"));
            assertEquals("UNSUPPORTED", plan(client.await("unsupported", "done")).path("status").asText());
        }
    }

    @Test
    void modelFailureReturnsOneErrorAndSessionCanRecover() throws Exception {
        try (var client = new Client()) {
            client.send(Map.of("type", "chat", "id", "failure", "message", "測試上游錯誤"));
            var events = client.await("failure", "error");
            assertEquals(1, events.size());
            client.send(Map.of("type", "chat", "id", "recover", "message", "我想知道現在的 Gas 費用"));
            assertEquals("gas_estimate", plan(client.await("recover", "done")).path("operation").asText());
        }
    }

    @Test
    void contractTestRequestReturnsPlanDeltaAndDoneToAdminChat() throws Exception {
        try (var client = new Client(0)) {
            client.send(Map.of("type", "chat", "id", "contract-test", "message", "我想呼叫智能合約的測試功能"));
            var events = client.await("contract-test", "done");
            assertEquals(List.of("agent.result", "delta", "done"),
                    events.stream().map(event -> event.path("type").asText()).toList());
            assertEquals("contract_admin_test", plan(events).path("operation").asText());
            assertTrue(events.get(1).path("content").asText().contains("/eth/admin/api/contract/admin/test"));
            assertFalse(plan(events).path("executed").asBoolean(true));
        }
    }

    @Test
    void modelTimeoutReturnsActionableSocketErrorAndSessionRecovers() throws Exception {
        try (var client = new Client(0)) {
            client.send(Map.of("type", "chat", "id", "model-timeout", "message", "測試上游逾時"));
            var events = client.await("model-timeout", "error");
            assertEquals(1, events.size());
            assertEquals(502, events.get(0).path("code").asInt());
            assertTrue(events.get(0).path("message").asText().contains("Ollama 模型服務回應逾時"));
            client.send(Map.of("type", "chat", "id", "contract-recovered", "message", "我想呼叫智能合約的測試功能"));
            assertEquals("contract_admin_test", plan(client.await("contract-recovered", "done")).path("operation").asText());
        }
    }

    @Test
    void logoutStopsAgentAndSavesBeforeClearingSession() throws Exception {
        try (var client = new Client()) {
            client.send(Map.of("type", "chat", "id", "running", "message", "測試上游逾時"));
            client.send(Map.of("type", "memory.logout", "id", "logout"));
            var logout = client.await("logout", "memory");
            assertTrue(logout.get(0).path("data").path("saved").asBoolean());
            var cancelled = client.await("running", "error");
            assertEquals(1, cancelled.size());
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM chat_memory_message WHERE conversation_id=? AND role='assistant' AND status='FAILED'", Integer.class, client.conversationId));
            client.send(Map.of("type", "chat", "id", "after-logout", "message", "你好"));
            assertFalse(client.await("after-logout", "error").isEmpty());
        }
    }

    @Test
    void redisFailureAtReplyCompletionRetainsBufferForLogoutRetry() throws Exception {
        var shortTerm = app.getBean(InMemoryChatMemoryStore.class);
        try (var client = new Client()) {
            shortTerm.failReplyWrites = true;
            client.send(Map.of("type", "chat", "id", "redis-down", "message", "我想知道現在的 Gas 費用"));
            var events = client.await("redis-down", "error");
            assertTrue(events.stream().noneMatch(event -> "done".equals(event.path("type").asText())));
            assertTrue(events.stream().anyMatch(event -> "delta".equals(event.path("type").asText())));
            shortTerm.failReplyWrites = false;
            client.send(Map.of("type", "memory.logout", "id", "retry-logout"));
            assertTrue(client.await("retry-logout", "memory").get(0).path("data").path("saved").asBoolean());
            String saved = db.queryForObject("SELECT content FROM chat_memory_message WHERE conversation_id=? AND role='assistant'",
                    String.class, client.conversationId);
            assertTrue(saved.contains("Gas"));
            assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM chat_memory_message WHERE conversation_id=?", Integer.class, client.conversationId));
        } finally { shortTerm.failReplyWrites = false; }
    }

    @Test
    void clientLevelCannotBeOverriddenByMessageRoleOrLaterProfile() throws Exception {
        try (var client = new Client()) {
            client.send(Map.of("type", "chat", "id", "client-level", "role", "Admin", "userContext", Map.of("level", 0),
                    "message", "我想知道現在的 Gas 費用"));
            var result = plan(client.await("client-level", "done"));
            assertEquals("Client", result.path("role").asText());
            assertEquals("gas_estimate", result.path("operation").asText());
            assertFalse(result.path("executed").asBoolean(true));
        }
    }

    @Test
    void adminLevelCannotBeOverriddenByMessageRoleOrLaterProfile() throws Exception {
        try (var client = new Client(0)) {
            client.send(Map.of("type", "chat", "id", "admin", "role", "Client", "userContext", Map.of("level", 1),
                    "message", "幫我看看 node-1 同步好了沒"));
            var result = plan(client.await("admin", "done"));
            assertEquals("Admin", result.path("role").asText());
            assertEquals("/eth/admin/api/node/sync", result.path("path").asText());
            assertFalse(result.path("executed").asBoolean(true));
        }
    }

    @Test
    void missingAndOtherLevelsDefaultToClient() throws Exception {
        for (var level : java.util.Arrays.asList(null, 2, -1)) {
            try (var client = new Client(level)) {
                client.send(Map.of("type", "agent", "id", "fallback", "role", "Admin", "message", "我想知道現在的 Gas 費用"));
                assertEquals("Client", plan(client.await("fallback", "done")).path("role").asText());
            }
        }
    }

    @Test
    void overlappingChatDoesNotStartASecondConversationJob() throws Exception {
        try (var client = new Client()) {
            client.send(Map.of("type", "chat", "id", "first", "message", "測試上游逾時"));
            client.send(Map.of("type", "chat", "id", "second", "message", "我想知道現在的 Gas 費用"));
            assertEquals(1, client.await("second", "error").size());
            assertEquals(1, client.await("first", "error").size());
            assertEquals(1, flushedDb().queryForObject("SELECT COUNT(*) FROM chat_memory_message WHERE conversation_id=? AND role='user'", Integer.class, client.conversationId));
        }
    }

    @Test
    void balanceUsesOpenedSessionWalletAndExplicitAddressTakesPrecedence() throws Exception {
        try (var client = new Client()) {
            String profileAddress = "0x" + "1".repeat(40);
            String explicitAddress = "0x" + "2".repeat(40);
            client.send(Map.of("type", "chat", "id", "balance", "message", "我想查詢餘額",
                    "userContext", Map.of("walletAddress", explicitAddress, "isConnected", true)));
            var balance = plan(client.await("balance", "done"));
            assertEquals("ROUTED", balance.path("status").asText());
            assertEquals("wallet_balance", balance.path("operation").asText());
            assertEquals(profileAddress, balance.path("parameters").path("address").asText());
            assertFalse(balance.path("executed").asBoolean(true));

            client.send(Map.of("type", "chat", "id", "explicit-balance", "message", "我想查詢餘額",
                    "context", Map.of("address", explicitAddress)));
            assertEquals(explicitAddress, plan(client.await("explicit-balance", "done")).path("parameters").path("address").asText());

            client.send(Map.of("type", "chat", "id", "literal-balance", "message", "查詢 0x0000000000000000000000000000000000000000 的餘額"));
            assertEquals("0x" + "0".repeat(40), plan(client.await("literal-balance", "done")).path("parameters").path("address").asText());
        }
    }

    @Test
    void profileWalletIsNotAutomaticallyUsedForBlockingAccounts() throws Exception {
        try (var client = new Client()) {
            client.send(Map.of("type", "chat", "id", "block", "message", "我要封鎖帳戶"));
            var blocked = plan(client.await("block", "done"));
            assertEquals("block_account", blocked.path("operation").asText());
            assertEquals("NEEDS_INPUT", blocked.path("status").asText());
            assertEquals("address", blocked.path("missingFields").get(0).asText());
            assertTrue(blocked.path("parameters").isEmpty());
        }
    }

    @Test
    void clientRestrictedRequestsReturnPermissionErrorAndNeverFallBackToChat() throws Exception {
        try (var client = new Client(1)) {
            for (var sample : List.of(
                    List.of("chat", "restricted-hint", "幫我暫停所有交易"),
                    List.of("chat", "restricted-semantic", "幫我看看 node-1 同步好了沒"),
                    List.of("agent", "restricted-model", "測試模型越界選擇"))) {
                client.send(Map.of("type", sample.get(0), "id", sample.get(1), "message", sample.get(2),
                        "role", "Admin", "userContext", Map.of("level", 0)));
                var events = client.await(sample.get(1), "error");
                assertEquals(1, events.size());
                var error = events.get(0);
                assertEquals(403, error.path("code").asInt());
                assertEquals(11002, error.path("responseCode").asInt());
                assertEquals("權限不足，無法查詢或調用此功能。", error.path("message").asText());
                assertFalse(error.has("data"));
                assertFalse(error.toString().contains("/eth/admin/"));
            }
            client.send(Map.of("type", "chat", "id", "allowed-after-denial", "message", "我想知道現在的 Gas 費用"));
            assertEquals("gas_estimate", plan(client.await("allowed-after-denial", "done")).path("operation").asText());
        }
    }

    @Test
    void adminMayRequestTheSameRestrictedIntent() throws Exception {
        try (var client = new Client(0)) {
            client.send(Map.of("type", "chat", "id", "admin-emergency", "message", "幫我暫停所有交易", "role", "Client"));
            var result = plan(client.await("admin-emergency", "done"));
            assertEquals("Admin", result.path("role").asText());
            assertEquals("emergency_stop", result.path("operation").asText());
            assertFalse(result.path("executed").asBoolean(true));
        }
    }
}
