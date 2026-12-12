package com.example.auth.core.spi;

import com.example.auth.core.model.AuthState;

/**
 * 业务侧账号状态 SPI。
 */
public interface AuthStateProvider {

    /**
     * 加载账号状态。
     *
     * @param clientId 端标识，用于业务区分账号域
     * @param userId   用户 ID，必须全局唯一（状态缓存按 userId）
     * @return 账号状态，返回 null 视为不可用
     */
    AuthState load(String clientId, Long userId);
}
