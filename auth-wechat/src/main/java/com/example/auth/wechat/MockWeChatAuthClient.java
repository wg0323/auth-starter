package com.example.auth.wechat;

import com.example.auth.core.error.AuthException;
import com.example.auth.core.spi.WeChatAuthClient;

/**
 * 微信 Mock 客户端，只在 dev/test 且 mock-enabled=true 时注册。
 */
public class MockWeChatAuthClient implements WeChatAuthClient {

    private static final String MOCK_PHONE = "13800000000";
    private static final String OPENID_PREFIX = "mock-openid-";

    @Override
    public String getPhoneNumber(String phoneCode, String appKey) {
        if (phoneCode == null || phoneCode.isBlank()) {
            throw AuthException.wechatCodeInvalid();
        }
        return MOCK_PHONE;
    }

    @Override
    public String getOpenid(String jsCode, String appKey) {
        if (jsCode == null || jsCode.isBlank()) {
            throw AuthException.wechatCodeInvalid();
        }
        return OPENID_PREFIX + jsCode;
    }
}
