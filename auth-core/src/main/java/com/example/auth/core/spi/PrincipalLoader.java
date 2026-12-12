package com.example.auth.core.spi;

import com.example.auth.core.model.AuthPrincipal;
import com.example.auth.core.model.LoginCommand;

/**
 * 业务侧身份加载 SPI。密码登录时必须在账号不存在时也执行一次 BCrypt。
 */
public interface PrincipalLoader {

    /**
     * 加载登录身份。
     *
     * @param command 登录命令
     * @return 认证主体
     */
    AuthPrincipal load(LoginCommand command);
}
