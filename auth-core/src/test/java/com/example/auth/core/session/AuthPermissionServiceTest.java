package com.example.auth.core.session;

import java.time.Duration;
import java.util.Set;

import com.example.auth.core.spi.PermissionProvider;
import com.example.auth.core.util.AuthRedisKeys;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 权限缓存单测。
 */
class AuthPermissionServiceTest {

    @SuppressWarnings("unchecked")
    @Test
    void should_cache_permissions() {
        PermissionProvider provider = mock(PermissionProvider.class);
        when(provider.load(1L)).thenReturn(Set.of("order:manage"));
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> operations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(operations);
        String key = AuthRedisKeys.permission(1L, 2L);

        AuthPermissionService service = new AuthPermissionService(provider, redisTemplate,
                new ObjectMapper());
        Set<String> permissions = service.load(1L, 2L);

        assertEquals(Set.of("order:manage"), permissions);
        verify(operations).set(eq(key), anyString(), eq(Duration.ofMinutes(5)));
    }

    @SuppressWarnings("unchecked")
    @Test
    void should_return_empty_when_redis_unavailable() {
        PermissionProvider provider = mock(PermissionProvider.class);
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> operations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(operations);
        when(operations.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        AuthPermissionService service = new AuthPermissionService(provider, redisTemplate,
                new ObjectMapper());
        assertTrue(service.load(1L, 2L).isEmpty());
    }
}
