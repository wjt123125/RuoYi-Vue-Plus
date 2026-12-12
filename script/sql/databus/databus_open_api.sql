-- =============================================================
-- 数据总线对外开放：应用、密钥、审计（菜单权限点由 databus_menu.sql 统一下发）
-- 重建式脚本：先 DROP / DELETE 再 CREATE / INSERT，可反复执行，结果只取决于本文件
-- 注意：每执行一次都会清空 databus_open_app / databus_open_key / databus_open_audit，
--       已签发的密钥会全部失效，生产环境别随手重跑
-- =============================================================

DROP TABLE IF EXISTS `databus_open_app`;
CREATE TABLE `databus_open_app` (
  `id` bigint NOT NULL COMMENT '主键',
  `app_code` varchar(64) NOT NULL COMMENT '应用编码（对外唯一）',
  `app_name` varchar(128) NOT NULL COMMENT '应用名称',
  `tenant_id` bigint DEFAULT NULL COMMENT '所属租户',
  `allowed_chains` varchar(2000) DEFAULT NULL COMMENT '允许执行的链路编码，逗号分隔；空或 * 表示不限制',
  `scopes` varchar(500) DEFAULT NULL COMMENT '授权范围 upload,run,query,download；空表示全部',
  `rate_limit` int NOT NULL DEFAULT 60 COMMENT '每密钥每分钟请求上限',
  `ip_allowlist` varchar(1000) DEFAULT NULL COMMENT 'IP 白名单，逗号分隔；空表示不限制',
  `auth_type` varchar(16) NOT NULL DEFAULT 'API_KEY' COMMENT '鉴权方式：API_KEY / HMAC',
  `status` char(1) NOT NULL DEFAULT '0' COMMENT '状态：0 启用，1 停用',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `create_dept` bigint DEFAULT NULL,
  `create_by` bigint DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_by` bigint DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `del_flag` char(1) NOT NULL DEFAULT '0' COMMENT '删除标志',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_open_app_code` (`app_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='数据总线开放应用';

DROP TABLE IF EXISTS `databus_open_key`;
CREATE TABLE `databus_open_key` (
  `id` bigint NOT NULL COMMENT '主键，同时作为密钥 id',
  `app_id` bigint NOT NULL COMMENT '所属应用',
  `key_prefix` varchar(64) NOT NULL COMMENT '密钥前缀（展示用 dbk_<id>）',
  `secret_hash` char(64) NOT NULL COMMENT '密钥 secret 的 SHA-256',
  `status` char(1) NOT NULL DEFAULT '0' COMMENT '状态：0 启用，1 停用',
  `expires_at` datetime DEFAULT NULL COMMENT '过期时间，空表示长期',
  `rotated_from` bigint DEFAULT NULL COMMENT '轮换来源密钥 id',
  `last_used_at` datetime DEFAULT NULL COMMENT '最近使用时间',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `create_dept` bigint DEFAULT NULL,
  `create_by` bigint DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_by` bigint DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `del_flag` char(1) NOT NULL DEFAULT '0' COMMENT '删除标志',
  PRIMARY KEY (`id`),
  KEY `idx_open_key_app` (`app_id`),
  KEY `idx_open_key_prefix` (`key_prefix`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='数据总线开放密钥';

DROP TABLE IF EXISTS `databus_open_audit`;
CREATE TABLE `databus_open_audit` (
  `id` bigint NOT NULL COMMENT '主键',
  `request_id` varchar(64) NOT NULL COMMENT '请求 id',
  `app_id` bigint DEFAULT NULL COMMENT '应用 id',
  `key_id` bigint DEFAULT NULL COMMENT '密钥 id',
  `method` varchar(10) DEFAULT NULL COMMENT 'HTTP 方法',
  `path` varchar(255) DEFAULT NULL COMMENT '请求路径',
  `status` int DEFAULT NULL COMMENT 'HTTP 状态码',
  `latency` bigint DEFAULT NULL COMMENT '耗时毫秒',
  `ip` varchar(64) DEFAULT NULL COMMENT '客户端 IP',
  `body_sha256` char(64) DEFAULT NULL COMMENT '请求体 SHA-256（JSON）',
  `error_msg` varchar(500) DEFAULT NULL COMMENT '错误信息',
  `create_dept` bigint DEFAULT NULL,
  `create_by` bigint DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_by` bigint DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_open_audit_app_time` (`app_id`, `create_time`),
  KEY `idx_open_audit_request` (`request_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='数据总线开放接口审计';

-- -------------------------------------------------------------
-- 菜单权限点不在本脚本：统一由 databus_menu.sql 正本维护
--   （⑫ 开放应用 order 86~89：databus:open:list/add/edit/key，F 行直挂 20000）。
-- 下面两句只清理早期版本在本文件里建过的遗留行：20700 分组 + 4 个权限点。
--   这些 id 落在系统菜单 id 空间、又不在正本的三段 wipe 范围内，
--   重跑正本不会带走它们，所以在这里显式清一次（新库上是空操作）。
-- -------------------------------------------------------------
DELETE FROM `sys_role_menu` WHERE `menu_id` IN (20700, 20701, 20702, 20703, 20704);
DELETE FROM `sys_menu` WHERE `menu_id` IN (20700, 20701, 20702, 20703, 20704);

-- 联调用的应用 + 密钥种子在 databus_open_api_seed.sql（本脚本每跑一次会清表，需要种子就再跑一次它）

