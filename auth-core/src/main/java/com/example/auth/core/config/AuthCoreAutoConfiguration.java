package com.example.auth.core.config;

import java.time.Clock;

import com.example.auth.core.audit.AuthAuditMetrics;
import com.example.auth.core.audit.AuthAuditService;
import com.example.auth.core.audit.JdbcAuthAuditSink;
import com.example.auth.core.job.AuthCleanupJob;
import com.example.auth.core.ratelimit.AuthAttemptLimiter;
import com.example.auth.core.session.AuthLoginService;
import com.example.auth.core.session.AuthPermissionService;
import com.example.auth.core.session.AuthStateService;
import com.example.auth.core.session.CaptchaTicketService;
import com.example.auth.core.session.RefreshTokenGenerator;
import com.example.auth.core.session.RefreshTokenRepository;
import com.example.auth.core.session.RefreshTokenService;
import com.example.auth.core.session.SessionService;
import com.example.auth.core.spi.AuthAuditSink;
import com.example.auth.core.spi.AuthStateProvider;
import com.example.auth.core.spi.PermissionProvider;
import com.example.auth.core.spi.PrincipalLoader;
import com.example.auth.core.spi.WeChatAuthClient;
import com.example.auth.core.token.AccessTokenIssuer;
import com.example.auth.core.util.SnowflakeIdGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 认证核心自动装配。
 */
@AutoConfiguration(after = {DataSourceAutoConfiguration.class, RedisAutoConfiguration.class,
        JacksonAutoConfiguration.class})
@EnableConfigurationProperties(AuthProperties.class)
public class AuthCoreAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public Clock authClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnMissingBean
    public SnowflakeIdGenerator authIdGenerator(AuthProperties properties) {
        return new SnowflakeIdGenerator(properties.getWorkerId(), properties.getDatacenterId());
    }

    @Bean
    @ConditionalOnMissingBean
    public RefreshTokenRepository authRefreshTokenRepository(JdbcTemplate jdbcTemplate) {
        return new RefreshTokenRepository(jdbcTemplate);
    }

    @Bean
    @ConditionalOnMissingBean
    public AccessTokenIssuer authAccessTokenIssuer(AuthProperties properties, Clock authClock) {
        return new AccessTokenIssuer(properties, authClock);
    }

    /**
     * AuthStateProvider 常依赖业务 Service，业务 Service 又可能依赖 SessionService；
     * 用延迟代理断开 AuthStateService -> AuthStateProvider -> ... -> SessionService -> AuthStateService 的构造环。
     */
    @Bean
    @ConditionalOnMissingBean
    public AuthStateService authStateService(JdbcTemplate jdbcTemplate, StringRedisTemplate redisTemplate,
                                             ObjectMapper objectMapper,
                                             @Lazy AuthStateProvider authStateProvider) {
        return new AuthStateService(jdbcTemplate, redisTemplate, objectMapper, authStateProvider);
    }

    @Bean
    @ConditionalOnMissingBean
    public AuthAttemptLimiter authAttemptLimiter(StringRedisTemplate redisTemplate, AuthProperties properties,
                                                 AuthAuditService authAuditService) {
        return new AuthAttemptLimiter(redisTemplate, properties, authAuditService);
    }

    @Bean
    @ConditionalOnMissingBean
    public RefreshTokenGenerator authRefreshTokenGenerator() {
        return new RefreshTokenGenerator();
    }

    @Bean
    @ConditionalOnMissingBean
    public CaptchaTicketService authCaptchaTicketService(StringRedisTemplate redisTemplate,
                                                         ObjectMapper objectMapper, AuthProperties properties,
                                                         Clock authClock) {
        return new CaptchaTicketService(redisTemplate, objectMapper, properties, authClock);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(PermissionProvider.class)
    public AuthPermissionService authPermissionService(PermissionProvider permissionProvider,
                                                       StringRedisTemplate redisTemplate,
                                                       ObjectMapper objectMapper) {
        return new AuthPermissionService(permissionProvider, redisTemplate, objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    public RefreshTokenService authRefreshTokenService(RefreshTokenRepository repository,
                                                       AccessTokenIssuer accessTokenIssuer,
                                                       AuthStateService authStateService,
                                                       AuthAttemptLimiter limiter,
                                                       StringRedisTemplate redisTemplate,
                                                       ObjectMapper objectMapper,
                                                       AuthProperties properties,
                                                       AuthAuditService auditService,
                                                       RefreshTokenGenerator tokenGenerator,
                                                       SnowflakeIdGenerator idGenerator,
                                                       Clock authClock) {
        return new RefreshTokenService(repository, accessTokenIssuer, authStateService, limiter, redisTemplate,
                objectMapper, properties, auditService, tokenGenerator, idGenerator, authClock);
    }

    @Bean
    @ConditionalOnMissingBean
    public SessionService authSessionService(RefreshTokenRepository repository,
                                             RefreshTokenService refreshTokenService,
                                             AuthStateService authStateService,
                                             AccessTokenIssuer accessTokenIssuer,
                                             AuthProperties properties,
                                             AuthAuditService auditService,
                                             Clock authClock) {
        return new SessionService(repository, refreshTokenService, authStateService, accessTokenIssuer,
                properties, auditService, authClock);
    }

    @Bean
    @ConditionalOnMissingBean
    public AuthLoginService authLoginService(AuthProperties properties, PrincipalLoader principalLoader,
                                             AuthStateProvider authStateProvider,
                                             AuthStateService authStateService, SessionService sessionService,
                                             AuthAttemptLimiter limiter,
                                             CaptchaTicketService captchaTicketService,
                                             AuthAuditService auditService,
                                             StringRedisTemplate redisTemplate,
                                             ObjectProvider<WeChatAuthClient> weChatClientProvider) {
        return new AuthLoginService(properties, principalLoader, authStateProvider, authStateService,
                sessionService, limiter, captchaTicketService, auditService, redisTemplate,
                weChatClientProvider);
    }

    @Bean
    @ConditionalOnMissingBean
    public AuthAuditService authAuditService(AuthAuditSink authAuditSink) {
        return new AuthAuditService(authAuditSink);
    }

    @Bean
    @ConditionalOnMissingBean(AuthAuditSink.class)
    public JdbcAuthAuditSink authJdbcAuditSink(JdbcTemplate jdbcTemplate, SnowflakeIdGenerator idGenerator) {
        return new JdbcAuthAuditSink(jdbcTemplate, idGenerator);
    }

    @Bean
    public AuthPropertiesValidator authPropertiesValidator(AuthProperties properties, Environment environment) {
        return new AuthPropertiesValidator(properties, environment);
    }

    @Bean
    public AuthWeChatClientValidator authWeChatClientValidator(AuthProperties properties,
                                                               ObjectProvider<WeChatAuthClient> weChatClientProvider) {
        return new AuthWeChatClientValidator(properties, weChatClientProvider);
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.auth.cleanup", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    public AuthCleanupJob authCleanupJob(JdbcTemplate jdbcTemplate, StringRedisTemplate redisTemplate) {
        return new AuthCleanupJob(jdbcTemplate, redisTemplate);
    }

    /**
     * 有 Micrometer 时注册审计丢弃指标。
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "io.micrometer.core.instrument.MeterRegistry")
    static class AuditMetricsConfiguration {

        @Bean
        @ConditionalOnMissingBean
        public AuthAuditMetrics authAuditMetrics(AuthAuditService auditService) {
            return new AuthAuditMetrics(auditService);
        }
    }
}
