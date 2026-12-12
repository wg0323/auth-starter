package com.example.auth.core.config;

/**
 * refresh token 的传输方式。
 */
public enum TransportType {

    /** HttpOnly Cookie。 */
    COOKIE,

    /** 响应体返回、请求体提交。 */
    BODY
}
