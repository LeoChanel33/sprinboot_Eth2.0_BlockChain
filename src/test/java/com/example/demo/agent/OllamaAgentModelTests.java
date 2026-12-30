package com.example.demo.agent;

import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

class OllamaAgentModelTests {
    @Test
    void unreachableProviderReportsConnectionFailureThroughHarness() throws Exception {
        int port;
        try (var unused = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            port = unused.getLocalPort();
        }
        var limits = new AgentHarnessProperties(4096, 128, Duration.ofSeconds(10), Duration.ofSeconds(5));
        var json = new ObjectMapper();
        var model = new OllamaAgentModel(json, "http://127.0.0.1:" + port, "test-router", limits);
        var failure = assertThrows(AgentExecution.Failure.class, () -> model.complete(
                List.of(Map.of("role", "user", "content", "sensitive-input")), Map.of(),
                new AgentExecution(limits.runTimeout(), () -> false)));
        assertEquals("MODEL_UNAVAILABLE", failure.code());
        assertInstanceOf(ResourceAccessException.class, failure.getCause());
        assertTrue(failure.getMessage().contains("請啟動 Ollama"));
        assertFalse(failure.getMessage().contains("sensitive-input"));

        var harness = new AgentHarness(model, new AgentApiCatalog(), json, limits);
        try {
            var response = assertThrows(ResponseStatusException.class, () -> harness.route(
                    new AgentHarness.Request("Admin", "我想呼叫智能合約的測試功能", Map.of())));
            assertEquals(502, response.getStatusCode().value());
            assertTrue(response.getReason().contains("無法連線至 Ollama"));
            assertFalse(response.getReason().contains("輸出格式錯誤"));
        } finally { harness.shutdown(); }
    }
}
