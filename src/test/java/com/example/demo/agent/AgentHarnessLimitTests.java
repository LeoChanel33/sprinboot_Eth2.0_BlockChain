package com.example.demo.agent;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class AgentHarnessLimitTests {
    @Test
    void totalDeadlineCancelsTheModelTask() throws Exception {
        var interrupted = new CountDownLatch(1);
        var limits = new AgentHarnessProperties(4096, 128, Duration.ofMillis(100), Duration.ofMillis(50));
        var harness = new AgentHarness((messages, schema, execution) -> {
            try { new CountDownLatch(1).await(); }
            catch (InterruptedException cancelled) { interrupted.countDown(); throw cancelled; }
            return null;
        }, new AgentApiCatalog(), new ObjectMapper(), limits);
        try {
            var error = assertThrows(ResponseStatusException.class, () -> harness.dispatch(new AgentHarness.Request("查詢節點", Map.of())));
            assertEquals(504, error.getStatusCode().value());
            assertTrue(interrupted.await(1, TimeUnit.SECONDS));
        } finally { harness.shutdown(); }
    }
}
