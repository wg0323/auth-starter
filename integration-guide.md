# auth-starter 接入指南

> 这份文档面向第一次接入 auth-starter 的业务项目。按本文做完，你会得到一套可运行的认证模块：登录、刷新、登出、会话管理、限流、滑块、审计与微信登录都已接通，并有一致性测试兜底。后端首次接入约 0.5~1 天。
>
> 适用范围：JDK 17 + Spring Boot 3.5.x（Spring MVC）+ MySQL 8.0/8.4 + Redis 6.2 及以上，starter 版本 1.1.1。Spring Boot 2.x 项目先升级到 3.x 再接入。
>
> 在新项目里被要求接入 auth-starter 时，按本文执行即可，不需要通读 auth-starter 源码；本文没写到的细节再查文末「源码索引」。

## 目录

- [先看边界与硬性约定](#先看边界与硬性约定)
- [接入清单](#接入清单)
- [安装与依赖](#安装与依赖)
- [初始化数据库](#初始化数据库)
- [写配置](#写配置)
- [实现 SPI](#实现-spi)
- [业务代码配合](#业务代码配合)
- [内置端点与错误码](#内置端点与错误码)
- [前端对接](#前端对接)
- [一致性测试与验收](#一致性测试与验收)
- [部署要点](#部署要点)
- [常见问题](#常见问题)
- [源码索引](#源码索引)

## 先看边界与硬性约定

starter 负责协议与会话，业务负责账号与权限。接入前先确认分工，避免两边重复实现或互相覆盖。

| 范围 | 由谁负责 | 具体内容 |
| --- | --- | --- |
| 协议层 | starter | access/refresh 签发与校验、refresh 一次性消费与轮换、并发宽限、重放检测、会话管理、限流、滑块票据、审计、`/api/**` Security 链、端角色绑定、认证端点 |
| 身份层 | 业务 | 账号表、密码与短信码校验、账号启用状态、强制改密标记、全局用户 ID、权限码、业务数据归属校验、业务 `AuthException` 转换 |

硬性约定：

- 业务项目不要再定义覆盖 `/api/**` 的 `SecurityFilterChain`。starter 已注册两条链：主链匹配 `/api/**`，另一条只匹配各端 `{path}/logout` 且不解析 Bearer，保证 access 过期也能登出。
- `clients[].path` 放在 `/api/` 下，例如 `/api/admin/auth`。主链只匹配 `/api/` 开头；端根路径（如 `/api/admin`）会自动要求 `ROLE_CLIENT_ADMIN`。
- 所有端的 `userId` 必须全局唯一（统一雪花 ID 或 UUID 主键），不能手工插入 1/2/3 这类小 ID。`auth_user_state`、`auth:state:{uid}`、`auth:ver:{uid}` 都按 userId 共享，不同账号域同号会互相踢下线。
- 不要单独引入 jjwt，也不要锁死 Spring Security 版本。starter 传递 jjwt 0.13.0；存量父 POM 里如锁定 jjwt 0.11.x，先删掉该管理项。
- 认证端点路径不要与业务 Controller 重复，冲突会在启动时报错。
- 业务 Controller 抛出的 `AuthException` 不会进入 starter 的异常 advice，需由业务全局 advice 转换，见「业务代码配合」。
- refresh token 按端存入 HttpOnly Cookie 或客户端安全存储；禁止放进 `localStorage`、URL、日志、埋点或交给第三方 SDK。access token 只放内存。

端与传输方式：

| 端 | `transport` | refresh token 位置 | 请求 `deviceId` | 常见 `grants` |
| --- | --- | --- | --- | --- |
| PC 管理后台（Vue 3 + Element Plus） | `cookie` | HttpOnly Cookie `__Secure-co_rt_{clientId}`，Path 为 `{clients[].path}` | 不需要 | `password` |
| Web H5（与 API 同域） | `cookie` | 同上 | 不需要 | `sms`、`password` |
| 小程序 / uni-app / Android | `body` | 小程序 storage、Android Keystore 等客户端存储 | 登录与刷新都必须带，且两处一致 | `wechat_phone`、`wechat_openid`、`password_wechat_bind`、`sms`、`password` |

cookie 属性固定为 `HttpOnly`、`Secure`、`SameSite=Strict`、`Path={client.path}`、`Max-Age=refresh-absolute-ttl`，不设 `Domain`。`__Secure-` 前缀的 Cookie 只在 HTTPS 或 `localhost` 下生效，`app.auth.cookie.secure` 固定为 `true`，开发环境也不关闭。cookie 模式的 `/refresh`、`/logout` 会校验 `Origin` 与请求 Host 同源，`Origin` 缺失时回退比对 `Referer`，两者都缺失返回 40301。

## 接入清单

按顺序做完以下步骤即可，卡住时对照「常见问题」。

1. 在 auth-starter 仓库执行 `mvn install`，把 1.1.1 安装到本地 Maven 仓库。
2. 在业务库执行三张 auth 表的 DDL（见「初始化数据库」）。
3. 业务 `pom.xml` 加依赖：`auth-web` 必需；微信登录加 `auth-wechat`；启用滑块加 tianai starter；测试加 `auth-test`。
4. 写 `application.yml`：可以先复制「单端最小配置」，多端项目复制「多端完整模板」。
5. 实现 `PrincipalLoader`、`AuthStateProvider` 两个必需 SPI；使用滑块或方法级权限时再补 `CaptchaVerifier`、`PermissionProvider`。
6. 业务代码对接改密、停用、当前用户与放行路径。
7. 前端按 cookie 或 body 模式对接，处理单飞刷新与滑块。
8. 继承 `AuthConsistencyTestSupport` 跑一致性用例，并按「交付检查清单」逐项确认。

## 安装与依赖

### 安装 starter 到本地仓库

业务项目通过 Maven 坐标消费 starter，其他机器或新环境需要先从 auth-starter 仓库安装一次。

```bash
# 在 auth-starter 仓库根目录执行：安装 auth-core / auth-web / auth-wechat / auth-test 四个模块，
# -DskipTests 只跳过运行 starter 自身测试，仍会编译并安装 jar
mvn install -DskipTests
```

执行前确认 `mvn -v` 显示 Java 17。JDK 23 及以上默认关闭隐式注解处理，Lombok 不生效，编译会报找不到构造器或 `log`。

成功时输出 `BUILD SUCCESS`，本地仓库可见以下文件（Windows 路径以 `%USERPROFILE%` 开头）：

```text
%USERPROFILE%\.m2\repository\com\example\auth\auth-web\1.1.1\auth-web-1.1.1.jar
```

需要同时验证 starter 自身时执行 `mvn install`：仓库固定 `maven.test.skip=false`，会运行全部测试，默认需要本机 Docker（Testcontainers）；没有 Docker 时按 README 设置 `AUTH_TEST_LOCAL=true` 复用本地 MySQL 与 Redis。

### 业务项目依赖

```xml
<!-- 必需：认证 Web 层；传递 auth-core 以及 Spring Security、JDBC、Redis、jjwt 依赖 -->
<dependency>
    <groupId>com.example.auth</groupId>
    <artifactId>auth-web</artifactId>
    <version>1.1.1</version>
</dependency>

<!-- 小程序/微信登录需要；纯账号密码项目不加 -->
<dependency>
    <groupId>com.example.auth</groupId>
    <artifactId>auth-wechat</artifactId>
    <version>1.1.1</version>
</dependency>

<!-- 启用滑块验证码时需要；starter 只定义 CaptchaVerifier 接口 -->
<dependency>
    <groupId>cloud.tianai.captcha</groupId>
    <artifactId>tianai-captcha-springboot-starter</artifactId>
    <version>1.5.6</version>
</dependency>

<!-- 测试作用域：一致性测试基类 AuthConsistencyTestSupport -->
<dependency>
    <groupId>com.example.auth</groupId>
    <artifactId>auth-test</artifactId>
    <version>1.1.1</version>
    <classifier>tests</classifier>
    <scope>test</scope>
</dependency>
```

依赖注意事项：

- 不需要单独引 `auth-core`，`auth-web` 会传递；不要单独声明 `spring-boot-starter-security` 版本。
- `clients[].grants` 里出现 `wechat_phone`、`wechat_openid`、`password_wechat_bind` 时，容器中必须有 `WeChatAuthClient` Bean，否则启动失败。引入 `auth-wechat` 即自动装配；想自己实现时提供一个 `WeChatAuthClient` Bean 覆盖内置实现。
- 滑块默认开启（`app.auth.captcha.enabled=true`）。不引入 tianai 时 `CaptchaEndpointConfiguration` 不会装配，`/captcha` 端点不存在，但连续登录失败后仍会要求票据，结果是持续 40112。暂不启用滑块就在配置里设 `app.auth.captcha.enabled: false`。
- `auth-test` 必须带 `<classifier>tests</classifier>` 与 `test` 作用域。

## 初始化数据库

三张表由人工执行一次，应用启动不会自动建表。MySQL 8.0 与 8.4 通用，脚本可直接存为业务项目的 `db/auth.sql`。

```sql
-- ============================================================
-- auth-starter 数据库初始化脚本
-- 适用：MySQL 8.0 / 8.4
-- 执行方式：人工执行，应用启动不自动建表
-- 顺序：auth_refresh_token -> auth_user_state -> auth_audit_log
-- ============================================================

CREATE TABLE `auth_refresh_token` (
  `id`                  BIGINT UNSIGNED NOT NULL COMMENT '雪花 ID',
  `token_hash`          CHAR(64)     CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '刷新令牌 SHA-256 十六进制',
  `family_id`           CHAR(36)     CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '会话族，等于 access token 的 sid',
  `user_id`             BIGINT UNSIGNED NOT NULL COMMENT '用户 ID',
  `client_id`           VARCHAR(32)  NOT NULL COMMENT '端标识，如 admin/app/merchant/web/mobile',
  `device_id`           VARCHAR(64)  NOT NULL COMMENT '客户端生成的会话标识（UUID），用于宽限比对/审计归因/设备策略，非认证因子',
  `device_name`         VARCHAR(128) NULL COMMENT '设备名称，由服务端从 UA 解析生成，仅用于会话列表展示',
  `ip`                  VARCHAR(45)  NULL COMMENT '签发或最近使用 IP',
  `user_agent`          VARCHAR(255) NULL COMMENT '截断并去控制字符后的 UA',
  `create_time`         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '签发时间',
  `update_time`         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  `last_used_at`        DATETIME(3)  NULL COMMENT '最近一次刷新时间',
  `idle_expires_at`     DATETIME(3)  NOT NULL COMMENT '空闲过期时间',
  `absolute_expires_at` DATETIME(3)  NOT NULL COMMENT '绝对过期时间，轮换时原样继承',
  `used_at`             DATETIME(3)  NULL COMMENT '被消费时间，非空即视为已使用',
  `replaced_by_hash`    CHAR(64)     CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '轮换后继 token 的哈希',
  `revoked_at`          DATETIME(3)  NULL COMMENT '撤销时间',
  `revoke_reason`       VARCHAR(32)  NULL COMMENT 'LOGOUT/REUSE/PASSWORD_CHANGE/ADMIN/KICK',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_token_hash` (`token_hash`),
  KEY `idx_family` (`family_id`),
  KEY `idx_user_client` (`user_id`, `client_id`, `revoked_at`, `absolute_expires_at`),
  KEY `idx_expire` (`absolute_expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='刷新令牌会话';

CREATE TABLE `auth_user_state` (
  `user_id`                 BIGINT UNSIGNED  NOT NULL COMMENT '用户 ID',
  `auth_version`            BIGINT           NOT NULL DEFAULT 0 COMMENT '认证版本，变更即 +1，旧 access 立刻失效',
  `is_must_change_password` TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '是否必须改密：0-否，1-是',
  `create_time`             DATETIME(3)      NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time`             DATETIME(3)      NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='账号认证状态';

CREATE TABLE `auth_audit_log` (
  `id`           BIGINT UNSIGNED NOT NULL COMMENT '雪花 ID',
  `event_type`   VARCHAR(32)  NOT NULL COMMENT '事件类型，取值见审计事件枚举',
  `result`       VARCHAR(16)  NOT NULL COMMENT 'SUCCESS/FAIL',
  `reason_code`  VARCHAR(32)  NULL COMMENT '失败原因码，如 LOGIN_FAILED/REUSE',
  `client_id`    VARCHAR(32)  NULL COMMENT '端标识',
  `user_id`      BIGINT UNSIGNED NULL COMMENT '用户 ID，匿名失败可为空',
  `account_mask` VARCHAR(64)  NULL COMMENT '手机号/账号脱敏',
  `ip`           VARCHAR(45)  NULL COMMENT '来源 IP',
  `user_agent`   VARCHAR(255) NULL COMMENT '截断并去控制字符后的 UA',
  `device_id`    VARCHAR(64)  NULL COMMENT '设备标识',
  `family_id`    CHAR(36)     CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '会话族',
  `trace_id`     VARCHAR(64)  NULL COMMENT '链路 ID',
  `create_time`  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `update_time`  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_time` (`user_id`, `create_time`),
  KEY `idx_event_time` (`event_type`, `create_time`),
  KEY `idx_ip_time` (`ip`, `create_time`),
  KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='认证审计';
```

执行命令（`myapp` 换成业务库名）：

```bash
# 导入三张表；--default-character-set=utf8mb4 防止中文注释按客户端默认字符集写坏
mysql --default-character-set=utf8mb4 -u root -p myapp < db/auth.sql
```

Windows PowerShell 不支持 `<` 重定向，改用 `cmd` 包装：

```powershell
cmd /c "mysql --default-character-set=utf8mb4 -u root -p myapp < db\auth.sql"
```

账号状态行不需要预先插入，首次登录时 starter 会自动创建（`auth_version=0`）。需要给存量账号强制改密时，按真实雪花 `user_id` 写入或更新 `auth_user_state`，把 `is_must_change_password` 置为 1。

## 写配置

starter 直接复用业务项目已有的 `DataSource`（MySQL）与 `StringRedisTemplate`（Redis），不新建连接池；下面只列认证相关配置。

### 单端最小配置

只有管理后台（cookie 模式、密码登录、启用滑块）的项目可以直接用这份：

```yaml
server:
  forward-headers-strategy: framework   # 反向代理下让 getRemoteAddr() 取到真实 IP

app:
  auth:
    issuer: myapp
    key-id: k1
    secret: ${AUTH_SECRET}              # 至少 32 字节，生产只能由环境变量注入
    worker-id: ${AUTH_WORKER_ID:0}      # 雪花实例号，多实例部署时每个实例必须唯一（0~31）
    datacenter-id: ${AUTH_DATACENTER_ID:0}
    must-change-password-whitelist:     # 强制改密时仍可访问的路径
      - /api/admin/auth/**
      - /api/admin/user/password        # 业务改密接口，替换为实际路径
    clients:
      admin:
        path: /api/admin/auth
        audience: admin
        transport: cookie
        grants: [password]
        access-ttl: 30m
        refresh-idle-ttl: 2h
        refresh-absolute-ttl: 8h

# 以下是 tianai-captcha 自己的配置，不是 starter 的配置项
captcha:
  prefix: auth:captcha:vendor
  init-default-resource: true
  expire:
    default: 120000
  secondary:
    enabled: false
```

配置要点：

- `AUTH_SECRET` 可用 `openssl rand -hex 32` 生成；不要提交真实密钥。
- 使用滑块时保留 tianai 依赖、`captcha` 段并实现 `CaptchaVerifier`；暂不启用滑块时删掉 tianai 依赖与 `captcha` 段，并在 `app.auth` 下加一行 `captcha.enabled: false`。
- `must-change-password-whitelist` 显式配置时必须覆盖每一条 client 认证路径，漏掉会启动失败；业务改密接口也必须列出。不配置时 starter 自动放行各端认证路径并打 INFO 日志。

### 多端完整模板

管理后台、顾客小程序、商家小程序、Web H5、移动端共用一份 starter 时使用这份，按实际端删减：

```yaml
server:
  forward-headers-strategy: framework

app:
  auth:
    issuer: myapp
    key-id: k1
    secret: ${AUTH_SECRET}
    previous-key-id: ${AUTH_SECRET_OLD_ID:}      # 仅密钥轮换期配置，必须与下面成对出现
    previous-secret: ${AUTH_SECRET_OLD:}
    clock-skew: 60s
    refresh-grace: 30s                           # 并发刷新宽限，5~60 秒
    max-sessions-per-client: 5                   # 单用户单端最大活跃会话数，超出踢最旧
    worker-id: ${AUTH_WORKER_ID:0}
    datacenter-id: ${AUTH_DATACENTER_ID:0}
    long-to-string: true                         # 全局 Long/long 转字符串；业务已有策略时设为 false
    must-change-password-whitelist:
      - /api/admin/auth/**
      - /api/admin/user/password
      - /api/app/auth/**
      - /api/merchant/auth/**
      - /api/web/auth/**
      - /api/mobile/auth/**
    permit-paths: []                             # 无身份依赖的业务回调，不能覆盖 client 受保护路径
    permit-get-paths: []                         # 可选登录的公共读接口，只放行 GET/HEAD
    endpoints:
      enabled: true                              # 保留旧登录 Controller 时设 false
    cookie:
      secure: true                               # 固定 true，配 false 启动失败
      same-site: Strict
      domain: ""
    captcha:
      enabled: true
      provider: slider
      required-after-failures: 3
      ticket-ttl: 2m
      fail-open: false                           # 固定 false，配 true 启动失败
    wechat:
      mock-enabled: false                        # 仅 dev/test 可为 true；其他 profile 启动失败
      apps:                                      # 命名微信应用凭据，key 由 client 的 wechat-app 引用
        customer:
          appid: ${WX_APPID:}
          secret: ${WX_APPSECRET:}
        merchant:
          appid: ${WX_MERCHANT_APPID:}
          secret: ${WX_MERCHANT_SECRET:}
    cleanup:
      enabled: true                              # 每日 03:30 清理过期会话与审计
    clients:
      admin:
        path: /api/admin/auth
        audience: admin
        transport: cookie
        grants: [password]
        access-ttl: 30m
        refresh-idle-ttl: 2h
        refresh-absolute-ttl: 8h
      app:
        path: /api/app/auth
        audience: app
        transport: body
        grants: [wechat_phone]
        wechat-app: customer                     # 该端微信 grant 使用的凭据名，对应 wechat.apps 的 key
        access-ttl: 30m
        refresh-idle-ttl: 7d
        refresh-absolute-ttl: 7d
      merchant:
        path: /api/merchant/auth
        audience: merchant
        transport: body
        grants: [password_wechat_bind, wechat_openid]
        wechat-app: merchant
        access-ttl: 30m
        refresh-idle-ttl: 7d
        refresh-absolute-ttl: 7d
      web:
        path: /api/web/auth
        audience: web
        transport: cookie
        grants: [sms, password]
        access-ttl: 30m
        refresh-idle-ttl: 7d
        refresh-absolute-ttl: 7d
      mobile:
        path: /api/mobile/auth
        audience: mobile
        transport: body
        grants: [password, sms]
        access-ttl: 30m
        refresh-idle-ttl: 7d
        refresh-absolute-ttl: 7d

captcha:
  prefix: auth:captcha:vendor
  init-default-resource: true
  expire:
    default: 120000
  secondary:
    enabled: false
```

### 环境变量

| 变量 | 必填 | 说明 |
| --- | --- | --- |
| `AUTH_SECRET` | 是 | 当前签名密钥，至少 32 字节 |
| `AUTH_SECRET_OLD_ID` / `AUTH_SECRET_OLD` | 轮换期 | 旧密钥的 kid 与密钥，必须成对配置，旧密钥同样至少 32 字节 |
| `AUTH_WORKER_ID` / `AUTH_DATACENTER_ID` | 多实例必填 | 0~31；同一集群每个实例的组合必须唯一 |
| `WX_APPID` / `WX_APPSECRET` | `wechat-app: customer` 的端 | 顾客小程序凭据，写入 `app.auth.wechat.apps.customer` |
| `WX_MERCHANT_APPID` / `WX_MERCHANT_SECRET` | `wechat-app: merchant` 的端 | 商家小程序凭据，写入 `app.auth.wechat.apps.merchant`，与顾客端不同 |
| `SPRING_PROFILES_ACTIVE` | 生产 | 生产使用 `prod` |

### 配置项速查

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `app.auth.issuer` | 无（必填） | 写入 JWT 的 `iss` |
| `app.auth.key-id` | `k1` | 当前签名密钥的 kid |
| `app.auth.secret` | 无（必填） | HS256 密钥，至少 32 字节 |
| `app.auth.previous-key-id` / `previous-secret` | 空 | 轮换期旧密钥，必须成对配置 |
| `app.auth.clock-skew` | `60s` | token 校验允许的时钟偏移 |
| `app.auth.refresh-grace` | `30s` | 并发刷新宽限，允许 5~60 秒 |
| `app.auth.max-sessions-per-client` | `5` | 单用户单端最大活跃会话数 |
| `app.auth.long-to-string` | `true` | 全局 `Long`/`long` 序列化为字符串；认证响应的 `user.id` 始终是字符串 |
| `app.auth.must-change-password-whitelist` | 空（自动生成） | 为空时自动放行各端认证路径 `{path}/**`；显式配置须覆盖各端认证路径 |
| `app.auth.permit-paths` | 空 | 全方法匿名放行，只用于无身份依赖回调；不能覆盖 client 受保护路径 |
| `app.auth.permit-get-paths` | 空 | 仅 GET/HEAD 匿名放行，可位于 client 根路径下，不能覆盖认证端点 |
| `app.auth.endpoints.enabled` | `true` | 是否按 `clients[].path` 自动注册认证端点 |
| `app.auth.worker-id` / `datacenter-id` | `0` / `0` | 0~31；prod 下均为 0 会打 WARN |
| `app.auth.cookie.secure` | `true` | 固定 `true`，任何 profile 配 `false` 都启动失败 |
| `app.auth.cookie.same-site` | `Strict` | Cookie SameSite 属性 |
| `app.auth.cookie.domain` | 空 | 留空表示不设置 Domain |
| `app.auth.captcha.enabled` | `true` | 关闭后登录不再要求 `captchaTicket` |
| `app.auth.captcha.required-after-failures` | `3` | 第几次失败后要求滑块，最小 1 |
| `app.auth.captcha.ticket-ttl` | `2m` | 滑块票据有效期，一次性消费 |
| `app.auth.captcha.fail-open` | `false` | 固定 `false`，配 `true` 启动失败 |
| `app.auth.wechat.mock-enabled` | `false` | 仅 `dev`/`test` profile 可为 `true` |
| `app.auth.wechat.apps.<name>.appid` / `secret` | 无 | 命名微信小程序凭据，供 `clients[].wechat-app` 引用；被引用时 `appid`/`secret` 必填 |
| `app.auth.clients.<id>.wechat-app` | 无 | 该端微信 grant 使用的凭据名，对应 `app.auth.wechat.apps.<name>`；启用任一微信 grant 时必填 |
| `app.auth.cleanup.enabled` | `true` | 每日 03:30 清理，过期会话保留 90 天、审计保留 180 天 |
| `app.auth.clients.<id>.path` | 无（必填） | 端认证路径前缀，以 `/` 开头，放在 `/api/` 下 |
| `app.auth.clients.<id>.audience` | 等于 clientId | JWT `aud` |
| `app.auth.clients.<id>.transport` | `body` | `cookie` 或 `body` |
| `app.auth.clients.<id>.grants` | `[]` | 允许的内置登录方式；空数组时 `/login` 拒绝所有内置 grant 并打 WARN |
| `app.auth.clients.<id>.access-ttl` | `30m` | 必须大于 0 且不超过 30 分钟 |
| `app.auth.clients.<id>.refresh-idle-ttl` | `7d` | 不小于 1 分钟，且不大于绝对有效期 |
| `app.auth.clients.<id>.refresh-absolute-ttl` | `7d` | 绝对有效期，轮换不延长 |
| `server.forward-headers-strategy` | 无 | Spring Boot 配置；反代后需设 `framework` 才能取真实 IP |

### 启动校验

以下任一情况会直接启动失败，异常信息以 `认证配置非法：` 开头：

- `issuer`、`key-id` 为空；`secret` 缺失或不足 32 字节；`previous-key-id` 与 `previous-secret` 只配了一个。
- `worker-id` 或 `datacenter-id` 不在 0~31；`max-sessions-per-client < 1`；`refresh-grace` 不在 5~60 秒。
- `cookie.secure=false`；`captcha.fail-open=true`；`captcha.required-after-failures < 1`。
- `clients` 为空；client 标识不符合 `[A-Za-z0-9_-]{1,32}`；`path` 不以 `/` 开头或与其他端路径互相前缀重叠；`grants` 为 null。
- 任一端 `access-ttl` 超过 30 分钟或为 0；`refresh-idle-ttl` 小于 1 分钟或大于 `refresh-absolute-ttl`。
- 显式配置的 `must-change-password-whitelist` 没有覆盖某个 client 的认证路径。
- `permit-paths` / `permit-get-paths` 有首尾空白或不以 `/` 开头，或覆盖了 client 受保护路径。
- `mock-enabled=true` 但当前不是 `dev`/`test` profile，或处于 `prod`。
- 某端 `grants` 含 `wechat_*` 但容器没有 `WeChatAuthClient` Bean；使用内置 HTTP 客户端时该端未配 `wechat-app`，或所指 `app.auth.wechat.apps.<name>` 的 `appid` 或 `secret` 为空。

## 实现 SPI

业务只需提供 Spring Bean（`@Component` 即可），starter 按类型注入。两个必需 SPI，其余按需。

| SPI | 是否必需 | 何时需要实现 | 方法 |
| --- | --- | --- | --- |
| `PrincipalLoader` | 必需 | 所有项目 | `AuthPrincipal load(LoginCommand command)` |
| `AuthStateProvider` | 必需 | 所有项目 | `AuthState load(String clientId, Long userId)` |
| `CaptchaVerifier` | 滑块开启时必需 | `app.auth.captcha.enabled=true` | `void verify(CaptchaAnswer answer)` |
| `PermissionProvider` | 可选 | 使用 `@PreAuthorize` 方法级权限 | `Set<String> load(Long userId)` |
| `AuthAuditSink` | 可选 | 不实现时默认写 `auth_audit_log` | `void publish(AuthEvent event)` |
| `WeChatAuthClient` | 可选 | `auth-wechat` 已提供，自定义才实现 | `getPhoneNumber` / `getOpenid` |

### PrincipalLoader（必需）

```java
package com.example.myapp.auth;

import com.example.auth.core.config.GrantType;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.model.AuthPrincipal;
import com.example.auth.core.model.LoginCommand;
import com.example.auth.core.spi.PrincipalLoader;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AdminPrincipalLoader implements PrincipalLoader {

    private final SysUserMapper sysUserMapper;
    private final PasswordEncoder passwordEncoder;

    @Override
    public AuthPrincipal load(LoginCommand command) {
        if (command.grantType() != GrantType.PASSWORD) {
            throw AuthException.unsupportedGrant();           // 40108
        }
        SysUser user = sysUserMapper.selectByUsername(command.username());
        if (user == null) {
            // 账号不存在时也执行一次 BCrypt，避免通过响应耗时区分“账号不存在”和“密码错误”。
            // 不要改用截断的假 hash 常量：格式不合法的串会让 matches() 直接返回 false 而不做哈希。
            passwordEncoder.encode(command.password());
            throw AuthException.loginFailed();                 // 40104
        }
        if (!passwordEncoder.matches(command.password(), user.getPasswordHash())) {
            throw AuthException.loginFailed();                 // 40104，与上面同码同文案
        }
        return AuthPrincipal.of(user.getId(), user.getRealName());
    }
}
```

- 多账号域共用一个 `PrincipalLoader` 时，先按 `command.clientId()` 分流（如 `admin` 查 `sys_user`、`app` 查 `member`），再按 `command.grantType()` 分支，不要只看 `grants` 配置。
- 账号不存在与密码错误统一抛 `AuthException.loginFailed()`，返回码和文案必须一致。
- 返回 `null` 或 `userId` 为空按登录失败处理；未知异常会变成 50000，业务失败请抛 `AuthException`。

### AuthStateProvider（必需）

```java
package com.example.myapp.auth;

import com.example.auth.core.model.AuthState;
import com.example.auth.core.spi.AuthStateProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BusinessStateProvider implements AuthStateProvider {

    private final SysUserMapper sysUserMapper;
    private final MemberMapper memberMapper;

    @Override
    public AuthState load(String clientId, Long userId) {
        // 同一个 Bean 按 clientId 区分账号域；userId 必须全局唯一
        return switch (clientId) {
            case "admin", "web" -> adminState(sysUserMapper.selectById(userId));
            case "app", "mobile" -> memberState(memberMapper.selectById(userId));
            default -> AuthState.disabledState();
        };
    }

    private AuthState adminState(SysUser user) {
        if (user == null || !Integer.valueOf(1).equals(user.getStatus())) {
            return AuthState.disabledState();
        }
        return new AuthState(true, Integer.valueOf(1).equals(user.getMustChangePassword()));
    }

    private AuthState memberState(Member member) {
        if (member == null || !Integer.valueOf(1).equals(member.getStatus())) {
            return AuthState.disabledState();
        }
        return new AuthState(true, false);
    }
}
```

- `enabled` 与 `mustChangePassword` 一起返回；返回 `null` 按不可用（停用）处理。内置工厂方法为 `AuthState.enabledState()` 与 `AuthState.disabledState()`。
- starter 把状态写入 `auth_user_state` 并缓存到 Redis `auth:state:{uid}` 60 秒；业务不要在 Controller 里重复查状态。
- 业务改密时必须同步把自己账号表的 `must_change_password` 置 0。starter 的 `onCredentialChanged` 只清 `auth_user_state` 与缓存；缓存过期后仍以 `AuthStateProvider` 的返回值为准，业务标记没改会再次被要求改密。

### CaptchaVerifier（滑块开启时）

```java
package com.example.myapp.auth;

import cloud.tianai.captcha.application.ImageCaptchaApplication;
import cloud.tianai.captcha.common.response.ApiResponse;
import cloud.tianai.captcha.validator.common.model.dto.MatchParam;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.model.CaptchaAnswer;
import com.example.auth.core.spi.CaptchaVerifier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TianaiCaptchaVerifier implements CaptchaVerifier {

    private final ImageCaptchaApplication captchaApplication;

    @Override
    public void verify(CaptchaAnswer answer) {
        // 1.5.6 同时提供 MatchParam 与裸 track 两个重载，统一用 MatchParam（可带 drives 扩展参数）
        ApiResponse<?> result = captchaApplication.matching(answer.id(), new MatchParam(answer.track()));
        if (!result.isSuccess()) {
            throw AuthException.captchaInvalid();   // 40113
        }
    }
}
```

- 校验通过后由 `CaptchaController` 签发一次性 `captchaTicket`（Redis TTL 2 分钟、绑定 client），登录时 `GETDEL` 消费；缺失、过期、跨端都返回 40112。
- tianai 的 `captcha.prefix` 保持 `auth:captcha:vendor`，`captcha.secondary.enabled` 保持 `false`，避免与 starter 票据键冲突。
- 若业务没有注册任何 `SLIDER` 背景资源，starter 自动补充内置背景 `META-INF/cut-image/resource/1.jpg`；业务注册了自己的背景资源则不会覆盖。

### PermissionProvider（可选）

```java
@Component
@RequiredArgsConstructor
public class AdminPermissionProvider implements PermissionProvider {

    private final SysMenuMapper sysMenuMapper;

    @Override
    public Set<String> load(Long userId) {
        return new HashSet<>(sysMenuMapper.selectPermissionCodes(userId));
    }
}
```

- 仅当业务使用 `@PreAuthorize("hasAuthority('order:manage')")` 这类方法级鉴权时才需要。权限码按 `uid + authVersion` 缓存在 `auth:authz:{uid}:{ver}` 5 分钟。
- 业务需自行在配置类上加 `@EnableMethodSecurity`。starter 还会按路径自动绑定 `ROLE_CLIENT_<CLIENT_ID大写>`（如 `/api/admin/**` 需要 `ROLE_CLIENT_ADMIN`）。
- Redis 不可用时权限集合返回空，方法级鉴权失败关闭，不会放行。

### AuthAuditSink 与 WeChatAuthClient（可选）

- `AuthAuditSink` 不实现时，默认由 `JdbcAuthAuditSink` 异步写 `auth_audit_log`；只有需要改写到 MQ 或文件时才提供自己的 Bean。
- `WeChatAuthClient` 由 `auth-wechat` 自动装配：`mock-enabled=false` 时注册内置 HTTP 客户端（Spring `RestClient` 直连微信）；`dev`/`test` profile 且 `mock-enabled=true` 时注册 Mock 客户端。业务自定义 `WeChatAuthClient` Bean 会覆盖内置实现。
- 凭据归属：三个微信 grant 均使用所属 client 的 `wechat-app` 指定凭据，具体 `appid`/`secret` 配在 `app.auth.wechat.apps.<name>`；每个端对应一个小程序，不同端可引用同一凭据。
- 微信 code 在换取 openid 或手机号之前就写入 Redis，提交即视为消费，TTL 5 分钟。微信接口超时或返回 50301 后，用同一个 code 重试会返回 40106，客户端必须重新获取 code。`mock-enabled=true` 时跳过该一次性消费校验，开发者工具的固定 mock code 可重复登录。

### 登录方式与 LoginCommand 字段

| `grantType` | `PrincipalLoader` 能读到的字段 | 业务需要做 |
| --- | --- | --- |
| `password` | `username`、`password` | 查账号、BCrypt 校验、失败统一 40104 |
| `sms` | `username`、`smsCode` | 短信码存储、过期与一码一用由业务负责；starter 不发送短信 |
| `wechat_phone` | `verifiedPhone`（starter 已用 `phoneCode` 按该端 `wechat-app` 凭据换取） | 按手机号查或创建会员，手机号唯一索引 |
| `password_wechat_bind` | `username`、`password`、`verifiedOpenid`（按该端 `wechat-app` 凭据换取） | 校验密码并绑定 openid，检查 openid 唯一性 |
| `wechat_openid` | `verifiedOpenid`（按该端 `wechat-app` 凭据换取） | 按 openid 查绑定的员工账号；解绑时调用 `revokeUser` |

`command` 里的其他字段包括 `clientId`、`deviceId`、`ip`、`userAgent`、`phoneCode`、`wxCode`。`clients[].grants` 未包含的 `grantType`、或请求里未知的 `grantType`，starter 会在调用 `PrincipalLoader` 之前返回 40108。

## 业务代码配合

### 改密、停用与自定义登录

业务完成改密后调用 `SessionService.onCredentialChanged`，业务控制器与业务 Service 注入 starter 提供的 `SessionService` 即可（`@CurrentUser` 在 `com.example.auth.web` 包，`SessionService` 在 `com.example.auth.core.session` 包）：

```java
@RestController
@RequiredArgsConstructor
public class UserPasswordController {

    private final UserService userService;
    private final SessionService sessionService;

    @PostMapping("/api/admin/user/password")
    public String changePassword(@CurrentUser AuthPrincipal principal,
                                 @RequestBody ChangePasswordRequest body) {
        // 1. 业务侧校验旧密码、写新密码，并同步把自己账号表的 must_change_password 置 0
        userService.changePassword(principal.userId(), body.oldPassword(), body.newPassword());
        // 2. starter 负责 auth_version+1、撤销其他会话、清强制改密标记、为当前会话重新签发 access
        String newAccess = sessionService.onCredentialChanged(principal.userId(), principal.familyId());
        // 按项目统一响应体包装返回，data 里可带 newAccess 供前端替换内存中的 access
        return newAccess;
    }
}
```

- `principal.familyId()` 是当前会话的 `sid`。`onCredentialChanged` 返回当前会话的新 access token；当前会话不存在时返回 `null`。改密后旧 access 立即失效，其他会话的 refresh 全部被撤销。
- 改密时业务必须同步把账号表的 `must_change_password` 标记改为 0，原因见「AuthStateProvider」一节。
- 停用账号或解绑微信时调用 `sessionService.revokeUser(userId, "ACCOUNT_DISABLE")`：`auth_version+1`、撤销全部会话、写 `ACCOUNT_DISABLE` 审计。同时必须更新业务账号表的状态，否则用户还能重新登录；停用账号登录返回 40105。
- 扫码、SSO 等 starter 未内置的登录流程，不要直接调用 `SessionService.login`，改用 `AuthLoginService.loginVerified`：

```java
// 调用方已完成凭证校验；clientId 必须是 clients 中已配置的端
LoginResult result = authLoginService.loginVerified(
        AuthPrincipal.of(userId, displayName),
        "admin",
        null,             // cookie 模式传 null；body 模式传客户端的 deviceId
        clientIp,
        userAgent,
        account);         // 第 6 个参数用于审计脱敏写入 accountMask；5 参重载不记录账号
```

`loginVerified` 会校验端与会话状态（停用返回 40105）、创建会话并写 `LOGIN_SUCCESS` 审计，但**不做**限流、滑块校验，也**不校验** `clients[].grants`，调用方必须自己保证票据有效期、secret、防重放与端授权。只用外部登录的端可把 `clients[].grants` 配成 `[]`，此时 `/login` 拒绝所有内置 grant 返回 40108，`loginVerified` 仍然可用；`PrincipalLoader` 仍应按 `clientId` 隔离身份源。

### 当前用户与业务异常

业务 Controller 用 `@CurrentUser AuthPrincipal principal` 获取当前用户，参数解析器由 starter 自动注册。`AuthPrincipal` 包含 `userId`、`displayName`、`clientId`、`familyId`、`authVersion`。

业务 Controller 调用 `SessionService`、`AuthLoginService` 抛出的 `AuthException` 不会进入 starter 的 `AuthExceptionHandler`（它只覆盖认证端点所在包），需要在业务全局 advice 中转换；否则会落到兜底 500：

```java
@ExceptionHandler(AuthException.class)
public ResponseEntity<Map<String, Object>> handleAuthException(AuthException ex) {
    AuthErrorCode error = ex.getErrorCode();
    ResponseEntity.BodyBuilder builder = ResponseEntity.status(error.getHttpStatus());
    if (ex.getRetryAfterSeconds() != null) {
        builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()));
    }
    // 换成项目统一响应体；附加数据取 ex.getData()
    return builder.body(Map.of("code", error.getCode(), "message", ex.getMessage()));
}
```

### 放行路径与端角色

starter 的 Security 链只覆盖 `/api/**`，各类路径的默认规则如下：

| 路径 | 规则 | 说明 |
| --- | --- | --- |
| `{path}/login`、`/refresh`、`/captcha`、`/captcha/verify`、`/logout` | 匿名放行 | 各 client 的认证端点 |
| `/api/public/**` | 匿名放行 | starter 内置 |
| `app.auth.permit-paths` | 所有方法匿名放行 | 只用于支付回调等无身份依赖的接口，不能覆盖 client 受保护路径 |
| `app.auth.permit-get-paths` | 仅 GET/HEAD 匿名放行 | 可选登录的公共读接口，可位于 client 根路径下；携带其他端 token 返回 40103 |
| client 根路径（如 `/api/admin/**`） | 需要 `ROLE_CLIENT_<CLIENT_ID大写>` | 由 `clients[].path` 去掉最后一段推导 |
| 其余 `/api/**` | 仅要求已登录 | 不会自动绑定端角色，项目文档需写明该接口属于哪个端 |
| 非 `/api/**` | starter 不拦截 | 由业务自己的 Security 配置处理 |

```yaml
app:
  auth:
    permit-paths:
      - /api/pay/**                 # 支付回调：无身份依赖，所有方法匿名
    permit-get-paths:
      - /api/app/experiences/**     # 可选登录的公共读：只放行 GET/HEAD
```

`permit-paths` 写成 `/api/**`、`/api/admin/**` 这类覆盖 client 受保护路径的模式会被启动校验拒绝；落在 client 根下会打 WARN，因为所有方法都会匿名，写接口需业务自行鉴权。强制改密状态由 `must-change-password-whitelist` 单独控制：未命中白名单且 `mustChangePassword=true` 的请求返回 40302。

## 内置端点与错误码

### 端点清单

路径前缀取 `clients[].path`，下表用 `{path}` 表示，例如 `/api/admin/auth`：

| 接口 | 方法 | 认证 | 说明 |
| --- | --- | --- | --- |
| `{path}/login` | POST | 无 | 按 `grantType` 分发登录 |
| `{path}/refresh` | POST | refresh | 轮换 refresh token；cookie 模式读 Cookie，body 模式读请求体 |
| `{path}/logout` | POST | access 或 refresh | 撤销当前会话；access 缺失或过期时用 refresh 回退，cookie 模式同时清除 Cookie |
| `{path}/logout-all` | POST | access | 撤销当前用户全部会话 |
| `{path}/sessions` | GET | access | 当前用户在本端的活跃会话列表 |
| `{path}/sessions/{familyId}` | DELETE | access | 踢掉本人指定会话，越权返回 40301 |
| `{path}/captcha` | GET | 无 | 生成滑块挑战 |
| `{path}/captcha/verify` | POST | 无 | 校验滑块并签发一次性登录票据 |

所有响应统一为 `{ code, message, data }`，`code=0` 表示成功；HTTP 状态码与业务码分离。登录响应的 `user` 只包含 `id`、`clientId`、`displayName`，`user.id` 始终按字符串输出。昵称、头像、手机号绑定状态等业务资料由业务自己的 `/me` 接口提供。

### 报文示例

登录请求（body 模式必须带 `deviceId`，8~64 位 `[A-Za-z0-9_-]`；cookie 模式不要传 `deviceId`；触发滑块后带 `captchaTicket`）：

```json
{
  "grantType": "password",
  "username": "admin",
  "password": "p@ss",
  "deviceId": "9f1c2a7e-1a2b-4c3d-8e9f-0a1b2c3d4e5f",
  "captchaTicket": "ct_7f3a9c1d2e3f4a5b6c7d"
}
```

cookie 模式登录响应（`refreshToken` 为 `null`，refresh 只存在于 `Set-Cookie`）：

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
    "tokenType": "Bearer",
    "expiresIn": 1800,
    "refreshToken": null,
    "user": {
      "id": "1849237812345678901",
      "clientId": "admin",
      "displayName": "店长"
    }
  }
}
```

body 模式刷新请求与响应（`refreshToken` 为轮换后的新值，旧值在宽限期后重放会撤销整个会话族）：

```json
{
  "refreshToken": "co_rt_4b9d1c6e...",
  "deviceId": "9f1c2a7e-1a2b-4c3d-8e9f-0a1b2c3d4e5f"
}
```

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
    "refreshToken": "co_rt_2f8a7e1d...",
    "tokenType": "Bearer",
    "expiresIn": 1800
  }
}
```

登录失败且达到滑块阈值时的响应（`data.captchaRequired=true`）：

```json
{
  "code": 40104,
  "message": "账号或密码错误",
  "data": {
    "captchaRequired": true
  }
}
```

### 错误码与客户端动作

| code | HTTP | 含义 | 客户端动作 |
| --- | --- | --- | --- |
| 40000 | 400 | 参数错误（body 登录缺 `deviceId`、grant 缺字段、校验失败） | 修正请求 |
| 40100 | 401 | 未登录 | 回登录 |
| 40101 | 401 | access 过期或认证版本失效 | 静默刷新一次，失败回登录 |
| 40102 | 401 | 凭证非法（签名错误、kid 未知、格式错误） | 清凭证回登录 |
| 40103 | 401 | 端不匹配（access 的 aud/cid 与路径不符，或 refresh 与会话的 client 不符） | 回登录；核对端路径配置 |
| 40104 | 401 | 账号或密码错误 | 提示，不区分账号不存在与密码错误 |
| 40105 | 401 | 账号已停用 | 提示 |
| 40106 | 401 | 微信 code 无效或已使用 | 重新获取 code |
| 40107 | 401 | refresh 无效、过期或已撤销 | 清凭证回登录，不要重试 |
| 40108 | 401 | 不支持的登录方式 | 回登录，核对端 `grants` |
| 40109 | 409 | 刷新并发，稍后重试 | 等 300ms 重试同一 refresh，最多 3 次 |
| 40110 | 401 | 会话已撤销或检测到重放 | 清凭证回登录 |
| 40111 | 429 | 触发限流，响应带 `Retry-After` | 等待指定秒数 |
| 40112 | 428 | 必须完成滑块 | 弹滑块，拿票据重试 |
| 40113 | 400 | 滑块校验未通过 | 重新滑块 |
| 40301 | 403 | 无权限（含越权踢他人会话、同源校验失败） | 提示；cookie 模式检查是否同域访问 |
| 40302 | 403 | 必须先修改密码 | 跳改密页 |
| 50000 | 500 | 服务异常 | 稍后重试 |
| 50301 | 503 | 认证依赖不可用（数据库、Redis、微信接口异常） | 退避重试，不要清除本地 refresh |

重试规则：

- `40109`：等待 300ms 重试同一 refresh token，最多 3 次，仍失败回登录。
- `50301`：提示服务繁忙并退避重试，不要清除本地 refresh。
- 其他 `401`：清除本地凭证回登录；`40107` 表示 refresh 已彻底失效，不要重试。
- 刷新接口自身返回 401 时不得再次触发刷新，否则会死循环。

## 前端对接

### 通用约定

- access token 只放内存（或短生命周期变量）；页面刷新后先用 refresh 换新 access。
- 刷新请求必须单飞：多个并发 401 共享同一个刷新 Promise；刷新成功后原请求只重放一次。
- 登录、刷新、登出三个接口不经过业务刷新拦截器；`/refresh` 自身失败直接回登录页。
- body 模式的 `deviceId` 首次生成后持久化，登录与刷新必须使用同一个值；cookie 模式不需要传，服务端取会话行绑定的值。
- 禁止把 access 或 refresh 写入 `localStorage`、URL、日志、埋点，也不要交给 WebView 或第三方 SDK。

### 管理后台（cookie 模式）

以下代码适用于 Vue 3 + Element Plus 管理后台（同域部署，接口前缀按实际 `clients[].path` 修改）：

```ts
// src/api/auth.ts
// access token 只放内存；refresh token 在 HttpOnly Cookie 中，前端读不到也不需要读
let accessToken = ''
let refreshing: Promise<string> | null = null

export function getAccessToken(): string {
  return accessToken
}

export async function login(username: string, password: string): Promise<void> {
  const res = await fetch('/api/admin/auth/login', {
    method: 'POST',
    credentials: 'include', // 让服务端可以写 Cookie
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ grantType: 'password', username, password }),
  })
  const body = await res.json()
  if (res.status !== 200 || body.code !== 0) {
    // body.data.captchaRequired 为 true 时弹出滑块，见「滑块验证码流程」
    throw new Error(body.message ?? '登录失败')
  }
  accessToken = body.data.accessToken
}

// 单飞刷新：并发 401 只发一次 /refresh；cookie 模式不传请求体，也不传 deviceId
export function refreshAccess(): Promise<string> {
  if (!refreshing) {
    refreshing = fetch('/api/admin/auth/refresh', {
      method: 'POST',
      credentials: 'include',
    })
      .then(async (res) => {
        const body = await res.json()
        if (res.status !== 200 || body.code !== 0) {
          throw new Error(body.message ?? '刷新失败')
        }
        accessToken = body.data.accessToken
        return accessToken
      })
      .finally(() => {
        refreshing = null
      })
  }
  return refreshing
}

// 业务请求统一走这里；登录、刷新、登出直接调用 fetch，不经过此包装
export async function request(path: string, init: RequestInit = {}): Promise<Response> {
  const send = () =>
    fetch(path, {
      ...init,
      credentials: 'include',
      headers: { ...init.headers, Authorization: `Bearer ${accessToken}` },
    })

  let res = await send()
  if (res.status === 401) {
    try {
      await refreshAccess()
    } catch (err) {
      accessToken = ''
      throw err // 由路由守卫跳转登录页
    }
    res = await send() // 只重放一次
  }
  return res
}

// 登出失败时提示重试，不要假装成功；页面刷新后服务端 Cookie 仍在会静默恢复登录
export async function logout(): Promise<void> {
  try {
    await fetch('/api/admin/auth/logout', { method: 'POST', credentials: 'include' })
  } finally {
    accessToken = '' // HttpOnly Cookie 由服务端下发清除指令
  }
}
```

- 应用启动时若需要恢复登录态，先调用 `refreshAccess()`，失败再跳登录页。
- 开发期用 Vite 代理保持同源，不要通过内网 IP 直连 http（`__Secure-` Cookie 会被浏览器丢弃）：

```ts
// vite.config.ts
export default defineConfig({
  server: {
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
    },
  },
})
```

### 小程序 / uni-app（body 模式）

以下代码把 `uni` 换成 `wx` 即可用于微信小程序原生项目；接口前缀按实际 `clients[].path` 修改。

```js
// utils/auth.js
const BASE = 'https://app.example.com'
const REFRESH_KEY = 'co_rt_mobile'
const DEVICE_KEY = 'co_device_id'
let accessToken = ''
let refreshing = null

// deviceId 首次生成后持久化；登录与刷新必须使用同一个值（8~64 位，[A-Za-z0-9_-]）
export function getDeviceId() {
  let deviceId = uni.getStorageSync(DEVICE_KEY)
  if (!deviceId) {
    deviceId = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`
    uni.setStorageSync(DEVICE_KEY, deviceId)
  }
  return deviceId
}

// 单飞刷新：成功后把轮换后的新 refreshToken 落盘
export function refreshAccess() {
  if (!refreshing) {
    refreshing = new Promise((resolve, reject) => {
      uni.request({
        url: `${BASE}/api/mobile/auth/refresh`,
        method: 'POST',
        data: {
          refreshToken: uni.getStorageSync(REFRESH_KEY),
          deviceId: getDeviceId(),
        },
        success: (res) => {
          if (res.statusCode !== 200 || res.data.code !== 0) {
            reject(res)
            return
          }
          uni.setStorageSync(REFRESH_KEY, res.data.data.refreshToken)
          accessToken = res.data.data.accessToken
          resolve(accessToken)
        },
        fail: reject,
      })
    }).finally(() => {
      refreshing = null
    })
  }
  return refreshing
}

export function request(path, method = 'GET', data = {}) {
  return new Promise((resolve, reject) => {
    const send = (retried = false) => {
      uni.request({
        url: `${BASE}${path}`,
        method,
        data,
        header: accessToken ? { Authorization: `Bearer ${accessToken}` } : {},
        success: async (res) => {
          if (res.statusCode === 401 && !retried) {
            try {
              await refreshAccess()
              send(true) // 刷新成功后只重放一次
            } catch (err) {
              uni.removeStorageSync(REFRESH_KEY)
              accessToken = ''
              uni.reLaunch({ url: '/pages/login/index' })
              reject(err)
            }
            return
          }
          if (res.statusCode === 200 && res.data.code === 0) {
            resolve(res.data.data)
          } else {
            reject(res)
          }
        },
        fail: reject,
      })
    }
    send()
  })
}
```

- 登录成功响应里的 `data.refreshToken` 写入 storage，`accessToken` 只放内存；冷启动时若本地有 refresh token，先调用 `refreshAccess()` 尝试恢复。
- `40109` 按 300ms 退避重试同一请求，最多 3 次；`40107`、`40110` 清掉本地 refresh 并 `reLaunch` 登录页。
- 登录、刷新、登出请求直接调用 `uni.request`，不要走带 401 自动刷新的 `request` 包装。

### 滑块验证码流程

1. 登录失败响应出现 `data.captchaRequired=true`（默认连续第 3 次失败后）时再弹滑块，不要每次打开登录页都弹。
2. 调用 `GET {path}/captcha?type=SLIDER`，响应 `data` 包含 `id`、`type`、`backgroundImage`、`templateImage`、四组宽高与 `expiresIn`（秒）。字段名是 `templateImage`，不是 `sliderImage`。
3. 调用 `POST {path}/captcha/verify`，请求体 `{ "id": "...", "track": { ... } }`，响应 `data` 为 `{ captchaTicket, expiresIn }`。`track` 用滑块 SDK 生成并原样回传，不要裁剪轨迹。
4. 带 `captchaTicket` 重新提交登录。票据一次性、2 分钟有效、绑定 client，每次登录失败后需要重新获取。
5. `40111`/429 时票据没有被消费，可直接用同一票据重试；`40113` 表示滑块校验失败，需要重新滑动。

前端可直接使用 tianai-captcha 官方 web-sdk（版本需与后端 1.5.6 一致）。如果使用它的默认请求封装，注意后端统一响应字段是 `{code, message, data}`，不是 tianai 默认的 `msg`，需要加一层适配。

### 各端存储约定

| 端 | access token | refresh token | 说明 |
| --- | --- | --- | --- |
| PC 管理后台、Web H5 | 内存 | HttpOnly Cookie | 与 API 同域；刷新页面后先用 Cookie 换 access |
| 微信小程序、uni-app 小程序 | 内存 / globalData | 小程序 storage + `deviceId` | 明文存储有被反编译读取的风险；绝对有效期 7 天 |
| uni-app App | 内存 | 原生安全存储插件优先；无插件时 storage 明文，绝对 7 天 | 使用明文存储时应在项目文档标注风险 |
| Android 原生 | 内存 | Keystore 保护的 AES-GCM 密文 + DataStore | `deviceId` 用应用生成的 UUID 加密存储，不要用硬件 ID；OkHttp 拦截器加 Mutex 单飞 |

`deviceId` 不是认证因子，只用于宽限期内区分并发刷新与重放、审计归因与会话展示；不要用它做限流或踢人依据。

## 一致性测试与验收

### 接入一致性测试基类

auth-test 以 `tests` classifier 发布，包含 `AuthConsistencyTestSupport` 与 `AuthTestStateCleaner`。业务项目继承基类即可运行登录、刷新、登出、改密、并发、重放、滑块、限流、审计、密钥轮换等一致性用例：

```java
package com.example.myapp.auth;

import com.example.auth.test.AuthConsistencyTestSupport;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(classes = MyApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AuthTestStubs.class)   // 提供测试用 SPI 桩；直接用真实 SPI Bean 时去掉
class AuthConsistencyTest extends AuthConsistencyTestSupport {
}
```

测试上下文与数据要求：

- 基类自动注入 `MockMvc`、`ObjectMapper`、`JdbcTemplate`、`StringRedisTemplate`、`SessionService`、`AccessTokenDecoder`、`AuthProperties`，业务测试需要准备测试库与 Redis，并让 `PrincipalLoader`、`AuthStateProvider` 可用（真实 Bean 或 `@TestConfiguration` 桩）。
- 参考实现在 `auth-test/src/test/java/com/example/auth/testapp/`：`AuthConsistencySuiteTest`、`TestStubConfiguration`（四个桩 Bean）、`TestSchemaInitializer` 与 `application-test.yml`。
- 基类每个用例前调用 `AuthTestStateCleaner.reset`，清空 `auth_refresh_token`、`auth_user_state`、`auth_audit_log` 三张表与 Redis 的 `auth:*` 键，不碰业务表和其他 Redis 键；随后调用 `prepareTestData()`，业务可覆盖它插入自己的测试数据。
- 默认账号为 `admin`、`appuser`、`mustchange`、`disabled`，密码 `p@ss`，用户 ID `1`/`2`/`4`/`5`；测试数据不同时覆盖 `adminAccount()`、`appAccount()`、`mustChangeAccount()`、`disabledAccount()` 等方法。
- 测试库需提前建好三张 auth 表（可复用本文 DDL，或在测试启动时执行建表脚本，参考 `TestSchemaInitializer`）。
- 不要用 `@Transactional` 测试回滚代替清理：缓存失效挂在事务提交后，回滚的测试里 `afterCommit` 不会执行，Redis 会留下脏状态。

```bash
# 在业务启动模块执行；若业务 POM 默认跳过测试，-Dmaven.test.skip=false 必须带上
mvn test -Dmaven.test.skip=false -Dtest=AuthConsistencyTest
```

### 手工验收命令

body 模式（路径与端口按实际替换）：

```bash
# 1. 登录：记录 refreshToken；body 模式必须带 deviceId
curl -i -X POST http://localhost:8080/api/mobile/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"grantType":"password","username":"u","password":"p","deviceId":"d1-00000001"}'

# 2. 刷新：refreshToken 与 deviceId 与登录时一致，响应返回新的 refreshToken
curl -i -X POST http://localhost:8080/api/mobile/auth/refresh \
  -H 'Content-Type: application/json' \
  -d '{"refreshToken":"co_rt_4b9d1c6e...","deviceId":"d1-00000001"}'

# 3. 超过宽限期后用旧 refresh 再刷一次：预期 401/40110，随后新 refresh 也失效
```

cookie 模式（admin）：

```bash
# 1. 登录：同源校验要求 Origin 与请求 Host 一致，curl 必须显式带上 Origin
curl -c cookies.txt -i -X POST http://localhost:8080/api/admin/auth/login \
  -H 'Origin: http://localhost:8080' \
  -H 'Content-Type: application/json' \
  -d '{"grantType":"password","username":"admin","password":"p@ss"}'

# 2. 刷新会轮换 Cookie，必须同时用 -b 读取、-c 写回
curl -b cookies.txt -c cookies.txt -i -X POST http://localhost:8080/api/admin/auth/refresh \
  -H 'Origin: http://localhost:8080'

# 3. 登出：不带 Authorization 也能凭 Cookie 撤销，并下发 Max-Age=0 清除 Cookie
curl -b cookies.txt -c cookies.txt -i -X POST http://localhost:8080/api/admin/auth/logout \
  -H 'Origin: http://localhost:8080'
```

预期结果：登录返回 200 且 `code=0`，cookie 模式收到 `Set-Cookie: __Secure-co_rt_admin=...; Path=/api/admin/auth; Secure; HttpOnly; SameSite=Strict`；`auth_refresh_token` 新增一行，`auth_audit_log` 出现 `LOGIN_SUCCESS` 且 `account_mask` 已脱敏、不含 token；登出后带旧 access 请求业务接口返回 401/40110。

### 交付检查清单

- [ ] `mvn install` 后业务项目能解析 `auth-web` 1.1.1，三张 auth 表已在业务库执行。
- [ ] `PrincipalLoader` 与 `AuthStateProvider` 已实现，账号不存在与密码错误同码同文案。
- [ ] 使用滑块时已引入 tianai、实现 `CaptchaVerifier`，`/captcha` 与 `/captcha/verify` 可通；不使用时已设 `captcha.enabled=false`。
- [ ] `must-change-password-whitelist` 覆盖各端认证路径与业务改密接口，改密页不会 40302。
- [ ] 业务 Controller 的 `AuthException` 已由业务全局 advice 转换为统一响应。
- [ ] 业务接口位于对应端根路径下（如 `/api/admin/**`），放行路径只用于无身份回调或公共读。
- [ ] 前端 access 只放内存，body 模式登录与刷新使用同一个 `deviceId`，登录/刷新/登出不走刷新拦截器。
- [ ] cookie 模式同域部署，Cookie 四项属性正确，`/api` 未开 CORS。
- [ ] 一致性测试基类用例全部通过。
- [ ] 生产环境 `AUTH_SECRET` 由环境变量注入，多实例 `worker-id`/`datacenter-id` 唯一，Redis 不暴露公网且 `maxmemory-policy noeviction`。
- [ ] nginx 同域反代、HTTPS、转发头已配置，服务器时间已同步。
- [ ] 能按用户、事件、IP 在 `auth_audit_log` 查到登录与刷新记录，日志中没有 token、密码。

## 部署要点

在业务项目根目录打包并启动：

```bash
# 打包业务应用，跳过测试；产物在业务启动模块 target/ 下
mvn clean package -Dmaven.test.skip=true

# 生产以 prod profile 启动；jar 名按业务模块实际值替换
java -jar myapp-server-0.1.0-SNAPSHOT.jar --spring.profiles.active=prod
```

nginx 同域反代示例：

```nginx
location /api/ {
    proxy_pass http://127.0.0.1:8080;
    proxy_http_version 1.1;
    proxy_set_header Host              $host;
    proxy_set_header X-Forwarded-Host  $host;
    proxy_set_header X-Forwarded-For   $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
}

location / {
    root /usr/share/nginx/html;
    try_files $uri $uri/ /index.html;
}
```

部署注意事项：

- 管理后台静态资源与 `/api` 必须同域，生产不要给 `/api` 开 CORS。
- 生产必须 HTTPS；`__Secure-` Cookie 只在 HTTPS 或 `localhost` 下有效，开发期用 Vite 代理保持同源，不要用内网 IP 直连 http。
- `server.forward-headers-strategy: framework` 与 nginx 的 `X-Forwarded-*` 头一起使用，限流与审计才能拿到真实 IP。
- 多实例部署不需要粘性会话，但每个实例必须注入唯一的 `worker-id`/`datacenter-id`（0~31），否则雪花 ID 重复会导致主键冲突。
- Redis 使用独立实例或独立 database，`maxmemory-policy noeviction`，禁止公网访问；切换 database 不迁数据，业务侧缓存、库存、锁、幂等键需在切换后预热或重建。鉴权依赖失败返回 503，限流依赖失败放行并写 `RATE_LIMIT_DEGRADED` 审计。
- 服务器开启 NTP/chrony，时钟漂移超过 `clock-skew`（60 秒）会导致 token 误判。
- 密钥轮换：新密钥配到 `secret`/`key-id`，旧密钥放 `previous-secret`/`previous-key-id`，新旧并存至少超过 access 有效期与时钟偏移之和（建议 1 小时）；移除旧密钥前确认 Redis 的 `evicted_keys` 为 0，撤销键没有丢失。
- 每日 03:30 的清理任务会删除过期超过 90 天的会话行与 180 天前的审计行，多实例用 Redis 抢锁；不需要时设 `app.auth.cleanup.enabled=false`。
- MySQL 备份要包含三张 auth 表；会话数据丢失只影响登录态，重新登录可恢复。
- 生产设置 `knife4j.production=true`，Actuator 不对外暴露。

## 常见问题

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| 启动报 `认证配置非法：secret 至少 32 字节` | `app.auth.secret` 未配置或不足 32 字节 | 设置 `AUTH_SECRET`，长度不少于 32 字节 |
| 启动报 `认证配置非法：must-change-password-whitelist 未覆盖 client admin 的认证路径` | 显式白名单漏了该端认证路径 | 补 `{client.path}/**`，同时保留业务改密接口路径 |
| 启动报 `认证配置非法：client app 启用 WECHAT_PHONE，必须配置 wechat-app 指定 app.auth.wechat.apps 下的凭据名` 或 `必须配置 app.auth.wechat.apps.<name>.appid 与 secret` | 使用内置 HTTP 客户端且启用了微信 grant：未配 `wechat-app`，或所指凭据的 `appid`/`secret` 缺失 | 为该端配置 `wechat-app` 并在 `app.auth.wechat.apps` 补齐对应 `appid`/`secret`，或提供自定义 `WeChatAuthClient` Bean |
| 启动报 `认证端点 POST /api/admin/auth/login 已被业务映射占用` | 旧登录 Controller 或同名映射仍在 | 删除旧映射，或设 `app.auth.endpoints.enabled=false` 自行实现认证端点 |
| 业务接口抛 `AuthException` 变成 500 / 50000 | starter 的异常 advice 只覆盖认证端点包 | 在业务全局 advice 中按 `errorCode.getHttpStatus()`/`getCode()` 转换并补 `Retry-After` |
| 登录成功但业务接口 401（40101） | 请求没带 `Authorization: Bearer`；改密或 `logout-all` 后版本已变；服务器时钟漂移 | 检查请求头与 NTP；客户端收到 40101 静默刷新一次 |
| Cookie 模式登录成功但 Cookie 没写入 | 非 HTTPS 且非 localhost，`__Secure-` Cookie 被浏览器丢弃；跨域；Path 不匹配 | 用 localhost 或 HTTPS 同域访问，开发用 Vite 代理；核对响应头 `Set-Cookie` |
| Cookie 模式 `/refresh` 或 `/logout` 返回 40301 | `Origin`/`Referer` 缺失或与请求 Host 不同源；curl 没带 `Origin` | 浏览器同域访问；curl 显式加 `-H 'Origin: http://localhost:8080'` |
| `/refresh` 恒返回 40103 | refresh 打到了其他端的路径 | 核对 `clients[].path` 与客户端请求地址一致 |
| body 模式登录返回 400 / 40000，提示 `deviceId 不能为空` | 未传 `deviceId`，或格式不符合 `^[A-Za-z0-9_-]{8,64}$` | 客户端首次生成并持久化 UUID，登录与刷新使用同一个值 |
| 前端 401 后无限刷新循环 | 登录、刷新、登出接口被业务刷新拦截器接管 | 这三个接口直接调用请求库，不经过刷新拦截器；`/refresh` 401 不再触发刷新 |
| 改密页面也返回 40302 | `must-change-password-whitelist` 没包含业务改密接口 | 把改密接口路径加入白名单或使用 `{path}/**` 模式 |
| 连续失败后登录一直 40112，且 `/captcha` 返回 404 | `captcha.enabled=true` 但未引入 tianai、未实现 `CaptchaVerifier`，或 `endpoints.enabled=false` | 引入 tianai 并实现 `CaptchaVerifier`，或把 `captcha.enabled` 设为 `false` |
| 频繁返回 409（40109） | 宽限缓存未命中或被 Redis 淘汰 | 客户端按 300ms 退避最多重试 3 次；Redis 配 `noeviction`，核对 `auth:grace:*` 的 TTL |
| 发布后全员掉线 | 换了 `secret` 但没配 previous；Redis 被清空；清理任务误删 | 轮换期保持双密钥重叠至少 1 小时；核对 Redis 淘汰与清理条件 |
| 多实例偶发主键冲突，或 prod 启动出现 worker-id WARN | 多个实例的 `worker-id`/`datacenter-id` 相同或均为 0 | 为每个实例注入唯一组合（0~31） |
| 微信登录重试同一个 code 返回 40106 | 微信 code 一码一用，提交即消费（Redis 5 分钟） | 前端重新调用 `wx.login` 或重新获取手机号 code，禁止双击提交；本地 Mock 模式下确认已配 `app.auth.wechat.mock-enabled=true` |
| 启动报 `认证配置非法：prod 下不允许开启微信 Mock 登录` | `app.auth.wechat.mock-enabled=true` | 生产设为 `false`；Mock 客户端只在 `dev`/`test` profile 注册 |
| `mvn install` 跑测试卡在 Docker/Testcontainers | 默认测试需要拉取或启动容器，受镜像源限制 | 只安装依赖用 `mvn install -DskipTests`；需要跑测试时确保 Docker 可用，或按 README 用 `AUTH_TEST_LOCAL=true` |
| 业务接口调用 `SessionService` 抛出的 `AuthException` 返回 200 且 `code` 是业务自定义值 | 业务全局 advice 兜底把 `AuthException` 转成了成功响应 | 在业务全局 advice 中按 `errorCode.getHttpStatus()`/`getCode()` 输出，不要返回 200 |

## 源码索引

接入不需要通读源码。本文没覆盖的问题，按主题查对应文件：

| 需要确认的内容 | 位置 |
| --- | --- |
| 配置项与默认值 | [AuthProperties.java](auth-core/src/main/java/com/example/auth/core/config/AuthProperties.java)、[ClientProperties.java](auth-core/src/main/java/com/example/auth/core/config/ClientProperties.java) |
| 启动校验规则 | [AuthPropertiesValidator.java](auth-core/src/main/java/com/example/auth/core/config/AuthPropertiesValidator.java)、[AuthWeChatClientValidator.java](auth-core/src/main/java/com/example/auth/core/config/AuthWeChatClientValidator.java) |
| SPI 接口 | [PrincipalLoader.java](auth-core/src/main/java/com/example/auth/core/spi/PrincipalLoader.java)、[AuthStateProvider.java](auth-core/src/main/java/com/example/auth/core/spi/AuthStateProvider.java)、[CaptchaVerifier.java](auth-core/src/main/java/com/example/auth/core/spi/CaptchaVerifier.java)、[PermissionProvider.java](auth-core/src/main/java/com/example/auth/core/spi/PermissionProvider.java)、[AuthAuditSink.java](auth-core/src/main/java/com/example/auth/core/spi/AuthAuditSink.java)、[WeChatAuthClient.java](auth-core/src/main/java/com/example/auth/core/spi/WeChatAuthClient.java) |
| 错误码与异常工厂 | [AuthErrorCode.java](auth-core/src/main/java/com/example/auth/core/error/AuthErrorCode.java)、[AuthException.java](auth-core/src/main/java/com/example/auth/core/error/AuthException.java) |
| 登录、刷新、会话与状态 | [AuthLoginService.java](auth-core/src/main/java/com/example/auth/core/session/AuthLoginService.java)、[RefreshTokenService.java](auth-core/src/main/java/com/example/auth/core/session/RefreshTokenService.java)、[SessionService.java](auth-core/src/main/java/com/example/auth/core/session/SessionService.java)、[AuthStateService.java](auth-core/src/main/java/com/example/auth/core/session/AuthStateService.java) |
| 认证端点与异常处理 | [AuthController.java](auth-web/src/main/java/com/example/auth/web/AuthController.java)、[CaptchaController.java](auth-web/src/main/java/com/example/auth/web/CaptchaController.java)、[AuthExceptionHandler.java](auth-web/src/main/java/com/example/auth/web/AuthExceptionHandler.java) |
| Security 链与请求期校验 | [AuthSecurityConfiguration.java](auth-web/src/main/java/com/example/auth/web/AuthSecurityConfiguration.java)、[AuthStateFilter.java](auth-web/src/main/java/com/example/auth/web/security/AuthStateFilter.java) |
| 自动装配 | [AuthCoreAutoConfiguration.java](auth-core/src/main/java/com/example/auth/core/config/AuthCoreAutoConfiguration.java)、[AuthAutoConfiguration.java](auth-web/src/main/java/com/example/auth/web/AuthAutoConfiguration.java)、[WeChatAutoConfiguration.java](auth-wechat/src/main/java/com/example/auth/wechat/WeChatAutoConfiguration.java) |
| 一致性测试基类与参考实现 | [AuthConsistencyTestSupport.java](auth-test/src/main/java/com/example/auth/test/AuthConsistencyTestSupport.java)、[AuthConsistencySuiteTest.java](auth-test/src/test/java/com/example/auth/testapp/AuthConsistencySuiteTest.java)、[TestStubConfiguration.java](auth-test/src/test/java/com/example/auth/testapp/TestStubConfiguration.java) |
| 设计定稿与建表原文（仅本地） | `docs/auth-standard.md` 与 `db/auth.sql` 被 `.gitignore` 忽略，仓库不跟踪；DDL 已内嵌在本文「初始化数据库」一节 |
| 版本变更与仓库维护信息 | [README.md](README.md) |

