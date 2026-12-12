package com.example.auth.testapp;

import com.example.auth.core.error.AuthException;
import com.example.auth.core.model.CaptchaAnswer;
import com.example.auth.core.spi.CaptchaVerifier;

/**
 * 测试用滑块校验器：轨迹非空即通过。
 */
public class StubCaptchaVerifier implements CaptchaVerifier {

    @Override
    public void verify(CaptchaAnswer answer) {
        if (answer.track() == null) {
            throw AuthException.captchaInvalid();
        }
    }
}
