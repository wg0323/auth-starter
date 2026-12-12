package com.example.auth.testapp;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.example.auth.core.error.AuthException;
import com.example.auth.core.model.AuthPrincipal;
import com.example.auth.core.model.LoginCommand;
import com.example.auth.core.spi.PrincipalLoader;

/**
 * 测试用身份加载器。
 */
public class StubPrincipalLoader implements PrincipalLoader {

    private static final String PASSWORD = "p@ss";

    private final Map<String, Long> users = new HashMap<>();

    private final AtomicInteger calls = new AtomicInteger();

    public StubPrincipalLoader() {
        users.put("admin", 1L);
        users.put("appuser", 2L);
        users.put("merchant", 3L);
        users.put("mustchange", 4L);
        users.put("disabled", 5L);
    }

    @Override
    public AuthPrincipal load(LoginCommand command) {
        calls.incrementAndGet();
        if (command.verifiedPhone() != null) {
            return AuthPrincipal.of(6L, "微信用户");
        }
        if (command.verifiedOpenid() != null) {
            return AuthPrincipal.of(7L, "商家员工");
        }
        Long userId = command.username() == null ? null : users.get(command.username());
        if (userId == null || !PASSWORD.equals(command.password())) {
            throw AuthException.loginFailed();
        }
        return AuthPrincipal.of(userId, "用户" + userId);
    }

    public int calls() {
        return calls.get();
    }

    public void reset() {
        calls.set(0);
    }
}
