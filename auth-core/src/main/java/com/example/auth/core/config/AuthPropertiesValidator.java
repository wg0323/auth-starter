package com.example.auth.core.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.example.auth.core.util.AuthPathUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.util.StringUtils;

/**
 * 启动校验：配置不合法直接失败，不允许带病运行。
 */
@Slf4j
public class AuthPropertiesValidator implements InitializingBean {

    private static final int MIN_SECRET_BYTES = 32;
    private static final Duration MAX_ACCESS_TTL = Duration.ofMinutes(30);
    private static final Duration MIN_REFRESH_IDLE_TTL = Duration.ofMinutes(1);
    private static final Duration MIN_GRACE = Duration.ofSeconds(5);
    private static final Duration MAX_GRACE = Duration.ofSeconds(60);
    private static final int MAX_NODE_ID = 31;

    private final AuthProperties properties;

    private final Environment environment;

    public AuthPropertiesValidator(AuthProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @Override
    public void afterPropertiesSet() {
        validate();
    }

    /**
     * 执行全部校验。
     */
    public void validate() {
        require(StringUtils.hasText(properties.getIssuer()), "issuer 不能为空");
        require(StringUtils.hasText(properties.getKeyId()), "key-id 不能为空");
        require(properties.getSecret() != null
                        && properties.getSecret().getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                        >= MIN_SECRET_BYTES,
                "secret 至少 32 字节");
        require(properties.getWorkerId() >= 0 && properties.getWorkerId() <= MAX_NODE_ID,
                "worker-id 必须在 0~31 之间");
        require(properties.getDatacenterId() >= 0 && properties.getDatacenterId() <= MAX_NODE_ID,
                "datacenter-id 必须在 0~31 之间");
        require(properties.getCookie().isSecure(), "cookie.secure 必须为 true，任何 profile 都不允许关闭");
        require(!properties.getCaptcha().isFailOpen(), "captcha.fail-open 必须为 false");
        require(properties.getCaptcha().getRequiredAfterFailures() >= 1,
                "captcha.required-after-failures 必须大于等于 1");
        require(properties.getRefreshGrace().compareTo(MIN_GRACE) >= 0
                        && properties.getRefreshGrace().compareTo(MAX_GRACE) <= 0,
                "refresh-grace 必须在 5~60 秒之间");
        require(properties.getMaxSessionsPerClient() >= 1, "max-sessions-per-client 必须大于等于 1");
        validatePreviousKey();
        validateClients();
        ensureWhitelistDefaults();
        validateWhitelist();
        validatePermitPaths();
        validatePermitGetPaths();
        validateMockProfile();
        if (properties.isProd(environment)) {
            if (properties.getWorkerId() == 0 && properties.getDatacenterId() == 0) {
                log.warn("prod 下 worker-id 与 datacenter-id 均为 0；多实例部署会生成重复雪花 ID，"
                        + "请为每个实例注入唯一值");
            }
            if (!properties.getCaptcha().isEnabled()) {
                log.warn("prod 下 captcha.enabled=false，登录仅剩账号/IP 限流；对外开放登录入口前请开启滑块");
            }
        }
    }

    private void validatePreviousKey() {
        boolean hasPreviousId = StringUtils.hasText(properties.getPreviousKeyId());
        boolean hasPreviousSecret = StringUtils.hasText(properties.getPreviousSecret());
        require(hasPreviousId == hasPreviousSecret, "previous-key-id 与 previous-secret 必须成对配置");
        if (hasPreviousSecret) {
            require(properties.getPreviousSecret().getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                    >= MIN_SECRET_BYTES, "previous-secret 至少 32 字节");
        }
    }

    private void validateClients() {
        Map<String, ClientProperties> clients = properties.getClients();
        require(clients != null && !clients.isEmpty(), "clients 不能为空");
        List<String> paths = new ArrayList<>();
        for (Map.Entry<String, ClientProperties> entry : clients.entrySet()) {
            String clientId = entry.getKey();
            ClientProperties client = entry.getValue();
            require(clientId != null && clientId.matches("[A-Za-z0-9_-]{1,32}"),
                    "client 标识必须为 1~32 位字母数字、下划线或短横线");
            require(client != null, "client " + clientId + " 配置不能为空");
            require(StringUtils.hasText(client.getPath()) && client.getPath().startsWith("/"),
                    "client " + clientId + " 的 path 必须以 / 开头");
            require(client.getGrants() != null,
                    "client " + clientId + " 的 grants 不能为 null；外部登录专用端请配置 grants: []");
            if (client.getGrants().isEmpty()) {
                log.warn("client {} 未配置内置 grant，/login 将拒绝所有内置登录；仅 loginVerified 等外部流程可用",
                        clientId);
            }
            require(client.getAccessTtl() != null && !client.getAccessTtl().isNegative()
                            && !client.getAccessTtl().isZero()
                            && client.getAccessTtl().compareTo(MAX_ACCESS_TTL) <= 0,
                    "client " + clientId + " 的 access-ttl 必须大于 0 且不超过 30 分钟");
            require(client.getRefreshIdleTtl() != null
                            && client.getRefreshIdleTtl().compareTo(MIN_REFRESH_IDLE_TTL) >= 0,
                    "client " + clientId + " 的 refresh-idle-ttl 不能小于 1 分钟");
            require(client.getRefreshAbsoluteTtl() != null
                            && client.getRefreshIdleTtl().compareTo(client.getRefreshAbsoluteTtl()) <= 0,
                    "client " + clientId + " 的 refresh-idle-ttl 不能大于 refresh-absolute-ttl");
            if (!StringUtils.hasText(client.getAudience())) {
                client.setAudience(clientId);
            }
            for (String other : paths) {
                require(!client.getPath().startsWith(other) && !other.startsWith(client.getPath()),
                        "client " + clientId + " 的 path 与其他端冲突");
            }
            paths.add(client.getPath());
        }
    }

    private void ensureWhitelistDefaults() {
        List<String> whitelist = properties.getMustChangePasswordWhitelist();
        if (whitelist != null && !whitelist.isEmpty()) {
            return;
        }
        whitelist = new ArrayList<>();
        properties.setMustChangePasswordWhitelist(whitelist);
        for (ClientProperties client : properties.getClients().values()) {
            whitelist.add(client.getPath() + "/**");
        }
        log.info("must-change-password-whitelist 未配置，已默认放行各端认证路径：{}", whitelist);
    }

    private void validateWhitelist() {
        List<String> whitelist = properties.getMustChangePasswordWhitelist();
        require(whitelist != null && !whitelist.isEmpty(), "must-change-password-whitelist 不能为空");
        for (Map.Entry<String, ClientProperties> entry : properties.getClients().entrySet()) {
            String probe = entry.getValue().getPath() + "/probe";
            require(AuthPathUtils.matchesAny(whitelist, probe),
                    "must-change-password-whitelist 未覆盖 client " + entry.getKey() + " 的认证路径");
        }
    }

    private void validatePermitPaths() {
        List<String> paths = properties.getPermitPaths();
        if (paths == null) {
            return;
        }
        for (String path : paths) {
            require(StringUtils.hasText(path) && path.equals(path.trim()) && path.startsWith("/"),
                    "permit-paths 的每一项不能有首尾空白且必须以 / 开头");
            for (Map.Entry<String, ClientProperties> entry : properties.getClients().entrySet()) {
                require(!matchesProtected(path, entry.getValue().getPath()),
                        "permit-paths 不能放宽 client " + entry.getKey() + " 的受保护路径：" + path);
                if (isUnderClientRoot(path, entry.getValue().getPath())) {
                    log.warn("permit-paths 中的 {} 位于 client {} 根路径下，所有 HTTP 方法都会匿名放行；"
                                    + "如只需放行 GET，请改用 permit-get-paths",
                            path, entry.getKey());
                }
            }
        }
    }

    private void validatePermitGetPaths() {
        List<String> paths = properties.getPermitGetPaths();
        if (paths == null) {
            return;
        }
        for (String path : paths) {
            require(StringUtils.hasText(path) && path.equals(path.trim()) && path.startsWith("/"),
                    "permit-get-paths 的每一项不能有首尾空白且必须以 / 开头");
            for (Map.Entry<String, ClientProperties> entry : properties.getClients().entrySet()) {
                require(!matchesProtected(path, entry.getValue().getPath()),
                        "permit-get-paths 不能放宽 client " + entry.getKey() + " 的受保护路径：" + path);
            }
        }
    }

    private void validateMockProfile() {
        if (!properties.getWechat().isMockEnabled()) {
            return;
        }
        if (properties.isProd(environment)) {
            throw new IllegalStateException("认证配置非法：prod 下不允许开启微信 Mock 登录");
        }
        require(environment.acceptsProfiles(Profiles.of("dev", "test")),
                "wechat.mock-enabled=true 但当前未激活 dev/test profile，Mock 客户端不会注册；"
                        + "请激活 dev/test 或关闭 mock-enabled");
    }

    private boolean isUnderClientRoot(String pattern, String clientPath) {
        String root = AuthPathUtils.clientRoot(clientPath);
        if (root == null || root.indexOf('/', 1) <= 0) {
            return false;
        }
        return pattern.equals(root) || pattern.startsWith(root + "/") || pattern.startsWith(root + "/*");
    }

    private boolean matchesProtected(String pattern, String clientPath) {
        String root = AuthPathUtils.clientRoot(clientPath);
        return AuthPathUtils.matchesAny(List.of(pattern), root + "/probe")
                || AuthPathUtils.matchesAny(List.of(pattern), clientPath + "/sessions")
                || AuthPathUtils.matchesAny(List.of(pattern), clientPath + "/info")
                || AuthPathUtils.matchesAny(List.of(pattern), clientPath + "/refresh")
                || AuthPathUtils.matchesAny(List.of(pattern), clientPath + "/logout")
                || AuthPathUtils.matchesAny(List.of(pattern), clientPath + "/logout-all");
    }

    private void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException("认证配置非法：" + message);
        }
    }
}
