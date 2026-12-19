package com.example.auth.core.session;

import java.time.Duration;
import java.util.Locale;

import com.example.auth.core.audit.AuthAuditService;
import com.example.auth.core.audit.AuthEvent;
import com.example.auth.core.audit.AuthEventType;
import com.example.auth.core.audit.AuthResult;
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
import com.example.auth.core.util.AuthMaskUtils;
import com.example.auth.core.util.AuthRedisKeys;
import com.example.auth.core.util.HashUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 登录编排：限流、滑块票据、微信换号、身份加载、建会话、审计。
 */
@Slf4j
@RequiredArgsConstructor
public class AuthLoginService {

    private static final Duration WECHAT_CODE_TTL = Duration.ofMinutes(5);
    private static final long WECHAT_RATE_RETRY_SECONDS = 3600L;

    private final AuthProperties properties;

    private final PrincipalLoader principalLoader;

    private final AuthStateProvider authStateProvider;

    private final AuthStateService authStateService;

    private final SessionService sessionService;

    private final AuthAttemptLimiter limiter;

    private final CaptchaTicketService captchaTicketService;

    private final AuthAuditService auditService;

    private final StringRedisTemplate redisTemplate;

    private final ObjectProvider<WeChatAuthClient> weChatClientProvider;

    /**
     * 执行登录。
     *
     * @param data     请求数据
     * @param clientId 端标识
     * @param ip       来源 IP
     * @param ua       User-Agent
     * @return 登录结果
     */
    public LoginResult login(LoginRequestData data, String clientId, String ip, String ua) {
        ClientProperties client = properties.getClients().get(clientId);
        if (client == null) {
            throw AuthException.clientMismatch();
        }
        GrantType grant = parseGrant(data.grantType());
        if (grant == null || !client.getGrants().contains(grant)) {
            throw AuthException.unsupportedGrant();
        }
        String account = data.username() == null || data.username().isBlank() ? null : data.username();
        AuthAttemptLimiter.AttemptDecision decision = limiter.check(clientId, account, ip);
        if (decision.blocked()) {
            auditBlocked(clientId, account, ip, ua);
            throw AuthException.rateLimited(decision.retryAfter());
        }
        if (properties.getCaptcha().isEnabled() && decision.captchaRequired()) {
            auditService.publish(AuthEvent.builder()
                    .eventType(AuthEventType.CAPTCHA_REQUIRED)
                    .result(AuthResult.SUCCESS)
                    .clientId(clientId)
                    .accountMask(AuthMaskUtils.maskAccount(account))
                    .ip(ip)
                    .userAgent(ua)
                    .build());
            captchaTicketService.consume(data.captchaTicket(), clientId);
        }

        LoginCommand command = null;
        try {
            command = buildCommand(data, grant, clientId, client.getWechatApp(), ip, ua);
            AuthPrincipal principal = principalLoader.load(command);
            if (principal == null || principal.userId() == null) {
                throw AuthException.loginFailed();
            }
            LoginResult result = establishSession(principal, clientId, data.deviceId(), ip, ua,
                    AuthMaskUtils.maskAccount(accountMaskValue(command, account)));
            limiter.onSuccess(clientId, account);
            return result;
        } catch (AuthException ex) {
            handleFailure(ex, clientId, account, ip, ua);
            throw ex;
        }
    }

    /**
     * 已完成外部认证后的登录，不写账号标识；需要审计归因时使用带 account 的重载。
     *
     * @param principal 已认证主体，userId 必填
     * @param clientId  端标识
     * @param deviceId  设备标识，cookie 模式传 null
     * @param ip        来源 IP
     * @param userAgent UA
     * @return 登录结果
     */
    public LoginResult loginVerified(AuthPrincipal principal, String clientId, String deviceId,
                                     String ip, String userAgent) {
        return loginVerified(principal, clientId, deviceId, ip, userAgent, null);
    }

    /**
     * 已完成外部认证后的登录：校验账号状态、建会话并写审计。
     *
     * <p>不做限流与滑块校验，也不校验 clients[].grants；调用方必须自行完成凭证校验、
     * 防重放与端授权。仅用于扫码、SSO 等 starter 未内置 grant 的受控流程。</p>
     *
     * @param principal 已认证主体，userId 必填
     * @param clientId  端标识
     * @param deviceId  设备标识，cookie 模式传 null
     * @param ip        来源 IP
     * @param userAgent UA
     * @param account   账号标识，用于审计脱敏，可为 null
     * @return 登录结果
     */
    public LoginResult loginVerified(AuthPrincipal principal, String clientId, String deviceId,
                                     String ip, String userAgent, String account) {
        if (principal == null || principal.userId() == null) {
            throw AuthException.loginFailed();
        }
        if (clientId == null || !properties.getClients().containsKey(clientId)) {
            throw AuthException.clientMismatch();
        }
        if (principal.clientId() != null && !principal.clientId().equals(clientId)) {
            throw AuthException.clientMismatch();
        }
        return establishSession(principal, clientId, deviceId, ip, userAgent,
                AuthMaskUtils.maskAccount(account));
    }

