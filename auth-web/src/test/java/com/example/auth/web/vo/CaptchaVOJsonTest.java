package com.example.auth.web.vo;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.web.AuthAutoConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import static org.assertj.core.api.Assertions.assertThat;

class CaptchaVOJsonTest {

    private final ObjectMapper objectMapper = objectMapperWithLongToString();

    @Test
    void should_serialize_captcha_expires_in_as_number_when_long_to_string_enabled() throws Exception {
        String json = objectMapper.writeValueAsString(new CaptchaVO("id", "SLIDER", "bg", "tpl",
                300, 150, 50, 50, 120));

        assertThat(json).contains("\"expiresIn\":120");
        assertThat(json).doesNotContain("\"expiresIn\":\"120\"");
    }

    @Test
    void should_serialize_captcha_ticket_expires_in_as_number_when_long_to_string_enabled() throws Exception {
        String json = objectMapper.writeValueAsString(new CaptchaTicketVO("ticket", 120));

        assertThat(json).contains("\"expiresIn\":120");
        assertThat(json).doesNotContain("\"expiresIn\":\"120\"");
    }

    private static ObjectMapper objectMapperWithLongToString() {
        Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
        new AuthAutoConfiguration()
                .authLongToStringCustomizer(new AuthProperties())
                .customize(builder);
        return builder.build();
    }
}
