package com.example.auth.test;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.AuthPropertiesValidator;
import com.example.auth.core.config.ClientProperties;
import com.example.auth.core.config.GrantType;
import com.example.auth.core.config.TransportType;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.model.AuthPrincipal;
import com.example.auth.core.model.AuthTokens;
import com.example.auth.core.session.AuthStateService;
import com.example.auth.core.session.RefreshTokenGenerator;
import com.example.auth.core.session.SessionService;
import com.example.auth.core.token.AccessTokenIssuer;
import com.example.auth.core.util.AuthPathUtils;
import com.example.auth.core.util.AuthRedisKeys;
import com.example.auth.web.security.AccessTokenDecoder;
import com.example.auth.web.security.AuthAuthenticationToken;
import com.example.auth.web.security.AuthStateFilter;
import com.example.auth.web.support.AuthRequestResolver;
import com.example.auth.web.support.AuthResponseWriter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 第 16 章 25 条一致性用例的可复用实现。
 *
 * <p>业务项目继承本类，提供测试上下文（MockMvc、DataSource、Redis 容器与
 * PrincipalLoader/AuthStateProvider/WeChatAuthClient 桩）即可运行。
 * 默认账号为 admin/appuser/mustchange/disabled，密码 p@ss，用户 ID 1/2/4/5；
 * 如测试数据不同，覆盖 adminAccount() 等方法。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class AuthConsistencyTestSupport {

    protected static final int SUCCESS_CODE = 0;
    protected static final int HTTP_OK = 200;
    protected static final int HTTP_BAD_REQUEST = 400;
    protected static final int HTTP_UNAUTHORIZED = 401;
    protected static final int HTTP_FORBIDDEN = 403;
    protected static final int HTTP_CONFLICT = 409;
    protected static final int HTTP_PRECONDITION = 428;
    protected static final int HTTP_TOO_MANY = 429;

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String AUTHORIZATION = HttpHeaders.AUTHORIZATION;
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String DEFAULT_PASSWORD = "p@ss";
    private static final String SECRET_OLD = "0123456789abcdef0123456789abcdef";
    private static final String SECRET_NEW = "abcdef0123456789abcdef0123456789";

    private static final String[] AUTH_KEY_PATTERNS = {
            "auth:ver:*", "auth:state:*", "auth:revoked:sid:*", "auth:grace:*",
            "auth:rl:*", "auth:wx:*", "auth:captcha:ticket:*", "auth:captcha:req:*",
            "auth:authz:*", "auth:job:*"
    };

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected StringRedisTemplate redisTemplate;

    @Autowired
    protected SessionService sessionService;

    @Autowired
    protected AccessTokenDecoder accessTokenDecoder;

    @Autowired
    protected AuthProperties authProperties;

    @Autowired
    protected ApplicationContext applicationContext;

    @BeforeEach
    protected void resetAuthState() {
        jdbcTemplate.update("DELETE FROM auth_refresh_token");
        jdbcTemplate.update("DELETE FROM auth_user_state");
        jdbcTemplate.update("DELETE FROM auth_audit_log");
        Set<String> keys = new HashSet<>();
        for (String pattern : AUTH_KEY_PATTERNS) {
            Set<String> found = redisTemplate.keys(pattern);
            if (found != null) {
                keys.addAll(found);
            }
        }
        if (!keys.isEmpty()) {
            redisTemplate.delete(keys);
        }
        prepareTestData();
    }

    @AfterEach
    protected void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    /**
     * 子类可覆盖，用于准备自己的测试数据（Redis 已按 auth:* 清理，三张表已清空）。
     */
    protected void prepareTestData() {
    }

    // ---------------------------------------------------------------------
    // 业务可覆盖的测试数据
    // ---------------------------------------------------------------------

    protected String adminClientId() {
        return "admin";
    }

    protected String appClientId() {
        return "app";
    }

    protected String merchantClientId() {
        return "merchant";
    }

    protected TestAccount adminAccount() {
        return new TestAccount("admin", DEFAULT_PASSWORD, 1L);
    }

    protected TestAccount appAccount() {
        return new TestAccount("appuser", DEFAULT_PASSWORD, 2L);
    }

    protected TestAccount mustChangeAccount() {
        return new TestAccount("mustchange", DEFAULT_PASSWORD, 4L);
    }

    protected TestAccount disabledAccount() {
        return new TestAccount("disabled", DEFAULT_PASSWORD, 5L);
    }

    protected String wechatPhoneCode() {
        return "test-phone-code";
    }

    protected String origin() {
        return "http://localhost";
    }

    protected String mustChangeAllowedPath() {
        return adminPath() + "/sessions";
    }

    protected String mustChangeBlockedPath() {
        return adminRoot() + "/orders";
    }

    // ---------------------------------------------------------------------
    // 25 条一致性用例
    // ---------------------------------------------------------------------

    @Test
    public void shouldLoginWithSecureCookie() throws Exception {
        MvcResult result = login(adminClientId(), adminAccount(), null);
        JsonNode body = json(result);
        assertEquals(SUCCESS_CODE, body.path("code").asInt());
        assertFalse(body.path("data").path("accessToken").asText().isBlank());
        assertTrue(body.path("data").path("refreshToken").isNull());
        assertTrue(body.path("data").path("user").path("id").isTextual());
        assertEquals((int) client(adminClientId()).getAccessTtl().getSeconds(),
                body.path("data").path("expiresIn").asInt());
        assertCookieAttributes(result, adminClientId());
    }

    @Test
    public void shouldReturnSameCodeForWrongPasswordAndMissingAccount() throws Exception {
        MvcResult wrong = postJson(adminPath() + "/login",
                loginBody(adminAccount().username(), "bad", null));
        MvcResult missing = postJson(adminPath() + "/login",
                loginBody("missing-user", "bad", null));
        assertEquals(HTTP_UNAUTHORIZED, wrong.getResponse().getStatus());
        assertEquals(HTTP_UNAUTHORIZED, missing.getResponse().getStatus());
        assertEquals(40104, businessCode(wrong));
        assertEquals(40104, businessCode(missing));
        assertEquals(json(wrong).path("message").asText(), json(missing).path("message").asText());
    }

    @Test
    public void shouldRejectDisabledAccount() throws Exception {
        MvcResult result = postJson(adminPath() + "/login", loginBody(disabledAccount(),
                disabledAccount().password(), null));
        assertEquals(HTTP_UNAUTHORIZED, result.getResponse().getStatus());
        assertEquals(40105, businessCode(result));
    }

    @Test
    public void shouldRejectAppTokenOnAdminPath() throws Exception {
        String appToken = accessToken(login(appClientId(), appAccount(), newDeviceId("app")));
        MvcResult result = getWithBearer(adminPath() + "/sessions", appToken);
        assertEquals(HTTP_FORBIDDEN, result.getResponse().getStatus());
        assertEquals(40301, businessCode(result));
    }

    @Test
    public void shouldRejectTamperedAndExpiredAccess() throws Exception {
        TestAccount admin = adminAccount();
        MvcResult login = login(adminClientId(), admin, null);
        String access = accessToken(login);

        MvcResult tampered = getWithBearer(adminPath() + "/sessions", tamper(access));
        assertEquals(HTTP_UNAUTHORIZED, tampered.getResponse().getStatus());
        assertEquals(40102, businessCode(tampered));

        String expired = expiredAccessToken(access, adminClientId(), admin.userId());
        MvcResult expiredResult = getWithBearer(adminPath() + "/sessions", expired);
        assertEquals(HTTP_UNAUTHORIZED, expiredResult.getResponse().getStatus());
        assertEquals(40101, businessCode(expiredResult));
    }

    @Test
    public void shouldRotateRefreshAndReplayGraceForSameDevice() throws Exception {
        String device = newDeviceId("app");
        String oldRefresh = refreshToken(login(appClientId(), appAccount(), device));
        MvcResult first = refresh(appClientId(), oldRefresh, device);
        assertEquals(HTTP_OK, first.getResponse().getStatus());
        String newRefresh = refreshToken(first);
        assertNotEquals(oldRefresh, newRefresh);

        MvcResult graceReplay = refresh(appClientId(), oldRefresh, device);
        assertEquals(HTTP_OK, graceReplay.getResponse().getStatus());
        assertEquals(newRefresh, refreshToken(graceReplay));

        MvcResult next = refresh(appClientId(), newRefresh, device);
        assertEquals(HTTP_OK, next.getResponse().getStatus());
        assertNotNull(refreshToken(next));
    }

    @Test
    public void shouldRevokeFamilyWhenRefreshReplayedBeyondGrace() throws Exception {
        String device = newDeviceId("app");
        String oldRefresh = refreshToken(login(appClientId(), appAccount(), device));
        MvcResult first = refresh(appClientId(), oldRefresh, device);
        String newRefresh = refreshToken(first);

        jdbcTemplate.update("UPDATE auth_refresh_token SET used_at = NOW() - INTERVAL 1 MINUTE "
                + "WHERE token_hash = ?", RefreshTokenGenerator.hash(oldRefresh));
        MvcResult replay = refresh(appClientId(), oldRefresh, newDeviceId("app"));
        assertEquals(HTTP_UNAUTHORIZED, replay.getResponse().getStatus());
        assertEquals(40110, businessCode(replay));

        MvcResult after = refresh(appClientId(), newRefresh, device);
        assertEquals(HTTP_UNAUTHORIZED, after.getResponse().getStatus());
        assertTrue(businessCode(after) == 40107 || businessCode(after) == 40110);
    }

    @Test
    public void shouldAllowOnlyOneConcurrentRefresh() throws Exception {
        String device = newDeviceId("app");
        String refresh = refreshToken(login(appClientId(), appAccount(), device));
        ThreadPoolExecutor executor = new ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<AuthTokens>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(executor.submit(() -> {
                start.await();
                try {
                    return sessionService.refresh(refresh, appClientId(), device, "127.0.0.1", "ua");
                } catch (AuthException ex) {
                    assertEquals(40109, ex.getErrorCode().getCode());
                    return null;
                }
            }));
        }
        start.countDown();
        List<AuthTokens> results = new ArrayList<>();
        for (Future<AuthTokens> future : futures) {
            results.add(future.get(10, TimeUnit.SECONDS));
        }
        executor.shutdownNow();
        List<AuthTokens> successes = results.stream().filter(java.util.Objects::nonNull).toList();
        assertFalse(successes.isEmpty(), "至少应有一个刷新成功");
        AuthTokens next = sessionService.refresh(successes.get(0).refreshToken(), appClientId(), device,
                "127.0.0.1", "ua");
        assertNotNull(next);
    }

    @Test
    public void shouldRevokeFamilyWhenDeviceIdChangedInBodyMode() throws Exception {
        String device = newDeviceId("app");
        String oldRefresh = refreshToken(login(appClientId(), appAccount(), device));
        MvcResult first = refresh(appClientId(), oldRefresh, device);
        String newRefresh = refreshToken(first);

        MvcResult mismatch = refresh(appClientId(), oldRefresh, newDeviceId("app"));
        assertEquals(HTTP_UNAUTHORIZED, mismatch.getResponse().getStatus());
        assertEquals(40110, businessCode(mismatch));
        assertEquals(HTTP_UNAUTHORIZED, refresh(appClientId(), newRefresh, device).getResponse().getStatus());

        MvcResult adminLogin = login(adminClientId(), adminAccount(), null);
        String cookieValue = cookieValue(adminLogin, cookieName(adminClientId()));
        MvcResult cookieRefresh = perform(post(adminPath() + "/refresh")
                .cookie(cookie(adminClientId(), cookieValue))
                .header(HttpHeaders.ORIGIN, origin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deviceId\":\"other-device-123\"}"));
        assertEquals(HTTP_OK, cookieRefresh.getResponse().getStatus());
    }

    @Test
    public void shouldRejectAccessAfterLogoutEvenWithinSkew() throws Exception {
        MvcResult login = login(adminClientId(), adminAccount(), null);
        String access = accessToken(login);
        String cookieValue = cookieValue(login, cookieName(adminClientId()));

        MvcResult logout = perform(post(adminPath() + "/logout")
                .cookie(cookie(adminClientId(), cookieValue))
                .header(HttpHeaders.ORIGIN, origin()));
        assertEquals(HTTP_OK, logout.getResponse().getStatus());

        MvcResult after = getWithBearer(adminPath() + "/sessions", access);
        assertEquals(HTTP_UNAUTHORIZED, after.getResponse().getStatus());
        assertEquals(40110, businessCode(after));
        assertEquals(40110, businessCode(getWithBearer(adminPath() + "/sessions", access)));
    }

    @Test
    public void shouldRejectOtherDeviceAfterLogoutAll() throws Exception {
        String accessA = accessToken(login(appClientId(), appAccount(), newDeviceId("app")));
        String accessB = accessToken(login(appClientId(), appAccount(), newDeviceId("app")));

        MvcResult logoutAll = postBearer(appPath() + "/logout-all", accessA);
        assertEquals(HTTP_OK, logoutAll.getResponse().getStatus());

        MvcResult after = getWithBearer(appPath() + "/sessions", accessB);
        assertEquals(HTTP_UNAUTHORIZED, after.getResponse().getStatus());
        assertTrue(businessCode(after) == 40101 || businessCode(after) == 40110);
    }

    @Test
    public void shouldRevokeOldTokensAfterCredentialChanged() throws Exception {
        String deviceA = newDeviceId("app");
        String deviceB = newDeviceId("app");
        MvcResult loginA = login(appClientId(), appAccount(), deviceA);
        String accessA = accessToken(loginA);
        String refreshA = refreshToken(loginA);
        String refreshB = refreshToken(login(appClientId(), appAccount(), deviceB));

        String sidA = accessTokenDecoder.decode(accessA).getClaimAsString("sid");
        String newAccess = sessionService.onCredentialChanged(appAccount().userId(), sidA);
        assertNotNull(newAccess);

        assertEquals(HTTP_UNAUTHORIZED, getWithBearer(appPath() + "/sessions", accessA)
                .getResponse().getStatus());
        assertEquals(HTTP_OK, getWithBearer(appPath() + "/sessions", newAccess)
                .getResponse().getStatus());
        assertEquals(HTTP_OK, refresh(appClientId(), refreshA, deviceA).getResponse().getStatus());
        assertEquals(HTTP_UNAUTHORIZED, refresh(appClientId(), refreshB, deviceB)
                .getResponse().getStatus());
    }

    @Test
    public void shouldRequireCaptchaAfterFailures() throws Exception {
        Assumptions.assumeTrue(authProperties.getCaptcha().isEnabled(), "未启用滑块");
        TestAccount admin = adminAccount();
        int threshold = captchaThreshold();
        for (int i = 0; i < threshold; i++) {
            MvcResult failed = postJson(adminPath() + "/login", loginBody(admin, "bad", null));
            assertEquals(HTTP_UNAUTHORIZED, failed.getResponse().getStatus());
            if (i == threshold - 1) {
                assertTrue(json(failed).path("data").path("captchaRequired").asBoolean());
            }
        }
        MvcResult noTicket = postJson(adminPath() + "/login", loginBody(admin, admin.password(), null));
        assertEquals(HTTP_PRECONDITION, noTicket.getResponse().getStatus());
        assertEquals(40112, businessCode(noTicket));

        String ticket = insertCaptchaTicket(adminClientId());
        Map<String, Object> withTicket = loginBody(admin, admin.password(), null);
        withTicket.put("captchaTicket", ticket);
        assertEquals(HTTP_OK, postJson(adminPath() + "/login", withTicket).getResponse().getStatus());
    }

    @Test
    public void shouldRejectMockLoginInProd() {
        AuthProperties properties = minimalProperties();
        properties.getWechat().setMockEnabled(true);
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> new AuthPropertiesValidator(properties, environment).validate());
        assertTrue(exception.getMessage().contains("Mock"));
    }

    @Test
    public void shouldAuditLoginWithMaskedAccount() throws Exception {
        String access = accessToken(login(adminClientId(), adminAccount(), null));
        List<Map<String, Object>> rows = awaitAudit("LOGIN_SUCCESS", adminAccount().userId());
        assertFalse(rows.isEmpty(), "审计应异步落库");
        Map<String, Object> row = rows.get(0);
        String mask = String.valueOf(row.get("account_mask"));
        assertFalse(mask.contains(adminAccount().username()));
        assertFalse(String.valueOf(row).contains(access));
    }

    @Test
    public void shouldAcceptOldKidDuringRotationAndRejectAfterRemoval() {
        AuthProperties oldProperties = minimalProperties();
        AccessTokenIssuer oldIssuer = new AccessTokenIssuer(oldProperties, Clock.systemUTC());
        String token = oldIssuer.issue(1L, "admin", "family-1", 0L);

        AuthProperties rotating = minimalProperties();
        rotating.setKeyId("k2");
        rotating.setSecret(SECRET_NEW);
        rotating.setPreviousKeyId("k1");
        rotating.setPreviousSecret(SECRET_OLD);
        AccessTokenDecoder decoder = new AccessTokenDecoder(rotating, new ObjectMapper(), Clock.systemUTC());
        assertEquals("1", decoder.decode(token).getSubject());

        AuthProperties afterRotation = minimalProperties();
        afterRotation.setKeyId("k2");
        afterRotation.setSecret(SECRET_NEW);
        AccessTokenDecoder strict = new AccessTokenDecoder(afterRotation, new ObjectMapper(),
                Clock.systemUTC());
        assertThrows(JwtException.class, () -> strict.decode(token));
    }

    @Test
    public void shouldReturn503WhenRedisUnavailable() throws Exception {
        AuthStateService stateService = mock(AuthStateService.class);
        when(stateService.loadRequestState(anyString(), anyLong(), anyString()))
                .thenThrow(new RedisConnectionFailureException("down"));

        AuthStateFilter filter = new AuthStateFilter(stateService, authProperties,
                new AuthRequestResolver(authProperties), new AuthResponseWriter(objectMapper), null);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", adminPath() + "/sessions");
        MockHttpServletResponse response = new MockHttpServletResponse();
        SecurityContextHolder.getContext().setAuthentication(new AuthAuthenticationToken(
                new AuthPrincipal(adminAccount().userId(), null, adminClientId(), "family-1", 0L), null,
                List.of(new SimpleGrantedAuthority("ROLE_CLIENT_ADMIN"))));

        filter.doFilter(request, response, (servletRequest, servletResponse) -> {
        });

        assertEquals(503, response.getStatus());
        assertTrue(response.getContentAsString().contains("50301"));
    }

    @Test
    public void shouldRejectSecondUseOfWechatPhoneCode() throws Exception {
        Assumptions.assumeTrue(wechatPhoneEnabled(), "app 端未启用 wechat_phone");
        Map<String, Object> body = new HashMap<>();
        body.put("grantType", "wechat_phone");
        body.put("phoneCode", wechatPhoneCode());
        body.put("deviceId", newDeviceId("wx"));
        assertEquals(HTTP_OK, postJson(appPath() + "/login", body).getResponse().getStatus());

        MvcResult second = postJson(appPath() + "/login", body);
        assertEquals(HTTP_UNAUTHORIZED, second.getResponse().getStatus());
        assertEquals(40106, businessCode(second));
    }

    @Test
    public void shouldKeepAbsoluteExpiryAndRejectAfterIt() throws Exception {
        String device = newDeviceId("app");
        String refresh = refreshToken(login(appClientId(), appAccount(), device));
        String current = refreshToken(refresh(appClientId(), refresh, device));

        Timestamp oldAbsolute = jdbcTemplate.queryForObject(
                "SELECT absolute_expires_at FROM auth_refresh_token WHERE token_hash = ?",
                Timestamp.class, RefreshTokenGenerator.hash(refresh));
        Timestamp newAbsolute = jdbcTemplate.queryForObject(
                "SELECT absolute_expires_at FROM auth_refresh_token WHERE token_hash = ?",
                Timestamp.class, RefreshTokenGenerator.hash(current));
        assertEquals(oldAbsolute, newAbsolute);

        jdbcTemplate.update("UPDATE auth_refresh_token SET absolute_expires_at = NOW() - INTERVAL 1 DAY "
                + "WHERE token_hash = ?", RefreshTokenGenerator.hash(current));
        MvcResult expired = refresh(appClientId(), current, device);
        assertEquals(HTTP_UNAUTHORIZED, expired.getResponse().getStatus());
        assertEquals(40107, businessCode(expired));
    }

    @Test
    public void shouldRejectCrossClientRefreshWithoutRevokingFamily() throws Exception {
        Assumptions.assumeTrue(hasClient(merchantClientId()), "未配置 merchant 端");
        Assumptions.assumeTrue(client(merchantClientId()).getTransport() == TransportType.BODY,
                "merchant 端不是 body 模式");
        String device = newDeviceId("app");
        String refresh = refreshToken(login(appClientId(), appAccount(), device));
        MvcResult cross = postJson(merchantPath() + "/refresh",
                Map.of("refreshToken", refresh, "deviceId", device));
        assertEquals(HTTP_UNAUTHORIZED, cross.getResponse().getStatus());
        assertEquals(40103, businessCode(cross));
        assertEquals(HTTP_OK, refresh(appClientId(), refresh, device).getResponse().getStatus());
    }

    @Test
    public void shouldLogoutWithRefreshWhenAccessMissingAndClearCookie() throws Exception {
        MvcResult login = login(adminClientId(), adminAccount(), null);
        String cookieValue = cookieValue(login, cookieName(adminClientId()));

        MvcResult logout = perform(post(adminPath() + "/logout")
                .cookie(cookie(adminClientId(), cookieValue))
                .header(HttpHeaders.ORIGIN, origin()));
        assertEquals(HTTP_OK, logout.getResponse().getStatus());
        String cleared = cookieHeader(logout, cookieName(adminClientId()));
        assertNotNull(cleared);
        assertTrue(cleared.contains("Max-Age=0"));

        MvcResult refresh = perform(post(adminPath() + "/refresh")
                .cookie(cookie(adminClientId(), cookieValue))
                .header(HttpHeaders.ORIGIN, origin()));
        assertEquals(HTTP_UNAUTHORIZED, refresh.getResponse().getStatus());
        assertEquals(40107, businessCode(refresh));
    }

    @Test
    public void shouldWhitelistPasswordChangeForMustChangeUser() throws Exception {
        String access = accessToken(login(adminClientId(), mustChangeAccount(), null));
        MvcResult blocked = getWithBearer(mustChangeBlockedPath(), access);
        assertEquals(HTTP_FORBIDDEN, blocked.getResponse().getStatus());
        assertEquals(40302, businessCode(blocked));

        MvcResult allowed = getWithBearer(mustChangeAllowedPath(), access);
        assertEquals(HTTP_OK, allowed.getResponse().getStatus());
    }

    @Test
    public void shouldEvictOldestSessionWhenLimitReached() throws Exception {
        String firstAccess = null;
        int total = Math.max(maxSessions(), 1) + 1;
        for (int i = 1; i <= total; i++) {
            MvcResult login = login(appClientId(), appAccount(), newDeviceId("limit" + i));
            if (i == 1) {
                firstAccess = accessToken(login);
            }
        }
        MvcResult oldest = getWithBearer(appPath() + "/sessions", firstAccess);
        assertEquals(HTTP_UNAUTHORIZED, oldest.getResponse().getStatus());
        assertEquals(40110, businessCode(oldest));
    }

    @Test
    public void shouldRequireCaptchaIndependentOfDeviceId() throws Exception {
        Assumptions.assumeTrue(authProperties.getCaptcha().isEnabled(), "未启用滑块");
        TestAccount app = appAccount();
        int threshold = captchaThreshold();
        for (int i = 0; i < threshold; i++) {
            MvcResult failed = postJson(appPath() + "/login",
                    loginBody(app, "bad", newDeviceId("dev" + i)));
            assertEquals(HTTP_UNAUTHORIZED, failed.getResponse().getStatus());
            if (i == threshold - 1) {
                assertTrue(json(failed).path("data").path("captchaRequired").asBoolean());
            }
        }
        MvcResult fourth = postJson(appPath() + "/login",
                loginBody(app, app.password(), newDeviceId("other")));
        assertEquals(HTTP_PRECONDITION, fourth.getResponse().getStatus());
        assertEquals(40112, businessCode(fourth));
    }

    // ---------------------------------------------------------------------
    // 业务可用的辅助方法
    // ---------------------------------------------------------------------

    protected MvcResult login(String clientId, TestAccount account, String deviceId) {
        MvcResult result = postJson(clientPath(clientId) + "/login",
                loginBody(account, account.password(), deviceId));
        assertEquals(HTTP_OK, result.getResponse().getStatus(), responseText(result));
        return result;
    }

    protected MvcResult refresh(String clientId, String refreshToken, String deviceId) {
        return postJson(clientPath(clientId) + "/refresh",
                Map.of("refreshToken", refreshToken, "deviceId", deviceId));
    }

    protected MvcResult postJson(String path, Map<String, Object> body) {
        return perform(post(path).contentType(MediaType.APPLICATION_JSON).content(toJson(body)));
    }

    protected MvcResult postJson(String path, String json) {
        return perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    protected MvcResult postBearer(String path, String accessToken) {
        return perform(post(path).header(AUTHORIZATION, bearer(accessToken)));
    }

    protected MvcResult getWithBearer(String path, String accessToken) {
        return perform(get(path).header(AUTHORIZATION, bearer(accessToken)));
    }

    protected MvcResult perform(MockHttpServletRequestBuilder builder) {
        try {
            return mockMvc.perform(builder).andReturn();
        } catch (Exception ex) {
            throw new IllegalStateException("请求执行失败", ex);
        }
    }

    protected Map<String, Object> loginBody(TestAccount account, String password, String deviceId) {
        return loginBody(account.username(), password, deviceId);
    }

    protected Map<String, Object> loginBody(String username, String password, String deviceId) {
        Map<String, Object> body = new HashMap<>();
        body.put("grantType", "password");
        body.put("username", username);
        body.put("password", password);
        if (deviceId != null) {
            body.put("deviceId", deviceId);
        }
        return body;
    }

    protected String insertCaptchaTicket(String clientId) {
        String ticket = "ct_" + UUID.randomUUID().toString().replace("-", "");
        String payload = "{\"clientId\":\"" + clientId + "\",\"expireAt\":"
                + (System.currentTimeMillis() + 120_000L) + "}";
        redisTemplate.opsForValue().set(AuthRedisKeys.captchaTicket(ticket), payload, Duration.ofMinutes(2));
        return ticket;
    }

    protected String expiredAccessToken(String realAccess, String clientId, Long userId) {
        Jwt jwt = accessTokenDecoder.decode(realAccess);
        String sid = jwt.getClaimAsString("sid");
        Number version = jwt.getClaim("ver");
        Clock past = Clock.fixed(Instant.now().minus(2, ChronoUnit.HOURS), ZoneOffset.UTC);
        return new AccessTokenIssuer(authProperties, past)
                .issue(userId, clientId, sid, version == null ? 0L : version.longValue());
    }

    protected String newDeviceId(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    protected String clientPath(String clientId) {
        return client(clientId).getPath();
    }

    protected String adminPath() {
        return clientPath(adminClientId());
    }

    protected String appPath() {
        return clientPath(appClientId());
    }

    protected String merchantPath() {
        return clientPath(merchantClientId());
    }

    protected String adminRoot() {
        return AuthPathUtils.clientRoot(adminPath());
    }

    protected ClientProperties client(String clientId) {
        ClientProperties client = authProperties.getClients().get(clientId);
        if (client == null) {
            throw new IllegalStateException("测试配置缺少 client " + clientId);
        }
        return client;
    }

    protected boolean hasClient(String clientId) {
        return authProperties.getClients().containsKey(clientId);
    }

    protected String cookieName(String clientId) {
        return "__Secure-co_rt_" + clientId;
    }

    protected int maxSessions() {
        return authProperties.getMaxSessionsPerClient();
    }

    protected int captchaThreshold() {
        return authProperties.getCaptcha().getRequiredAfterFailures();
    }

    protected boolean wechatPhoneEnabled() {
        ClientProperties app = authProperties.getClients().get(appClientId());
        return app != null && app.getGrants().contains(GrantType.WECHAT_PHONE);
    }

    protected JsonNode json(MvcResult result) {
        try {
            return objectMapper.readTree(result.getResponse().getContentAsByteArray());
        } catch (Exception ex) {
            throw new IllegalStateException("响应体解析失败", ex);
        }
    }

    protected int businessCode(MvcResult result) {
        return json(result).path("code").asInt(-1);
    }

    protected String accessToken(MvcResult result) {
        return json(result).path("data").path("accessToken").asText();
    }

    protected String refreshToken(MvcResult result) {
        return json(result).path("data").path("refreshToken").asText();
    }

    protected String bearer(String accessToken) {
        return BEARER_PREFIX + accessToken;
    }

    protected String cookieHeader(MvcResult result, String name) {
        for (String header : result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) {
            if (header.startsWith(name + "=")) {
                return header;
            }
        }
        return null;
    }

    protected String cookieValue(MvcResult result, String name) {
        String header = cookieHeader(result, name);
        if (header == null) {
            return null;
        }
        int start = header.indexOf('=') + 1;
        int end = header.indexOf(';');
        return end < 0 ? header.substring(start) : header.substring(start, end);
    }

    protected Cookie cookie(String clientId, String value) {
        Cookie cookie = new Cookie(cookieName(clientId), value);
        cookie.setPath("/");
        return cookie;
    }

    protected String responseText(MvcResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    protected void assertCookieAttributes(MvcResult result, String clientId) {
        String setCookie = cookieHeader(result, cookieName(clientId));
        assertNotNull(setCookie);
        assertTrue(setCookie.contains("HttpOnly"));
        assertTrue(setCookie.contains("Secure"));
        assertTrue(setCookie.contains("SameSite=" + authProperties.getCookie().getSameSite()));
        assertTrue(setCookie.contains("Path=" + client(clientId).getPath()));
    }

    protected String tamper(String token) {
        int signatureStart = token.lastIndexOf('.') + 1;
        char original = token.charAt(signatureStart);
        char replacement = original == 'A' ? 'B' : 'A';
        return token.substring(0, signatureStart) + replacement + token.substring(signatureStart + 1);
    }

    protected List<Map<String, Object>> awaitAudit(String eventType, Long userId) throws InterruptedException {
        for (int i = 0; i < 40; i++) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT * FROM auth_audit_log WHERE event_type = ? AND user_id = ? "
                            + "ORDER BY create_time DESC", eventType, userId);
            if (!rows.isEmpty()) {
                return rows;
            }
            Thread.sleep(50L);
        }
        return List.of();
    }

    protected AuthProperties minimalProperties() {
        AuthProperties properties = new AuthProperties();
        properties.setIssuer("auth-test");
        properties.setKeyId("k1");
        properties.setSecret(SECRET_OLD);
        ClientProperties client = new ClientProperties();
        client.setPath("/api/admin/auth");
        client.setAudience("admin");
        client.setGrants(List.of(GrantType.PASSWORD));
        Map<String, ClientProperties> clients = new LinkedHashMap<>();
        clients.put("admin", client);
        properties.setClients(clients);
        properties.getMustChangePasswordWhitelist().add("/api/admin/auth/**");
        return properties;
    }

    private String toJson(Map<String, Object> body) {
        try {
            return objectMapper.writeValueAsString(body);
        } catch (Exception ex) {
            throw new IllegalStateException("请求体序列化失败", ex);
        }
    }

    /**
     * 测试账号。
     *
     * @param username 用户名
     * @param password 密码
     * @param userId   用户 ID
     */
    public record TestAccount(String username, String password, Long userId) {
    }
}
