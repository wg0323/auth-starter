package com.example.auth.core.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * 认证配置根节点，对应 app.auth。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.auth")
public class AuthProperties {

    /** 签发方标识，写入 JWT 的 iss。 */
    private String issuer;

    /** 当前签名密钥的 kid。 */
    private String keyId = "k1";

    /** 当前签名密钥，至少 32 字节。 */
    private String secret;

    /** 轮换期旧密钥的 kid。 */
    private String previousKeyId;

    /** 轮换期旧密钥。 */
    private String previousSecret;

    /** 时钟偏移。 */
    private Duration clockSkew = Duration.ofSeconds(60);

    /** 刷新宽限窗口。 */
    private Duration refreshGrace = Duration.ofSeconds(30);

    /** 单用户单端最大活跃会话数。 */
    private int maxSessionsPerClient = 5;

    /** 是否把 Long/long 全局序列化为字符串，存量项目可关闭。 */
    private boolean longToString = true;

    /** 强制改密时仍可访问的路径前缀。 */
    private List<String> mustChangePasswordWhitelist = new ArrayList<>();

    /** 额外放行的 Ant 路径，用于支付回调等业务公开接口。 */
    private List<String> permitPaths = new ArrayList<>();

    /** 仅放行 GET/HEAD 的 Ant 路径，用于可选登录的公共读接口；允许位于 client 根路径下。 */
    private List<String> permitGetPaths = new ArrayList<>();

    /** 雪花 ID 的 workerId，多实例必须唯一。 */
    private int workerId;

    /** 雪花 ID 的 datacenterId，多实例必须唯一。 */
    private int datacenterId;

    private Cookie cookie = new Cookie();

    private Captcha captcha = new Captcha();

    private Wechat wechat = new Wechat();

    private Cleanup cleanup = new Cleanup();

    private Endpoints endpoints = new Endpoints();

    private Map<String, ClientProperties> clients = new LinkedHashMap<>();

    public boolean isProd(Environment environment) {
        return environment.acceptsProfiles(Profiles.of("prod"));
    }

    @Getter
    @Setter
    public static class Cookie {

        /** 固定 true，任何 profile 下配 false 都启动失败。 */
        private boolean secure = true;

        /** SameSite 取值。 */
        private String sameSite = "Strict";

        /** 留空表示不设置 Domain。 */
        private String domain = "";
    }

    @Getter
    @Setter
    public static class Captcha {

        private boolean enabled = true;

        private String provider = "slider";

        /** 第几次失败后要求滑块。 */
        private int requiredAfterFailures = 3;

        /** 登录票据有效期。 */
        private Duration ticketTtl = Duration.ofMinutes(2);

        /** 是否在验证码服务不可用时放行，固定 false。 */
        private boolean failOpen = false;
    }

    @Getter
    @Setter
    public static class Wechat {

        /** 仅 dev/test 可为 true。 */
        private boolean mockEnabled;

        /** 命名微信应用凭据，key 由 clients[].wechat-app 引用。 */
        private Map<String, App> apps = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class App {

        private String appid;

        private String secret;
    }

    @Getter
    @Setter
    public static class Cleanup {

        /** 是否启用每日清理任务。 */
        private boolean enabled = true;
    }

    @Getter
    @Setter
    public static class Endpoints {

        /** 是否按 clients[].path 自动注册认证端点；业务自行实现时关闭。 */
        private boolean enabled = true;
    }
}
