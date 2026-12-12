package com.example.auth.web.support;

import java.time.Duration;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.ClientProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.util.StringUtils;

/**
 * refresh token 的 Cookie 读写。Cookie 固定 HttpOnly + Secure + SameSite=Strict。
 */
@RequiredArgsConstructor
public class CookieWriter {

    private static final String COOKIE_PREFIX = "__Secure-co_rt_";
    private static final Duration CLEAR_MAX_AGE = Duration.ZERO;

    private final AuthProperties properties;

    /**
     * 生成 Cookie 名。
     *
     * @param clientId 端标识
     * @return Cookie 名
     */
    public String cookieName(String clientId) {
        return COOKIE_PREFIX + clientId;
    }

    /**
     * 写入 refresh Cookie。
     *
     * @param response 响应
     * @param clientId 端标识
     * @param client   端配置
     * @param token    refresh token
     */
    public void write(HttpServletResponse response, String clientId, ClientProperties client, String token) {
        ResponseCookie cookie = builder(clientId, client, token)
                .maxAge(client.getRefreshAbsoluteTtl())
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    /**
     * 清除 refresh Cookie。
     *
     * @param response 响应
     * @param clientId 端标识
     * @param client   端配置
     */
    public void clear(HttpServletResponse response, String clientId, ClientProperties client) {
        ResponseCookie cookie = builder(clientId, client, "")
                .maxAge(CLEAR_MAX_AGE)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    /**
     * 读取 refresh Cookie。
     *
     * @param request  请求
     * @param clientId 端标识
     * @return token，缺失时返回 null
     */
    public String read(HttpServletRequest request, String clientId) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        String name = cookieName(clientId);
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private ResponseCookie.ResponseCookieBuilder builder(String clientId, ClientProperties client, String value) {
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from(cookieName(clientId), value)
                .httpOnly(true)
                .secure(properties.getCookie().isSecure())
                .sameSite(properties.getCookie().getSameSite())
                .path(client.getPath());
        if (StringUtils.hasText(properties.getCookie().getDomain())) {
            builder.domain(properties.getCookie().getDomain());
        }
        return builder;
    }
}
