package com.example.auth.core.spi;

import com.example.auth.core.model.CaptchaAnswer;

/**
 * 滑块验证码校验 SPI。
 */
public interface CaptchaVerifier {

    /**
     * 校验滑块答案，失败抛 40113。
     *
     * @param answer 答案
     */
    void verify(CaptchaAnswer answer);
}
