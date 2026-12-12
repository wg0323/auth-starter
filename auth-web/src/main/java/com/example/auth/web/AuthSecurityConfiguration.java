package com.example.auth.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.ClientProperties;
import com.example.auth.core.util.AuthPathUtils;
import com.example.auth.web.security.AccessTokenDecoder;
import com.example.auth.web.security.AuthAuthenticationConverter;
import com.example.auth.web.security.AuthStateFilter;
import com.example.auth.web.security.JsonAccessDeniedHandler;
import com.example.auth.web.security.JsonAuthEntryPoint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * 认证 Security 链：登出链不挂资源服务器，主链覆盖 /api/**。
 */
@Configuration(proxyBeanMethods = false)
public class AuthSecurityConfiguration {

    private static final String API_PREFIX = "/api/";
    private static final String ROLE_PREFIX = "ROLE_CLIENT_";

    /**
     * 登出链：不解析 Bearer，access 过期也能靠 refresh 登出。
     *
     * @param http             Security 构建器
     * @param properties       配置
     * @return 过滤链
     * @throws Exception 构建异常
     */
    @Bean
    @Order(1)
    public SecurityFilterChain authLogoutFilterChain(HttpSecurity http, AuthProperties properties)
            throws Exception {
        RequestMatcher logoutMatcher = request -> {
            String path = path(request);
            for (ClientProperties client : properties.getClients().values()) {
                if ((client.getPath() + "/logout").equals(path)) {
                    return true;
                }
            }
            return false;
        };
        http.securityMatcher(logoutMatcher)
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
        return http.build();
    }

    /**
     * 主链：/api/** 的资源服务器与端角色绑定。
     *
     * @param http             Security 构建器
     * @param properties       配置
     * @param decoder          解码器
     * @param converter        认证转换器
     * @param entryPoint       401 入口
     * @param deniedHandler    403 处理
     * @param stateFilter      状态过滤器
     * @return 过滤链
     * @throws Exception 构建异常
     */
    @Bean
    @Order(2)
    public SecurityFilterChain authApiFilterChain(HttpSecurity http, AuthProperties properties,
                                                  AccessTokenDecoder decoder,
                                                  AuthAuthenticationConverter converter,
                                                  JsonAuthEntryPoint entryPoint,
                                                  JsonAccessDeniedHandler deniedHandler,
                                                  AuthStateFilter stateFilter) throws Exception {
        List<String> permitPaths = new ArrayList<>();
        for (ClientProperties client : properties.getClients().values()) {
            permitPaths.add(client.getPath() + "/login");
            permitPaths.add(client.getPath() + "/refresh");
            permitPaths.add(client.getPath() + "/captcha");
            permitPaths.add(client.getPath() + "/captcha/verify");
            permitPaths.add(client.getPath() + "/logout");
        }
        if (properties.getPermitPaths() != null) {
            for (String path : properties.getPermitPaths()) {
                if (path != null && !path.isBlank()) {
                    permitPaths.add(path);
                }
            }
        }
        List<String> permitGetPaths = new ArrayList<>();
        if (properties.getPermitGetPaths() != null) {
            for (String path : properties.getPermitGetPaths()) {
                if (path != null && !path.isBlank()) {
                    permitGetPaths.add(path);
                }
            }
        }
        http.securityMatcher(request -> path(request).startsWith(API_PREFIX))
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> {
                    authorize.requestMatchers(permitPaths.toArray(String[]::new)).permitAll();
                    authorize.requestMatchers("/api/public/**").permitAll();
                    if (!permitGetPaths.isEmpty()) {
                        String[] patterns = permitGetPaths.toArray(String[]::new);
                        authorize.requestMatchers(HttpMethod.GET, patterns).permitAll();
                        authorize.requestMatchers(HttpMethod.HEAD, patterns).permitAll();
                    }
                    for (var entry : properties.getClients().entrySet()) {
                        ClientProperties client = entry.getValue();
                        String role = ROLE_PREFIX + entry.getKey().toUpperCase(Locale.ROOT);
                        authorize.requestMatchers(client.getPath() + "/**").hasAuthority(role);
                        String root = AuthPathUtils.clientRoot(client.getPath());
                        if (root != null && root.length() > API_PREFIX.length() && root.startsWith(API_PREFIX)) {
                            authorize.requestMatchers(root + "/**").hasAuthority(role);
                        }
                    }
                    authorize.anyRequest().authenticated();
                })
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.decoder(decoder).jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(deniedHandler))
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(deniedHandler))
                .addFilterAfter(stateFilter, BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    private static String path(jakarta.servlet.http.HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }
}
