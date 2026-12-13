package com.example.auth.core.config;

import com.example.auth.core.model.AuthState;
import com.example.auth.core.session.SessionService;
import com.example.auth.core.spi.AuthStateProvider;
import com.example.auth.core.spi.PrincipalLoader;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AuthStateServiceCycleTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AuthCoreAutoConfiguration.class))
            .withPropertyValues(
                    "app.auth.issuer=cycle-test",
                    "app.auth.secret=0123456789abcdef0123456789abcdef",
                    "app.auth.cleanup.enabled=false",
                    "app.auth.captcha.enabled=false",
                    "app.auth.clients.admin.path=/api/admin/auth",
                    "app.auth.clients.admin.grants=password")
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
            .withBean(StringRedisTemplate.class, () -> mock(StringRedisTemplate.class))
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withBean(PrincipalLoader.class, () -> mock(PrincipalLoader.class))
            .withUserConfiguration(CycleConfiguration.class);

    @Test
    void should_start_when_state_provider_depends_on_session_service() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(SessionService.class);
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class CycleConfiguration {

        @Bean
        AuthStateProvider cycleAuthStateProvider(SessionService sessionService) {
            return (clientId, userId) -> new AuthState(true, false);
        }
    }
}
