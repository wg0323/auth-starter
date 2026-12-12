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
