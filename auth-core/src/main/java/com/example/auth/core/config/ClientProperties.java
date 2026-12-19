package com.example.auth.core.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import lombok.Getter;
import lombok.Setter;

/**
 * 单个端的认证配置。
 */
@Getter
@Setter
public class ClientProperties {

    /** 该端认证接口的路径前缀，必须以 / 开头。 */
    private String path;

    /** JWT audience，缺省取 clientId。 */
    private String audience;

    /** refresh token 传输方式。 */
    private TransportType transport = TransportType.BODY;

    /** 允许的登录方式。 */
    private List<GrantType> grants = new ArrayList<>();

    /** 微信应用凭据名，对应 app.auth.wechat.apps 的 key；启用任一微信 grant 时必填。 */
    private String wechatApp;

    /** access token 有效期，最大 30 分钟。 */
    private Duration accessTtl = Duration.ofMinutes(30);

    /** refresh 空闲有效期。 */
    private Duration refreshIdleTtl = Duration.ofDays(7);

    /** refresh 绝对有效期。 */
    private Duration refreshAbsoluteTtl = Duration.ofDays(7);
}
