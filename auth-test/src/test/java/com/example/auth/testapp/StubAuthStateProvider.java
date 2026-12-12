package com.example.auth.testapp;

import java.util.HashMap;
import java.util.Map;

import com.example.auth.core.model.AuthState;
import com.example.auth.core.spi.AuthStateProvider;

/**
 * 测试用账号状态提供者。
 */
public class StubAuthStateProvider implements AuthStateProvider {

    private final Map<Long, AuthState> states = new HashMap<>();

    private volatile String lastClientId;

    public StubAuthStateProvider() {
        states.put(4L, new AuthState(true, true));
        states.put(5L, AuthState.disabledState());
    }

    @Override
    public AuthState load(String clientId, Long userId) {
        this.lastClientId = clientId;
        return states.getOrDefault(userId, AuthState.enabledState());
    }

    public String lastClientId() {
        return lastClientId;
    }

    public void set(Long userId, AuthState state) {
        states.put(userId, state);
    }

    public void reset() {
        lastClientId = null;
        states.clear();
        states.put(4L, new AuthState(true, true));
        states.put(5L, AuthState.disabledState());
    }
}
