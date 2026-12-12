package com.example.auth.core.spi;

import com.example.auth.core.model.AuthState;

/**
 * 业务侧账号状态 SPI。
 */
public interface AuthStateProvider {

    /**
     * 加载账号状态。
     *
     * @param userId 用户 ID
     * @return 账号状态，返回 null 视为不可用
     */
    AuthState load(Long userId);
}
