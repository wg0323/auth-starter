package com.example.auth.core.spi;

import com.example.auth.core.audit.AuthEvent;

/**
 * 审计落点 SPI，可不实现，默认写 auth_audit_log。
 */
public interface AuthAuditSink {

    /**
     * 发布审计事件。
     *
     * @param event 事件
     */
    void publish(AuthEvent event);
}
