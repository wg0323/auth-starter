package com.example.auth.core.session;

import java.security.SecureRandom;
import java.util.Base64;

import com.example.auth.core.util.HashUtils;

/**
 * refresh token 生成与哈希。
 */
public class RefreshTokenGenerator {

    private static final String PREFIX = "co_rt_";
    private static final int TOKEN_BYTES = 32;

    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * 生成不透明 refresh token。
     *
     * @return token
     */
    public String generate() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * 计算 SHA-256 十六进制。
     *
     * @param value 原值
     * @return 哈希
     */
    public static String hash(String value) {
        return HashUtils.sha256(value);
    }
}
