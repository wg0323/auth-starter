package com.example.auth.wechat;

import java.time.Clock;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.spi.WeChatAuthClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * 微信客户端自动装配：Mock 与 HTTP 实现互斥。
 */
@AutoConfiguration(after = com.example.auth.core.config.AuthCoreAutoConfiguration.class)
public class WeChatAutoConfiguration {

    /**
     * 真实微信客户端。
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "app.auth.wechat", name = "mock-enabled", havingValue = "false",
            matchIfMissing = true)
    static class HttpConfiguration {

        @Bean
        @ConditionalOnMissingBean
        public WeChatAuthClient weChatAuthClient(AuthProperties properties, Clock authClock) {
            return new HttpWeChatAuthClient(properties, authClock);
        }
    }

    /**
     * Mock 客户端，仅 dev/test。
     */
    @Configuration(proxyBeanMethods = false)
    @Profile({"dev", "test"})
    @ConditionalOnProperty(prefix = "app.auth.wechat", name = "mock-enabled", havingValue = "true")
    static class MockConfiguration {

        @Bean
        @ConditionalOnMissingBean
        public WeChatAuthClient mockWeChatAuthClient() {
            return new MockWeChatAuthClient();
        }
    }
}
