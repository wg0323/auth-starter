package com.example.auth.web.vo;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 登录用户摘要。
 *
 * @param id          用户 ID
 * @param clientId    端标识
 * @param displayName 展示名
 */
@Schema(description = "登录用户摘要")
public record UserVO(
        @Schema(description = "用户 ID", type = "string", example = "1")
        @JsonSerialize(using = ToStringSerializer.class) Long id,
        @Schema(description = "端标识", example = "admin") String clientId,
        @Schema(description = "展示名", example = "店长") String displayName) {
}
