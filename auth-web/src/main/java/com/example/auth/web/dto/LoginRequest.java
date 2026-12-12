package com.example.auth.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 登录请求。
 *
 * @param grantType     登录方式
 * @param username      账号
 * @param password      密码
 * @param smsCode       短信验证码
 * @param phoneCode     微信手机号 code
 * @param code          微信登录 code
 * @param deviceId      设备标识
 * @param captchaTicket 滑块票据
 */
@Schema(description = "登录请求")
public record LoginRequest(
        @Schema(description = "登录方式：password/sms/wechat_phone/password_wechat_bind/wechat_openid",
                example = "password", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "grantType 不能为空")
        String grantType,

        @Schema(description = "账号", example = "admin")
        @Size(max = 64, message = "username 长度不能超过 64")
        String username,

        @Schema(description = "密码", example = "******")
        @Size(max = 128, message = "password 长度不能超过 128")
        String password,

        @Schema(description = "短信验证码", example = "123456")
        @Size(max = 16, message = "smsCode 长度不能超过 16")
        String smsCode,

        @Schema(description = "微信手机号 code")
        @Size(max = 128, message = "phoneCode 长度不能超过 128")
        String phoneCode,

        @Schema(description = "微信登录 code")
        @Size(max = 128, message = "code 长度不能超过 128")
        String code,

        @Schema(description = "客户端生成的设备标识", example = "9f1c2a7e-1a2b-4c3d-8e9f-0a1b2c3d4e5f")
        @Pattern(regexp = "^[A-Za-z0-9_-]{8,64}$", message = "deviceId 必须为 8~64 位字母数字、下划线或短横线")
        String deviceId,

        @Schema(description = "滑块通过后的登录票据", example = "ct_7f3a")
        @Size(max = 64, message = "captchaTicket 长度不能超过 64")
        String captchaTicket) {
}
