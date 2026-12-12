package com.example.auth.core.model;

/**
 * 认证主体。登录阶段由 PrincipalLoader 填充 userId 与 displayName，
 * 请求阶段由 access token 的声明填充全部字段。
 *
 * @param userId      用户 ID
 * @param displayName 展示名
 * @param clientId    端标识
 * @param familyId    会话族，等于 access token 的 sid
 * @param authVersion 认证版本
 */
public record AuthPrincipal(Long userId, String displayName, String clientId, String familyId,
                            Long authVersion) {

    /**
     * 业务侧构造登录身份。
     *
     * @param userId      用户 ID
     * @param displayName 展示名
     * @return 认证主体
     */
    public static AuthPrincipal of(Long userId, String displayName) {
        return new AuthPrincipal(userId, displayName, null, null, null);
    }
}
