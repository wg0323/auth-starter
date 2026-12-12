package com.example.auth.core.model;

/**
 * 账号认证状态，starter 唯一的账号状态载体。
 *
 * @param enabled            是否启用
 * @param mustChangePassword 是否必须先改密
 */
public record AuthState(boolean enabled, boolean mustChangePassword) {

    public static AuthState enabledState() {
        return new AuthState(true, false);
    }

    public static AuthState disabledState() {
        return new AuthState(false, false);
    }
}
