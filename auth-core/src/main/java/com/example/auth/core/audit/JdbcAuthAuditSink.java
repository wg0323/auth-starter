package com.example.auth.core.audit;

import java.sql.Timestamp;
import java.time.Instant;

import com.example.auth.core.spi.AuthAuditSink;
import com.example.auth.core.util.AuthMaskUtils;
import com.example.auth.core.util.SnowflakeIdGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 默认审计落点，写 auth_audit_log。
 */
@RequiredArgsConstructor
public class JdbcAuthAuditSink implements AuthAuditSink {

    private static final String INSERT_SQL = """
            INSERT INTO auth_audit_log
            (id, event_type, result, reason_code, client_id, user_id, account_mask, ip, user_agent,
             device_id, family_id, trace_id, create_time, update_time)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    private final SnowflakeIdGenerator idGenerator;

    @Override
    public void publish(AuthEvent event) {
        Instant now = Instant.now();
        Timestamp timestamp = Timestamp.from(now);
        jdbcTemplate.update(INSERT_SQL,
                idGenerator.nextId(),
                event.eventType().name(),
                event.result().name(),
                event.reasonCode(),
                event.clientId(),
                event.userId(),
                AuthMaskUtils.cleanAccountMask(event.accountMask()),
                event.ip(),
                AuthMaskUtils.cleanUserAgent(event.userAgent()),
                event.deviceId(),
                event.familyId(),
                event.traceId(),
                timestamp,
                timestamp);
    }
}
