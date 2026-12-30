package com.example.demo.rag;

import com.example.demo.agent.*;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class RagConversationResolverTests {
    private final ObjectMapper json = new ObjectMapper();
    private final List<Map<String, String>> leo = List.of(Map.of("role", "user", "content", "介紹 Leo 工程師"),
            Map.of("role", "assistant", "content", "Leo 是工程師。\n\n參考來源：\n不應成為話題的名稱"));
    private AgentExecution execution() { return new AgentExecution(Duration.ofSeconds(5), () -> false); }
    private AgentModel fixed(Object result) { return (messages, schema, execution) -> json.valueToTree(result); }

    @Test
    void explicitFirstQuestionIsCorrectedEvenWithoutHistory() {
        var calls = new AtomicInteger();
        var resolver = new RagConversationResolver((messages, schema, execution) -> {
            calls.incrementAndGet();
            var input = json.readTree(messages.get(1).get("content").toString());
            assertEquals("那Leo她的專長是甚麼", input.path("question").asText());
            assertTrue(input.path("history").isEmpty());
            return json.valueToTree(Map.of("searchQuery", "Leo 的專長是什麼？", "referents", List.of()));
        }, json);
        assertEquals("Leo 的專長是什麼？", resolver.resolve("那Leo她的專長是甚麼", List.of(), execution()).searchQuery());
        assertEquals(1, calls.get());
    }

    @Test
    void storedPersonOverridesOlderMentionsAndSurvivesAnEmptyRecentHistoryWindow() {
        var resolver = new RagConversationResolver((messages, schema, execution) -> {
            var input = json.readTree(messages.get(1).get("content").toString());
            assertEquals("Alex的電話", input.path("question").asText());
            assertEquals("他的電話", input.path("originalQuestion").asText());
            return json.valueToTree(Map.of("searchQuery", "Alex 的電話？", "referents", List.of("Alex")));
        }, json);
        for (var history : List.of(List.<Map<String, String>>of(), List.of(Map.of("role", "user", "content", "舊話題曾提到 Sam")))) {
            var result = resolver.resolve("他的電話", history, new RagConversationFocus(List.of("Alex"), "Alex 的專案？"), execution());
            assertTrue(result.resolved()); assertEquals("Alex 的電話？", result.searchQuery());
        }
    }

    @Test
    void explicitNewSubjectsOverrideStoredPeopleAndTechnicalFollowUpsUseTheStoredTopic() {
        var focus = new RagConversationFocus(List.of("Alex"), "Gas limit 和 gas used 有何差別？");
        var resolver = new RagConversationResolver(fixed(Map.of("searchQuery", "Sam 的電話？", "referents", List.of("Sam"))), json);
        assertEquals("Sam 的電話？", resolver.resolve("Sam 的電話？", List.of(), focus, execution()).searchQuery());
        resolver = new RagConversationResolver((messages, schema, execution) -> {
            var input = json.readTree(messages.get(1).get("content").toString());
            assertEquals(focus.question(), input.path("focus").path("question").asText());
            assertTrue(input.path("focus").path("people").isEmpty(), "A technical it must not inherit a remembered person");
            assertEquals("那它的實際消耗呢", input.path("question").asText());
            return json.valueToTree(Map.of("searchQuery", "gas used 是什麼？", "referents", List.of("Alex")));
        }, json);
        assertEquals("gas used 是什麼？", resolver.resolve("那它的實際消耗呢", List.of(), focus, execution()).searchQuery());
        var group = new RagConversationFocus(List.of("Alex", "Sam"), "兩人的資料？");
        var noGuess = new RagConversationResolver((messages, schema, execution) -> { fail("Ambiguous personal reference must not be guessed"); return null; }, json);
        assertFalse(noGuess.resolve("他的電話", List.of(), group, execution()).resolved());
    }

    @Test
    void completeNamedNewQuestionExcludesPreviousRequestsButEllipticalNamedFollowUpKeepsThem() {
        var focus = new RagConversationFocus(List.of("Alex"), "Alex 的地址？");
        var resolver = new RagConversationResolver((messages, schema, execution) -> {
            var input = json.readTree(messages.get(1).get("content").toString());
            if (input.path("question").asText().equals("Gas limit 和 gas used 有何差別？")) {
                assertTrue(input.path("history").isEmpty());
                assertFalse(input.has("focus"));
                return json.valueToTree(Map.of("searchQuery", "Gas limit 和 gas used 有何差別？", "referents", List.of()));
            }
            assertEquals("那 Sam 呢", input.path("question").asText());
            assertEquals(leo.size(), input.path("history").size());
            assertEquals(focus.question(), input.path("focus").path("question").asText());
            return json.valueToTree(Map.of("searchQuery", "Sam 的地址？", "referents", List.of("Sam")));
        }, json);
        assertTrue(resolver.resolve("Gas limit 和 gas used 有何差別？", leo, focus, execution()).resolved());
        assertEquals("Sam 的地址？", resolver.resolve("那 Sam 呢", leo, focus, execution()).searchQuery());
    }

    @Test
    void standaloneOwnershipTyposAreSearchableDespiteUnusedHistoricalAnswerNames() {
        var history = List.of(Map.of("role", "user", "content", "介紹 Alex 和 Sam 的專案"),
                Map.of("role", "assistant", "content", "Alex 開發系統，Sam 處理採購。"));
        for (String original : List.of("那現在這區塊鏈系統是由誰主導凱發的", "塊鏈系統是由誰主導開發的")) {
            var resolver = new RagConversationResolver(fixed(Map.of("searchQuery", "區塊鏈系統是由誰主導開發的？",
                    "referents", List.of("Alex"))), json);
            var result = resolver.resolve(original, history, execution());
            assertTrue(result.resolved(), original);
            assertEquals("區塊鏈系統是由誰主導開發的？", result.searchQuery());
            assertFalse(result.searchQuery().contains("Alex"));
        }
        var resolver = new RagConversationResolver(fixed(Map.of("searchQuery", "採購系統由誰開發？", "referents", List.of("Sam"))), json);
        assertEquals("採購系統由誰開發？", resolver.resolve("採夠系統由誰凱發？", history, execution()).searchQuery());
    }

    @Test
    void ignoringUnusedMetadataNeverPermitsInventedNamesOrUnresolvedImplicitPronouns() {
        var unused = new RagConversationResolver(fixed(Map.of("searchQuery", "他的住址？", "referents", List.of("Alex"))), json);
        assertFalse(unused.resolve("他的住址？", List.of(), execution()).resolved());
        var invented = new RagConversationResolver(fixed(Map.of("searchQuery", "Bob 的區塊鏈系統由誰開發？", "referents", List.of("Bob"))), json);
        assertFalse(invented.resolve("區塊鏈系統由誰開發？", List.of(), execution()).resolved());
    }

    @Test
    void cleansInputArtifactsAndPreservesExplicitTechnicalTokensAndNumbers() {
        var resolver = new RagConversationResolver((messages, schema, execution) -> {
            var input = json.readTree(messages.get(1).get("content").toString());
            assertEquals("Alex 的 MCP Server 2 系同", input.path("question").asText());
            return json.valueToTree(Map.of("searchQuery", "Alex 的 MCP Server 2 系統？", "referents", List.of()));
        }, json);
        assertEquals("Alex 的 MCP Server 2 系統？", resolver.resolve("Alex 的 MCP Server 2 系同\\n\\\n", List.of(), execution()).searchQuery());
        for (var replacement : List.of("Bob 的 MCP Server 2 系統？", "Alex 的 RAG Server 2 系統？", "Alex 的 MCP Server 3 系統？")) {
            assertFalse(new RagConversationResolver(fixed(Map.of("searchQuery", replacement, "referents", List.of())), json)
                    .resolve("Alex 的 MCP Server 2 系同", List.of(), execution()).resolved());
        }
    }

    @Test
    void firstSearchUsesCorrectedQuestionWhileGenerationKeepsOriginal() {
        var searches = new ArrayList<String>();
        var calls = new AtomicInteger();
        String original = "但這套系同由誰開法\\";
        var source = new RagSearch.Source("1", "1", "owner", "開發資料", 1, "Leo 開發這套系統。", null, List.of(), 0.8);
        AgentModel model = (messages, schema, execution) -> {
            calls.incrementAndGet();
            var input = json.readTree(messages.get(1).get("content").toString());
            if (json.valueToTree(schema).path("properties").has("referents")) {
                assertTrue(searches.isEmpty());
                return json.valueToTree(Map.of("searchQuery", "這套系統由誰開發？", "referents", List.of()));
            }
            assertEquals(original, input.path("question").asText());
            assertEquals("這套系統由誰開發？", input.path("interpretedQuestion").asText());
            return json.valueToTree(Map.of("answerable", true, "answer", "Leo 開發這套系統。[1]", "citations", List.of(1)));
        };
        var harness = new AgentHarness(model, new AgentApiCatalog(), json,
                new AgentHarnessProperties(65536, 1024, Duration.ofSeconds(5), Duration.ofSeconds(1)),
                (query, execution) -> { searches.add(query); return List.of(source); });
        try {
            assertEquals("RAG_FOUND", harness.route(new AgentHarness.Request("Client", original, Map.of(), "其他業務")).status());
            assertEquals(List.of("這套系統由誰開發？"), searches);
            assertEquals(2, calls.get(), "One preprocessing pass and one answer, without retry");
        } finally { harness.shutdown(); }
    }

    @Test
    void resolvesFromHistoryAndPreservesHelpfulSubjectTitle() {
        var resolver = new RagConversationResolver((messages, schema, execution) -> {
            var input = json.readTree(messages.get(1).get("content").toString());
            assertEquals("他的住址是什麼？", input.path("question").asText());
            assertEquals("介紹 Leo 工程師", input.path("history").get(0).path("content").asText());
            return json.valueToTree(Map.of("searchQuery", "Leo 的住址是什麼？", "referents", List.of("Leo")));
        }, json);
        var result = resolver.resolve("他的住址是什麼？", RagConversationResolver.boundedHistory(leo), execution());
        assertTrue(result.resolved());
        assertEquals("Leo 工程師的住址是什麼？", result.searchQuery());
    }

    @Test
    void rejectsUnknownNamesAndChangesToExplicitCurrentNames() {
        var resolver = new RagConversationResolver(fixed(Map.of("searchQuery", "Bob 的住址？", "referents", List.of("Bob"))), json);
        assertFalse(resolver.resolve("他的住址？", leo, execution()).resolved());
        resolver = new RagConversationResolver(fixed(Map.of("searchQuery", "Leo 的住址？", "referents", List.of("Leo"))), json);
        assertFalse(resolver.resolve("Tim 的住址？", leo, execution()).resolved());
    }

    @Test
    void asksForClarificationForAmbiguousOrUnidentifiedPronouns() {
        var resolver = new RagConversationResolver((messages, schema, execution) -> { fail("Do not guess one of coordinated names"); return null; }, json);
        assertFalse(resolver.resolve("他的住址？", List.of(Map.of("role", "user", "content", "介紹 Leo 和 Tim")), execution()).resolved());
        assertFalse(resolver.resolve("他的電話", List.of(), RagConversationFocus.empty(), execution()).resolved());
        assertFalse(resolver.resolve("請問她的地址", List.of(), RagConversationFocus.empty(), execution()).resolved());
        var unresolvedName = new RagConversationResolver(fixed(Map.of("searchQuery", "他的電話是什麼？", "referents", List.of("他"))), json);
        assertFalse(unresolvedName.resolve("他的電話", leo, execution()).resolved());
        resolver = new RagConversationResolver(fixed(Map.of("searchQuery", "他的住址？", "referents", List.of())), json);
        assertFalse(resolver.resolve("他的住址？", List.of(), execution()).resolved());
    }

    @Test
    void boundsHistoryAndRemovesReferenceFooters() {
        var history = new ArrayList<Map<String, String>>();
        for (int i = 0; i < 30; i++) history.add(Map.of("role", "user", "content", "舊訊息" + i));
        history.addAll(leo);
        var bounded = RagConversationResolver.boundedHistory(history);
        assertEquals(8, bounded.size());
        assertFalse(bounded.get(7).get("content").contains("參考來源"));
        var huge = RagConversationResolver.boundedHistory(List.of(Map.of("role", "assistant", "content", "字".repeat(50000))));
        assertTrue(huge.get(0).get("content").length() <= 2000);
        assertThrows(IllegalArgumentException.class, () -> RagConversationResolver.boundedHistory(List.of(Map.of("role", "system", "content", "not conversation"))));
    }

    @Test
    void resolvesBeforeSearchAndUsesKnowledgeRatherThanHistoricalFacts() {
        var searches = new ArrayList<String>();
        var source = new RagSearch.Source("1", "1", "person-leo", "Leo 資料", 1, "Leo 的測試住址是新路 1 號。", null, List.of(), 0.8);
        AgentModel model = (messages, schema, execution) -> {
            var input = json.readTree(messages.get(1).get("content").toString());
            if (json.valueToTree(schema).path("properties").has("referents")) {
                assertTrue(input.path("history").size() > 0);
                return json.valueToTree(Map.of("searchQuery", "Leo 的住址是什麼？", "referents", List.of("Leo")));
            }
            assertEquals("他的住址是什麼？", input.path("question").asText());
            assertEquals("Leo 工程師的住址是什麼？", input.path("interpretedQuestion").asText());
            assertFalse(input.has("history"));
            assertFalse(input.toString().contains("舊路"));
            return json.valueToTree(Map.of("answerable", true, "answer", "Leo 的測試住址是新路 1 號。[1]", "citations", List.of(1)));
        };
        var harness = new AgentHarness(model, new AgentApiCatalog(), json,
                new AgentHarnessProperties(65536, 1024, Duration.ofSeconds(5), Duration.ofSeconds(1)),
                (query, execution) -> { searches.add(query); return List.of(source); });
        try {
            var history = new ArrayList<>(leo);
            history.add(Map.of("role", "assistant", "content", "Leo 的舊路地址不應直接採用。"));
            var answer = harness.route(new AgentHarness.Request("Client", "他的住址是什麼？", Map.of(), "其他業務"), null, history);
            assertEquals("RAG_FOUND", answer.status());
            assertEquals(List.of("Leo 工程師的住址是什麼？"), searches);
            assertTrue(answer.reply().contains("新路 1 號"));
        } finally { harness.shutdown(); }
    }

    @Test
    void unresolvedSubjectReturnsNeedsInputBeforeDatabaseSearch() {
        var harness = new AgentHarness(fixed(Map.of("searchQuery", "", "referents", List.of())), new AgentApiCatalog(), json,
                new AgentHarnessProperties(65536, 1024, Duration.ofSeconds(5), Duration.ofSeconds(1)),
                (query, execution) -> { fail("Cannot retrieve a guessed person"); return List.of(); });
        try {
            var result = harness.route(new AgentHarness.Request("Client", "他的住址是什麼？", Map.of(), "其他業務"));
            assertEquals("NEEDS_INPUT", result.status());
            assertEquals(List.of("subject"), result.missingFields());
            assertTrue(result.sources().isEmpty());
        } finally { harness.shutdown(); }
    }

    @Test
    void malformedContextResponseFailsWithoutLeakingModelOutput() {
        var resolver = new RagConversationResolver(fixed(Map.of("searchQuery", 12, "referents", List.of())), json);
        assertEquals(502, assertThrows(ResponseStatusException.class, () -> resolver.resolve("他的住址？", leo, execution())).getStatusCode().value());
    }
}
