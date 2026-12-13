package com.example.auth.testapp;

import com.example.auth.core.config.AuthPropertiesValidator;
import com.example.auth.core.config.TransportType;
import com.example.auth.test.AuthConsistencyTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * starter 仓库自身的参考实现：继承 auth-test 的可复用套件并补两条滑块端点冒烟用例。
 */
@SpringBootTest(classes = AuthTestApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TestStubConfiguration.class, AuthConsistencySuiteTest.ExtraMappingConfig.class})
class AuthConsistencySuiteTest extends AuthConsistencyTestSupport {

    /**
     * 模拟 actuator/springdoc 额外注册的 RequestMappingHandlerMapping，验证 starter 用限定符取标准 Bean。
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class ExtraMappingConfig {

        @Bean
        RequestMappingHandlerMapping controllerEndpointHandlerMapping() {
            return mock(RequestMappingHandlerMapping.class);
        }
    }

    private static final boolean USE_LOCAL = Boolean.parseBoolean(env("AUTH_TEST_LOCAL", "false"));

    private static final MySQLContainer<?> MYSQL;

    private static final GenericContainer<?> REDIS;

    static {
        if (USE_LOCAL) {
            MYSQL = null;
            REDIS = null;
        } else {
            MYSQL = new MySQLContainer<>(DockerImageName.parse("mysql:8.0"))
                    .withDatabaseName("auth_test")
                    .withUsername("test")
                    .withPassword("test");
            MYSQL.start();
            REDIS = new GenericContainer<>(DockerImageName.parse("redis:8.6.3"))
                    .withExposedPorts(6379);
            REDIS.start();
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        if (USE_LOCAL) {
            registry.add("spring.datasource.url", () -> env("AUTH_TEST_MYSQL_URL",
                    "jdbc:mysql://localhost:3306/auth_test?createDatabaseIfNotExist=true"
                            + "&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
                            + "&characterEncoding=utf8"));
            registry.add("spring.datasource.username", () -> env("AUTH_TEST_MYSQL_USERNAME", "root"));
            registry.add("spring.datasource.password", () -> env("AUTH_TEST_MYSQL_PASSWORD", "123456"));
            registry.add("spring.data.redis.host", () -> env("AUTH_TEST_REDIS_HOST", "localhost"));
            registry.add("spring.data.redis.port", () -> env("AUTH_TEST_REDIS_PORT", "6379"));
        } else {
            registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
            registry.add("spring.datasource.username", MYSQL::getUsername);
            registry.add("spring.datasource.password", MYSQL::getPassword);
            registry.add("spring.data.redis.host", REDIS::getHost);
            registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        }
    }

    @AfterAll
    static void stopContainers() {
        if (REDIS != null) {
            REDIS.stop();
        }
        if (MYSQL != null) {
            MYSQL.stop();
        }
    }

    @Test
    public void shouldGenerateSliderCaptcha() throws Exception {
        Assumptions.assumeTrue(applicationContext.containsBean("authCaptchaController"), "未启用滑块端点");
        MvcResult result = perform(get(adminPath() + "/captcha").param("type", "SLIDER"));
        assertEquals(200, result.getResponse().getStatus(), responseText(result));
        JsonNode data = json(result).path("data");
        assertFalse(data.path("id").asText().isBlank());
        assertFalse(data.path("backgroundImage").asText().isBlank());
        assertFalse(data.path("templateImage").asText().isBlank());
        assertEquals("SLIDER", data.path("type").asText());
    }

    @Test
    public void shouldIssueTicketAfterSliderVerified() throws Exception {
        Assumptions.assumeTrue(applicationContext.containsBean("authCaptchaController"), "未启用滑块端点");
        MvcResult captcha = perform(get(adminPath() + "/captcha").param("type", "SLIDER"));
        assertEquals(200, captcha.getResponse().getStatus(), responseText(captcha));
        String id = json(captcha).path("data").path("id").asText();

        MvcResult verify = postJson(adminPath() + "/captcha/verify",
                Map.of("id", id, "track", Map.of()));
        assertEquals(200, verify.getResponse().getStatus(), responseText(verify));
        assertFalse(json(verify).path("data").path("captchaTicket").asText().isBlank());
    }

    /**
     * 前提：required-after-failures &lt; 30，且测试串行；否则同一 IP 的失败计数会先触发账号封禁。
     * 共享 AuthProperties 在 finally 恢复，避免影响其他用例。
     */
    @Test
    public void shouldNotRequireCaptchaWhenCaptchaDisabled() throws Exception {
        Assumptions.assumeTrue(authProperties.getCaptcha().isEnabled(), "未启用滑块");
        var admin = adminAccount();
        try {
            for (int i = 0; i < captchaThreshold(); i++) {
                MvcResult failed = postJson(adminPath() + "/login", loginBody(admin, "bad", null));
                assertEquals(HTTP_UNAUTHORIZED, failed.getResponse().getStatus(), responseText(failed));
            }
            authProperties.getCaptcha().setEnabled(false);
            MvcResult result = postJson(adminPath() + "/login", loginBody(admin, admin.password(), null));
            assertEquals(HTTP_OK, result.getResponse().getStatus(), responseText(result));
        } finally {
            authProperties.getCaptcha().setEnabled(true);
        }
    }

