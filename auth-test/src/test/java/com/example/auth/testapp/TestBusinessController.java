package com.example.auth.testapp;

import com.example.auth.core.error.AuthException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 测试用业务接口，用于验证端角色绑定与强制改密白名单。
 */
@RestController
public class TestBusinessController {

    @GetMapping("/api/admin/orders")
    public String orders() {
        return "orders";
    }

    @PostMapping("/api/admin/user/password")
    public String changePassword() {
        return "changed";
    }

    @GetMapping("/api/app/profile")
    public String profile() {
        return "profile";
    }

    @GetMapping("/api/pay/notify")
    public String payNotify() {
        return "pay-notify";
    }

    @GetMapping("/api/pay/auth-error")
    public String authError() {
        throw AuthException.forbidden();
    }
}
