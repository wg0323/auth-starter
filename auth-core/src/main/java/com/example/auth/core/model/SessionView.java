package com.example.auth.core.model;

import java.time.Instant;

/**
 * 会话列表条目。
 *
 * @param familyId   会话族
 * @param deviceName 服务端解析的设备名称
 * @param ip         最近使用 IP
 * @param lastUsedAt 最近刷新时间，未刷新过时取签发时间
 */
public record SessionView(String familyId, String deviceName, String ip, Instant lastUsedAt) {
}
