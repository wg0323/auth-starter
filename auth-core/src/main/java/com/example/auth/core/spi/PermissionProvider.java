package com.example.auth.core.spi;

import java.util.Set;

/**
 * 业务权限 SPI，仅在启用方法级权限缓存时需要实现。
 */
public interface PermissionProvider {

    /**
     * 加载权限码集合。
     *
     * @param userId 用户 ID
     * @return 权限码
     */
    Set<String> load(Long userId);
}
