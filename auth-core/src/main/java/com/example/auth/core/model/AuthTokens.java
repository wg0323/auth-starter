package com.example.auth.core.model;

/**
 * 一次签发得到的 token 对。
 *
 * @param accessToken  access token
 * @param refreshToken refresh token，cookie 模式下由服务端写 Cookie
 * @param expiresIn    access token 有效期（秒）
 */
public record AuthTokens(String accessToken, String refreshToken, int expiresIn) {
}
