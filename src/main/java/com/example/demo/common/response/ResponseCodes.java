package com.example.demo.common.response;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 啟動時由 component scan 註冊的 singleton Bean，名稱為 responseCodes。
 * Controller、Service 可用建構子注入；無可變請求狀態，可供多執行緒共用。
 */
@Component("responseCodes")
public class ResponseCodes {
    private final Map<Integer, ResponseCode> codes;

    public ResponseCodes() {
        Map<Integer, ResponseCode> registered = new LinkedHashMap<>();
        for (ResponseCode value : ResponseCode.values()) {
            if (registered.putIfAbsent(value.getCode(), value) != null) {
                throw new IllegalStateException("Duplicate response code: " + value.getCode());
            }
        }
        codes = Collections.unmodifiableMap(registered);
    }

    /** 供前端目錄與工具查詢；回傳不可修改的已註冊目錄。 */
    public List<Definition> definitions() {
        return codes.values().stream().map(value -> new Definition(value.getCode(), value.name(),
                value.getMessage(), value.getHttpStatus().value())).toList();
    }

    public ResponseCode get(int code) {
        ResponseCode value = codes.get(code);
        if (value == null) throw new IllegalArgumentException("Unknown response code: " + code);
        return value;
    }

    /** 新功能以明確情境碼產生成功回應，例如 USER_REGISTERED。HTTP 狀態仍由 Controller 設定。 */
    public <T> ApiResponse<T> success(ResponseCode code, T data) {
        if (!code.getHttpStatus().is2xxSuccessful()) {
            throw new IllegalArgumentException("success requires a successful response code");
        }
        return new ApiResponse<>(code.getCode(), code.getMessage(), data);
    }

    public <T> ApiResponse<T> success(T data) { return success(ResponseCode.SUCCESS, data); }

    /** Service 可直接 throw responseCodes.exception(USER_NOT_FOUND)。 */
    public BusinessException exception(ResponseCode code) { return new BusinessException(code); }

    /** REST 與 WebSocket 共用 Agent 狀態對應，保留原本 status 文字供前端展示。 */
    public ResponseCode forAgentStatus(String status) {
        return switch (status) {
            case "NEEDS_INPUT" -> ResponseCode.AGENT_NEEDS_INPUT;
            case "UNSUPPORTED" -> ResponseCode.AGENT_UNSUPPORTED;
            case "RAG_FOUND" -> ResponseCode.RAG_FOUND;
            case "RAG_NOT_FOUND" -> ResponseCode.RAG_NOT_FOUND;
            case "RAG_INSUFFICIENT" -> ResponseCode.RAG_INSUFFICIENT;
            default -> ResponseCode.AGENT_PLANNED;
        };
    }

    /** 舊程式只提供 HTTP 狀態時的保底對應；業務錯誤應優先使用 exception。 */
    public ResponseCode fromHttpStatus(int status) {
        return switch (status) {
            case 400, 422 -> ResponseCode.INVALID_ARGUMENT;
            case 401 -> ResponseCode.AUTH_TOKEN_INVALID;
            case 403 -> ResponseCode.ACCESS_DENIED;
            case 404 -> ResponseCode.RESOURCE_NOT_FOUND;
            case 405 -> ResponseCode.METHOD_NOT_ALLOWED;
            case 409 -> ResponseCode.DATA_CONFLICT;
            case 415 -> ResponseCode.UNSUPPORTED_MEDIA_TYPE;
            case 429 -> ResponseCode.TOO_MANY_REQUESTS;
            case 502 -> ResponseCode.UPSTREAM_ERROR;
            case 503 -> ResponseCode.SERVICE_UNAVAILABLE;
            case 504 -> ResponseCode.UPSTREAM_TIMEOUT;
            default -> ResponseCode.INTERNAL_ERROR;
        };
    }

    public record Definition(int code, String name, String message, int httpStatus) { }
}
