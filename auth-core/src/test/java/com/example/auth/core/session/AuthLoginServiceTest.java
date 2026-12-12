package com.example.auth.core.session;

import com.example.auth.core.audit.AuthAuditService;
import com.example.auth.core.audit.AuthEvent;
import com.example.auth.core.audit.AuthEventType;
import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.ClientProperties;
import com.example.auth.core.error.AuthErrorCode;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.model.AuthPrincipal;
import com.example.auth.core.model.AuthState;
import com.example.auth.core.model.AuthTokens;
import com.example.auth.core.model.LoginRequestData;
import com.example.auth.core.model.LoginResult;
import com.example.auth.core.ratelimit.AuthAttemptLimiter;
import com.example.auth.core.spi.AuthStateProvider;
import com.example.auth.core.spi.PrincipalLoader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuthLoginServiceTest {

    private final AuthProperties properties = new AuthProperties();

    private final AuthStateProvider authStateProvider = mock(AuthStateProvider.class);

    private final AuthStateService authStateService = mock(AuthStateService.class);

    private final SessionService sessionService = mock(SessionService.class);

    private final AuthAuditService auditService = mock(AuthAuditService.class);

    private AuthLoginService loginService;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        ClientProperties client = new ClientProperties();
        client.setPath("/api/web/auth");
        properties.getClients().put("web", client);
        loginService = new AuthLoginService(properties, mock(PrincipalLoader.class), authStateProvider,
                authStateService, sessionService, mock(AuthAttemptLimiter.class),
                mock(CaptchaTicketService.class), auditService, mock(StringRedisTemplate.class),
                mock(ObjectProvider.class));
    }

    @Test
    void should_issue_session_when_verified_principal_enabled() {
        AuthPrincipal principal = AuthPrincipal.of(1L, "店长");
        when(authStateProvider.load("web", 1L)).thenReturn(AuthState.enabledState());
        AuthTokens tokens = new AuthTokens("access", "refresh", 1800);
        when(sessionService.login(1L, "web", null, "127.0.0.1", "ua")).thenReturn(tokens);

        LoginResult result = loginService.loginVerified(principal, "web", null, "127.0.0.1", "ua");

        assertEquals(tokens, result.tokens());
        assertEquals(1L, result.userId());
        assertEquals("web", result.clientId());
        verify(authStateService).ensureState(1L, AuthState.enabledState());
        ArgumentCaptor<AuthEvent> captor = ArgumentCaptor.forClass(AuthEvent.class);
        verify(auditService).publish(captor.capture());
        assertEquals(AuthEventType.LOGIN_SUCCESS, captor.getValue().eventType());
        assertEquals(1L, captor.getValue().userId());
        assertNull(captor.getValue().accountMask());
    }

    @Test
    void should_write_masked_account_when_verified_login_has_account() {
        when(authStateProvider.load("web", 1L)).thenReturn(AuthState.enabledState());
        when(sessionService.login(1L, "web", null, "ip", "ua"))
                .thenReturn(new AuthTokens("access", "refresh", 1800));

        loginService.loginVerified(AuthPrincipal.of(1L, "店长"), "web", null, "ip", "ua", "13800138000");

        ArgumentCaptor<AuthEvent> captor = ArgumentCaptor.forClass(AuthEvent.class);
        verify(auditService).publish(captor.capture());
        assertEquals("138****8000", captor.getValue().accountMask());
    }

    @Test
    void should_reject_when_account_disabled() {
        when(authStateProvider.load("web", 1L)).thenReturn(AuthState.disabledState());

        AuthException exception = assertThrows(AuthException.class,
                () -> loginService.loginVerified(AuthPrincipal.of(1L, "店长"), "web", null, "ip", "ua"));

        assertEquals(AuthErrorCode.ACCOUNT_DISABLED, exception.getErrorCode());
        verify(sessionService, never()).login(1L, "web", null, "ip", "ua");
        verifyNoInteractions(auditService);
    }

    @Test
    void should_reject_when_principal_client_differs() {
        AuthPrincipal principal = new AuthPrincipal(1L, "店长", "app", null, null);

        AuthException exception = assertThrows(AuthException.class,
                () -> loginService.loginVerified(principal, "web", null, "ip", "ua"));

        assertEquals(AuthErrorCode.CLIENT_MISMATCH, exception.getErrorCode());
    }

    @Test
    void should_reject_when_client_unknown() {
        AuthException exception = assertThrows(AuthException.class,
                () -> loginService.loginVerified(AuthPrincipal.of(1L, "店长"), "app", null, "ip", "ua"));

        assertEquals(AuthErrorCode.CLIENT_MISMATCH, exception.getErrorCode());
    }

    @Test
    void should_reject_password_login_when_client_has_no_grants() {
        LoginRequestData data = new LoginRequestData("password", "user", "pwd", null, null, null,
                "device-1", null);

        AuthException exception = assertThrows(AuthException.class,
                () -> loginService.login(data, "web", "ip", "ua"));

        assertEquals(AuthErrorCode.GRANT_UNSUPPORTED, exception.getErrorCode());
    }
}
