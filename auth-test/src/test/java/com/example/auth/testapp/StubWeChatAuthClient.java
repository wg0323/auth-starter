package com.example.auth.testapp;

import com.example.auth.core.error.AuthException;
import com.example.auth.core.spi.WeChatAuthClient;

/**
 * 测试用微信客户端。
 */
public class StubWeChatAuthClient implements WeChatAuthClient {

    private static final String PHONE = "13800138000";

    @Override
    public String getPhoneNumber(String phoneCode, String appKey) {
        if (phoneCode == null || phoneCode.isBlank()) {
            throw AuthException.wechatCodeInvalid();
        }
        return PHONE;
    }

    @Override
    public String getOpenid(String jsCode, String appKey) {
        if (jsCode == null || jsCode.isBlank()) {
            throw AuthException.wechatCodeInvalid();
        }
        return "openid-" + jsCode;
    }
}
