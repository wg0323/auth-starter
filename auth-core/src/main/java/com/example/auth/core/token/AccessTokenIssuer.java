package com.example.auth.core.token;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.ClientProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.Getter;

/**
 * access token 签发器，只负责签发。
 */
@Getter
public class AccessTokenIssuer {

    private static final String CLAIM_CLIENT_ID = "cid";
    private static final String CLAIM_FAMILY_ID = "sid";
    private static final String CLAIM_VERSION = "ver";
    private static final String CLAIM_TYPE = "typ";
    private static final String TOKEN_TYPE = "access";

    private final AuthProperties properties;

    private final Clock clock;

    private final SecretKey currentKey;

    public AccessTokenIssuer(AuthProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        this.currentKey = Keys.hmacShaKeyFor(properties.getSecret().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 签发 access token。
     *
     * @param userId      用户 ID
     * @param clientId    端标识
     * @param familyId    会话族
     * @param authVersion 认证版本
     * @return JWT
     */
    public String issue(Long userId, String clientId, String familyId, long authVersion) {
        ClientProperties client = properties.getClients().get(clientId);
        String audience = client.getAudience() == null || client.getAudience().isBlank()
                ? clientId
                : client.getAudience();
        Duration ttl = client.getAccessTtl();
        Instant now = clock.instant();
        return Jwts.builder()
                .header().keyId(properties.getKeyId()).and()
                .issuer(properties.getIssuer())
                .audience().add(audience).and()
                .subject(String.valueOf(userId))
                .id(UUID.randomUUID().toString())
                .claim(CLAIM_CLIENT_ID, clientId)
                .claim(CLAIM_FAMILY_ID, familyId)
                .claim(CLAIM_VERSION, authVersion)
                .claim(CLAIM_TYPE, TOKEN_TYPE)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(currentKey, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * 该端 access token 有效期（秒）。
     *
     * @param clientId 端标识
     * @return 秒数
     */
    public int expiresInSeconds(String clientId) {
        ClientProperties client = properties.getClients().get(clientId);
        return (int) client.getAccessTtl().getSeconds();
    }
}
