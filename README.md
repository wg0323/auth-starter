# auth-starter

> 面向 Spring Boot 3.5 多端应用的统一认证 Starter：业务只实现身份加载与账号状态两类 SPI，即可获得双 token、会话、限流、滑块、审计与微信登录能力。

## 📋 目录

- [项目简介](#项目简介)
- [技术栈](#技术栈)
- [项目结构](#项目结构)
- [环境要求](#环境要求)
- [快速开始](#快速开始)
- [配置说明](#配置说明)
- [部署指南](#部署指南)
- [常见问题](#常见问题)

## 项目简介

业务项目不必再各写一套拦截器、token 校验或登录流程。实现 `PrincipalLoader` 与 `AuthStateProvider` 两个 SPI，就能接入登录、刷新、登出、会话管理、限流、滑块验证码、审计与微信登录。

新项目接入先读根目录的 [integration-guide.md](integration-guide.md)：依赖、建表 DDL、配置模板、SPI 示例、前端对接、一致性测试与验收清单都在这一份文档里，接入时不需要通读本仓库源码。本 README 保留项目总览、配置速查与维护信息；更完整的设计稿在工作区 `docs/auth-standard.md`，该文件只在本地保存，不随仓库分发。

### 核心功能

- √ access token（JWT，30 分钟）+ 不透明 refresh token（服务端 SHA-256 存储）
- √ refresh 一次性消费、轮换、30 秒宽限、重放检测与整族撤销
- √ 设备维度会话、单端会话上限、`/sessions` 查看与踢出
- √ 账号/IP 双维度登录限流，递增封禁，Redis 故障 fail-open + 审计
- √ 滑块验证码（tianai-captcha 1.5.6）与一次性登录票据
- √ `auth_version` 版本失效、强制改密 40302、停用即踢
- √ 异步审计（有界队列 + 丢弃策略）、手机号脱敏、`auth.audit.dropped` 指标
- √ 微信手机号、openid、密码绑定三种 grant，支持 dev/test Mock 隔离
- √ 每日会话/审计清理任务，多实例 Redis 抢锁

### 版本变更

- 1.1.1：`AuthEndpointRegistrar` 改为按 `requestMappingHandlerMapping` 限定符注入，兼容 actuator/springdoc 额外注册的 `RequestMappingHandlerMapping`；`AuthStateService` 延迟注入 `AuthStateProvider`，断开业务 provider → `AppUserService` → `SessionService` 的构造环；新增多 Mapping Bean 与 SPI 构造环的启动回归用例。
- 1.1.0：新增 `app.auth.permit-get-paths`，公共读接口只放行 GET/HEAD；请求期增加跨端校验，permit 路径上携带其他端 token 返回 40103；微信凭证校验移到内置 HTTP 客户端；body 模式登录强制 `deviceId`；登录/刷新报文与路径未变。

### 设计取舍与边界

| 项 | 说明 |
| --- | --- |
| 微信客户端 | 采用 Spring `RestClient` 直连微信接口，未引入 WxJava，减少一个可选依赖；接口行为与文档一致 |
| 滑块背景资源 | tianai 的 `init-default-resource` 只注册滑块模板与字体，starter 在没有任何 `SLIDER` 背景资源时自动注册内置 `META-INF/cut-image/resource/1.jpg`；业务注册后会跳过 |
| cookie 模式刷新响应 | 不返回 `refreshToken`，避免破坏 HttpOnly 的初衷；通用刷新响应示例仅适用于 body 模式 |
| `deviceId` | body 模式登录与刷新都必填且必须一致；cookie 模式由服务端取会话行，忽略请求值 |
| 改密返回值 | `SessionService.onCredentialChanged` 返回当前会话的新 access token，业务可忽略并在下次 401 时静默刷新 |
| 强制改密状态 | `AuthStateProvider` 返回的 `mustChangePassword` 是权威来源；业务改密时需同步自己的账号标记，starter 的 `onCredentialChanged` 负责递增版本、清缓存并把自己的状态行置 0 |
| 测试数据库 | Testcontainers 使用 MySQL 8.0 镜像（本机可离线复用），生产目标仍为 8.4 LTS；SQL 两者兼容 |
| 权限缓存 | `PermissionProvider` 存在时才装配；权限以字符串 authority 注入，业务自行开启方法级安全 |
| 日志配置 | 不提供 `logback-spring.xml`，避免库覆盖业务日志；统一 SLF4J，由业务应用配置输出 |
| Service 分层 | 本库是基础设施组件，按 `config/session/ratelimit/audit` 组织，不存在业务域 `service` 接口+实现；业务项目仍按团队规范分层 |
| 模块布局 | 本仓库是 starter 库，按 `auth-core/auth-web/auth-wechat/auth-test` 分模块，不套用业务工程的 `{app}-parent` 骨架 |
| 测试跳过 | 仓库自身固定 `maven.test.skip=false`；业务项目保持默认 `true`，用 `mvn test -Dmaven.test.skip=false` 显式跑测试 |

## 技术栈

| 分类     | 技术                        | 版本                |
| -------- | --------------------------- | ------------------- |
| 运行环境 | JDK                         | 17                  |
| 框架     | Spring Boot                 | 3.5.16              |
| 安全     | Spring Security             | 6.5.11（BOM 托管）  |
| JWT      | jjwt（api/impl/jackson）    | 0.13.0              |
| 持久化   | Spring JDBC + HikariCP      | Boot BOM            |
| 数据库   | MySQL                       | 8.4 LTS（测试镜像 8.0） |
| 缓存     | Spring Data Redis + Lettuce | Boot BOM，服务端 Redis 8.x |
| 滑块     | tianai-captcha              | 1.5.6               |
| 文档注解 | swagger-annotations-jakarta | 2.2.56（optional）  |
| 测试     | JUnit 5 + Testcontainers    | Boot BOM            |

## 项目结构

```text
auth-starter/
├── pom.xml                       # 聚合父 POM，锁定 jjwt/tianai/swagger 版本
├── integration-guide.md          # 新项目接入指南（随仓库分发）
├── auth-core/                    # 配置、模型、SPI、token、会话、限流、审计、清理
│   ├── src/main/java/            # 核心实现：config/session/token/ratelimit/audit/spi 等包
│   └── src/test/java/            # 配置校验、权限缓存、受控登录、微信 Bean 装配等单测
├── auth-web/                     # Security 链、动态端点、Cookie、状态过滤器
│   └── src/main/java/            # security/support/dto/vo 与自动配置
├── auth-wechat/                  # 微信 HTTP 客户端与 Mock 客户端
├── auth-test/                    # 一致性测试支持包：AuthConsistencyTestSupport + AuthTestStateCleaner
│   └── src/test/                 # starter 参考套件：基类用例 + 滑块/公开读/跨端等回归
├── db/auth.sql                   # 三张表 DDL，人工执行（db/ 被 .gitignore 忽略）
└── docs/auth-standard.md         # 设计定稿（docs/ 被 .gitignore 忽略）
```

## 环境要求

- JDK 17
- Maven 3.9+
- MySQL 8.4（SQL 兼容 8.0）
- Redis 8.x（`GETDEL` 要求 6.2+；生产建议 8.x）
- 业务应用需为 Spring Boot 3.5.x + Spring MVC（Servlet）
- `db/auth.sql` 与 `docs/auth-standard.md` 均在 `.gitignore` 中，仓库 clone 不包含这两个文件；建表 DDL 已内嵌到根目录的 `integration-guide.md`

## 快速开始

新项目从零接入按 [integration-guide.md](integration-guide.md) 逐步执行；下面只列依赖、配置与测试的速查命令。

### 1. 建表

```bash
# 在业务库 myapp 中执行三张表的 DDL（auth_refresh_token / auth_user_state / auth_audit_log）
mysql -u root -p myapp < db/auth.sql
```

Windows PowerShell 不支持 `<` 输入重定向，可改用：

```powershell
# 通过 cmd 执行同样的重定向，脚本路径按实际位置调整
cmd /c "mysql -u root -p myapp < db\auth.sql"
```

三张表由人手工执行，应用启动不会自动建表；脚本执行顺序见文件头注释。

### 2. 加依赖

```xml
<!-- 业务项目 pom.xml：auth-web 传递依赖 auth-core，不需要单独引 auth-core -->
<dependency>
    <groupId>com.example.auth</groupId>
    <artifactId>auth-web</artifactId>
    <version>1.1.1</version>
</dependency>

<!-- 仅小程序项目需要 -->
<dependency>
    <groupId>com.example.auth</groupId>
    <artifactId>auth-wechat</artifactId>
    <version>1.1.1</version>
</dependency>

<!-- 一致性测试支持包，仅测试作用域 -->
<dependency>
    <groupId>com.example.auth</groupId>
    <artifactId>auth-test</artifactId>
    <version>1.1.1</version>
    <classifier>tests</classifier>
    <scope>test</scope>
</dependency>

<!-- 滑块由业务侧引入 -->
<dependency>
    <groupId>cloud.tianai.captcha</groupId>
    <artifactId>tianai-captcha-springboot-starter</artifactId>
    <version>1.5.6</version>
</dependency>
```

```bash
# 在本仓库根目录执行一次，把 1.1.1 的四个模块装进本地仓库，业务项目才能解析依赖
mvn install -Dmaven.test.skip=false
```

### 3. 写配置

在业务项目的 `application.yml`（或 `application-dev.yml`）中配置：

```yaml
server:
  forward-headers-strategy: framework

app:
  auth:
    issuer: myapp
    key-id: k1
    secret: ${AUTH_SECRET}
    clock-skew: 60s
    refresh-grace: 30s
    max-sessions-per-client: 5
    worker-id: ${AUTH_WORKER_ID:0}
    datacenter-id: ${AUTH_DATACENTER_ID:0}
    # 不配置时自动放行各端认证路径；业务改密接口仍需显式加入
    must-change-password-whitelist:
      - /api/admin/auth/**
      - /api/admin/user/password
      - /api/app/auth/**
      - /api/merchant/auth/**
      - /api/web/auth/**
      - /api/mobile/auth/**
    # 业务公开回调，路径模式；不能覆盖 client 受保护路径
    permit-paths: []
    # 公共读接口，仅 GET/HEAD 放行；可位于 client 根路径下
    permit-get-paths: []
    endpoints:
      enabled: true
    cookie:
      secure: true
      same-site: Strict
    captcha:
      enabled: true
      required-after-failures: 3
      ticket-ttl: 2m
      fail-open: false
    wechat:
      mock-enabled: false
      # 命名微信应用凭据，key 由各端 wechat-app 引用
      apps:
        customer:
          appid: ${WX_APPID:}
          secret: ${WX_APPSECRET:}
        merchant:
          appid: ${WX_MERCHANT_APPID:}
          secret: ${WX_MERCHANT_SECRET:}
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
        wechat-app: customer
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

启动校验会拒绝这些配置：`secret` 不足 32 字节、`cookie.secure=false`、`captcha.fail-open=true`、重密钥只配一半、`refresh-grace` 不在 5~60 秒、prod 或非 dev/test profile 开启微信 Mock、显式白名单未覆盖任一 client 认证路径、`permit-get-paths` 覆盖认证端点、使用内置 HTTP 客户端时启用微信 grant 的 client 未配 `wechat-app` 或所指 `app.auth.wechat.apps.<name>` 凭据不完整。

### 4. 实现 SPI

必需两个：

```java
@Component
@RequiredArgsConstructor
public class AdminPrincipalLoader implements PrincipalLoader {

    private final SysUserMapper sysUserMapper;
    private final PasswordEncoder passwordEncoder;

    @Override
    public AuthPrincipal load(LoginCommand command) {
        if (command.grantType() != GrantType.PASSWORD) {
            throw AuthException.unsupportedGrant();
        }
        SysUser user = sysUserMapper.selectByUsername(command.username());
        if (user == null) {
            // 与 matches 同量级的一次 BCrypt，保持耗时一致；不要用截断的 hash 常量。
            passwordEncoder.encode(command.password());
            throw AuthException.loginFailed();
        }
        if (!passwordEncoder.matches(command.password(), user.getPasswordHash())) {
            throw AuthException.loginFailed();
        }
        return AuthPrincipal.of(user.getId(), user.getRealName());
    }
}
```

```java
@Component
@RequiredArgsConstructor
public class AdminStateProvider implements AuthStateProvider {

    private final SysUserMapper sysUserMapper;

    @Override
    public AuthState load(String clientId, Long userId) {
        // clientId 用于区分 admin/app/merchant 等账号域；userId 必须全局唯一
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null || !Integer.valueOf(1).equals(user.getStatus())) {
            return AuthState.disabledState();
        }
        return new AuthState(true, Integer.valueOf(1).equals(user.getMustChangePassword()));
    }
}
```

`clientId` 是端标识，用于业务区分账号域（如 admin 查 `sys_user`、app 查 `member`）；`userId` 必须全局唯一：所有端共用同一全局 ID 生成器（雪花/UUID），禁止各表自增，也禁止手工插入小 ID，否则 member 与 sys_user 同号会共享 `auth:state`/`auth:ver` 与 `auth_user_state`，改密会互相踢下线。`enabled` 与 `mustChangePassword` 必须一起返回，starter 会把两者写入 `auth:state:{uid}` 并缓存 60 秒。业务改密时必须同步更新自己的 `must_change_password` 标记，否则缓存过期后 SPI 仍会返回 true；`SessionService.onCredentialChanged` 负责递增版本、撤销其他会话、清缓存并把 `auth_user_state` 行置 0。

可选三个：

- `CaptchaVerifier`：调 `ImageCaptchaApplication.matching(id, new MatchParam(track))`，失败抛 `AuthException.captchaInvalid()`。
- `AuthAuditSink`：不实现时默认写 `auth_audit_log`。
- `PermissionProvider`：实现后权限码会按 `uid + auth_version` 缓存在 `auth:authz:{uid}:{ver}` 5 分钟，并注入到 SecurityContext，业务自行 `@EnableMethodSecurity` + `@PreAuthorize("hasAuthority('order:manage')")`。

微信三个 grant 的身份解析约定：三个微信 grant 都使用所属 client 的 `wechat-app` 指向的 `app.auth.wechat.apps.<name>` 凭据，同一端对应一个小程序。

| grant | 业务 `PrincipalLoader` 收到的字段 | 业务职责 |
| --- | --- | --- |
| `password` | `username`、`password` | 查账号、BCrypt、统一 40104 |
| `sms` | `username`、`smsCode` | 短信码存储、过期、一码一用 |
| `wechat_phone` | `verifiedPhone` | 按手机号 upsert 会员 |
| `password_wechat_bind` | `password`、`verifiedOpenid` | 校验密码并绑定 openid |
| `wechat_openid` | `verifiedOpenid` | 按 openid 查绑定员工 |

微信 code 在换取 openid/手机号之前就写入 Redis，一旦提交即视为消费；微信接口超时或 50301 后，用同一个 code 重试会返回 40106，客户端需要重新 `wx.login`。`app.auth.wechat.mock-enabled=true` 时跳过一次性消费校验，便于开发者工具反复使用固定 mock code 登录。

### 5. 启动

```bash
# 在业务项目根目录执行，用 dev profile 启动（本 Starter 自身是库，没有可独立运行的入口）
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

业务项目不要再定义覆盖 `/api/**` 的 `SecurityFilterChain`。starter 会装配一条 `securityMatcher("/api/**")` 的链，并按 `clients[].path` 与端根路径（如 `/api/admin/**`）绑定 `ROLE_CLIENT_<cid>`。

### 6. 内置端点与错误码

路径前缀由 `clients[].path` 决定，默认如下：

| 接口 | 方法 | 认证 |
| --- | --- | --- |
| `{path}/login` | POST | 无 |
| `{path}/refresh` | POST | refresh（cookie 或 body） |
| `{path}/logout` | POST | access（缺失时回退 refresh） |
| `{path}/logout-all` | POST | access |
| `{path}/sessions` | GET | access |
| `{path}/sessions/{familyId}` | DELETE | access |
| `{path}/captcha` | GET | 无 |
| `{path}/captcha/verify` | POST | 无 |

统一响应体 `{ code, message, data }`。常用业务码：

| code | HTTP | 含义 |
| --- | --- | --- |
| 40000 | 400 | 参数错误 |
| 40100 | 401 | 未登录 |
| 40101 | 401 | access 过期/版本失效 |
| 40102 | 401 | 凭证非法 |
| 40103 | 401 | 端不匹配 |
| 40104 | 401 | 账号或密码错误 |
| 40105 | 401 | 账号停用 |
| 40106 | 401 | 微信 code 无效或已使用 |
| 40107 | 401 | refresh 无效/过期/已撤销 |
| 40108 | 401 | 不支持的登录方式 |
| 40109 | 409 | 刷新并发，300ms 后重试 |
| 40110 | 401 | 会话已撤销/检测到重放 |
| 40111 | 429 | 触发限流 |
| 40112 | 428 | 必须完成滑块 |
| 40113 | 400 | 滑块未通过 |
| 40301 | 403 | 无权限/越权 |
| 40302 | 403 | 必须先改密 |
| 50000 | 500 | 服务异常 |
| 50301 | 503 | 认证依赖不可用 |

starter 的 Controller 已带 `@Tag`/`@Operation`/`@ApiResponse` 与 DTO/VO 的 `@Schema`，接入 Knife4j 后会出现在业务项目的 `doc.html`。cookie 模式的刷新响应不返回 `refreshToken`，它只存在于 HttpOnly Cookie 中。登录响应的 `user` 只包含 `id`、`clientId`、`displayName`；昵称、头像、手机号绑定状态等业务资料由业务侧 `/me` 接口提供，starter 不把它们塞进 token。

### 7. 验证（运行测试）

```bash
# 默认走 Testcontainers，需要本机 Docker 可用
mvn clean test -Dmaven.test.skip=false

# 已有本地 MySQL/Redis 时跳过容器，只跑 auth-test 模块（本机实测命令）
AUTH_TEST_LOCAL=true mvn clean test -pl auth-test -am -Dmaven.test.skip=false
```

本地模式可通过 `AUTH_TEST_MYSQL_URL`、`AUTH_TEST_MYSQL_USERNAME`、`AUTH_TEST_MYSQL_PASSWORD`、`AUTH_TEST_REDIS_HOST`、`AUTH_TEST_REDIS_PORT` 覆盖连接；默认连接 `localhost:3306/auth_test`（`createDatabaseIfNotExist=true`）与 `localhost:6379` 的 15 号库，测试前只清理 `auth:*` 键，不会动业务库和 tianai 资源键。

依赖 `TransactionUtils.afterCommit` 的 Redis 失效逻辑在 `@Transactional` 测试中不会执行，测试不要用事务回滚代替清理；直接用 `AuthTestStateCleaner` 或非事务用例。

`auth-test` 模块包含基类一致性用例（覆盖 41 个场景，刷新宽限与 cookie/body 设备差异合并验证）+ 滑块端点冒烟 + 关闭滑块回归 + `user.id` 序列化 + permit-path 与 permit-get-path + 跨端 token 拦截 + body 登录 deviceId + grant 缺参 + 状态 SPI 透传 `clientId` + 端点注册器 + 业务 advice 边界；`auth-core` 另有权限缓存、受控登录、配置校验、微信 Bean 装配、SPI 构造环等单测，`auth-web` 另有同源校验、滑块 VO 序列化与 auto-config 隔离用例。当前全仓 85 条用例，上次本地执行全部通过。

业务项目继承 `AuthConsistencyTestSupport`，提供 `@SpringBootTest` 上下文、DataSource/Redis 容器与 `PrincipalLoader`/`AuthStateProvider`/`WeChatAuthClient` 桩即可运行基类用例。参考 `auth-test/src/test/java/com/example/auth/testapp/AuthConsistencySuiteTest.java`。默认测试账号为 `admin`/`appuser`/`mustchange`/`disabled`，密码 `p@ss`，用户 ID `1/2/4/5`；如测试数据不同，覆盖 `adminAccount()` 等方法。测试库需先执行 `db/auth.sql`（或由业务测试初始化器建表），基类在每个用例前通过 `AuthTestStateCleaner` 清空三张 auth 表与 `auth:*` 键；自建测试基类可直接调用该类，不必重写清理逻辑。

覆盖范围：

- 登录、统一失败码、停用账号、端角色隔离
- 签名篡改、过期、刷新轮换与宽限、超期重放、并发刷新、设备不一致
- 登出、全端登出、改密、会话上限、强制改密白名单
- 三次失败后滑块、票据一次性、关闭滑块后不再要求票据、微信 code 一码一用
- 跨端刷新、绝对过期、Cookie 属性、审计脱敏
- 密钥轮换、Redis 宕机 503、prod Mock 启动失败
- 滑块挑战生成、校验后签发票据
- 公开回调放行、公共读仅 GET/HEAD 放行、跨端 token 拦截、端点自动注册开关与冲突提示、状态 SPI 透传 `clientId`
- body 模式登录缺 `deviceId`、password grant 缺参返回 40000（不再落 500）
- 多个 `RequestMappingHandlerMapping`（actuator/springdoc）下正常启动；`AuthStateProvider` 依赖业务 Service 时不再构造环

Testcontainers 在受限 Docker 镜像源下通过 Surefire 注入 `ryuk.disabled=true`（见 `auth-test/pom.xml`），容器仍由 `@AfterAll` 正常停止；镜像使用本机已有的 `mysql:8.0` 与 `redis:8.6.3`。

## 配置说明

| 配置项 | 说明 | 默认值 |
| --- | --- | --- |
| `app.auth.secret` | HS256 密钥，至少 32 字节，生产必须由环境变量注入 | 无 |
| `app.auth.key-id` / `previous-*` | 当前与轮换期旧密钥，必须成对配置 | `k1` |
| `app.auth.refresh-grace` | 并发刷新宽限，5~60 秒 | `30s` |
| `app.auth.max-sessions-per-client` | 单用户单端最大会话数，超出踢最旧 | `5` |
| `app.auth.long-to-string` | 是否全局把 `Long`/`long` 序列化为字符串；存量项目已有 Jackson 序列化配置时请显式设为 `false` | `true` |
| `app.auth.permit-paths` | 额外放行的路径模式，只用于无身份依赖的回调；启动校验会拒绝覆盖 client 受保护路径的模式；若落在 client 根下会打 WARN，因为所有方法都会匿名 | 空 |
| `app.auth.permit-get-paths` | 仅 GET/HEAD 放行的路径模式，用于可选登录的公共读接口；可位于 client 根路径下，但会拒绝覆盖认证端点 | 空 |
| `app.auth.must-change-password-whitelist` | 强制改密时仍可访问的路径；为空时自动放行各端认证路径，业务改密接口需显式加入 | 自动生成 |
| `app.auth.endpoints.enabled` | 是否按 `clients[].path` 自动注册认证端点；保留旧 Controller 时设 `false`，此时若 `captcha.enabled=true` 需自行提供 `/captcha` 端点 | `true` |
| `app.auth.clients.*.grants` | 内置登录方式；外部登录专用端可配 `[]`，此时 `/login` 拒绝所有内置 grant | 按端配置，可为空 |
| `app.auth.clients.*.transport` | `cookie` 或 `body` | `body` |
| `app.auth.clients.*.access-ttl` | access 有效期，最大 30 分钟 | `30m` |
| `app.auth.clients.*.refresh-idle-ttl` | refresh 空闲有效期 | `7d` |
| `app.auth.clients.*.refresh-absolute-ttl` | refresh 绝对有效期，轮换不延长 | `7d` |
| `app.auth.cookie.secure` | 固定 `true`，配 `false` 启动失败 | `true` |
| `app.auth.captcha.enabled` | 是否启用滑块；关闭后登录不再要求 `captchaTicket` | `true` |
| `app.auth.captcha.required-after-failures` | 第几次失败后要求滑块 | `3` |
| `app.auth.wechat.mock-enabled` | 仅 dev/test 可为 `true`；其他 profile 下配 `true` 启动失败；开启后使用 Mock 客户端并跳过微信 code 一次性消费校验 | `false` |
| `app.auth.wechat.apps.<name>.appid` / `secret` | 命名微信小程序凭据，供 `clients[].wechat-app` 引用；使用内置 HTTP 客户端且被引用时必填 | 无 |
| `app.auth.clients.*.wechat-app` | 该端微信 grant 使用的凭据名，对应 `app.auth.wechat.apps.<name>`；使用内置 HTTP 客户端且启用任一微信 grant 时必填 | 无 |
| `app.auth.cleanup.enabled` | 是否启用每日清理任务 | `true` |
| `app.auth.worker-id` / `datacenter-id` | 雪花 ID 实例号，多实例必须唯一（0~31）；prod 下均为 0 启动会 WARN | `0` |
| `server.forward-headers-strategy` | 让 `getRemoteAddr()` 取代理后的真实 IP（Boot 配置键） | 无 |

完整参数表见工作区的 `docs/auth-standard.md` 第 5、21 章（该文件不在版本库中）。

> `app.auth.endpoints.enabled=false` 只关闭自动注册，解决的是路径/报文形状不兼容；它不改变 refresh 凭证模型（starter 的 refresh 必须传 refresh token），Cookie 写入、`OriginGuard`、审计与限流也需业务自行保证。适合“已有第三方客户端锁死报文”的场景，不是少改一点的捷径。

## 部署指南

在业务项目根目录打包：

```bash
# 打包业务应用，跳过测试；产物在业务模块 target/ 下
mvn clean package -Dmaven.test.skip=true
```

对业务启动模块 `target/` 下的可执行 jar 执行：

```bash
# 用 prod profile 启动；jar 名与端口按业务模块实际值替换
java -jar <业务启动模块>.jar --spring.profiles.active=prod
```

nginx 同域反代要点：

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

- 管理后台静态资源与 `/api` 必须同域；生产不要给 `/api` 开 CORS。
- `__Secure-` Cookie 只在 HTTPS 或 `localhost` 下有效；开发用 Vite proxy，不要用内网 IP 直连 http。
- Redis 使用独立实例或独立 database，`maxmemory-policy noeviction`，禁止公网访问；切换 database 只改配置不迁数据，业务侧缓存、库存、锁、幂等键需在切换后预热或重建。
- 服务器开启 NTP/chrony；时钟漂移超过 60 秒会导致 token 误判。
- MySQL 备份包含三张 auth 表；会话丢失只影响登录态。
- 生产设置 `knife4j.production=true`，Actuator 不对外暴露。

### 存量项目迁移

替换旧认证时按以下顺序执行，避免两条 Security 链或新旧端点并存：

1. **准备**：重新 `mvn install` 本 starter 并确认本地仓库 jar 时间戳；执行 `db/auth.sql` 建三张表；记录旧项目测试、前端构建、客户端打包的基线结果。
2. **后端一次性替换（同一提交）**：删除业务覆盖 `/api/**` 的 `SecurityFilterChain`、JWT 过滤器/provider、旧 `TokenService`、旧登录/刷新/登出 Controller 与同名 `app.auth` 配置；实现 `PrincipalLoader`、`AuthStateProvider`，加依赖与 `app.auth.clients` 配置。旧端点与新端点必须同步删除/改路径，否则启动期 `Ambiguous mapping`。
3. **自定义登录**：扫码、SSO 等 starter 未内置的流程不要直接调 `SessionService.login`，改用 `AuthLoginService.loginVerified(...)`；它会校验 `AuthStateProvider` 并写 `LOGIN_SUCCESS` 审计，但不做限流/滑块，也不校验 `clients[].grants`，调用方需自行保证票据 TTL、secret、防重放与端授权。需要账号归因时使用带 `account` 参数的重载，starter 会脱敏后写入 `accountMask`；停用账号返回 40105。外部登录专用端应把 `clients[].grants` 配成 `[]`，`/login` 会拒绝所有内置 grant；`PrincipalLoader` 仍应按 `clientId` 做身份源隔离。
4. **异常**：业务 Controller 抛出的 `AuthException` 不会被 starter 的认证 advice 接管，需在业务全局 advice 中转成项目统一响应；starter 的 advice 只覆盖认证端点。
5. **客户端**：access 只放内存；cookie 模式只保存 HttpOnly refresh Cookie；body 模式登录与刷新都必须带同一个 `deviceId`；登录、刷新、登出接口排除前端刷新拦截器。
6. **验收**：业务测试继承 `auth-test` 的 `AuthConsistencyTestSupport` 跑基类一致性用例；测试库先建三张 auth 表；重点覆盖停用账号、端隔离、公共读、刷新重放、并发刷新、限流、滑块与越权踢会话。

更完整的边界说明见工作区 `docs/auth-standard.md` 19.15/19.16（该文件不在版本库中），迁移清单以本 README 为准。

## 常见问题

**Q：登录成功但后续接口 401？**
A：先确认请求带了 `Authorization: Bearer`；再检查 `auth:ver:{uid}` 是否被业务改密/停用逻辑删除、服务器时钟是否漂移；版本不匹配返回 40101，客户端应静默刷新一次。

**Q：业务接口抛 `AuthException` 为什么变成 500 / 50000？**
A：starter 的 `AuthExceptionHandler` 只覆盖认证端点包，业务 Controller 调用 `SessionService` / `AuthLoginService` 抛出的异常需由业务全局 advice 转换：用 `errorCode.getHttpStatus()` 与 `getCode()` 组装统一响应，有 `retryAfterSeconds` 时补 `Retry-After`。注意 `auth-test/.../TestAuthExceptionAdvice.java` 是测试用的反例（故意返回 200/99999 验证优先级），不要照抄。

**Q：启动报 `Ambiguous mapping`？**
A：旧 Controller 占用了 `{clients[].path}/login`、`/refresh` 或 `/logout`。删除旧映射，或设 `app.auth.endpoints.enabled=false` 由业务自行实现认证端点；异常信息会给出冲突的 HTTP 方法与路径。注意带 `consumes/produces` 的旧映射可能不报 Ambiguous 而静默胜出，迁移时仍应删除旧映射；关闭端点注册只解决路径/报文形状，不改变 refresh 凭证模型，Cookie 写入、`OriginGuard`、审计、限流需业务自行保证；若 `captcha.enabled=true` 还需自行提供 `/captcha` 与 `/captcha/verify`，否则连续失败后会 40112。

**Q：启动报 `NoUniqueBeanDefinitionException`（`RequestMappingHandlerMapping`）？**
A：1.1.1 起 starter 用 `@Qualifier("requestMappingHandlerMapping")` 取标准 Mapping，不再受 actuator/springdoc 的 `controllerEndpointHandlerMapping` 影响。旧版本可在业务侧定义 `AuthEndpointRegistrar` Bean 并显式指定 Mapping；升级后删除该覆盖。

**Q：启动报 `AuthStateProvider` / `SessionService` 循环依赖？**
A：1.1.1 起 `AuthStateService` 延迟注入 `AuthStateProvider`，业务 provider 可以依赖 `AppUserService`，后者再依赖 `SessionService`。如果仍有环，检查是否有其他 SPI 在构造期反向依赖 `SessionService`，可临时用 `ObjectProvider`/`@Lazy` 断开。

**Q：支付回调/第三方通知 401？**
A：无身份依赖的回调加 `app.auth.permit-paths`，例如 `/api/pay/**`；可选登录的公共读加 `app.auth.permit-get-paths`，例如 `/api/app/experiences/**`，只放行 GET/HEAD，写接口仍走鉴权。不要写 `/api/**`、`/api/admin/**` 这类覆盖 client 受保护路径的模式，启动校验会拒绝；`permit-paths` 落在 client 根下会打 WARN，因为所有方法都会匿名。也不要为此再写覆盖 `/api/**` 的 `SecurityFilterChain`。

**Q：Cookie 没写入？**
A：`__Secure-` 前缀要求 HTTPS 或 `localhost`；内网 IP + http 会被浏览器丢弃。确认同域、`Path` 与 client path 一致、没有跨域。

**Q：刷新 401 后无限循环？**
A：登录、刷新、登出接口必须排除在业务的前端刷新拦截器之外；`/refresh` 自身 401 不得再触发刷新。

**Q：改密页也返回 40302？**
A：把业务改密接口加入 `must-change-password-whitelist`；该配置为空时会自动放行各端认证路径，但业务改密接口仍需显式加入。启动校验会拦住显式配置但未覆盖 client 认证路径的情况。

**Q：频繁 409（40109）？**
A：宽限缓存未命中或 Redis 淘汰；确认 `auth:grace:*` 的 TTL 与 `refresh-grace` 一致，客户端按 300ms 退避最多重试 3 次。

**Q：发布后全员掉线？**
A：换了签名密钥但没配 previous；Redis 被清空；清理任务误删。轮换期新旧密钥重叠至少 1 小时，Redis 使用 `noeviction`。

**Q：本机 `mvn test` 卡在拉 ryuk？**
A：`auth-test/pom.xml` 已为测试 JVM 注入 `ryuk.disabled=true`；如果仍被镜像源拦截，改用 `AUTH_TEST_LOCAL=true` 复用本地容器。

**Q：生产还能 Mock 登录吗？**
A：不能。`prod` 下 `mock-enabled=true` 启动即失败；其他未激活 dev/test 的 profile 下配 `true` 也会启动失败，避免静默无 Mock Bean、登录时才 40108。Mock 客户端只在 `dev`/`test` 注册。

**Q：body 模式登录成功，30 分钟后刷新 400？**
A：登录时未传 `deviceId`。1.1.0 起 body 模式登录强制要求 `deviceId`，且登录、刷新必须使用同一个值；cookie 模式不需要传。
