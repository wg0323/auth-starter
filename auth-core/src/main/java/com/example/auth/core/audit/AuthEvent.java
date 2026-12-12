package com.example.auth.core.audit;

import lombok.Builder;

/**
 * 一条认证审计事件。
 *
 * @param eventType   事件类型
 * @param result      结果
 * @param reasonCode  失败原因码
 * @param clientId    端标识
 * @param userId      用户 ID
 * @param accountMask 脱敏账号
 * @param ip          来源 IP
 * @param userAgent   User-Agent
 * @param deviceId    设备标识
 * @param familyId    会话族
 * @param traceId     链路 ID
 */
@Builder
public record AuthEvent(AuthEventType eventType, AuthResult result, String reasonCode, String clientId,
                        Long userId, String accountMask, String ip, String userAgent,
                        String deviceId, String familyId, String traceId) {
}
