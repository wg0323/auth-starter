package com.example.auth.core.ratelimit;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import com.example.auth.core.audit.AuthAuditService;
import com.example.auth.core.audit.AuthEvent;
import com.example.auth.core.audit.AuthEventType;
import com.example.auth.core.audit.AuthResult;
import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.util.AuthRedisKeys;
import com.example.auth.core.util.HashUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * 登录、刷新、验证码的限流器。Redis 故障时放行并告警。
 */
@Slf4j
@RequiredArgsConstructor
public class AuthAttemptLimiter {

    private static final Duration COUNT_WINDOW = Duration.ofMinutes(15);
    private static final Duration REFRESH_WINDOW = Duration.ofHours(1);
    private static final Duration WECHAT_WINDOW = Duration.ofHours(1);
    private static final Duration CAPTCHA_WINDOW = Duration.ofMinutes(1);
    private static final int IP_CAPTCHA_THRESHOLD = 30;    private static final int ACCOUNT_BLOCK_LEVEL_ONE = 5;
    private static final int ACCOUNT_BLOCK_LEVEL_TWO = 7;
    private static final int ACCOUNT_BLOCK_LEVEL_THREE = 10;
    private static final int IP_BLOCK_THRESHOLD = 60;
    private static final long IP_BLOCK_EVIDENCE = 30L;
    private static final Duration BLOCK_SHORT = Duration.ofSeconds(30);
    private static final Duration BLOCK_MEDIUM = Duration.ofMinutes(2);
    private static final Duration BLOCK_LONG = Duration.ofMinutes(15);
    private static final Duration IP_BLOCK_DURATION = Duration.ofMinutes(10);
    private static final int REFRESH_LIMIT = 60;
    private static final int WECHAT_PHONE_LIMIT = 20;
    private static final int CAPTCHA_GENERATE_LIMIT = 30;

