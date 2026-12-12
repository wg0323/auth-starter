package com.example.auth.core.session;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.util.AuthRedisKeys;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 滑块通过后的一次性登录票据。
 */
@RequiredArgsConstructor
public class CaptchaTicketService {

    private static final String PREFIX = "ct_";
    private static final int TICKET_BYTES = 16;

    private final StringRedisTemplate redisTemplate;

    private final ObjectMapper objectMapper;

    private final AuthProperties properties;

    private final Clock clock;

    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * 签发票据。
     *
     * @param clientId 端标识
     * @return 票据
     */
    public String issue(String clientId) {
        byte[] bytes = new byte[TICKET_BYTES];
        secureRandom.nextBytes(bytes);
        String ticket = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        TicketPayload payload = new TicketPayload(clientId,
                clock.instant().plus(properties.getCaptcha().getTicketTtl()).toEpochMilli());
        try {
            redisTemplate.opsForValue().set(AuthRedisKeys.captchaTicket(ticket),
                    objectMapper.writeValueAsString(payload),
                    properties.getCaptcha().getTicketTtl());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("验证码票据序列化失败", ex);
        }
        return ticket;
    }

    /**
     * 一次性消费票据，缺失、过期、跨端都返回 40112。
     *
     * @param ticket   票据
     * @param clientId 端标识
     */
    public void consume(String ticket, String clientId) {
        if (ticket == null || ticket.isBlank()) {
            throw AuthException.captchaRequired();
        }
        String json = redisTemplate.opsForValue().getAndDelete(AuthRedisKeys.captchaTicket(ticket));
        if (json == null) {
            throw AuthException.captchaRequired();
        }
        TicketPayload payload;
        try {
            payload = objectMapper.readValue(json, TicketPayload.class);
        } catch (JsonProcessingException ex) {
            throw AuthException.captchaRequired();
        }
        if (!clientId.equals(payload.clientId()) || clock.instant().toEpochMilli() > payload.expireAt()) {
            throw AuthException.captchaRequired();
        }
    }

    /**
     * 票据内容。
     *
     * @param clientId 端标识
     * @param expireAt 过期时间戳
     */
    public record TicketPayload(String clientId, long expireAt) {
    }
}
