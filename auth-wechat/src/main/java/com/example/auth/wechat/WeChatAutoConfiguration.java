package com.example.auth.wechat;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.ClientProperties;
import com.example.auth.core.config.GrantType;
import com.example.auth.core.spi.WeChatAuthClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.util.StringUtils;

/**
 * 微信客户端自动装配：Mock 与 HTTP 实现互斥。
 */
@AutoConfiguration(after = com.example.auth.core.config.AuthCoreAutoConfiguration.class)
@ConditionalOnBean(AuthProperties.class)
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
            validateCredentials(properties);
            return new HttpWeChatAuthClient(properties, authClock);
        }

        private static void validateCredentials(AuthProperties properties) {
            if (properties.getWechat() == null || properties.getClients() == null) {
                return;
            }
            for (Map.Entry<String, ClientProperties> entry : properties.getClients().entrySet()) {
                ClientProperties client = entry.getValue();
                if (client == null || client.getGrants() == null) {
                    continue;
                }
                GrantType wechatGrant = firstWechatGrant(client.getGrants());
                if (wechatGrant == null) {
                    continue;
                }
                String appKey = client.getWechatApp();
                if (!StringUtils.hasText(appKey)) {
                    throw new IllegalStateException("认证配置非法：client " + entry.getKey() + " 启用 " + wechatGrant
                            + "，必须配置 wechat-app 指定 app.auth.wechat.apps 下的凭据名；"
                            + "如使用自定义 WeChatAuthClient 请提供 Bean 覆盖内置实现");
                }
                AuthProperties.App credentials = properties.getWechat().getApps() == null ? null
                        : properties.getWechat().getApps().get(appKey);
                requireCredentials(credentials, entry.getKey(), wechatGrant, "app.auth.wechat.apps." + appKey);
            }
        }

        private static GrantType firstWechatGrant(List<GrantType> grants) {
            for (GrantType grant : grants) {
                if (grant == GrantType.WECHAT_PHONE || grant == GrantType.WECHAT_OPENID
                        || grant == GrantType.PASSWORD_WECHAT_BIND) {
                    return grant;
                }
            }
            return null;
        }

        private static void requireCredentials(AuthProperties.App app, String clientId, GrantType grant,
                                               String prefix) {
            if (app == null || !StringUtils.hasText(app.getAppid()) || !StringUtils.hasText(app.getSecret())) {
                throw new IllegalStateException("认证配置非法：client " + clientId + " 启用 " + grant
                        + "，必须配置 " + prefix + ".appid 与 secret；如使用自定义 WeChatAuthClient 请提供 Bean 覆盖内置实现");
            }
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
