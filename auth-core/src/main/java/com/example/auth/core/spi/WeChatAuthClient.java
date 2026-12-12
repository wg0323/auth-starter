package com.example.auth.core.spi;

/**
 * 微信接口客户端 SPI，由 auth-wechat 提供实现。
 */
public interface WeChatAuthClient {

    /**
     * 用手机号 code 换取手机号。
     *
     * @param phoneCode 手机号 code
     * @param app       小程序类型
     * @return 手机号
     */
    String getPhoneNumber(String phoneCode, WeChatApp app);

    /**
     * 用 wx.login code 换取 openid。
     *
     * @param jsCode 登录 code
     * @param app    小程序类型
     * @return openid
     */
    String getOpenid(String jsCode, WeChatApp app);

    /**
     * 小程序类型。
     */
    enum WeChatApp {

        /** 顾客端。 */
        CUSTOMER,

        /** 商家端。 */
        MERCHANT
    }
}
