package com.example.auth.web.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.example.auth.core.error.AuthErrorCode;
import com.example.auth.web.model.ApiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/**
 * 过滤器与入口点共用的 JSON 响应写出器。
 */
@RequiredArgsConstructor
public class AuthResponseWriter {

    private final ObjectMapper objectMapper;

    /**
     * 写出错误响应。
     *
     * @param response 响应
     * @param code     错误码
     * @throws IOException IO 异常
     */
    public void write(HttpServletResponse response, AuthErrorCode code) throws IOException {
        write(response, code, null);
    }

    /**
     * 写出错误响应。
     *
     * @param response 响应
     * @param code     错误码
     * @param data     附加数据
     * @throws IOException IO 异常
     */
    public void write(HttpServletResponse response, AuthErrorCode code, Map<String, Object> data) throws IOException {
        response.setStatus(code.getHttpStatus());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        objectMapper.writeValue(response.getWriter(), ApiResponse.error(code.getCode(), code.getMessage(), data));
    }
}
