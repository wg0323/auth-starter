package com.example.auth.web.vo;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 登录响应。
 *
 * @param accessToken  access token
 * @param tokenType    token 类型
 * @param expiresIn    有效期（秒）
 * @param refreshToken refresh token，cookie 模式为 null
 * @param user         用户摘要
 */
@Schema(description = "登录响应")
public record LoginVO(
        @Schema(description = "access token") String accessToken,
        @Schema(description = "token 类型", example = "Bearer") String tokenType,
        @Schema(description = "access token 有效期（秒）", example = "1800") int expiresIn,
        @Schema(description = "refresh token，cookie 模式不返回") String refreshToken,
        @Schema(description = "用户摘要") UserVO user) {
}
