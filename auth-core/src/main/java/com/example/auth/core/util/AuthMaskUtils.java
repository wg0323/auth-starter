package com.example.auth.core.util;

/**
 * 敏感数据脱敏与日志字段清洗工具。
 */
public final class AuthMaskUtils {

    private static final int PHONE_LENGTH = 11;
    private static final int PHONE_PREFIX = 3;
    private static final int PHONE_SUFFIX = 4;
    private static final int UA_MAX_LENGTH = 255;
    private static final int ACCOUNT_MAX_LENGTH = 64;

    private AuthMaskUtils() {
    }

    /**
     * 账号脱敏：手机号保留前三后四，用户名保留首尾。
     *
     * @param account 原始账号
     * @return 脱敏结果
     */
    public static String maskAccount(String account) {
        if (account == null || account.isBlank()) {
            return null;
        }
        if (account.length() == PHONE_LENGTH && account.chars().allMatch(Character::isDigit)) {
            return account.substring(0, PHONE_PREFIX) + "****"
                    + account.substring(PHONE_LENGTH - PHONE_SUFFIX);
        }
        if (account.length() <= 2) {
            return account.charAt(0) + "***";
        }
        return account.charAt(0) + "***" + account.charAt(account.length() - 1);
    }

    /**
     * 截断并去掉控制字符，防止日志与审计表被注入。
     *
     * @param value 原始值
     * @param maxLength 最大长度
     * @return 清洗后的值
     */
    public static String clean(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        StringBuilder builder = new StringBuilder(Math.min(value.length(), maxLength));
        for (int i = 0; i < value.length() && builder.length() < maxLength; i++) {
            char ch = value.charAt(i);
            if (!Character.isISOControl(ch)) {
                builder.append(ch);
            }
        }
        return builder.toString();
    }

    /**
     * 清洗 User-Agent。
     *
     * @param userAgent 原始 UA
     * @return 清洗结果
     */
    public static String cleanUserAgent(String userAgent) {
        return clean(userAgent, UA_MAX_LENGTH);
    }

    /**
     * 清洗账号掩码。
     *
     * @param accountMask 掩码
     * @return 清洗结果
     */
    public static String cleanAccountMask(String accountMask) {
        return clean(accountMask, ACCOUNT_MAX_LENGTH);
    }
}
