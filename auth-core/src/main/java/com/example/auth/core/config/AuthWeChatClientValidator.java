package com.example.auth.core.config;

import java.util.Map;

import com.example.auth.core.spi.WeChatAuthClient;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;

/**
 * 启动校验：配置了微信 grant 时必须存在 WeChatAuthClient 实现。
 */
@RequiredArgsConstructor
public class AuthWeChatClientValidator implements SmartInitializingSingleton {

    private final AuthProperties properties;

    private final ObjectProvider<WeChatAuthClient> weChatClientProvider;

    @Override
    public void afterSingletonsInstantiated() {
        if (weChatClientProvider.getIfAvailable() != null) {
            return;
        }
        if (properties.getClients() == null) {
            return;
        }
        for (Map.Entry<String, ClientProperties> entry : properties.getClients().entrySet()) {
            ClientProperties client = entry.getValue();
            if (client == null || client.getGrants() == null) {
                continue;
            }
            for (GrantType grant : client.getGrants()) {
                if (isWechatGrant(grant)) {
                    throw new IllegalStateException("认证配置非法：client " + entry.getKey() + " 启用 " + grant
                            + "，但容器中没有 WeChatAuthClient；请引入 auth-wechat 或自定义实现");
                }
            }
        }
    }

    private boolean isWechatGrant(GrantType grant) {
        return grant == GrantType.WECHAT_PHONE
                || grant == GrantType.WECHAT_OPENID
                || grant == GrantType.PASSWORD_WECHAT_BIND;
    }
}
