package com.example.auth.web.security;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import javax.crypto.SecretKey;

import com.example.auth.core.config.AuthProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * 按 JWT 头 kid 选择密钥的解码器，新旧密钥并存时不并排试探。
 */
@Slf4j
public class AccessTokenDecoder implements JwtDecoder {

    private static final int JWT_PARTS = 3;

    private final Map<String, JwtDecoder> decoders = new HashMap<>();

    private final ObjectMapper objectMapper;

    public AccessTokenDecoder(AuthProperties properties, ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = objectMapper;
        register(properties.getKeyId(), properties.getSecret(), properties, clock);
        if (properties.getPreviousSecret() != null && !properties.getPreviousSecret().isBlank()) {
            register(properties.getPreviousKeyId(), properties.getPreviousSecret(), properties, clock);
        }
    }

    @Override
    public Jwt decode(String token) {
        String kid = extractKid(token);
        JwtDecoder decoder = decoders.get(kid);
        if (decoder == null) {
            throw new BadJwtException("未知的 kid");
        }
        try {
            return decoder.decode(token);
        } catch (JwtValidationException ex) {
            if (isExpired(ex)) {
                throw new AccessTokenExpiredException("access token 已过期", ex);
            }
            throw ex;
        } catch (JwtException ex) {
            throw new BadJwtException(ex.getMessage(), ex);
        }
    }

    private void register(String keyId, String secret, AuthProperties properties, Clock clock) {
        SecretKey key = io.jsonwebtoken.security.Keys
                .hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(properties.getClockSkew()),
                new JwtIssuerValidator(properties.getIssuer()),
                new AuthClaimsValidator()));
        decoders.put(keyId, decoder);
    }

    private String extractKid(String token) {
        if (token == null) {
            throw new BadJwtException("token 为空");
        }
        String[] parts = token.split("\\.");
        if (parts.length != JWT_PARTS) {
            throw new BadJwtException("token 格式非法");
        }
        try {
            byte[] header = Base64.getUrlDecoder().decode(parts[0]);
            JsonNode node = objectMapper.readTree(header);
            JsonNode kid = node.get("kid");
            if (kid == null || kid.asText().isBlank()) {
                throw new BadJwtException("token 缺少 kid");
            }
            return kid.asText();
        } catch (IllegalArgumentException | java.io.IOException ex) {
            throw new BadJwtException("token 头部非法", ex);
        }
    }

    private boolean isExpired(JwtValidationException ex) {
        return ex.getErrors().stream()
                .anyMatch(error -> error.getDescription() != null
                        && error.getDescription().toLowerCase(java.util.Locale.ROOT).contains("expired"));
    }
}
