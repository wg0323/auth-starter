package com.example.auth.core.session;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import com.example.auth.core.spi.PermissionProvider;
import com.example.auth.core.util.AuthRedisKeys;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 业务权限缓存，按 uid + authVersion 缓存 5 分钟。
 */
@Slf4j
@RequiredArgsConstructor
public class AuthPermissionService {

    private static final Duration CACHE_TTL = Duration.ofMinutes(5);

    private final PermissionProvider permissionProvider;

    private final StringRedisTemplate redisTemplate;

    private final ObjectMapper objectMapper;

    /**
     * 加载权限，Redis 不可用时返回空集合（方法级鉴权失败关闭）。
     *
     * @param userId      用户 ID
     * @param authVersion 认证版本
     * @return 权限码
     */
    public Set<String> load(Long userId, long authVersion) {
        String key = AuthRedisKeys.permission(userId, authVersion);
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null) {
                return new HashSet<>(Arrays.asList(objectMapper.readValue(cached, String[].class)));
            }
            Set<String> permissions = permissionProvider.load(userId);
            Set<String> actual = permissions == null ? Set.of() : permissions;
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(actual), CACHE_TTL);
            return actual;
        } catch (DataAccessException | JsonProcessingException ex) {
            log.warn("权限缓存不可用，本次不加载业务权限", ex);
            return Set.of();
        }
    }
}
