package com.example.auth.web.support;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.ClientProperties;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.util.AuthMaskUtils;
import com.example.auth.core.util.AuthPathUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;

/**
 * 请求上下文解析：端、IP、UA、路径。
 */
@RequiredArgsConstructor
public class AuthRequestResolver {

    private static final String HEADER_USER_AGENT = "User-Agent";

    private final AuthProperties properties;

    /**
     * 按请求路径解析端。
     *
     * @param request 请求
     * @return 端标识
     */
    public String resolveClientId(HttpServletRequest request) {
        String clientId = resolveClientIdOrNull(request);
        if (clientId == null) {
            throw AuthException.clientMismatch();
        }
        return clientId;
    }

    /**
     * 按 client 认证路径解析端，不匹配时返回 null。
     *
     * @param request 请求
     * @return 端标识，未匹配返回 null
     */
    public String resolveClientIdOrNull(HttpServletRequest request) {
        String path = path(request);
        String matched = null;
        for (var entry : properties.getClients().entrySet()) {
            String clientPath = entry.getValue().getPath();
            if (path.equals(clientPath) || path.startsWith(clientPath + "/")) {
                if (matched == null || clientPath.length() > properties.getClients().get(matched).getPath().length()) {
                    matched = entry.getKey();
                }
            }
        }
        return matched;
    }

    /**
     * 按 client 根路径解析端，不匹配时返回 null；用于 business 路径的跨端校验。
     *
     * @param request 请求
     * @return 端标识，未匹配返回 null
     */
    public String resolveClientIdByRootOrNull(HttpServletRequest request) {
        String path = path(request);
        String matched = null;
        int matchedLength = -1;
        for (var entry : properties.getClients().entrySet()) {
            String root = AuthPathUtils.clientRoot(entry.getValue().getPath());
            if (!isBusinessRoot(root)) {
                continue;
            }
            if (path.equals(root) || path.startsWith(root + "/")) {
                if (root.length() > matchedLength) {
                    matched = entry.getKey();
                    matchedLength = root.length();
                }
            }
        }
        return matched;
    }

    private boolean isBusinessRoot(String root) {
        return root != null && root.length() > 1 && root.indexOf('/', 1) > 0;
    }

    /**
     * 取端配置。
     *
     * @param clientId 端标识
     * @return 配置
     */
    public ClientProperties requireClient(String clientId) {
        ClientProperties client = properties.getClients().get(clientId);
        if (client == null) {
            throw AuthException.clientMismatch();
        }
        return client;
    }

    /**
     * 请求路径，已去掉上下文路径。
     *
     * @param request 请求
     * @return 路径
     */
    public String path(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (StringUtils.hasText(contextPath) && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    /**
     * 来源 IP。依赖 server.forward-headers-strategy=framework 处理代理头。
     *
     * @param request 请求
     * @return IP
     */
    public String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        return remote == null ? "unknown" : remote;
    }

    /**
     * User-Agent，已截断去控制字符。
     *
     * @param request 请求
     * @return UA
     */
    public String userAgent(HttpServletRequest request) {
        return AuthMaskUtils.cleanUserAgent(request.getHeader(HEADER_USER_AGENT));
    }
}
