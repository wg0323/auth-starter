package com.example.auth.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 刷新与登出请求，cookie 模式下请求体可为空。
 *
 * @param refreshToken refresh token
 * @param deviceId     设备标识
 */
@Schema(description = "刷新与登出请求")
public record RefreshRequest(
        @Schema(description = "refresh token，body 模式必填")
        @Size(max = 128, message = "refreshToken 长度不能超过 128")
        String refreshToken,

        @Schema(description = "客户端生成的设备标识", example = "9f1c2a7e-1a2b-4c3d-8e9f-0a1b2c3d4e5f")
        @Pattern(regexp = "^[A-Za-z0-9_-]{8,64}$", message = "deviceId 必须为 8~64 位字母数字、下划线或短横线")
        String deviceId) {
}
