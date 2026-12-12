package com.example.auth.core.job;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import com.example.auth.core.util.AuthRedisKeys;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 每日清理：过期会话保留 90 天，审计保留 180 天，多实例用 Redis 抢锁。
 */
@Slf4j
@RequiredArgsConstructor
public class AuthCleanupJob {

    private static final LocalTime RUN_AT = LocalTime.of(3, 30);
    private static final Duration LOCK_TTL = Duration.ofMinutes(10);
    private static final int BATCH_SIZE = 1000;
    private static final long BATCH_SLEEP_MILLIS = 50L;
    private static final int SESSION_RETAIN_DAYS = 90;
    private static final int AUDIT_RETAIN_DAYS = 180;
    private static final int THREAD_COUNT = 1;

    private final JdbcTemplate jdbcTemplate;

    private final StringRedisTemplate redisTemplate;

    private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(THREAD_COUNT, runnable -> {
        Thread thread = new Thread(runnable, "auth-cleanup");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * 启动时排定每日任务。
     */
    @PostConstruct
    public void start() {
        long initialDelay = initialDelaySeconds();
        executor.scheduleAtFixedRate(this::runSafely, initialDelay, TimeUnit.DAYS.toSeconds(1), TimeUnit.SECONDS);
        log.info("认证清理任务已启动，首次执行 {} 秒后", initialDelay);
    }

    private long initialDelaySeconds() {
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime now = LocalDateTime.now(zone);
        LocalDateTime next = LocalDate.now(zone).atTime(RUN_AT);
        if (!next.isAfter(now)) {
            next = next.plusDays(1);
        }
        return Duration.between(now, next).getSeconds();
    }

    private void runSafely() {
        try {
            run();
        } catch (RuntimeException ex) {
            log.error("认证清理任务失败", ex);
        }
    }

    private void run() {
        String day = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        Boolean locked = redisTemplate.opsForValue()
                .setIfAbsent(AuthRedisKeys.cleanupLock(day), "1", LOCK_TTL);
        if (!Boolean.TRUE.equals(locked)) {
            return;
        }
        Instant sessionCutoff = Instant.now().minus(Duration.ofDays(SESSION_RETAIN_DAYS));
        Instant auditCutoff = Instant.now().minus(Duration.ofDays(AUDIT_RETAIN_DAYS));
        int sessions = deleteSessions(sessionCutoff);
        int audits = deleteAudit(auditCutoff);
        log.info("认证清理完成：会话 {} 行，审计 {} 行", sessions, audits);
    }

    private int deleteSessions(Instant cutoff) {
        int total = 0;
        int deleted;
        do {
            deleted = jdbcTemplate.update(
                    "DELETE FROM auth_refresh_token WHERE absolute_expires_at < ? LIMIT ?",
                    java.sql.Timestamp.from(cutoff), BATCH_SIZE);
            total += deleted;
            sleep();
        } while (deleted >= BATCH_SIZE);
        return total;
    }

    private int deleteAudit(Instant cutoff) {
        int total = 0;
        int deleted;
        do {
            deleted = jdbcTemplate.update("DELETE FROM auth_audit_log WHERE create_time < ? LIMIT ?",
                    java.sql.Timestamp.from(cutoff), BATCH_SIZE);
            total += deleted;
            sleep();
        } while (deleted >= BATCH_SIZE);
        return total;
    }

    private void sleep() {
        try {
            Thread.sleep(BATCH_SLEEP_MILLIS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
