package com.example.auth.web.vo;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 滑块挑战响应。
 *
 * @param id                    挑战 ID
 * @param type                  类型
 * @param backgroundImage       背景图
 * @param templateImage         滑块图
 * @param backgroundImageWidth  背景图宽
 * @param backgroundImageHeight 背景图高
 * @param templateImageWidth    滑块图宽
 * @param templateImageHeight   滑块图高
 * @param expiresIn             有效期（秒）
 */
@Schema(description = "滑块挑战响应")
public record CaptchaVO(
        @Schema(description = "挑战 ID") String id,
        @Schema(description = "类型", example = "SLIDER") String type,
        @Schema(description = "背景图") String backgroundImage,
        @Schema(description = "滑块图") String templateImage,
        @Schema(description = "背景图宽") Integer backgroundImageWidth,
        @Schema(description = "背景图高") Integer backgroundImageHeight,
        @Schema(description = "滑块图宽") Integer templateImageWidth,
        @Schema(description = "滑块图高") Integer templateImageHeight,
        @Schema(description = "有效期（秒）", example = "120") long expiresIn) {
}
