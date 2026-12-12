package com.example.auth.core.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.example.auth.core.spi.WeChatAuthClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthWeChatClientValidatorTest {

    @Test
    void should_fail_when_wechat_grant_has_no_client_bean() {
        AuthWeChatClientValidator validator = new AuthWeChatClientValidator(
                propertiesWith(GrantType.WECHAT_OPENID), provider(null));

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                validator::afterSingletonsInstantiated);

        assertTrue(exception.getMessage().contains("WeChatAuthClient"), exception.getMessage());
    }

    @Test
    void should_pass_when_wechat_client_bean_exists() {
        AuthWeChatClientValidator validator = new AuthWeChatClientValidator(
                propertiesWith(GrantType.WECHAT_OPENID), provider(mock(WeChatAuthClient.class)));

        assertDoesNotThrow(validator::afterSingletonsInstantiated);
    }

    @Test
    void should_pass_when_no_wechat_grant() {
        AuthWeChatClientValidator validator = new AuthWeChatClientValidator(
                propertiesWith(GrantType.PASSWORD), provider(null));

        assertDoesNotThrow(validator::afterSingletonsInstantiated);
    }

    @SuppressWarnings("unchecked")
    private ObjectProvider<WeChatAuthClient> provider(WeChatAuthClient client) {
        ObjectProvider<WeChatAuthClient> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(client);
        return provider;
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
