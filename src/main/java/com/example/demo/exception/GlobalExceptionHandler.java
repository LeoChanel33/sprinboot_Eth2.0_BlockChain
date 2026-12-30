package com.example.demo.exception;

import com.example.demo.common.response.ApiResponse;
import com.example.demo.common.response.BusinessException;
import com.example.demo.common.response.ResponseCode;
import com.example.demo.common.response.ResponseCodes;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/** REST 錯誤統一回傳 {code, message, data:null}，HTTP 狀態保留原本語意。 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private final ResponseCodes responseCodes;

    public GlobalExceptionHandler(ResponseCodes responseCodes) {
        this.responseCodes = responseCodes;
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException ex) {
        return error(ex.getStatusCode(), ex.getResponseCode(), ex.getReason());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResponse<Void>> handleStatus(ResponseStatusException ex) {
        ResponseCode code = responseCodes.fromHttpStatus(ex.getStatusCode().value());
        return error(ex.getStatusCode(), code, code.getMessage());
    }

    @ExceptionHandler({DataIntegrityViolationException.class, OptimisticLockingFailureException.class})
    public ResponseEntity<ApiResponse<Void>> handleConflict(Exception ex) {
        // The unique constraint remains authoritative when concurrent requests pass the pre-check.
        Throwable cause = ex;
        for (int depth = 0; cause != null && depth < 10; depth++, cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation) {
                String constraint = violation.getConstraintName();
                if (constraint != null && constraint.toLowerCase(java.util.Locale.ROOT).contains("uq_eth_client_mail"))
                    return error(ResponseCode.CLIENT_MAIL_EXISTS);
            }
        }
        return error(ResponseCode.DATA_CONFLICT);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadable(Exception ex) {
        return error(ResponseCode.INVALID_JSON);
    }

    @ExceptionHandler({org.springframework.data.redis.RedisConnectionFailureException.class,
            org.springframework.data.redis.RedisSystemException.class})
    public ResponseEntity<ApiResponse<Void>> handleRedis(Exception ex) {
        return error(ResponseCode.REDIS_UNAVAILABLE);
    }

    @ExceptionHandler(org.springframework.kafka.KafkaException.class)
    public ResponseEntity<ApiResponse<Void>> handleKafka(Exception ex) {
        return error(ResponseCode.KAFKA_UNAVAILABLE);
    }

    @ExceptionHandler({IllegalArgumentException.class, org.springframework.beans.TypeMismatchException.class})
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(Exception ex) {
        return error(ResponseCode.INVALID_ARGUMENT);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleGlobalException(Exception ex) {
        // Spring MVC 的參數綁定、405、415、404 等錯誤保留 HTTP 狀態，避免誤判成 500。
        if (ex instanceof ErrorResponse frameworkError) {
            var status = frameworkError.getStatusCode();
            var code = responseCodes.fromHttpStatus(status.value());
            return ResponseEntity.status(status).headers(frameworkError.getHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ApiResponse<>(code.getCode(), code.getMessage(), null));
        }
        return error(ResponseCode.INTERNAL_ERROR);
    }

    private ResponseEntity<ApiResponse<Void>> error(ResponseCode code) {
        return error(code.getHttpStatus(), code, code.getMessage());
    }

    private ResponseEntity<ApiResponse<Void>> error(HttpStatusCode status, ResponseCode code, String message) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .body(new ApiResponse<>(code.getCode(), message, null));
    }
}
