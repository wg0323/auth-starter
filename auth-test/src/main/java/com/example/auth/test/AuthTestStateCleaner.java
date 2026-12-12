package com.example.auth.test;

import java.util.HashSet;
import java.util.Set;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 测试认证状态清理：删除三张 auth 表与 auth:* 键，不触碰业务表。
 */
public final class AuthTestStateCleaner {

    private static final String[] AUTH_KEY_PATTERNS = {
            "auth:ver:*", "auth:state:*", "auth:revoked:sid:*", "auth:grace:*",
            "auth:rl:*", "auth:wx:*", "auth:captcha:ticket:*", "auth:captcha:req:*",
            "auth:authz:*", "auth:job:*"
    };

    private AuthTestStateCleaner() {
    }

    /**
     * 清理认证相关数据。
     *
     * @param jdbcTemplate  数据库模板
     * @param redisTemplate Redis 模板
     */
    public static void reset(JdbcTemplate jdbcTemplate, StringRedisTemplate redisTemplate) {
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
    }
}
