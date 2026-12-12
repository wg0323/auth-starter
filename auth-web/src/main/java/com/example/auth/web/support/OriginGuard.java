package com.example.auth.web.support;

import java.net.URI;

import com.example.auth.core.error.AuthException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.StringUtils;

/**
 * Cookie 模式下的同源校验：优先 Origin，缺失时回退 Referer，都缺失则拒绝。
 */
public class OriginGuard {

    private static final String HEADER_ORIGIN = "Origin";
    private static final String HEADER_REFERER = "Referer";
    private static final String HEADER_FORWARDED_HOST = "X-Forwarded-Host";

    /**
     * 校验同源。
     *
     * @param request 请求
     */
    public void validate(HttpServletRequest request) {
        String origin = request.getHeader(HEADER_ORIGIN);
        if (StringUtils.hasText(origin)) {
            if (!sameHost(origin, request)) {
                throw AuthException.forbidden();
            }
            return;
        }
        String referer = request.getHeader(HEADER_REFERER);
        if (StringUtils.hasText(referer)) {
            if (!sameHost(referer, request)) {
                throw AuthException.forbidden();
            }
            return;
        }
        throw AuthException.forbidden();
    }

    private boolean sameHost(String value, HttpServletRequest request) {
        try {
            URI uri = URI.create(value);
            String host = uri.getHost();
            if (host == null) {
                return false;
            }
            String requestHost = request.getHeader(HEADER_FORWARDED_HOST);
            if (!StringUtils.hasText(requestHost)) {
                requestHost = request.getServerName();
            }
            return host.equalsIgnoreCase(hostOnly(requestHost));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private String hostOnly(String value) {
        String host = value;
        int comma = host.indexOf(',');
        if (comma > -1) {
            host = host.substring(0, comma);
        }
        host = host.trim();
        if (host.startsWith("[")) {
            int close = host.indexOf(']');
            return close > -1 ? host.substring(0, close + 1) : host;
        }
        int colon = host.lastIndexOf(':');
        if (colon > -1 && host.indexOf(':') == colon) {
            return host.substring(0, colon);
        }
        return host;
    }
}
