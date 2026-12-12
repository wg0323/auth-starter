package com.example.auth.testapp;

import java.util.Map;

import com.example.auth.core.error.AuthException;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 模拟业务全局兜底 advice，优先级高于 Spring 默认值但低于 starter。
 *
 * <p>若 starter 的 AuthExceptionHandler 丢失 @Order，本 advice 会先把 AuthException
 * 吞成 200 + 99999，现有登录失败码用例即失败。</p>
 */
@RestControllerAdvice
@Order(-100)
public class TestAuthExceptionAdvice {

    @ExceptionHandler(AuthException.class)
    public ResponseEntity<Map<String, Object>> handle(AuthException exception) {
        return ResponseEntity.ok(Map.of("code", 99999, "message", "business-advice"));
    }
}
