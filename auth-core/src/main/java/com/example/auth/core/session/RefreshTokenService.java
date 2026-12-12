package com.example.auth.core.session;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.example.auth.core.audit.AuthAuditService;
import com.example.auth.core.audit.AuthEvent;
import com.example.auth.core.audit.AuthEventType;
import com.example.auth.core.audit.AuthResult;
import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.ClientProperties;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.model.AuthState;
import com.example.auth.core.model.AuthTokens;
import com.example.auth.core.ratelimit.AuthAttemptLimiter;
import com.example.auth.core.token.AccessTokenIssuer;
import com.example.auth.core.util.AuthRedisKeys;
import com.example.auth.core.util.DeviceNameUtils;
import com.example.auth.core.util.SnowflakeIdGenerator;
import com.example.auth.core.util.TransactionUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * 刷新令牌：签发、轮换、宽限、重放检测。
 */
@Slf4j
@RequiredArgsConstructor
public class RefreshTokenService {

    private static final String REASON_REUSE = "REUSE";
    private static final String REASON_ACCOUNT_DISABLE = "ACCOUNT_DISABLE";
    private static final long RATE_LIMIT_RETRY_SECONDS = 3600L;

    private final RefreshTokenRepository repository;

    private final AccessTokenIssuer accessTokenIssuer;

    private final AuthStateService authStateService;

    private final AuthAttemptLimiter limiter;

    private final StringRedisTemplate redisTemplate;

    private final ObjectMapper objectMapper;

    private final AuthProperties properties;

    private final AuthAuditService auditService;

    private final RefreshTokenGenerator tokenGenerator;

    private final SnowflakeIdGenerator idGenerator;
    private final Clock clock;

    /**
     * 创建新会话。
     *
     * @param userId     用户 ID
     * @param clientId   端标识
     * @param deviceId   设备标识，可为空
     * @param ip         来源 IP
     * @param userAgent  UA
     * @return token 对
     */
    @Transactional
    public AuthTokens createSession(Long userId, String clientId, String deviceId, String ip, String userAgent) {
        ClientProperties client = requireClient(clientId);
        long version = authStateService.getVersion(userId);
        String familyId = UUID.randomUUID().toString();
        String refreshToken = tokenGenerator.generate();
        String refreshHash = RefreshTokenGenerator.hash(refreshToken);
        Instant now = clock.instant();
        Instant absolute = now.plus(client.getRefreshAbsoluteTtl());
        Instant idle = min(now.plus(client.getRefreshIdleTtl()), absolute);
        String actualDeviceId = deviceId == null || deviceId.isBlank()
                ? UUID.randomUUID().toString()
                : deviceId;
        repository.insert(new RefreshRow(idGenerator.nextId(), refreshHash, familyId, userId, clientId,
                actualDeviceId, DeviceNameUtils.parse(userAgent), ip, userAgent, now, idle, absolute,
                null, null, null, null));
        String accessToken = accessTokenIssuer.issue(userId, clientId, familyId, version);
        return new AuthTokens(accessToken, refreshToken, accessTokenIssuer.expiresInSeconds(clientId));
    }

