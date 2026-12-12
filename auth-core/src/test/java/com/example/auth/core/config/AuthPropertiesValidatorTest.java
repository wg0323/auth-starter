package com.example.auth.core.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthPropertiesValidatorTest {

    private final AuthProperties properties = new AuthProperties();

    @BeforeEach
    void setUp() {
        properties.setIssuer("test");
        properties.setSecret("0123456789abcdef0123456789abcdef");
        properties.setMustChangePasswordWhitelist(List.of("/api/web/auth/**"));
        ClientProperties client = new ClientProperties();
        client.setPath("/api/web/auth");
        client.setGrants(new ArrayList<>());
        Map<String, ClientProperties> clients = new LinkedHashMap<>();
        clients.put("web", client);
        properties.setClients(clients);
    }

    @Test
    void should_allow_empty_grants_when_client_uses_external_login_only() {
        assertDoesNotThrow(() -> validator().validate());
    }

    @Test
    void should_reject_null_grants_when_client_configured() {
        properties.getClients().get("web").setGrants(null);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> validator().validate());

        assertTrue(exception.getMessage().contains("grants"), exception.getMessage());
    }

    @Test
    void should_default_whitelist_when_empty() {
        properties.setMustChangePasswordWhitelist(new ArrayList<>());

        assertDoesNotThrow(() -> validator().validate());
        assertTrue(properties.getMustChangePasswordWhitelist().contains("/api/web/auth/**"));
    }

    @Test
    void should_reject_mock_when_dev_test_profile_missing() {
        properties.getWechat().setMockEnabled(true);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> validator().validate());

        assertTrue(exception.getMessage().contains("dev/test"), exception.getMessage());
    }

    @Test
    void should_allow_mock_in_dev_profile() {
        properties.getWechat().setMockEnabled(true);
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("dev");

        assertDoesNotThrow(() -> new AuthPropertiesValidator(properties, environment).validate());
    }

    @Test
    void should_allow_permit_get_path_under_client_root() {
        properties.setPermitGetPaths(List.of("/api/web/public/**"));

        assertDoesNotThrow(() -> validator().validate());
    }

    @Test
    void should_reject_permit_get_path_covering_auth_endpoint() {
        properties.setPermitGetPaths(List.of("/api/web/auth/**"));

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> validator().validate());

        assertTrue(exception.getMessage().contains("permit-get-paths"), exception.getMessage());
    }

    private AuthPropertiesValidator validator() {
        return new AuthPropertiesValidator(properties, new MockEnvironment());
    }
}
