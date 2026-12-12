package com.example.auth.core.session;

import java.time.Duration;
import java.util.Collection;
import java.util.List;

import com.example.auth.core.model.AuthState;
import com.example.auth.core.spi.AuthStateProvider;
import com.example.auth.core.util.AuthRedisKeys;
import com.example.auth.core.util.TransactionUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 账号认证状态：版本、账号状态、单会话撤销，统一 60 秒缓存。
 */
@Slf4j
@RequiredArgsConstructor
public class AuthStateService {

    private static final Duration CACHE_TTL = Duration.ofSeconds(60);
    private static final Duration REVOKED_TTL = Duration.ofMinutes(35);

    private final JdbcTemplate jdbcTemplate;

    private final StringRedisTemplate redisTemplate;

    private final ObjectMapper objectMapper;

    private final AuthStateProvider authStateProvider;

    /**
     * 读取账号状态，未命中缓存时回业务 SPI。
     *
     * @param clientId 端标识，透传给业务 SPI
     * @param userId   用户 ID
     * @return 账号状态
     */
    public AuthState getState(String clientId, Long userId) {
        String key = AuthRedisKeys.state(userId);
        String cached = redisTemplate.opsForValue().get(key);
        if (cached != null) {
            return readState(cached);
        }
        AuthState state = authStateProvider.load(clientId, userId);
        AuthState actual = state == null ? AuthState.disabledState() : state;
        cacheState(key, actual);
        return actual;
    }

    /**
     * 读取认证版本。
     *
     * @param userId 用户 ID
     * @return 版本号
     */
    public long getVersion(Long userId) {
        String key = AuthRedisKeys.version(userId);
        String cached = redisTemplate.opsForValue().get(key);
        if (cached != null) {
            return Long.parseLong(cached);
        }
        long version = queryVersion(userId);
        redisTemplate.opsForValue().set(key, String.valueOf(version), CACHE_TTL);
        return version;
    }

    /**
     * 登录时同步账号状态并保证状态行存在。
     *
     * @param userId 用户 ID
     * @param state  业务返回的账号状态
     * @return 当前认证版本
     */
    public long ensureState(Long userId, AuthState state) {
        jdbcTemplate.update("""
                        INSERT INTO auth_user_state (user_id, auth_version, is_must_change_password)
                        VALUES (?, 0, ?)
                        ON DUPLICATE KEY UPDATE is_must_change_password = VALUES(is_must_change_password)
                        """,
                userId, state.mustChangePassword() ? 1 : 0);
        long version = queryVersion(userId);
        cacheState(AuthRedisKeys.state(userId), state);
        redisTemplate.opsForValue().set(AuthRedisKeys.version(userId), String.valueOf(version), CACHE_TTL);
        return version;
    }

    /**
     * 认证版本 +1，并清空状态缓存（事务提交后）。
     *
     * @param userId 用户 ID
     * @return 新版本
     */
    public long incrementVersion(Long userId) {
        jdbcTemplate.update("""
                        INSERT INTO auth_user_state (user_id, auth_version, is_must_change_password)
                        VALUES (?, 1, 0)
                        ON DUPLICATE KEY UPDATE auth_version = auth_version + 1
                        """,
                userId);
        long version = queryVersion(userId);
        TransactionUtils.afterCommit(() -> {
            redisTemplate.delete(AuthRedisKeys.version(userId));
            redisTemplate.delete(AuthRedisKeys.state(userId));
        });
        return version;
    }

    /**
     * 改密完成后清除强制改密标记。
     *
     * @param userId 用户 ID
     */
    public void clearMustChangePassword(Long userId) {
        jdbcTemplate.update("UPDATE auth_user_state SET is_must_change_password = 0 WHERE user_id = ?", userId);
        TransactionUtils.afterCommit(() -> redisTemplate.delete(AuthRedisKeys.state(userId)));
    }

    /**
     * 撤销单个会话的 access。
     *
     * @param familyId 会话族
     */
    public void denySid(String familyId) {
        if (familyId == null || familyId.isBlank()) {
            return;
        }
        redisTemplate.opsForValue().set(AuthRedisKeys.revokedSid(familyId), "1", REVOKED_TTL);
    }

    /**
     * 批量撤销会话的 access。
     *
     * @param familyIds 会话族集合
     */
    public void denySids(Collection<String> familyIds) {
        for (String familyId : familyIds) {
            denySid(familyId);
        }
    }

    /**
     * 一次 MGET 读取请求期需要的三项状态。
     *
     * @param clientId 端标识，透传给业务 SPI
     * @param userId   用户 ID
     * @param familyId 会话族
     * @return 请求期状态
     */
    public RequestAuthState loadRequestState(String clientId, Long userId, String familyId) {
        List<String> values = redisTemplate.opsForValue().multiGet(List.of(
                AuthRedisKeys.version(userId),
                AuthRedisKeys.state(userId),
                AuthRedisKeys.revokedSid(familyId)));
        List<String> actual = values == null ? List.of() : values;
        String versionValue = actual.size() > 0 ? actual.get(0) : null;
        String stateValue = actual.size() > 1 ? actual.get(1) : null;
        String revokedValue = actual.size() > 2 ? actual.get(2) : null;
        long version = versionValue == null ? getVersion(userId) : Long.parseLong(versionValue);
        AuthState state = stateValue == null ? getState(clientId, userId) : readState(stateValue);
        return new RequestAuthState(version, state, revokedValue != null);
    }

    private long queryVersion(Long userId) {
        try {
            Long version = jdbcTemplate.queryForObject(
                    "SELECT auth_version FROM auth_user_state WHERE user_id = ?", Long.class, userId);
            return version == null ? 0L : version;
        } catch (EmptyResultDataAccessException ex) {
            return 0L;
        }
    }

    private void cacheState(String key, AuthState state) {
        try {
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(state), CACHE_TTL);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("账号状态序列化失败", ex);
        }
    }

    private AuthState readState(String json) {
        try {
            return objectMapper.readValue(json, AuthState.class);
        } catch (JsonProcessingException ex) {
            log.warn("账号状态缓存格式非法，按不可用处理", ex);
            return AuthState.disabledState();
        }
    }

    /**
     * 请求期状态快照。
     *
     * @param version 认证版本
     * @param state   账号状态
     * @param revoked 会话是否已撤销
     */
    public record RequestAuthState(long version, AuthState state, boolean revoked) {
    }
}