    private static final RedisScript<Long> INCREMENT_SCRIPT = new DefaultRedisScript<>("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
              redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    private final AuthProperties properties;

    private final AuthAuditService auditService;

    /**
     * 登录前置检查。
     *
     * @param clientId 端标识
     * @param account  账号，可为空
     * @param ip       来源 IP
     * @return 检查结果
     */
    public AttemptDecision check(String clientId, String account, String ip) {
        try {
            String accountHash = hashAccount(account);
            String accountBlock = accountHash == null ? null : AuthRedisKeys.accountBlock(clientId, accountHash);
            String ipBlock = AuthRedisKeys.ipBlock(clientId, ip);
            long retryAfter = Math.max(ttl(accountBlock), ttl(ipBlock));
            if (retryAfter > 0) {
                return new AttemptDecision(true, false, retryAfter);
            }
            long accountCount = count(clientId, accountHash);
            long ipCount = countIp(clientId, ip);
            boolean captchaRequired = captchaRequired(accountCount, ipCount);
            return new AttemptDecision(false, captchaRequired, 0);
        } catch (DataAccessException ex) {
            degrade("登录限流检查", ex);
            return new AttemptDecision(false, false, 0);
        }
    }

    /**
     * 记录一次登录失败。
     *
     * @param clientId 端标识
     * @param account  账号，可为空
     * @param ip       来源 IP
     * @return 失败后的要求
     */
    public FailureOutcome onFailure(String clientId, String account, String ip) {
        try {
            String accountHash = hashAccount(account);
            long accountCount = accountHash == null ? 0 : increment(AuthRedisKeys.accountRate(clientId, accountHash),
                    COUNT_WINDOW);
            long ipCount = increment(AuthRedisKeys.ipRate(clientId, ip), COUNT_WINDOW);
            if (accountHash != null && accountCount >= ACCOUNT_BLOCK_LEVEL_ONE && ipCount >= IP_BLOCK_EVIDENCE) {
                Duration block = blockDuration(accountCount);
                redisTemplate.opsForValue().set(AuthRedisKeys.accountBlock(clientId, accountHash), "1", block);
            }
            if (ipCount >= IP_BLOCK_THRESHOLD) {
                redisTemplate.opsForValue().set(AuthRedisKeys.ipBlock(clientId, ip), "1", IP_BLOCK_DURATION);
                return new FailureOutcome(false, IP_BLOCK_DURATION.getSeconds(), true);
            }
            boolean captchaRequired = captchaRequired(accountCount, ipCount);
            return new FailureOutcome(captchaRequired, 0, false);
        } catch (DataAccessException ex) {
            degrade("登录失败计数", ex);
            return new FailureOutcome(false, 0, false);
        }
    }

    /**
     * 记录一次登录成功，清空账号失败计数。
     *
     * @param clientId 端标识
     * @param account  账号
     */
    public void onSuccess(String clientId, String account) {
        String accountHash = hashAccount(account);
        if (accountHash == null) {
            return;
        }
        try {
            redisTemplate.delete(AuthRedisKeys.accountRate(clientId, accountHash));
            redisTemplate.delete(AuthRedisKeys.accountBlock(clientId, accountHash));
        } catch (DataAccessException ex) {
            degrade("登录成功清理计数", ex);
        }
    }

    /**
     * 刷新限流：每 family 60 次/小时。
     *
     * @param familyId 会话族
     * @return 是否放行
     */
    public boolean allowRefresh(String familyId) {
        try {
            return increment(AuthRedisKeys.refreshRate(familyId), REFRESH_WINDOW) <= REFRESH_LIMIT;
        } catch (DataAccessException ex) {
            degrade("刷新限流", ex);
            return true;
        }
    }

    /**
     * 微信换号限流：每 IP 20 次/小时。
     *
     * @param ip 来源 IP
     * @return 是否放行
     */
    public boolean allowWechatPhone(String ip) {
        try {
            return increment("auth:rl:wxphone:" + ip, WECHAT_WINDOW) <= WECHAT_PHONE_LIMIT;
        } catch (DataAccessException ex) {
            degrade("微信换号限流", ex);
            return true;
        }
    }

    /**
     * 验证码生成限流：每 IP 30 次/分钟。
     *
     * @param ip 来源 IP
     * @return 是否放行
     */
    public boolean allowCaptchaGenerate(String ip) {
        try {
            return increment(AuthRedisKeys.captchaRequest(ip), CAPTCHA_WINDOW) <= CAPTCHA_GENERATE_LIMIT;
        } catch (DataAccessException ex) {
            degrade("验证码生成限流", ex);
            return true;
        }
    }

    private long count(String clientId, String accountHash) {
        if (accountHash == null) {
            return 0;
        }
        return parseCount(redisTemplate.opsForValue().get(AuthRedisKeys.accountRate(clientId, accountHash)));
    }

    private long countIp(String clientId, String ip) {
        return parseCount(redisTemplate.opsForValue().get(AuthRedisKeys.ipRate(clientId, ip)));
    }

    private long parseCount(String value) {
        return value == null ? 0 : Long.parseLong(value);
    }

    private long increment(String key, Duration window) {
        Long count = redisTemplate.execute(INCREMENT_SCRIPT, java.util.List.of(key),
                String.valueOf(window.toMillis()));
        return count == null ? 0 : count;
    }

    private long ttl(String key) {
        if (key == null) {
            return 0;
        }
        Long ttl = redisTemplate.getExpire(key, TimeUnit.SECONDS);
        return ttl == null || ttl < 0 ? 0 : ttl;
    }

    private boolean captchaRequired(long accountCount, long ipCount) {
        return properties.getCaptcha().isEnabled()
                && (accountCount >= captchaThreshold() || ipCount >= IP_CAPTCHA_THRESHOLD);
    }

    private int captchaThreshold() {
        return properties.getCaptcha().getRequiredAfterFailures();
    }

    private Duration blockDuration(long accountCount) {
        if (accountCount >= ACCOUNT_BLOCK_LEVEL_THREE) {
            return BLOCK_LONG;
        }
        if (accountCount >= ACCOUNT_BLOCK_LEVEL_TWO) {
            return BLOCK_MEDIUM;
        }
        return BLOCK_SHORT;
    }

    private String hashAccount(String account) {
        if (account == null || account.isBlank()) {
            return null;
        }
        return HashUtils.sha256(account);
    }

    private void degrade(String scene, DataAccessException ex) {
        log.warn("{}降级：Redis 不可用，本次放行", scene, ex);
        auditService.publish(AuthEvent.builder()
                .eventType(AuthEventType.RATE_LIMIT_DEGRADED)
                .result(AuthResult.FAIL)
                .reasonCode("REDIS_UNAVAILABLE")
                .build());
    }

    /**
     * 登录前置检查结果。
     *
     * @param blocked         是否拒绝
     * @param captchaRequired 是否必须滑块
     * @param retryAfter      拒绝时的重试秒数
     */
    public record AttemptDecision(boolean blocked, boolean captchaRequired, long retryAfter) {
    }

    /**
     * 登录失败后的要求。
     *
     * @param captchaRequired 是否必须滑块
     * @param retryAfter      封禁秒数
     * @param blocked         是否已封禁
     */
    public record FailureOutcome(boolean captchaRequired, long retryAfter, boolean blocked) {
    }
}
