package com.example.auth.testapp;

import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;

/**
 * 测试 SPI 桩。
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestStubConfiguration {

    @Bean
    public StubPrincipalLoader stubPrincipalLoader() {
        return new StubPrincipalLoader();
    }

    @Bean
    public StubAuthStateProvider stubAuthStateProvider() {
        return new StubAuthStateProvider();
    }

    @Bean
    public StubCaptchaVerifier stubCaptchaVerifier() {
        return new StubCaptchaVerifier();
    }

    @Bean
    public StubWeChatAuthClient stubWeChatAuthClient() {
        return new StubWeChatAuthClient();
    }
}
