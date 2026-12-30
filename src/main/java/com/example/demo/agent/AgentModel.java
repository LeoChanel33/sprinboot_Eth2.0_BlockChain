package com.example.demo.agent;

import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** Provider boundary for replacing Ollama without changing request classification. */
@FunctionalInterface
public interface AgentModel {
    JsonNode complete(List<Map<String, Object>> messages, Map<String, Object> outputSchema,
            AgentExecution execution) throws Exception;
}
