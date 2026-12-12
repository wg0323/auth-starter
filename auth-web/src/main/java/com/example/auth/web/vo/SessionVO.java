package com.example.auth.web.vo;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 会话列表条目。
 *
 * @param familyId   会话族
 * @param deviceName 设备名称
 * @param ip         IP
 * @param lastUsedAt 最近使用时间
 */
@Schema(description = "会话列表条目")
public record SessionVO(
        @Schema(description = "会话族") String familyId,
        @Schema(description = "设备名称", example = "Chrome / Windows") String deviceName,
        @Schema(description = "IP", example = "127.0.0.1") String ip,
        @Schema(description = "最近使用时间") String lastUsedAt) {
}
