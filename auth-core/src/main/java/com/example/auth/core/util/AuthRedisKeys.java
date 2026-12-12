package com.example.auth.core.util;

/**
 * Redis 键集中定义，避免键名散落。
 */
public final class AuthRedisKeys {

    private AuthRedisKeys() {
    }

    public static String version(Long userId) {
        return "auth:ver:" + userId;
    }

    public static String state(Long userId) {
        return "auth:state:" + userId;
    }

    public static String revokedSid(String familyId) {
        return "auth:revoked:sid:" + familyId;
    }

    public static String grace(String tokenHash) {
        return "auth:grace:" + tokenHash;
    }

    public static String accountRate(String clientId, String accountHash) {
        return "auth:rl:acct:" + clientId + ":" + accountHash;
    }

    public static String accountBlock(String clientId, String accountHash) {
        return accountRate(clientId, accountHash) + ":block";
    }

    public static String ipRate(String clientId, String ip) {
        return "auth:rl:ip:" + clientId + ":" + ip;
    }

    public static String ipBlock(String clientId, String ip) {
        return ipRate(clientId, ip) + ":block";
    }

    public static String refreshRate(String familyId) {
        return "auth:rl:refresh:" + familyId;
    }

    public static String wechatPhoneCode(String codeHash) {
        return "auth:wx:phone:" + codeHash;
    }

    public static String wechatLoginCode(String codeHash) {
        return "auth:wx:login:" + codeHash;
    }

    public static String permission(Long userId, Long authVersion) {
        return "auth:authz:" + userId + ":" + authVersion;
    }

    public static String captchaTicket(String ticket) {
        return "auth:captcha:ticket:" + ticket;
    }

    public static String captchaRequest(String ip) {
        return "auth:captcha:req:" + ip;
    }

    public static String cleanupLock(String day) {
        return "auth:job:cleanup:" + day;
    }
}
