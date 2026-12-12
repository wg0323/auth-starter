package com.example.auth.web.security;

import com.example.auth.core.error.AuthErrorCode;
import com.example.auth.web.support.AuthResponseWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

/**
 * 401 统一 JSON：未登录 40100、过期 40101、非法 40102。
 */
@RequiredArgsConstructor
public class JsonAuthEntryPoint implements AuthenticationEntryPoint {

    private final AuthResponseWriter responseWriter;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws java.io.IOException {
        responseWriter.write(response, resolve(authException));
    }

    private AuthErrorCode resolve(AuthenticationException exception) {
        if (containsCause(exception, AccessTokenExpiredException.class)) {
            return AuthErrorCode.ACCESS_EXPIRED;
        }
        if (exception instanceof InsufficientAuthenticationException) {
            return AuthErrorCode.UNAUTHENTICATED;
        }
        if (containsCause(exception, OAuth2AuthenticationException.class)) {
            return AuthErrorCode.TOKEN_INVALID;
        }
        return AuthErrorCode.UNAUTHENTICATED;
    }

    private boolean containsCause(Throwable throwable, Class<? extends Throwable> type) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth < 8) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
            depth++;
        }
        return false;
    }
}
