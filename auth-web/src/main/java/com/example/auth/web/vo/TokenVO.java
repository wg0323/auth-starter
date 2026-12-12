package com.example.auth.web.vo;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 刷新响应。
 *
 * @param accessToken  access token
 * @param refreshToken 新 refresh token，cookie 模式不返回
 * @param tokenType    token 类型
 * @param expiresIn    有效期（秒）
 */
@Schema(description = "刷新响应")
public record TokenVO(
        @Schema(description = "access token") String accessToken,
        @Schema(description = "新 refresh token，cookie 模式不返回") String refreshToken,
        @Schema(description = "token 类型", example = "Bearer") String tokenType,
        @Schema(description = "access token 有效期（秒）", example = "1800") int expiresIn) {
}
