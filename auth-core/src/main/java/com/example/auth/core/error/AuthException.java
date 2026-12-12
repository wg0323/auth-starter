package com.example.auth.core.error;

import java.util.HashMap;
import java.util.Map;

import lombok.Getter;

/**
 * 认证业务异常，由 Web 层统一转换为 JSON。
 */
@Getter
public class AuthException extends RuntimeException {

    private final AuthErrorCode errorCode;

    private final Map<String, Object> data = new HashMap<>();

    private Long retryAfterSeconds;

    public AuthException(AuthErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    public AuthException(AuthErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public AuthException withData(String key, Object value) {
        data.put(key, value);
        return this;
    }

    public AuthException withRetryAfter(long seconds) {
        this.retryAfterSeconds = seconds;
        return this;
    }

    public static AuthException loginFailed() {
        return new AuthException(AuthErrorCode.LOGIN_FAILED);
    }

    public static AuthException accountDisabled() {
        return new AuthException(AuthErrorCode.ACCOUNT_DISABLED);
    }

    public static AuthException invalidRefresh() {
        return new AuthException(AuthErrorCode.REFRESH_INVALID);
    }

    public static AuthException clientMismatch() {
        return new AuthException(AuthErrorCode.CLIENT_MISMATCH);
    }

    public static AuthException refreshRetry() {
        return new AuthException(AuthErrorCode.REFRESH_RETRY);
    }

    public static AuthException sessionRevoked() {
        return new AuthException(AuthErrorCode.SESSION_REVOKED);
    }

    public static AuthException unsupportedGrant() {
        return new AuthException(AuthErrorCode.GRANT_UNSUPPORTED);
    }

    public static AuthException captchaRequired() {
        return new AuthException(AuthErrorCode.CAPTCHA_REQUIRED);
    }

    public static AuthException captchaInvalid() {
        return new AuthException(AuthErrorCode.CAPTCHA_INVALID);
    }

    public static AuthException wechatCodeInvalid() {
        return new AuthException(AuthErrorCode.WECHAT_CODE_INVALID);
    }

    public static AuthException forbidden() {
        return new AuthException(AuthErrorCode.FORBIDDEN);
    }

    public static AuthException mustChangePassword() {
        return new AuthException(AuthErrorCode.MUST_CHANGE_PASSWORD);
    }

    public static AuthException dependencyUnavailable() {
        return new AuthException(AuthErrorCode.DEPENDENCY_UNAVAILABLE);
    }

    public static AuthException rateLimited(long retryAfterSeconds) {
        return new AuthException(AuthErrorCode.RATE_LIMITED).withRetryAfter(retryAfterSeconds);
    }
}
