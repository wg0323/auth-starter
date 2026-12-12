package com.example.auth.testapp;

import com.example.auth.web.vo.UserVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 关闭全局 Long→String 时，认证响应的 user.id 仍必须是字符串。
 */
class UserVOJsonTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldSerializeUserIdAsStringWithoutGlobalCustomizer() throws Exception {
        String json = objectMapper.writeValueAsString(new UserVO(1234567890123456789L, "admin", "店长"));
        assertTrue(json.contains("\"id\":\"1234567890123456789\""), json);
        assertTrue(json.contains("\"displayName\":\"店长\""), json);
    }
}