    @Test
    public void shouldAllowConfiguredPermitPathWithoutToken() throws Exception {
        MvcResult result = perform(get("/api/pay/notify"));
        assertEquals(HTTP_OK, result.getResponse().getStatus(), responseText(result));
    }

    @Test
    public void shouldAllowGetOnPermitGetPathWithoutToken() throws Exception {
        MvcResult result = perform(get("/api/app/public/articles"));
        assertEquals(HTTP_OK, result.getResponse().getStatus(), responseText(result));
    }

    @Test
    public void shouldRejectPostOnPermitGetPathWithoutToken() throws Exception {
        MvcResult result = perform(post("/api/app/public/articles"));
        assertEquals(HTTP_UNAUTHORIZED, result.getResponse().getStatus(), responseText(result));
    }

    @Test
    public void shouldRejectAppTokenOnAdminPermitGetPath() throws Exception {
        String appToken = accessToken(login(appClientId(), appAccount(), newDeviceId("app")));
        MvcResult result = getWithBearer("/api/admin/public/notice", appToken);
        assertEquals(HTTP_UNAUTHORIZED, result.getResponse().getStatus(), responseText(result));
        assertEquals(40103, businessCode(result));
    }

    @Test
    public void shouldAllowMatchingClientTokenOnPermitGetPath() throws Exception {
        String appToken = accessToken(login(appClientId(), appAccount(), newDeviceId("app")));
        MvcResult result = getWithBearer("/api/app/public/articles", appToken);
        assertEquals(HTTP_OK, result.getResponse().getStatus(), responseText(result));
    }

    @Test
    public void shouldRejectBodyLoginWithoutDeviceId() throws Exception {
        Assumptions.assumeTrue(client(appClientId()).getTransport() == TransportType.BODY);
        MvcResult result = postJson(appPath() + "/login",
                loginBody(appAccount(), appAccount().password(), null));
        assertEquals(HTTP_BAD_REQUEST, result.getResponse().getStatus(), responseText(result));
        assertEquals(40000, businessCode(result));
    }

    @Test
    public void shouldRejectPasswordLoginWithoutPassword() throws Exception {
        MvcResult result = postJson(adminPath() + "/login",
                Map.of("grantType", "password", "username", adminAccount().username()));
        assertEquals(HTTP_BAD_REQUEST, result.getResponse().getStatus(), responseText(result));
        assertEquals(40000, businessCode(result));
    }

    @Test
    public void shouldRejectPermitPathWithoutLeadingSlash() {
        var properties = minimalProperties();
        properties.setPermitPaths(List.of("api/pay/**"));
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new AuthPropertiesValidator(properties, new MockEnvironment()).validate());
        assertTrue(exception.getMessage().contains("permit-paths"), exception.getMessage());
    }

    @Test
    public void shouldRejectPermitPathCoveringClientPath() {
        var properties = minimalProperties();
        properties.setPermitPaths(List.of("/api/admin/**"));
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new AuthPropertiesValidator(properties, new MockEnvironment()).validate());
        assertTrue(exception.getMessage().contains("permit-paths"), exception.getMessage());
    }

    @Test
    public void shouldRejectPermitPathWithSurroundingWhitespace() {
        var properties = minimalProperties();
        properties.setPermitPaths(List.of("/api/pay/** "));
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new AuthPropertiesValidator(properties, new MockEnvironment()).validate());
        assertTrue(exception.getMessage().contains("首尾空白"), exception.getMessage());
    }

    @Test
    public void shouldRejectPermitPathWithWildcardInsideClientPath() {
        var properties = minimalProperties();
        properties.setPermitPaths(List.of("/api/admin/*/info"));
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new AuthPropertiesValidator(properties, new MockEnvironment()).validate());
        assertTrue(exception.getMessage().contains("permit-paths"), exception.getMessage());
    }

    @Test
    public void shouldRejectPermitPathWithSingleSegmentWildcard() {
        var properties = minimalProperties();
        properties.setPermitPaths(List.of("/api/admin/*"));
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new AuthPropertiesValidator(properties, new MockEnvironment()).validate());
        assertTrue(exception.getMessage().contains("permit-paths"), exception.getMessage());
    }

    @Test
    public void shouldPassClientIdToStateProvider() {
        StubAuthStateProvider provider = applicationContext.getBean(StubAuthStateProvider.class);
        provider.reset();
        login(appClientId(), appAccount(), newDeviceId("state"));
        assertEquals(appClientId(), provider.lastClientId());
    }

    @Test
    void shouldLetBusinessAdviceHandleAuthExceptionFromBusinessController() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/pay/auth-error")).andReturn();
        assertEquals(HTTP_OK, result.getResponse().getStatus());
        assertEquals(99999, json(result).path("code").asInt());
    }

    private static String env(String key, String defaultValue) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? defaultValue : value;
    }
}
