-- =============================================================
-- 数据总线对外开放：应用、密钥、审计
-- 幂等脚本，可重复执行
-- =============================================================

CREATE TABLE IF NOT EXISTS `databus_open_app` (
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

CREATE TABLE IF NOT EXISTS `databus_open_key` (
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

CREATE TABLE IF NOT EXISTS `databus_open_audit` (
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

-- 权限点（菜单由管理员按需挂载；超管默认放行）
INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `query_param`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`, `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
SELECT 20700, '开放应用', 0, 90, 'open-app', NULL, NULL, 1, 0, 'M', '0', '0', NULL, 'lock', 103, 1, NOW(), NULL, NULL, '数据总线开放应用'
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_id` = 20700);

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `query_param`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`, `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
SELECT 20701, '开放应用查询', 20700, 1, '', NULL, NULL, 1, 0, 'F', '0', '0', 'databus:open:list', '#', 103, 1, NOW(), NULL, NULL, NULL
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_id` = 20701);

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `query_param`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`, `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
SELECT 20702, '开放应用新增', 20700, 2, '', NULL, NULL, 1, 0, 'F', '0', '0', 'databus:open:add', '#', 103, 1, NOW(), NULL, NULL, NULL
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_id` = 20702);

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `query_param`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`, `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
SELECT 20703, '开放应用修改', 20700, 3, '', NULL, NULL, 1, 0, 'F', '0', '0', 'databus:open:edit', '#', 103, 1, NOW(), NULL, NULL, NULL
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_id` = 20703);

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `query_param`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`, `create_dept`, `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
SELECT 20704, '开放密钥管理', 20700, 4, '', NULL, NULL, 1, 0, 'F', '0', '0', 'databus:open:key', '#', 103, 1, NOW(), NULL, NULL, NULL
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_id` = 20704);