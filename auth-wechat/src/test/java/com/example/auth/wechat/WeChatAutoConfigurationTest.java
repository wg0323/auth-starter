package com.example.auth.wechat;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.ClientProperties;
import com.example.auth.core.config.GrantType;
import com.example.auth.core.spi.WeChatAuthClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeChatAutoConfigurationTest {

    @Test
    void should_fail_when_wechat_grant_has_no_wechat_app() {
        AuthProperties properties = propertiesWith(GrantType.WECHAT_PHONE);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> configuration().weChatAuthClient(properties, Clock.systemUTC()));

        assertTrue(exception.getMessage().contains("wechat-app"), exception.getMessage());
    }

    @Test
    void should_fail_when_referenced_wechat_app_credentials_missing() {
        AuthProperties properties = propertiesWith(GrantType.WECHAT_PHONE);
        properties.getClients().get("app").setWechatApp("customer");

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> configuration().weChatAuthClient(properties, Clock.systemUTC()));

        assertTrue(exception.getMessage().contains("app.auth.wechat.apps.customer"), exception.getMessage());
    }

    @Test
    void should_build_client_when_each_client_selects_own_wechat_app() {
        AuthProperties properties = propertiesWith(GrantType.WECHAT_OPENID);
        properties.getClients().get("app").setWechatApp("customer");
        ClientProperties merchant = new ClientProperties();
        merchant.setPath("/api/merchant/auth");
        merchant.setGrants(new ArrayList<>(List.of(GrantType.WECHAT_OPENID)));
        merchant.setWechatApp("merchant");
        properties.getClients().put("merchant", merchant);
        putCredentials(properties, "customer", "wx-test", "wx-test-secret");
        putCredentials(properties, "merchant", "wx-merchant", "wx-merchant-secret");

        assertNotNull(configuration().weChatAuthClient(properties, Clock.systemUTC()));
    }

    @Test
    void should_fail_when_referenced_wechat_app_secret_missing() {
        AuthProperties properties = propertiesWith(GrantType.WECHAT_PHONE);
        properties.getClients().get("app").setWechatApp("customer");
        putCredentials(properties, "customer", "wx-test", null);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> configuration().weChatAuthClient(properties, Clock.systemUTC()));

        assertTrue(exception.getMessage().contains("app.auth.wechat.apps.customer"), exception.getMessage());
    }

    @Test
    void should_fail_when_second_client_references_missing_wechat_app() {
        AuthProperties properties = propertiesWith(GrantType.WECHAT_PHONE);
        properties.getClients().get("app").setWechatApp("customer");
        putCredentials(properties, "customer", "wx-test", "wx-test-secret");
        ClientProperties merchant = new ClientProperties();
        merchant.setPath("/api/merchant/auth");
        merchant.setGrants(new ArrayList<>(List.of(GrantType.WECHAT_OPENID)));
        merchant.setWechatApp("missing");
        properties.getClients().put("merchant", merchant);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> configuration().weChatAuthClient(properties, Clock.systemUTC()));

        assertTrue(exception.getMessage().contains("app.auth.wechat.apps.missing"), exception.getMessage());
    }

    @Test
    void should_ignore_client_without_wechat_grant() {
        AuthProperties properties = propertiesWith(GrantType.PASSWORD);

        assertNotNull(configuration().weChatAuthClient(properties, Clock.systemUTC()));
    }

    @Test
    void should_back_off_without_auth_properties() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(WeChatAutoConfiguration.class))
                .run(context -> assertThat(context).doesNotHaveBean(WeChatAuthClient.class));
    }

    private WeChatAutoConfiguration.HttpConfiguration configuration() {
        return new WeChatAutoConfiguration.HttpConfiguration();
    }

    private AuthProperties propertiesWith(GrantType grant) {
        AuthProperties properties = new AuthProperties();
        ClientProperties client = new ClientProperties();
        client.setPath("/api/app/auth");
        client.setGrants(new ArrayList<>(List.of(grant)));
        Map<String, ClientProperties> clients = new LinkedHashMap<>();
        clients.put("app", client);
        properties.setClients(clients);
        return properties;
    }

    private void putCredentials(AuthProperties properties, String appKey, String appid, String secret) {
        AuthProperties.App app = new AuthProperties.App();
        app.setAppid(appid);
        app.setSecret(secret);
        properties.getWechat().getApps().put(appKey, app);
    }
}