    private LoginResult establishSession(AuthPrincipal principal, String clientId, String deviceId,
                                         String ip, String userAgent, String accountMask) {
        AuthState state = authStateProvider.load(clientId, principal.userId());
        if (state == null || !state.enabled()) {
            throw AuthException.accountDisabled();
        }
        authStateService.ensureState(principal.userId(), state);
        AuthTokens tokens = sessionService.login(principal.userId(), clientId, deviceId, ip, userAgent);
        auditService.publish(AuthEvent.builder()
                .eventType(AuthEventType.LOGIN_SUCCESS)
                .result(AuthResult.SUCCESS)
                .clientId(clientId)
                .userId(principal.userId())
                .accountMask(accountMask)
                .ip(ip)
                .userAgent(userAgent)
                .deviceId(deviceId)
                .build());
        return new LoginResult(tokens, principal.userId(), principal.displayName(), clientId);
    }

    private LoginCommand buildCommand(LoginRequestData data, GrantType grant, String clientId, String wechatApp,
                                      String ip, String ua) {
        LoginCommand.LoginCommandBuilder builder = LoginCommand.builder()
                .grantType(grant)
                .clientId(clientId)
                .username(data.username())
                .password(data.password())
                .smsCode(data.smsCode())
                .phoneCode(data.phoneCode())
                .wxCode(data.wxCode())
                .deviceId(data.deviceId())
                .ip(ip)
                .userAgent(ua);
        switch (grant) {
            case PASSWORD -> {
                requireText(data.username(), "username");
                requireText(data.password(), "password");
            }
            case SMS -> {
                requireText(data.username(), "username");
                requireText(data.smsCode(), "smsCode");
            }
            case WECHAT_PHONE -> {
                if (!limiter.allowWechatPhone(ip)) {
                    throw AuthException.rateLimited(WECHAT_RATE_RETRY_SECONDS);
                }
                consumeWechatCode(data.phoneCode(), true);
                String phone = requireWeChatClient().getPhoneNumber(data.phoneCode(), wechatApp);
                if (phone == null || phone.isBlank()) {
                    throw AuthException.wechatCodeInvalid();
                }
                builder.verifiedPhone(phone);
            }
            case WECHAT_OPENID -> {
                consumeWechatCode(data.wxCode(), false);
                String openid = requireWeChatClient().getOpenid(data.wxCode(), wechatApp);
                if (openid == null || openid.isBlank()) {
                    throw AuthException.wechatCodeInvalid();
                }
                builder.verifiedOpenid(openid);
            }
            case PASSWORD_WECHAT_BIND -> {
                requireText(data.username(), "username");
                requireText(data.password(), "password");
                consumeWechatCode(data.wxCode(), false);
                String openid = requireWeChatClient().getOpenid(data.wxCode(), wechatApp);
                if (openid == null || openid.isBlank()) {
                    throw AuthException.wechatCodeInvalid();
                }
                builder.verifiedOpenid(openid);
            }
            default -> {
            }
        }
        return builder.build();
    }

    private void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new AuthException(AuthErrorCode.PARAM_INVALID, field + " 不能为空");
        }
    }

    private void consumeWechatCode(String code, boolean phone) {
        if (code == null || code.isBlank()) {
            throw AuthException.wechatCodeInvalid();
        }
        // Mock 模式下 code 由开发者工具固定返回，不做一次性消费
        if (properties.getWechat().isMockEnabled()) {
            return;
        }
        String key = phone ? AuthRedisKeys.wechatPhoneCode(HashUtils.sha256(code))
                : AuthRedisKeys.wechatLoginCode(HashUtils.sha256(code));
        Boolean absent = redisTemplate.opsForValue().setIfAbsent(key, "1", WECHAT_CODE_TTL);
        if (!Boolean.TRUE.equals(absent)) {
            throw AuthException.wechatCodeInvalid();
        }
    }

    private WeChatAuthClient requireWeChatClient() {
        WeChatAuthClient client = weChatClientProvider.getIfAvailable();
        if (client == null) {
            throw AuthException.unsupportedGrant();
        }
        return client;
    }

    private void handleFailure(AuthException ex, String clientId, String account, String ip, String ua) {
        if (ex.getErrorCode() == AuthErrorCode.RATE_LIMITED) {
            return;
        }
        if (ex.getErrorCode() == AuthErrorCode.LOGIN_FAILED
                || ex.getErrorCode() == AuthErrorCode.WECHAT_CODE_INVALID) {
            AuthAttemptLimiter.FailureOutcome outcome = limiter.onFailure(clientId, account, ip);
            if (outcome.blocked()) {
                auditBlocked(clientId, account, ip, ua);
                throw AuthException.rateLimited(outcome.retryAfter());
            }
            if (properties.getCaptcha().isEnabled() && outcome.captchaRequired()) {
                ex.withData("captchaRequired", true);
            }
        }
        auditService.publish(AuthEvent.builder()
                .eventType(AuthEventType.LOGIN_FAIL)
                .result(AuthResult.FAIL)
                .reasonCode(ex.getErrorCode().name())
                .clientId(clientId)
                .accountMask(AuthMaskUtils.maskAccount(account))
                .ip(ip)
                .userAgent(ua)
                .build());
    }

    private void auditBlocked(String clientId, String account, String ip, String ua) {
        auditService.publish(AuthEvent.builder()
                .eventType(AuthEventType.LOGIN_BLOCKED)
                .result(AuthResult.FAIL)
                .reasonCode(AuthErrorCode.RATE_LIMITED.name())
                .clientId(clientId)
                .accountMask(AuthMaskUtils.maskAccount(account))
                .ip(ip)
                .userAgent(ua)
                .build());
    }

    private String accountMaskValue(LoginCommand command, String account) {
        return command.verifiedPhone() == null ? account : command.verifiedPhone();
    }

    private GrantType parseGrant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return GrantType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
