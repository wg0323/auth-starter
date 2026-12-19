package com.example.auth.core.session;

import java.time.Duration;
import java.util.List;

import com.example.auth.core.audit.AuthAuditService;
import com.example.auth.core.audit.AuthEvent;
import com.example.auth.core.audit.AuthEventType;
import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.ClientProperties;
import com.example.auth.core.config.GrantType;
import com.example.auth.core.error.AuthErrorCode;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.model.AuthPrincipal;
import com.example.auth.core.model.AuthState;
import com.example.auth.core.model.AuthTokens;
import com.example.auth.core.model.LoginCommand;
import com.example.auth.core.model.LoginRequestData;
import com.example.auth.core.model.LoginResult;
import com.example.auth.core.ratelimit.AuthAttemptLimiter;
import com.example.auth.core.spi.AuthStateProvider;
import com.example.auth.core.spi.PrincipalLoader;
import com.example.auth.core.spi.WeChatAuthClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuthLoginServiceTest {

    private final AuthProperties properties = new AuthProperties();

    private final PrincipalLoader principalLoader = mock(PrincipalLoader.class);

    private final AuthStateProvider authStateProvider = mock(AuthStateProvider.class);

    private final AuthStateService authStateService = mock(AuthStateService.class);

    private final SessionService sessionService = mock(SessionService.class);

    private final AuthAttemptLimiter limiter = mock(AuthAttemptLimiter.class);

    private final AuthAuditService auditService = mock(AuthAuditService.class);

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<WeChatAuthClient> weChatClientProvider = mock(ObjectProvider.class);

    private AuthLoginService loginService;

    @BeforeEach
    void setUp() {
        ClientProperties client = new ClientProperties();
        client.setPath("/api/web/auth");
        properties.getClients().put("web", client);
        loginService = new AuthLoginService(properties, principalLoader, authStateProvider, authStateService,
                sessionService, limiter, mock(CaptchaTicketService.class), auditService, redisTemplate,
                weChatClientProvider);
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

    @Test
    void should_use_client_wechat_app_for_openid_login() {
        addWechatClient("merchant", "/api/merchant/auth", GrantType.WECHAT_OPENID, "customer");
        WeChatAuthClient weChatAuthClient = stubWechatLogin("merchant", null);
        when(weChatAuthClient.getOpenid("wx-code", "customer")).thenReturn("openid-1");

        LoginRequestData data = new LoginRequestData("wechat_openid", null, null, null,
                null, "wx-code", "device-1", null);
        LoginResult result = loginService.login(data, "merchant", "ip", "ua");

        assertEquals("merchant", result.clientId());
        verify(weChatAuthClient).getOpenid("wx-code", "customer");
    }

    @Test
    void should_reuse_wechat_code_when_mock_enabled() {
        properties.getWechat().setMockEnabled(true);
        addWechatClient("merchant", "/api/merchant/auth", GrantType.WECHAT_OPENID, "customer");
        WeChatAuthClient weChatAuthClient = stubWechatLogin("merchant", null);
        when(weChatAuthClient.getOpenid("the code is a mock one", "customer")).thenReturn("mock-openid-1");
        reset(redisTemplate);
        when(redisTemplate.opsForValue()).thenThrow(new IllegalStateException("Mock 模式不应访问 Redis"));

        LoginRequestData data = new LoginRequestData("wechat_openid", null, null, null,
                null, "the code is a mock one", "device-1", null);
        LoginResult first = loginService.login(data, "merchant", "ip", "ua");
        LoginResult second = loginService.login(data, "merchant", "ip", "ua");

        assertEquals("merchant", first.clientId());
        assertEquals("merchant", second.clientId());
        verify(weChatAuthClient, times(2)).getOpenid("the code is a mock one", "customer");
    }

    @Test
    void should_use_client_wechat_app_for_phone_login() {
        addWechatClient("app", "/api/app/auth", GrantType.WECHAT_PHONE, "merchant");
        WeChatAuthClient weChatAuthClient = stubWechatLogin("app", null);
        when(limiter.allowWechatPhone("ip")).thenReturn(true);
        when(weChatAuthClient.getPhoneNumber("phone-code", "merchant")).thenReturn("13800138000");

        LoginRequestData data = new LoginRequestData("wechat_phone", null, null, null,
                "phone-code", null, "device-1", null);
        LoginResult result = loginService.login(data, "app", "ip", "ua");

        assertEquals("app", result.clientId());
        verify(weChatAuthClient).getPhoneNumber("phone-code", "merchant");
    }

    @Test
    void should_use_client_wechat_app_for_password_wechat_bind_login() {
        addWechatClient("merchant", "/api/merchant/auth", GrantType.PASSWORD_WECHAT_BIND, "customer");
        WeChatAuthClient weChatAuthClient = stubWechatLogin("merchant", "user");
        when(weChatAuthClient.getOpenid("wx-code", "customer")).thenReturn("openid-1");

        LoginRequestData data = new LoginRequestData("password_wechat_bind", "user", "pwd", null,
                null, "wx-code", "device-1", null);
        LoginResult result = loginService.login(data, "merchant", "ip", "ua");

        assertEquals("merchant", result.clientId());
        verify(weChatAuthClient).getOpenid("wx-code", "customer");
    }

    private void addWechatClient(String clientId, String path, GrantType grant, String wechatApp) {
        ClientProperties client = new ClientProperties();
        client.setPath(path);
        client.setGrants(List.of(grant));
        client.setWechatApp(wechatApp);
        properties.getClients().put(clientId, client);
    }

    private WeChatAuthClient stubWechatLogin(String clientId, String account) {
        WeChatAuthClient weChatAuthClient = mock(WeChatAuthClient.class);
        when(weChatClientProvider.getIfAvailable()).thenReturn(weChatAuthClient);
        when(limiter.check(clientId, account, "ip"))
                .thenReturn(new AuthAttemptLimiter.AttemptDecision(false, false, 0));
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(true);
        when(principalLoader.load(any(LoginCommand.class))).thenReturn(AuthPrincipal.of(1L, "店长"));
        when(authStateProvider.load(clientId, 1L)).thenReturn(AuthState.enabledState());
        when(sessionService.login(1L, clientId, "device-1", "ip", "ua"))
                .thenReturn(new AuthTokens("access", "refresh", 1800));
        return weChatAuthClient;
    }
}
