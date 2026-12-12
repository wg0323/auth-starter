package com.example.auth.web.support;

import com.example.auth.core.error.AuthErrorCode;
import com.example.auth.core.error.AuthException;
import org.junit.jupiter.api.Test;
import org.springframework.lang.NonNull;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OriginGuardTest {

    private static final String ORIGIN = "Origin";
    private static final String REFERER = "Referer";
    private static final String FORWARDED_HOST = "X-Forwarded-Host";

    private final OriginGuard originGuard = new OriginGuard();

    @Test
    void should_allow_same_host_when_forwarded_host_contains_port() {
        MockHttpServletRequest request = request("http://localhost:5173");
        request.addHeader(FORWARDED_HOST, "localhost:5173");

        assertThatCode(() -> originGuard.validate(request)).doesNotThrowAnyException();
    }

    @Test
    void should_allow_same_host_when_forwarded_host_has_no_port() {
        MockHttpServletRequest request = request("http://example.com");
        request.addHeader(FORWARDED_HOST, "example.com");

        assertThatCode(() -> originGuard.validate(request)).doesNotThrowAnyException();
    }

    @Test
    void should_allow_first_host_when_forwarded_host_contains_multiple_values() {
        MockHttpServletRequest request = request("http://localhost:5173");
        request.addHeader(FORWARDED_HOST, "localhost:5173, proxy.internal:80");

        assertThatCode(() -> originGuard.validate(request)).doesNotThrowAnyException();
    }

    @Test
    void should_allow_ipv6_host_when_forwarded_host_contains_port() {
        MockHttpServletRequest request = request("http://[::1]:5173");
        request.addHeader(FORWARDED_HOST, "[::1]:5173");

        assertThatCode(() -> originGuard.validate(request)).doesNotThrowAnyException();
    }

    @Test
    void should_allow_same_host_when_origin_missing_and_referer_matches() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServerName("localhost");
        request.addHeader(REFERER, "http://localhost:5173/login");
        request.addHeader(FORWARDED_HOST, "localhost:5173");

        assertThatCode(() -> originGuard.validate(request)).doesNotThrowAnyException();
    }

    @Test
    void should_reject_when_host_differs() {
        MockHttpServletRequest request = request("http://evil.example");
        request.addHeader(FORWARDED_HOST, "localhost:5173");

        assertThatThrownBy(() -> originGuard.validate(request))
                .isInstanceOfSatisfying(AuthException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(AuthErrorCode.FORBIDDEN));
    }

    @Test
    void should_reject_when_origin_and_referer_missing() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServerName("localhost");

        assertThatThrownBy(() -> originGuard.validate(request))
                .isInstanceOf(AuthException.class);
    }

    private MockHttpServletRequest request(@NonNull String origin) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setServerName("localhost");
        request.addHeader(ORIGIN, origin);
        return request;
    }
}
