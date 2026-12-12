package com.example.auth.core.session;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import com.example.auth.core.audit.AuthAuditService;
import com.example.auth.core.audit.AuthEvent;
import com.example.auth.core.audit.AuthEventType;
import com.example.auth.core.audit.AuthResult;
import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.ClientProperties;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.model.AuthTokens;
import com.example.auth.core.model.SessionView;
import com.example.auth.core.token.AccessTokenIssuer;
import com.example.auth.core.util.TransactionUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

/**
 * 会话生命周期：登录建会话、登出、全端登出、改密、踢会话。
 */
@RequiredArgsConstructor
public class SessionService {

    private static final String REASON_KICK = "KICK";
    private static final String REASON_LOGOUT = "LOGOUT";
    private static final String REASON_PASSWORD_CHANGE = "PASSWORD_CHANGE";

    private final RefreshTokenRepository repository;

    private final RefreshTokenService refreshTokenService;

    private final AuthStateService authStateService;

    private final AccessTokenIssuer accessTokenIssuer;

    private final AuthProperties properties;

    private final AuthAuditService auditService;

    private final Clock clock;

    /**
     * 登录建会话，超过单端上限时撤销最旧会话。
     *
     * @param userId    用户 ID
     * @param clientId  端标识
     * @param deviceId  设备标识
     * @param ip        来源 IP
     * @param userAgent UA
     * @return token 对
     */
    @Transactional(noRollbackFor = AuthException.class)
    public AuthTokens login(Long userId, String clientId, String deviceId, String ip, String userAgent) {
        Instant now = clock.instant();
        int maxSessions = properties.getMaxSessionsPerClient();
        while (repository.countActiveFamilies(userId, clientId, now) >= maxSessions) {
            String oldest = repository.findOldestActiveFamily(userId, clientId, now);
            if (oldest == null) {
                break;
            }
            repository.revokeFamily(oldest, REASON_KICK, now);
            TransactionUtils.afterCommit(() -> authStateService.denySid(oldest));
        }
        return refreshTokenService.createSession(userId, clientId, deviceId, ip, userAgent);
    }

    /**
     * 刷新并轮换 refresh token。
     *
     * @param presented 旧 refresh token
     * @param clientId  端标识
     * @param deviceId  设备标识，cookie 模式传 null
     * @param ip        来源 IP
     * @param userAgent UA
     * @return 新 token 对
     */
    public AuthTokens refresh(String presented, String clientId, String deviceId, String ip, String userAgent) {
        return refreshTokenService.refresh(presented, clientId, deviceId, ip, userAgent);
    }

    /**
     * 登出当前会话：优先 access 的 sid，缺失时回退 refresh。
     *
     * @param familyId     会话族，可为空
     * @param refreshToken refresh token，可为空
     * @param clientId     端标识
     * @param ip           来源 IP
     * @param userAgent    UA
     */
    @Transactional(noRollbackFor = AuthException.class)
    public void logout(String familyId, String refreshToken, String clientId, String ip, String userAgent) {
        RefreshRow row = null;
        String actualFamilyId = familyId;
        if (actualFamilyId == null && refreshToken != null && !refreshToken.isBlank()) {
            row = repository.findByHash(RefreshTokenGenerator.hash(refreshToken));
            if (row == null) {
                return;
            }
            if (!row.clientId().equals(clientId)) {
                throw AuthException.clientMismatch();
            }
            actualFamilyId = row.familyId();
        }
        if (actualFamilyId == null) {
            return;
        }
        if (row == null) {
            row = repository.findFamily(actualFamilyId);
        }
        Instant now = clock.instant();
        repository.revokeFamily(actualFamilyId, REASON_LOGOUT, now);
        String revokedFamilyId = actualFamilyId;
        TransactionUtils.afterCommit(() -> authStateService.denySid(revokedFamilyId));
        auditService.publish(AuthEvent.builder()
                .eventType(AuthEventType.LOGOUT)
                .result(AuthResult.SUCCESS)
                .clientId(clientId)
                .userId(row == null ? null : row.userId())
                .ip(ip)
                .userAgent(userAgent)
                .deviceId(row == null ? null : row.deviceId())
                .familyId(actualFamilyId)
                .build());
    }

