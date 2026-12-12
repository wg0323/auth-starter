package com.example.auth.core.model;

/**
 * 登录接口请求的领域模型。
 *
 * @param grantType     登录方式
 * @param username      账号
 * @param password      密码
 * @param smsCode       短信验证码
 * @param phoneCode     微信手机号 code
 * @param wxCode        微信登录 code
 * @param deviceId      设备标识
 * @param captchaTicket 滑块票据
 */
public record LoginRequestData(String grantType, String username, String password, String smsCode,
                               String phoneCode, String wxCode, String deviceId, String captchaTicket) {
}
