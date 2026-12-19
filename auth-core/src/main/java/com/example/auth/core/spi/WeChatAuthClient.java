package com.example.auth.core.spi;

/**
 * 微信接口客户端 SPI，由 auth-wechat 提供实现。
 */
public interface WeChatAuthClient {

    /**
     * 用手机号 code 换取手机号。
     *
     * @param phoneCode 手机号 code
     * @param appKey    微信应用凭据名，对应 app.auth.wechat.apps 的 key
     * @return 手机号
     */
    String getPhoneNumber(String phoneCode, String appKey);

    /**
     * 用 wx.login code 换取 openid。
     *
     * @param jsCode 登录 code
     * @param appKey 微信应用凭据名，对应 app.auth.wechat.apps 的 key
     * @return openid
     */
    String getOpenid(String jsCode, String appKey);
}
