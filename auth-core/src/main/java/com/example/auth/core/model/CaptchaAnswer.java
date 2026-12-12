package com.example.auth.core.model;

import cloud.tianai.captcha.validator.common.model.dto.ImageCaptchaTrack;

/**
 * 滑块校验答案。
 *
 * @param id    验证码挑战 ID
 * @param track 前端回传的滑动轨迹
 */
public record CaptchaAnswer(String id, ImageCaptchaTrack track) {
}
