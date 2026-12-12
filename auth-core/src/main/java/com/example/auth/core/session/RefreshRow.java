package com.example.auth.core.session;

import java.time.Instant;

/**
 * auth_refresh_token 行。
 *
 * @param id                主键
 * @param tokenHash         token 哈希
 * @param familyId          会话族
 * @param userId            用户 ID
 * @param clientId          端标识
 * @param deviceId          设备标识
 * @param deviceName        设备名称
 * @param ip                IP
 * @param userAgent         UA
 * @param createTime        签发时间
 * @param idleExpiresAt     空闲过期时间
 * @param absoluteExpiresAt 绝对过期时间
 * @param usedAt            消费时间
 * @param replacedByHash    后继 token 哈希
 * @param revokedAt         撤销时间
 * @param revokeReason      撤销原因
 */
public record RefreshRow(Long id, String tokenHash, String familyId, Long userId, String clientId,
                         String deviceId, String deviceName, String ip, String userAgent,
                         Instant createTime, Instant idleExpiresAt, Instant absoluteExpiresAt,
                         Instant usedAt, String replacedByHash, Instant revokedAt, String revokeReason) {
}
