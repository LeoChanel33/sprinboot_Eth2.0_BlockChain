package com.example.demo.common.response;

import com.example.demo.agent.AgentHarness;
import java.util.Map;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import tools.jackson.databind.ObjectMapper;

/** 統一包裝本專案 REST 回應；Swagger、靜態資源與 WebSocket 不經此包裝。 */
@RestControllerAdvice(basePackages = "com.example.demo")
public class ApiResponseAdvice implements ResponseBodyAdvice<Object> {
    private final ResponseCodes responseCodes;
    private final ObjectMapper json;

    public ApiResponseAdvice(ResponseCodes responseCodes, ObjectMapper json) {
        this.responseCodes = responseCodes;
        this.json = json;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
            Class<? extends HttpMessageConverter<?>> converterType, ServerHttpRequest request,
            ServerHttpResponse response) {
        Object result = body;
        if (!(body instanceof ApiResponse<?>)) {
            var scenario = returnType.getMethodAnnotation(ResponseScenario.class);
            ResponseCode code = scenario == null ? ResponseCode.SUCCESS : scenario.value();
            if (body instanceof AgentHarness.Response agent) code = responseCodes.forAgentStatus(agent.status());
            // 節點查詢可含部分失敗，保留逐節點狀態供前端呈現。
            if (body instanceof Map<?, ?> map && containsUnavailableNode(map)) code = ResponseCode.NODE_QUERY_DEGRADED;
            result = responseCodes.success(code, body);
        }
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        // Spring 根據原回傳型別先選 converter；String API 必須先序列化。
        return StringHttpMessageConverter.class.isAssignableFrom(converterType)
                ? json.writeValueAsString(result) : result;
    }

    private boolean containsUnavailableNode(Map<?, ?> map) {
        if ("UNAVAILABLE".equals(map.get("status"))) return true;
        return map.get("nodes") instanceof Iterable<?> nodes
                && java.util.stream.StreamSupport.stream(nodes.spliterator(), false)
                    .anyMatch(node -> node instanceof Map<?, ?> child && containsUnavailableNode(child));
    }
}