    /**
     * 撤销该用户全部会话。
     *
     * @param userId    用户 ID
     * @param clientId  端标识
     * @param ip        来源 IP
     * @param userAgent UA
     */
    @Transactional(noRollbackFor = AuthException.class)
    public void logoutAll(Long userId, String clientId, String ip, String userAgent) {
        Instant now = clock.instant();
        List<String> families = repository.listActiveFamilyIds(userId, now);
        authStateService.incrementVersion(userId);
        repository.revokeAll(userId, REASON_LOGOUT, now);
        TransactionUtils.afterCommit(() -> authStateService.denySids(families));
        auditService.publish(AuthEvent.builder()
                .eventType(AuthEventType.LOGOUT_ALL)
                .result(AuthResult.SUCCESS)
                .clientId(clientId)
                .userId(userId)
                .ip(ip)
                .userAgent(userAgent)
                .build());
    }

    /**
     * 当前用户指定端的活跃会话列表。
     *
     * @param userId   用户 ID
     * @param clientId 端标识
     * @return 会话列表
     */
    public List<SessionView> sessions(Long userId, String clientId) {
        return repository.listActiveSessions(userId, clientId, clock.instant());
    }

    /**
     * 踢掉本人指定会话。
     *
     * @param userId   用户 ID
     * @param familyId 会话族
     */
    @Transactional(noRollbackFor = AuthException.class)
    public void kickSession(Long userId, String familyId) {
        boolean revoked = repository.revokeOne(userId, familyId, REASON_KICK, clock.instant());
        if (!revoked) {
            throw AuthException.forbidden();
        }
        TransactionUtils.afterCommit(() -> authStateService.denySid(familyId));
        auditService.publish(AuthEvent.builder()
                .eventType(AuthEventType.SESSION_REVOKE)
                .result(AuthResult.SUCCESS)
                .reasonCode(REASON_KICK)
                .userId(userId)
                .familyId(familyId)
                .build());
    }

    /**
     * 改密后：版本 +1，撤销除当前外的全部会话，清除强制改密标记，并为当前会话签发新 access。
     *
     * @param userId    用户 ID
     * @param currentSid 当前会话族
     * @return 新 access token；当前会话不存在时返回 null
     */
    @Transactional(noRollbackFor = AuthException.class)
    public String onCredentialChanged(Long userId, String currentSid) {
        Instant now = clock.instant();
        long version = authStateService.incrementVersion(userId);
        List<String> families = repository.listActiveFamilyIds(userId, now);
        if (currentSid == null || currentSid.isBlank()) {
            repository.revokeAll(userId, REASON_PASSWORD_CHANGE, now);
        } else {
            repository.revokeFamilyExcept(userId, currentSid, REASON_PASSWORD_CHANGE, now);
        }
        authStateService.clearMustChangePassword(userId);
        List<String> denied = families.stream()
                .filter(family -> !family.equals(currentSid))
                .toList();
        TransactionUtils.afterCommit(() -> authStateService.denySids(denied));
        auditService.publish(AuthEvent.builder()
                .eventType(AuthEventType.PASSWORD_CHANGE)
                .result(AuthResult.SUCCESS)
                .userId(userId)
                .familyId(currentSid)
                .build());
        if (currentSid == null || currentSid.isBlank()) {
            return null;
        }
        RefreshRow family = repository.findFamily(currentSid);
        if (family == null || !family.userId().equals(userId)) {
            return null;
        }
        return accessTokenIssuer.issue(userId, family.clientId(), currentSid, version);
    }

    /**
     * 停用或解绑账号：版本 +1，撤销全部会话。
     *
     * @param userId 用户 ID
     * @param reason 原因
     */
    @Transactional(noRollbackFor = AuthException.class)
    public void revokeUser(Long userId, String reason) {
        Instant now = clock.instant();
        List<String> families = repository.listActiveFamilyIds(userId, now);
        authStateService.incrementVersion(userId);
        repository.revokeAll(userId, reason, now);
        TransactionUtils.afterCommit(() -> authStateService.denySids(families));
        auditService.publish(AuthEvent.builder()
                .eventType(AuthEventType.ACCOUNT_DISABLE)
                .result(AuthResult.SUCCESS)
                .reasonCode(reason)
                .userId(userId)
                .build());
    }

    /**
     * 该端的 access token 有效期。
     *
     * @param clientId 端标识
     * @return 秒数
     */
    public int accessExpiresIn(String clientId) {
        ClientProperties client = properties.getClients().get(clientId);
        return client == null ? 0 : (int) client.getAccessTtl().getSeconds();
    }
}
