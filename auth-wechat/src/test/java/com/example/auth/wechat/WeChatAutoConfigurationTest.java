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
    void should_fail_when_phone_grant_has_no_app_credentials() {
        WeChatAutoConfiguration.HttpConfiguration configuration = new WeChatAutoConfiguration.HttpConfiguration();

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> configuration.weChatAuthClient(propertiesWith(GrantType.WECHAT_PHONE), Clock.systemUTC()));

        assertTrue(exception.getMessage().contains("app.auth.wechat.app"), exception.getMessage());
    }

    @Test
    void should_build_client_when_credentials_present() {
        AuthProperties properties = propertiesWith(GrantType.WECHAT_PHONE);
        properties.getWechat().getApp().setAppid("appid");
        properties.getWechat().getApp().setSecret("secret");
        WeChatAutoConfiguration.HttpConfiguration configuration = new WeChatAutoConfiguration.HttpConfiguration();

        assertNotNull(configuration.weChatAuthClient(properties, Clock.systemUTC()));
    }

    @Test
    void should_back_off_without_auth_properties() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(WeChatAutoConfiguration.class))
                .run(context -> assertThat(context).doesNotHaveBean(WeChatAuthClient.class));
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
}
