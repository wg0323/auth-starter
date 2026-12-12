package com.example.auth.core.audit;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

import com.example.auth.core.spi.AuthAuditSink;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;

/**
 * 异步审计服务：有界队列 + 丢弃策略，审计失败不影响登录。
 */
@Slf4j
public class AuthAuditService {

    private static final int CORE_POOL_SIZE = 2;
    private static final int MAX_POOL_SIZE = 4;
    private static final int QUEUE_CAPACITY = 1000;
    private static final long KEEP_ALIVE_SECONDS = 60L;
    private static final AtomicInteger THREAD_INDEX = new AtomicInteger();

    private final AuthAuditSink sink;

    private final LongAdder dropped = new LongAdder();

    private final ThreadPoolExecutor executor;

    public AuthAuditService(AuthAuditSink sink) {
        this.sink = sink;
        this.executor = new ThreadPoolExecutor(
                CORE_POOL_SIZE,
                MAX_POOL_SIZE,
                KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                runnable -> {
                    Thread thread = new Thread(runnable, "auth-audit-" + THREAD_INDEX.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                (runnable, pool) -> {
                    dropped.increment();
                    log.warn("审计队列已满，事件被丢弃，累计丢弃 {} 条", dropped.sum());
                });
    }

    /**
     * 异步发布审计事件。
     *
     * @param event 事件
     */
    public void publish(AuthEvent event) {
        if (event == null || event.eventType() == null) {
            return;
        }
        String traceId = MDC.get("traceId");
        AuthEvent actual = event.traceId() == null && traceId != null
                ? new AuthEvent(event.eventType(), event.result(), event.reasonCode(), event.clientId(),
                event.userId(), event.accountMask(), event.ip(), event.userAgent(), event.deviceId(),
                event.familyId(), traceId)
                : event;
        try {
            executor.execute(() -> write(actual));
        } catch (RuntimeException ex) {
            dropped.increment();
            log.warn("审计任务提交失败，事件类型 {}", actual.eventType(), ex);
        }
    }

    private void write(AuthEvent event) {
        try {
            sink.publish(event);
        } catch (RuntimeException ex) {
            log.warn("审计落库失败，事件类型 {}", event.eventType(), ex);
        }
    }

    /**
     * 被丢弃的审计事件数量，可绑定为 auth.audit.dropped 指标。
     *
     * @return 丢弃数量
     */
    public long droppedCount() {
        return dropped.sum();
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(3, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
    }
}
