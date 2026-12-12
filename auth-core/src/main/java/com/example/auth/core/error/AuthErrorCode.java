package com.example.auth.core.error;

import lombok.Getter;

/**
 * 认证错误码，HTTP 状态与业务码分离。
 */
@Getter
public enum AuthErrorCode {

    UNAUTHENTICATED(40100, 401, "未登录"),
    ACCESS_EXPIRED(40101, 401, "登录状态已过期"),
    TOKEN_INVALID(40102, 401, "凭证非法"),
    CLIENT_MISMATCH(40103, 401, "端不匹配"),
    LOGIN_FAILED(40104, 401, "账号或密码错误"),
    ACCOUNT_DISABLED(40105, 401, "账号已停用"),
    WECHAT_CODE_INVALID(40106, 401, "微信 code 无效或已使用"),
    REFRESH_INVALID(40107, 401, "刷新凭证无效或已过期"),
    GRANT_UNSUPPORTED(40108, 401, "不支持的登录方式"),
    REFRESH_RETRY(40109, 409, "刷新并发，请稍后重试"),
    SESSION_REVOKED(40110, 401, "会话已失效"),
    RATE_LIMITED(40111, 429, "请求过于频繁"),
    CAPTCHA_REQUIRED(40112, 428, "必须完成滑块验证"),
    CAPTCHA_INVALID(40113, 400, "滑块校验未通过"),
    PARAM_INVALID(40000, 400, "参数错误"),
    FORBIDDEN(40301, 403, "无权限"),
    MUST_CHANGE_PASSWORD(40302, 403, "必须先修改密码"),
    DEPENDENCY_UNAVAILABLE(50301, 503, "认证服务暂不可用"),
    INTERNAL_ERROR(50000, 500, "服务异常");

    /** 业务码。 */
    private final int code;

    /** HTTP 状态码。 */
    private final int httpStatus;

    /** 默认提示。 */
    private final String message;

    AuthErrorCode(int code, int httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }
}
