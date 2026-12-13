package com.example.auth.web;

import java.time.Clock;

import cloud.tianai.captcha.application.ImageCaptchaApplication;
import com.example.auth.core.audit.AuthAuditService;
import com.example.auth.core.config.AuthCoreAutoConfiguration;
import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.ratelimit.AuthAttemptLimiter;
import com.example.auth.core.session.AuthLoginService;
import com.example.auth.core.session.AuthStateService;
import com.example.auth.core.session.CaptchaTicketService;
import com.example.auth.core.session.SessionService;
import com.example.auth.core.spi.CaptchaVerifier;
import com.example.auth.web.security.AccessTokenDecoder;
import com.example.auth.web.security.AuthAuthenticationConverter;
import com.example.auth.web.security.AuthStateFilter;
import com.example.auth.web.security.JsonAccessDeniedHandler;
import com.example.auth.web.security.JsonAuthEntryPoint;
import com.example.auth.web.support.AuthRequestResolver;
import com.example.auth.web.support.AuthResponseWriter;
import com.example.auth.web.support.CookieWriter;
import com.example.auth.web.support.OriginGuard;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 认证 Web 层自动装配。
 */
@AutoConfiguration(after = AuthCoreAutoConfiguration.class)
@ConditionalOnBean(AuthProperties.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Import(AuthSecurityConfiguration.class)
public class AuthAutoConfiguration {

    private static final String REQUEST_MAPPING_HANDLER_MAPPING = "requestMappingHandlerMapping";

    @Bean
    @ConditionalOnMissingBean
    public AuthResponseWriter authResponseWriter(ObjectMapper objectMapper) {
        return new AuthResponseWriter(objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    public AuthRequestResolver authRequestResolver(AuthProperties properties) {
        return new AuthRequestResolver(properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public CookieWriter authCookieWriter(AuthProperties properties) {
        return new CookieWriter(properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public OriginGuard authOriginGuard() {
        return new OriginGuard();
    }

    @Bean
    @ConditionalOnMissingBean
    public AccessTokenDecoder authAccessTokenDecoder(AuthProperties properties, ObjectMapper objectMapper,
                                                     Clock authClock) {
        return new AccessTokenDecoder(properties, objectMapper, authClock);
    }

    @Bean
    @ConditionalOnMissingBean
    public AuthAuthenticationConverter authAuthenticationConverter() {
        return new AuthAuthenticationConverter();
    }

    @Bean
    @ConditionalOnMissingBean
    public JsonAuthEntryPoint authEntryPoint(AuthResponseWriter responseWriter) {
        return new JsonAuthEntryPoint(responseWriter);
    }

    @Bean
    @ConditionalOnMissingBean
    public JsonAccessDeniedHandler authAccessDeniedHandler(AuthResponseWriter responseWriter) {
        return new JsonAccessDeniedHandler(responseWriter);
    }

    @Bean
    @ConditionalOnMissingBean
    public AuthStateFilter authStateFilter(AuthStateService authStateService, AuthProperties properties,
                                           AuthRequestResolver requestResolver,
                                           AuthResponseWriter responseWriter,
                                           ObjectProvider<com.example.auth.core.session.AuthPermissionService>
                                                   permissionServiceProvider) {
        return new AuthStateFilter(authStateService, properties, requestResolver, responseWriter,
                permissionServiceProvider);
    }

    @Bean
    @ConditionalOnMissingBean
    public CurrentUserArgumentResolver currentUserArgumentResolver() {
        return new CurrentUserArgumentResolver();
    }

    @Bean
    public WebMvcConfigurer authWebMvcConfigurer(CurrentUserArgumentResolver resolver) {
        return new WebMvcConfigurer() {
            @Override
            public void addArgumentResolvers(java.util.List<HandlerMethodArgumentResolver> resolvers) {
                resolvers.add(resolver);
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean
    public AuthController authController(AuthLoginService loginService, SessionService sessionService,
                                         AuthRequestResolver requestResolver, CookieWriter cookieWriter,
                                         OriginGuard originGuard, AccessTokenDecoder accessTokenDecoder) {
        return new AuthController(loginService, sessionService, requestResolver, cookieWriter, originGuard,
                accessTokenDecoder);
    }

    @Bean
    @ConditionalOnMissingBean
    public AuthExceptionHandler authExceptionHandler() {
        return new AuthExceptionHandler();
    }

    @Bean
    @ConditionalOnMissingBean
    public AuthEndpointRegistrar authEndpointRegistrar(
            @Qualifier(REQUEST_MAPPING_HANDLER_MAPPING) RequestMappingHandlerMapping handlerMapping,
            AuthProperties properties,
            ApplicationContext applicationContext) {
        return new AuthEndpointRegistrar(handlerMapping, properties, applicationContext);
    }

    /**
     * 默认把 Long/long 序列化为字符串，避免雪花 ID 在 JS 端精度丢失；
     * 存量项目可用 app.auth.long-to-string=false 关闭，认证响应的 user.id 已单独标注。
     */
    @Bean
    public Jackson2ObjectMapperBuilderCustomizer authLongToStringCustomizer(AuthProperties properties) {
        return builder -> {
            if (properties.isLongToString()) {
                builder.serializerByType(Long.class, ToStringSerializer.instance)
                        .serializerByType(Long.TYPE, ToStringSerializer.instance);
            }
        };
    }

    /**
     * 滑块端点仅在 tianai 与配置都就绪时装配，避免无谓依赖。
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "cloud.tianai.captcha.application.ImageCaptchaApplication")
    @ConditionalOnProperty(prefix = "app.auth.captcha", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    static class CaptchaEndpointConfiguration {

        @Bean("authCaptchaController")
        @ConditionalOnMissingBean(name = "authCaptchaController")
        public CaptchaController authCaptchaController(ObjectProvider<ImageCaptchaApplication> application,
                                                       ObjectProvider<CaptchaVerifier> verifier,
                                                       CaptchaTicketService captchaTicketService,
                                                       AuthAttemptLimiter limiter,
                                                       AuthRequestResolver requestResolver,
                                                       AuthAuditService auditService,
                                                       AuthProperties properties,
                                                       Environment environment) {
            return new CaptchaController(application, verifier, captchaTicketService, limiter,
                    requestResolver, auditService, properties, environment);
        }

        @Bean
        @ConditionalOnMissingBean
        public AuthCaptchaResourceInitializer authCaptchaResourceInitializer(
                cloud.tianai.captcha.resource.ResourceStore resourceStore) {
            return new AuthCaptchaResourceInitializer(resourceStore);
        }
    }
}
