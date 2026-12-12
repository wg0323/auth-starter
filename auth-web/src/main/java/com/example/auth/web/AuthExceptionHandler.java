package com.example.auth.web;

import java.util.Map;

import com.example.auth.core.error.AuthErrorCode;
import com.example.auth.core.error.AuthException;
import com.example.auth.web.model.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 认证端点异常统一为 JSON。
 *
 * <p>必须优先于业务全局兜底 advice，否则 {@link AuthException} 会被吞成 200。</p>
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackageClasses = AuthAutoConfiguration.class)
public class AuthExceptionHandler {

    /**
     * 业务异常。
     *
     * @param exception 异常
     * @return 响应
     */
    @ExceptionHandler(AuthException.class)
    public ResponseEntity<ApiResponse<Object>> handleAuthException(AuthException exception) {
        Map<String, Object> data = exception.getData().isEmpty() ? null : exception.getData();
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(exception.getErrorCode().getHttpStatus());
        if (exception.getRetryAfterSeconds() != null) {
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()));
        }
        return builder.body(ApiResponse.error(exception.getErrorCode().getCode(), exception.getMessage(), data));
    }

    /**
     * 参数校验失败。
     *
     * @param exception 异常
     * @return 响应
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Object>> handleValidation(MethodArgumentNotValidException exception) {
        FieldError fieldError = exception.getBindingResult().getFieldError();
        String message = fieldError == null ? AuthErrorCode.PARAM_INVALID.getMessage() : fieldError.getDefaultMessage();
        return ResponseEntity.badRequest()
                .body(ApiResponse.error(AuthErrorCode.PARAM_INVALID.getCode(), message, null));
    }

    /**
     * 请求体不可读。
     *
     * @param exception 异常
     * @return 响应
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Object>> handleUnreadable(HttpMessageNotReadableException exception) {
        return ResponseEntity.badRequest()
                .body(ApiResponse.error(AuthErrorCode.PARAM_INVALID.getCode(),
                        AuthErrorCode.PARAM_INVALID.getMessage(), null));
    }

    /**
     * 依赖不可用。
     *
     * @param exception 异常
     * @return 响应
     */
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiResponse<Object>> handleDataAccess(DataAccessException exception) {
        log.error("认证依赖不可用", exception);
        return ResponseEntity.status(AuthErrorCode.DEPENDENCY_UNAVAILABLE.getHttpStatus())
                .body(ApiResponse.error(AuthErrorCode.DEPENDENCY_UNAVAILABLE.getCode(),
                        AuthErrorCode.DEPENDENCY_UNAVAILABLE.getMessage(), null));
    }

    /**
     * 兜底异常。
     *
     * @param exception 异常
     * @return 响应
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Object>> handleException(Exception exception) {
        log.error("认证接口异常", exception);
        return ResponseEntity.status(AuthErrorCode.INTERNAL_ERROR.getHttpStatus())
                .body(ApiResponse.error(AuthErrorCode.INTERNAL_ERROR.getCode(),
                        AuthErrorCode.INTERNAL_ERROR.getMessage(), null));
    }
}
