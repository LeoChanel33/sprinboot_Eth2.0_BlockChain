package com.example.demo.agent;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

public final class OllamaAgentModel implements AgentModel {
    private final RestClient http;
    private final ObjectMapper json;
    private final String model;
    private final AgentHarnessProperties limits;

    public OllamaAgentModel(ObjectMapper json, String url, String model, AgentHarnessProperties limits) {
        this.json = json;
        this.model = model;
        this.limits = limits;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(limits.modelTimeout());
        this.http = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    @Override
    public JsonNode complete(List<Map<String, Object>> messages, Map<String, Object> outputSchema,
            AgentExecution execution) {
        execution.checkActive();
        try {
            return http.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
                // Reasoning tokens share num_predict; reserve the budget for schema-compliant output.
                .body(Map.of("model", model, "messages", messages, "format", outputSchema, "stream", false, "think", false,
                        "options", Map.of("num_predict", limits.numPredict(), "temperature", 0, "num_ctx", 16384)))
                .exchange((request, response) -> {
                    if (!response.getStatusCode().is2xxSuccessful()) {
                        if (response.getStatusCode().value() == 404) {
                            String error = "";
                            try (var body = response.getBody()) {
                                try {
                                    var details = json.readTree(body.readNBytes(4096));
                                    if (details != null) error = details.path("error").asText("").toLowerCase(java.util.Locale.ROOT);
                                } catch (RuntimeException ignored) {
                                    // A proxy or a wrong URL can also return 404. Never expose its raw body.
                                }
                            }
                            if (error.contains("model") && error.contains("not found"))
                                throw new AgentExecution.Failure("MODEL_NOT_FOUND", "Ollama 尚未安裝設定的模型 " + model
                                        + "，請先執行 ollama pull " + model + " 再重試。");
                        }
                        throw new AgentExecution.Failure("MODEL_ERROR", "Ollama 無法判別需求，請確認服務與模型設定。");
                    }
                    try (var body = response.getBody()) {
                        execution.checkActive();
                        byte[] bytes = body.readNBytes(limits.maxResponseBytes() + 1);
                        execution.checkActive();
                        if (bytes.length > limits.maxResponseBytes())
                            throw new AgentExecution.Failure("RESPONSE_LIMIT", "模型回覆超過大小限制。");
                        var responseJson = json.readTree(bytes);
                        if (responseJson == null || responseJson.has("error")
                                || !responseJson.path("done").asBoolean(false)
                                || "length".equals(responseJson.path("done_reason").asText(""))
                                || !"assistant".equals(responseJson.path("message").path("role").asText())
                                || !responseJson.path("message").path("content").isTextual())
                            throw new AgentExecution.Failure("MODEL_ERROR", "模型未完成有效回覆，請縮小問題範圍後重試。");
                        try {
                            return json.readTree(responseJson.path("message").path("content").asText());
                        } catch (RuntimeException malformed) {
                            throw new AgentExecution.Failure("MODEL_ERROR", "模型回傳的分類 JSON 格式錯誤。");
                        }
                    }
                });
        } catch (ResourceAccessException failure) {
            boolean timedOut = false;
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof java.net.SocketTimeoutException
                        || cause instanceof java.net.http.HttpTimeoutException) timedOut = true;
            }
            throw new AgentExecution.Failure(timedOut ? "MODEL_TIMEOUT" : "MODEL_UNAVAILABLE", timedOut
                    ? "Ollama 模型服務回應逾時，請確認模型已載入與服務負載後重試；未執行任何業務 API。"
                    : "無法連線至 Ollama 模型服務，請啟動 Ollama 並確認 chat.ollama-url／CHAT_OLLAMA_URL 設定後重試；未執行任何業務 API。",
                    failure);
        }
    }
}
