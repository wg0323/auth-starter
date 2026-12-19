package com.example.auth.wechat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.spi.WeChatAuthClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 微信小程序接口客户端：jscode2session 与手机号快速验证。
 */
@Slf4j
@RequiredArgsConstructor
public class HttpWeChatAuthClient implements WeChatAuthClient {

    private static final String BASE_URL = "https://api.weixin.qq.com";
    private static final int CONNECT_TIMEOUT_MILLIS = 5_000;
    private static final int READ_TIMEOUT_MILLIS = 10_000;
    private static final long TOKEN_SAFETY_SECONDS = 60L;
    private static final int INVALID_CODE = 40029;
    private static final int CODE_USED = 40163;
    private static final int TOKEN_INVALID = 40001;
    private static final int TOKEN_EXPIRED = 42001;
    private static final int TOKEN_INVALID_2 = 40014;

    private final AuthProperties properties;

    private final Clock clock;

    private final Map<String, CachedToken> tokens = new ConcurrentHashMap<>();

    private final RestClient restClient = buildRestClient();

    @Override
    public String getPhoneNumber(String phoneCode, String appKey) {
        if (phoneCode == null || phoneCode.isBlank()) {
            throw AuthException.wechatCodeInvalid();
        }
        credentials(appKey);
        for (int attempt = 0; attempt < 2; attempt++) {
            String token = accessToken(appKey);
            Map<String, Object> body = post("/wxa/business/getuserphonenumber?access_token={token}",
                    Map.of("code", phoneCode), token);
            int errcode = errcode(body);
            if (errcode == 0) {
                return extractPhone(body);
            }
            if (errcode == TOKEN_INVALID || errcode == TOKEN_INVALID_2 || errcode == TOKEN_EXPIRED) {
                tokens.remove(appKey);
                continue;
            }
            throw AuthException.wechatCodeInvalid();
        }
        throw AuthException.dependencyUnavailable();
    }

    @Override
    public String getOpenid(String jsCode, String appKey) {
        if (jsCode == null || jsCode.isBlank()) {
            throw AuthException.wechatCodeInvalid();
        }
        AuthProperties.App credentials = credentials(appKey);
        Map<String, Object> body;
        try {
            body = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/sns/jscode2session")
                            .queryParam("appid", credentials.getAppid())
                            .queryParam("secret", credentials.getSecret())
                            .queryParam("js_code", jsCode)
                            .queryParam("grant_type", "authorization_code")
                            .build())
                    .retrieve()
                    .body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {
                    });
        } catch (RestClientException ex) {
            throw AuthException.dependencyUnavailable();
        }
        if (body == null) {
            throw AuthException.dependencyUnavailable();
        }
        int errcode = errcode(body);
        if (errcode == 0) {
            Object openid = body.get("openid");
            if (openid instanceof String value && !value.isBlank()) {
                return value;
            }
            throw AuthException.wechatCodeInvalid();
        }
        if (errcode == INVALID_CODE || errcode == CODE_USED) {
            throw AuthException.wechatCodeInvalid();
        }
        throw AuthException.dependencyUnavailable();
    }

    private String accessToken(String appKey) {
        CachedToken cached = tokens.get(appKey);
        if (cached != null && cached.expiresAt().isAfter(clock.instant())) {
            return cached.token();
        }
        synchronized (tokens) {
            cached = tokens.get(appKey);
            if (cached != null && cached.expiresAt().isAfter(clock.instant())) {
                return cached.token();
            }
            CachedToken fetched = fetchAccessToken(appKey);
            tokens.put(appKey, fetched);
            return fetched.token();
        }
    }

    private CachedToken fetchAccessToken(String appKey) {
        AuthProperties.App credentials = credentials(appKey);
        Map<String, Object> body;
        try {
            body = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/cgi-bin/token")
                            .queryParam("grant_type", "client_credential")
                            .queryParam("appid", credentials.getAppid())
                            .queryParam("secret", credentials.getSecret())
                            .build())
                    .retrieve()
                    .body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {
                    });
        } catch (RestClientException ex) {
            throw AuthException.dependencyUnavailable();
        }
        if (body == null || !(body.get("access_token") instanceof String token)) {
            throw AuthException.dependencyUnavailable();
        }
        long expiresIn = body.get("expires_in") instanceof Number number ? number.longValue() : 7200L;
        Instant expiresAt = clock.instant().plus(Duration.ofSeconds(Math.max(expiresIn - TOKEN_SAFETY_SECONDS, 60L)));
        return new CachedToken(token, expiresAt);
    }

    private Map<String, Object> post(String path, Map<String, Object> request, String token) {
        try {
            Map<String, Object> body = restClient.post()
                    .uri(uriBuilder -> uriBuilder.path(path).build(Map.of("token", token)))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {
                    });
            if (body == null) {
                throw AuthException.dependencyUnavailable();
            }
            return body;
        } catch (RestClientException ex) {
            throw AuthException.dependencyUnavailable();
        }
    }

    private String extractPhone(Map<String, Object> body) {
        Object phoneInfo = body.get("phone_info");
        if (phoneInfo instanceof Map<?, ?> map) {
            Object purePhone = map.get("purePhoneNumber");
            if (purePhone instanceof String value && !value.isBlank()) {
                return value;
            }
            Object phoneNumber = map.get("phoneNumber");
            if (phoneNumber instanceof String value && !value.isBlank()) {
                return value;
            }
        }
        throw AuthException.wechatCodeInvalid();
    }

    private int errcode(Map<String, Object> body) {
        Object value = body.get("errcode");
        return value instanceof Number number ? number.intValue() : 0;
    }

    private AuthProperties.App credentials(String appKey) {
        AuthProperties.Wechat wechat = properties.getWechat();
        AuthProperties.App app = appKey == null || wechat == null || wechat.getApps() == null ? null
                : wechat.getApps().get(appKey);
        if (app == null || !StringUtils.hasText(app.getAppid()) || !StringUtils.hasText(app.getSecret())) {
            throw AuthException.dependencyUnavailable();
        }
        return app;
    }

    private static RestClient buildRestClient() {
        org.springframework.http.client.SimpleClientHttpRequestFactory factory =
                new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        factory.setReadTimeout(READ_TIMEOUT_MILLIS);
        return RestClient.builder().baseUrl(BASE_URL).requestFactory(factory).build();
    }

    private record CachedToken(String token, Instant expiresAt) {
    }
}
