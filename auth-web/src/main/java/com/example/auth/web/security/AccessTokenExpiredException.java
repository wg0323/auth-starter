package com.example.auth.web.security;

import org.springframework.security.oauth2.jwt.BadJwtException;

/**
 * access token 已过期，用于把 40101 与 40102 区分开。
 */
public class AccessTokenExpiredException extends BadJwtException {

    public AccessTokenExpiredException(String message, Throwable cause) {
        super(message, cause);
    }
}
