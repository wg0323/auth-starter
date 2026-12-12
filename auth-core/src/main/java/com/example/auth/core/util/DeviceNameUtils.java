package com.example.auth.core.util;

/**
 * 从 User-Agent 解析设备名称，仅用于会话列表展示。
 */
public final class DeviceNameUtils {

    private DeviceNameUtils() {
    }

    /**
     * 解析浏览器与操作系统。
     *
     * @param userAgent 原始 UA
     * @return 设备名称，无法识别时返回 Unknown
     */
    public static String parse(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "Unknown";
        }
        String browser = browser(userAgent);
        String os = os(userAgent);
        return browser + " / " + os;
    }

    private static String browser(String userAgent) {
        if (userAgent.contains("MicroMessenger")) {
            return "WeChat";
        }
        if (userAgent.contains("Edg/")) {
            return "Edge";
        }
        if (userAgent.contains("Firefox/")) {
            return "Firefox";
        }
        if (userAgent.contains("Chrome/")) {
            return "Chrome";
        }
        if (userAgent.contains("Safari/")) {
            return "Safari";
        }
        if (userAgent.contains("okhttp")) {
            return "OkHttp";
        }
        if (userAgent.contains("Dalvik")) {
            return "Android";
        }
        return "Unknown";
    }

    private static String os(String userAgent) {
        if (userAgent.contains("Windows")) {
            return "Windows";
        }
        if (userAgent.contains("Mac OS X") || userAgent.contains("iPhone") || userAgent.contains("iPad")) {
            return "iOS/macOS";
        }
        if (userAgent.contains("Android")) {
            return "Android";
        }
        if (userAgent.contains("Linux")) {
            return "Linux";
        }
        return "Unknown";
    }
}
