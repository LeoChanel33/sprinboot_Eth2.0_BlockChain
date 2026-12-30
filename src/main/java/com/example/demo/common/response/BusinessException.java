package com.example.demo.common.response;

import java.util.Objects;
import org.springframework.web.server.ResponseStatusException;

/** 攜帶穩定業務碼，並保留 ResponseStatusException 的 HTTP 狀態語意。 */
public class BusinessException extends ResponseStatusException {
    private final ResponseCode responseCode;

    public BusinessException(ResponseCode responseCode) {
        this(responseCode, responseCode.getMessage());
    }

    /** message 僅限可公開的業務訊息，不可傳入原始資料庫或上游錯誤。 */
    public BusinessException(ResponseCode responseCode, String message) {
        super(Objects.requireNonNull(responseCode).getHttpStatus(), message);
        if (!responseCode.getHttpStatus().isError()) {
            throw new IllegalArgumentException("BusinessException requires an error response code");
        }
        this.responseCode = responseCode;
    }

    public ResponseCode getResponseCode() { return responseCode; }
}
