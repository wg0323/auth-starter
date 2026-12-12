package com.example.auth.web.dto;

import cloud.tianai.captcha.validator.common.model.dto.ImageCaptchaTrack;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * 滑块校验请求。
 *
 * @param id    挑战 ID
 * @param track 滑动轨迹
 */
@Schema(description = "滑块校验请求")
public record CaptchaVerifyRequest(
        @Schema(description = "验证码挑战 ID", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "id 不能为空")
        String id,

        @Schema(description = "滑动轨迹，前端原样回传")
        ImageCaptchaTrack track) {
}