    /**
     * 刷新并轮换。业务异常不回滚撤销动作。
     *
     * @param presented 旧 refresh token
     * @param clientId  端标识
     * @param deviceId  设备标识，cookie 模式传 null
     * @param ip        来源 IP
     * @param userAgent UA
     * @return 新 token 对
     */
    @Transactional(noRollbackFor = AuthException.class)
    public AuthTokens refresh(String presented, String clientId, String deviceId, String ip, String userAgent) {
        if (presented == null || presented.isBlank()) {
            throw AuthException.invalidRefresh();
        }
        ClientProperties client = requireClient(clientId);
        String hash = RefreshTokenGenerator.hash(presented);
        RefreshRow row = repository.selectForUpdate(hash);
        if (row == null || row.revokedAt() != null) {
            throw AuthException.invalidRefresh();
        }
        if (!row.clientId().equals(clientId)) {
            throw AuthException.clientMismatch();
        }
        Instant now = clock.instant();
        if (now.isAfter(row.absoluteExpiresAt()) || now.isAfter(row.idleExpiresAt())) {
            throw AuthException.invalidRefresh();
        }
        if (!limiter.allowRefresh(row.familyId())) {
            throw AuthException.rateLimited(RATE_LIMIT_RETRY_SECONDS);
        }

        String presentedDevice = deviceId == null || deviceId.isBlank() ? row.deviceId() : deviceId;
        if (row.usedAt() != null) {
            boolean withinGrace = !now.isAfter(row.usedAt().plus(properties.getRefreshGrace()));
            if (withinGrace && row.deviceId().equals(presentedDevice)) {
                AuthTokens cached = readGrace(hash);
                if (cached != null) {
                    return cached;
                }
                throw AuthException.refreshRetry();
            }
            revokeAndDeny(row.familyId(), REASON_REUSE);
            auditService.publish(AuthEvent.builder()
                    .eventType(AuthEventType.REFRESH_REUSE)
                    .result(AuthResult.FAIL)
                    .reasonCode(REASON_REUSE)
                    .clientId(clientId)
                    .userId(row.userId())
                    .ip(ip)
                    .userAgent(userAgent)
                    .deviceId(presentedDevice)
                    .familyId(row.familyId())
                    .build());
            throw AuthException.sessionRevoked();
        }

        AuthState state = authStateService.getState(row.clientId(), row.userId());
        if (!state.enabled()) {
            revokeAndDeny(row.familyId(), REASON_ACCOUNT_DISABLE);
            throw AuthException.accountDisabled();
        }
        if (!repository.markUsed(hash, now)) {
            throw AuthException.refreshRetry();
        }

        long version = authStateService.getVersion(row.userId());
        String newRefresh = tokenGenerator.generate();
        String newHash = RefreshTokenGenerator.hash(newRefresh);
        Instant idle = min(now.plus(client.getRefreshIdleTtl()), row.absoluteExpiresAt());
        repository.insert(new RefreshRow(idGenerator.nextId(), newHash, row.familyId(), row.userId(), clientId,
                presentedDevice, row.deviceName(), ip, userAgent, now, idle, row.absoluteExpiresAt(),
                null, null, null, null));
        repository.markReplaced(hash, newHash);
        String accessToken = accessTokenIssuer.issue(row.userId(), clientId, row.familyId(), version);
        AuthTokens tokens = new AuthTokens(accessToken, newRefresh, accessTokenIssuer.expiresInSeconds(clientId));
        TransactionUtils.afterCommit(() -> writeGrace(hash, tokens));
        auditService.publish(AuthEvent.builder()
                .eventType(AuthEventType.REFRESH_SUCCESS)
                .result(AuthResult.SUCCESS)
                .clientId(clientId)
                .userId(row.userId())
                .ip(ip)
                .userAgent(userAgent)
                .deviceId(presentedDevice)
                .familyId(row.familyId())
                .build());
        return tokens;
    }

    private ClientProperties requireClient(String clientId) {
        ClientProperties client = properties.getClients().get(clientId);
        if (client == null) {
            throw AuthException.clientMismatch();
        }
        return client;
    }

    private void revokeAndDeny(String familyId, String reason) {
        repository.revokeFamily(familyId, reason, clock.instant());
        TransactionUtils.afterCommit(() -> authStateService.denySid(familyId));
    }

    private AuthTokens readGrace(String hash) {
        try {
            String json = redisTemplate.opsForValue().get(AuthRedisKeys.grace(hash));
            return json == null ? null : objectMapper.readValue(json, AuthTokens.class);
        } catch (RuntimeException | JsonProcessingException ex) {
            log.warn("读取刷新宽限缓存失败", ex);
            return null;
        }
    }

    private void writeGrace(String hash, AuthTokens tokens) {
        try {
            redisTemplate.opsForValue().set(AuthRedisKeys.grace(hash),
                    objectMapper.writeValueAsString(tokens), properties.getRefreshGrace());
        } catch (RuntimeException | JsonProcessingException ex) {
            log.warn("写入刷新宽限缓存失败", ex);
        }
    }

    private Instant min(Instant first, Instant second) {
        return first.isBefore(second) ? first : second;
    }
}
