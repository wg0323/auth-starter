package com.example.auth.core.util;

import java.util.List;

import org.springframework.util.AntPathMatcher;

/**
 * 认证路径工具。
 */
public final class AuthPathUtils {

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private AuthPathUtils() {
    }

    /**
     * 取客户端资源根路径：认证路径去掉最后一段。
     * 例如 /api/admin/auth -> /api/admin，用于把业务接口也绑定到端角色。
     *
     * @param path 客户端认证路径
     * @return 根路径，无法推导时返回原路径
     */
    public static String clientRoot(String path) {
        if (path == null || path.length() <= 1) {
            return path;
        }
        int index = path.lastIndexOf('/');
        if (index <= 0) {
            return path;
        }
        return path.substring(0, index);
    }

    /**
     * 判断路径是否命中任一 Ant 模式。
     *
     * @param patterns 模式列表
     * @param path     路径
     * @return 是否命中
     */
    public static boolean matchesAny(List<String> patterns, String path) {
        if (patterns == null || path == null) {
            return false;
        }
        for (String pattern : patterns) {
            if (MATCHER.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }
}
