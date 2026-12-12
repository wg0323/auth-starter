package com.example.auth.testapp;

import com.example.auth.test.AuthConsistencyTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * starter 仓库自身的参考实现：继承 auth-test 的可复用套件并补两条滑块端点冒烟用例。
 */
@SpringBootTest(classes = AuthTestApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestStubConfiguration.class)
class AuthConsistencySuiteTest extends AuthConsistencyTestSupport {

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

    private static String env(String key, String defaultValue) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? defaultValue : value;
    }
}
