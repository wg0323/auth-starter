package com.example.auth.core.model;

import com.example.auth.core.config.GrantType;
import lombok.Builder;

/**
 * 登录请求的领域模型，由 starter 构造后交给业务 PrincipalLoader。
 *
 * @param grantType      登录方式
 * @param clientId       端标识
 * @param username       账号
 * @param password       密码
 * @param smsCode        短信验证码
 * @param phoneCode      微信手机号 code
 * @param wxCode         微信登录 code
 * @param deviceId       客户端生成的设备标识
 * @param ip             来源 IP
 * @param userAgent      User-Agent
 * @param verifiedPhone  已由 starter 换取的手机号
 * @param verifiedOpenid 已由 starter 换取的 openid
 */
@Builder
public record LoginCommand(GrantType grantType, String clientId, String username, String password,
                           String smsCode, String phoneCode, String wxCode, String deviceId,
                           String ip, String userAgent, String verifiedPhone, String verifiedOpenid) {
}
