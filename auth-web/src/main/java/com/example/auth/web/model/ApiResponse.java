package com.example.auth.web.model;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 统一响应体。
 *
 * @param code    业务码，0 表示成功
 * @param message 提示
 * @param data    数据
 * @param <T>     数据类型
 */
@Schema(description = "统一响应体")
public record ApiResponse<T>(
        @Schema(description = "业务码，0 表示成功", example = "0") int code,
        @Schema(description = "提示信息", example = "ok") String message,
        @Schema(description = "数据") T data) {

    /**
     * 成功响应。
     *
     * @param data 数据
     * @param <T>  类型
     * @return 响应体
     */
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "ok", data);
    }

    /**
     * 失败响应。
     *
     * @param code    业务码
     * @param message 提示
     * @param data    附加数据
     * @param <T>     类型
     * @return 响应体
     */
    public static <T> ApiResponse<T> error(int code, String message, T data) {
        return new ApiResponse<>(code, message, data);
    }
}
