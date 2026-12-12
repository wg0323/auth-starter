package com.example.auth.core.audit;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import lombok.RequiredArgsConstructor;

/**
 * 审计丢弃计数指标 auth.audit.dropped。
 */
@RequiredArgsConstructor
public class AuthAuditMetrics implements MeterBinder {

    private final AuthAuditService auditService;

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("auth.audit.dropped", auditService, AuthAuditService::droppedCount)
                .description("被丢弃的认证审计事件数")
                .register(registry);
    }
}
