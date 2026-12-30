package com.example.demo.rag;

import com.example.demo.agent.AgentApiCatalog;
import com.example.demo.agent.AgentExecution;
import com.example.demo.agent.AgentHarness;
import com.example.demo.agent.AgentHarnessProperties;
import com.example.demo.agent.AgentModel;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class RagQueryRewriterTests {
    private final ObjectMapper json = new ObjectMapper();
    private AgentExecution execution() { return new AgentExecution(Duration.ofSeconds(5), () -> false); }
    private AgentModel fixed(Object result) { return (messages, schema, execution) -> json.valueToTree(result); }

    // Keep retry fixtures focused on the bounded fallback; the primary pass is tested separately.
    private AgentModel preprocessed(AgentModel downstream) {
        return (messages, schema, execution) -> {
            if (json.valueToTree(schema).path("properties").has("referents")) {
                var input = json.readTree(messages.get(1).get("content").toString());
                return json.valueToTree(Map.of("searchQuery", input.path("question").asText(), "referents", List.of()));
            }
            return downstream.complete(messages, schema, execution);
        };
    }

    @Test
    void rewritesReportedColloquialQuestionWithoutAddingProfileFacts() {
        var model = (AgentModel) (messages, schema, execution) -> {
            var input = json.readTree(messages.get(1).get("content").toString());
            assertEquals("那Leo她的專長是甚麼", input.path("question").asText());
            assertEquals(1, input.size());
            assertTrue(messages.get(0).get("content").toString().contains("不猜測未知人物"));
            return json.valueToTree(Map.of("searchQuery", "Leo 的專長是什麼？"));
        };
        assertEquals("Leo 的專長是什麼？", new RagQueryRewriter(model, json).rewrite("那Leo她的專長是甚麼", execution()));
    }

    @Test
    void preservesExplicitNamesTechnicalTermsAndNumbers() {
        String original = "Alex 在 MCP Server 2 的專長？";
        for (var replacement : List.of("Bob 在 MCP Server 2 的專長？", "Alex 在 RAG Server 2 的專長？", "Alex 在 MCP Server 3 的專長？")) {
            assertEquals(original, new RagQueryRewriter(fixed(Map.of("searchQuery", replacement)), json).rewrite(original, execution()));
        }
        assertEquals("alex 的 MCP Server 2 專長？", new RagQueryRewriter(fixed(Map.of("searchQuery", "alex 的 MCP Server 2 專長？")), json).rewrite(original, execution()));
    }

    @Test
    void removesTrailingInputArtifactsBeforeRewritingButPreservesNamedTokens() {
        String question = "這套系同由誰開發\\\n\\\n";
        AgentModel model = (messages, schema, execution) -> {
            var input = json.readTree(messages.get(1).get("content").toString());
            assertEquals("這套系同由誰開發", input.path("question").asText());
            assertTrue(messages.get(0).get("content").toString().contains("不能把「系同」刪成「系」"));
            return json.valueToTree(Map.of("searchQuery", "這套系統由誰開發？"));
        };
        assertEquals("這套系統由誰開發？", new RagQueryRewriter(model, json).rewrite(question, execution()));
    }

    @Test
    void retriesWhenFirstAnswerDeclinesDespiteMatchesAndPassesBothQuestions() {
        var queries = new ArrayList<String>();
        var answers = new AtomicInteger();
        var source = new RagSearch.Source("1", "1", "owner", "專案開發者", 1, "Leo 獨立開發這個專案。", null, List.of(), 0.8);
        AgentModel model = (messages, schema, execution) -> {
            if (json.valueToTree(schema).path("properties").has("searchQuery"))
                return json.valueToTree(Map.of("searchQuery", "這套系統由誰開發？"));
            answers.incrementAndGet();
            var input = json.readTree(messages.get(1).get("content").toString());
            assertEquals("這套系同由誰開發", input.path("question").asText());
            if (!input.has("interpretedQuestion")) return json.valueToTree(Map.of("answerable", false, "answer", "不清楚", "citations", List.of()));
            assertEquals("這套系統由誰開發？", input.path("interpretedQuestion").asText());
            return json.valueToTree(Map.of("answerable", true, "answer", "由 Leo 開發。[1]", "citations", List.of(1)));
        };
        var harness = new AgentHarness(preprocessed(model), new AgentApiCatalog(), json,
                new AgentHarnessProperties(65536, 1024, Duration.ofSeconds(5), Duration.ofSeconds(1)),
                (query, execution) -> { queries.add(query); return List.of(source); });
        try {
            var result = harness.route(new AgentHarness.Request("Client", "這套系同由誰開發", Map.of(), "其他業務"));
            assertEquals("RAG_FOUND", result.status());
            assertEquals(2, answers.get());
            assertEquals(List.of("這套系同由誰開發", "這套系統由誰開發？"), queries);
        } finally { harness.shutdown(); }
    }

    @Test
    void retainedMatchesAreDistinguishedFromNoMatchesWhenRetryStillCannotAnswer() {
        var searches = new AtomicInteger();
        var source = new RagSearch.Source("1", "1", "owner", "專案開發者", 1, "Leo 開發這個專案。", null, List.of(), 0.8);
        AgentModel model = (messages, schema, execution) -> json.valueToTree(json.valueToTree(schema).path("properties").has("searchQuery")
                ? Map.of("searchQuery", "未提供的專利編號？") : Map.of("answerable", false, "answer", "資料不足", "citations", List.of()));
        var harness = new AgentHarness(preprocessed(model), new AgentApiCatalog(), json,
                new AgentHarnessProperties(65536, 1024, Duration.ofSeconds(5), Duration.ofSeconds(1)),
                (query, execution) -> searches.incrementAndGet() == 1 ? List.of(source) : List.of());
        try {
            var result = harness.route(new AgentHarness.Request("Client", "專利號碼？", Map.of(), "其他業務"));
            assertEquals("RAG_INSUFFICIENT", result.status());
            assertEquals(1, result.sources().size(), "A failed retry must retain initial evidence");
            assertTrue(result.reply().contains("已找到相關資料"));
            assertTrue(result.reply().contains("專案開發者"));
            assertEquals(2, searches.get());
        } finally { harness.shutdown(); }
    }

    @Test
    void rejectsMalformedOrOversizedRewrites() {
        for (var invalid : List.of(Map.of("searchQuery", " "), Map.of("searchQuery", 12), Map.of("searchQuery", "字".repeat(4001)),
                Map.of("searchQuery", "Leo 的專長？", "answer", "不應回答"))) {
            assertEquals(502, assertThrows(ResponseStatusException.class,
                    () -> new RagQueryRewriter(fixed(invalid), json).rewrite("Leo?", execution())).getStatusCode().value());
        }
    }

    @Test
    void retriesSearchOnlyOnceAndAlwaysAnswersOriginalQuestion() {
        var queries = new ArrayList<String>();
        var source = new RagSearch.Source("1", "1", "profile", "開發者專長", 1, "Leo 具備全端開發經驗。", null, List.of(), 0.8);
        RagSearch search = (question, execution) -> { queries.add(question); return queries.size() == 1 ? List.of() : List.of(source); };
        AgentModel model = (messages, schema, execution) -> {
            if (json.valueToTree(schema).path("properties").has("searchQuery")) return json.valueToTree(Map.of("searchQuery", "Leo 的專長是什麼？"));
            var input = json.readTree(messages.get(1).get("content").toString());
            assertEquals("那Leo她的專長是甚麼", input.path("question").asText());
            return json.valueToTree(Map.of("answerable", true, "answer", "Leo 具備全端開發經驗。[1]", "citations", List.of(1)));
        };
        var harness = new AgentHarness(preprocessed(model), new AgentApiCatalog(), json,
                new AgentHarnessProperties(65536, 1024, Duration.ofSeconds(5), Duration.ofSeconds(1)), search);
        try {
            var response = harness.route(new AgentHarness.Request("Client", "那Leo她的專長是甚麼", Map.of(), "其他業務"));
            assertEquals("RAG_FOUND", response.status());
            assertEquals(List.of("那Leo她的專長是甚麼", "Leo 的專長是什麼？"), queries);
        } finally { harness.shutdown(); }
    }

    @Test
    void unmatchedRetryDoesNotLoopOrGenerateAnswer() {
        var searches = new AtomicInteger();
        var modelCalls = new AtomicInteger();
        AgentModel model = (messages, schema, execution) -> {
            modelCalls.incrementAndGet();
            assertTrue(json.valueToTree(schema).path("properties").has("searchQuery"));
            return json.valueToTree(Map.of("searchQuery", "仍無資料？"));
        };
        var harness = new AgentHarness(preprocessed(model), new AgentApiCatalog(), json,
                new AgentHarnessProperties(65536, 1024, Duration.ofSeconds(5), Duration.ofSeconds(1)),
                (question, execution) -> { searches.incrementAndGet(); return List.of(); });
        try {
            var response = harness.route(new AgentHarness.Request("Client", "沒有這項資料？", Map.of(), "其他業務"));
            assertEquals("RAG_NOT_FOUND", response.status());
            assertTrue(response.sources().isEmpty());
            assertEquals(2, searches.get());
            assertEquals(1, modelCalls.get());
        } finally { harness.shutdown(); }
    }
}
