package com.example.auth.core.config;

/**
 * 登录方式。
 */
public enum GrantType {

    /** 账号密码。 */
    PASSWORD,

    /** 短信验证码。 */
    SMS,

    /** 微信手机号快速验证。 */
    WECHAT_PHONE,

    /** 密码校验后绑定微信。 */
    PASSWORD_WECHAT_BIND,

    /** 微信 openid 免密登录。 */
    WECHAT_OPENID
}
