package com.example.auth.web.vo;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 滑块通过后的登录票据。
 *
 * @param captchaTicket 票据
 * @param expiresIn     有效期（秒）
 */
@Schema(description = "滑块通过后的登录票据")
public record CaptchaTicketVO(
        @Schema(description = "登录票据") String captchaTicket,
        @Schema(description = "有效期（秒）", example = "120") long expiresIn) {
}
