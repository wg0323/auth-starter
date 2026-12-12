package com.example.auth.web.security;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.error.AuthErrorCode;
import com.example.auth.core.model.AuthPrincipal;
import com.example.auth.core.session.AuthPermissionService;
import com.example.auth.core.session.AuthStateService;
import com.example.auth.core.util.AuthPathUtils;
import com.example.auth.web.support.AuthRequestResolver;
import com.example.auth.web.support.AuthResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 请求期状态校验：版本、账号状态、单会话撤销、强制改密、权限缓存。
 */
@RequiredArgsConstructor
public class AuthStateFilter extends OncePerRequestFilter {

    private final AuthStateService authStateService;

    private final AuthProperties properties;

    private final AuthRequestResolver requestResolver;

    private final AuthResponseWriter responseWriter;

    private final ObjectProvider<AuthPermissionService> permissionServiceProvider;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            filterChain.doFilter(request, response);
            return;
        }
        if (principal.familyId() == null || principal.authVersion() == null) {
            responseWriter.write(response, AuthErrorCode.TOKEN_INVALID);
            return;
        }
        if (isPermitRequest(request)) {
            String requestClientId = requestResolver.resolveClientIdByRootOrNull(request);
            if (requestClientId != null && !requestClientId.equals(principal.clientId())) {
                responseWriter.write(response, AuthErrorCode.CLIENT_MISMATCH);
                return;
            }
        }
        AuthStateService.RequestAuthState state;
        try {
            state = authStateService.loadRequestState(principal.clientId(), principal.userId(),
                    principal.familyId());
        } catch (DataAccessException ex) {
            logger.error("认证状态依赖不可用", ex);
            responseWriter.write(response, AuthErrorCode.DEPENDENCY_UNAVAILABLE);
            return;
        }
        if (state.revoked()) {
            responseWriter.write(response, AuthErrorCode.SESSION_REVOKED);
            return;
        }
        if (state.version() != principal.authVersion()) {
            responseWriter.write(response, AuthErrorCode.ACCESS_EXPIRED);
            return;
        }
        if (!state.state().enabled()) {
            responseWriter.write(response, AuthErrorCode.ACCOUNT_DISABLED);
            return;
        }
        if (state.state().mustChangePassword()
                && !AuthPathUtils.matchesAny(properties.getMustChangePasswordWhitelist(),
                requestResolver.path(request))) {
            responseWriter.write(response, AuthErrorCode.MUST_CHANGE_PASSWORD);
            return;
        }
        applyPermissions(authentication, principal, state.version());
        filterChain.doFilter(request, response);
    }

    private boolean isPermitRequest(HttpServletRequest request) {
        String path = requestResolver.path(request);
        if (AuthPathUtils.matchesAny(properties.getPermitPaths(), path)) {
            return true;
        }
        String method = request.getMethod();
        return ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method))
                && AuthPathUtils.matchesAny(properties.getPermitGetPaths(), path);
    }

    private void applyPermissions(Authentication authentication, AuthPrincipal principal, long authVersion) {
        if (permissionServiceProvider == null) {
            return;
        }
        AuthPermissionService permissionService = permissionServiceProvider.getIfAvailable();
        if (permissionService == null) {
            return;
        }
        Set<String> permissions = permissionService.load(principal.userId(), authVersion);
        if (permissions.isEmpty()) {
            return;
        }
        List<GrantedAuthority> authorities = new ArrayList<>(authentication.getAuthorities());
        for (String permission : permissions) {
            authorities.add(new SimpleGrantedAuthority(permission));
        }
        SecurityContextHolder.getContext().setAuthentication(new AuthAuthenticationToken(principal,
                (Jwt) authentication.getCredentials(), authorities));
    }
}
