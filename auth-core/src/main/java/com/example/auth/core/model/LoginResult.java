package com.example.auth.core.model;

/**
 * 登录成功结果。
 *
 * @param tokens      token 对
 * @param userId      用户 ID
 * @param displayName 展示名
 * @param clientId    端标识
 */
public record LoginResult(AuthTokens tokens, Long userId, String displayName, String clientId) {
}
