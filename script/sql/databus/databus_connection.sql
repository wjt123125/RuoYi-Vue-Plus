-- ----------------------------
-- 数据总线连接管理表 databus_connection
-- 1D-P0 步骤 6 建表，2026-09-18 按设计文档 §16 决策重构：
-- 通用元数据列 + config（明文 JSON）+ credentials（AES 加密 JSON），
-- 不再为每种 connector 的参数平铺加列，未来新增 connector 零 DDL。
-- 三层物料模型第二层（Connection 实例）的落库表，组件层通过 connection_id 引用。
-- 注意：credentials 列加密依赖 mybatis-encryptor.enable=true（application.yml），
--       开关关闭时功能正常但凭据以明文 JSON 落库，仅适合本地开发。
-- ----------------------------
drop table if exists databus_connection;
create table databus_connection (
    id                bigint(20)      not null                  comment '主键id',
    connection_id     varchar(64)     not null                  comment '连接ID（全局唯一，组件层引用）',
    connection_name   varchar(100)    not null                  comment '连接名称（用户可读）',
    connector_type    varchar(32)     not null                  comment 'Connector 类型标识（如 bpmHttp）',
    connector_def_id  bigint(20)      default null              comment '锁定的连接器版本（databus_connector_def.id；同 type 多版本共存时由它决定用哪一版，空＝按该 type 最新启用版本兜底）',
    config            text            default null              comment '连接配置（明文 JSON，非敏感参数；字段 schema 由 connector describe 声明，如 endpoint/accessKey/timeoutMs/retryCount）',
    credentials       text            default null              comment '凭据（AES 字段级加密 JSON，敏感字段如 apiSecret/token/secretKey）',
    enabled           char(1)         default 'Y'               comment '是否启用（Y启用 N禁用，启用时执行链路自动注入 DatabusContext）',
    create_dept       bigint(20)      default null              comment '创建部门',
    create_by         bigint(20)      default null              comment '创建者',
    create_time       datetime        default null              comment '创建时间',
    update_by         bigint(20)      default null              comment '更新者',
    update_time       datetime        default null              comment '更新时间',
    remark            varchar(500)    default null              comment '备注',
    del_flag          char(1)         default '0'               comment '删除标志（0存在 1删除）',
    primary key (id),
    unique key uk_connection_id (connection_id),
    key idx_connector_type (connector_type),
    key idx_connector_def_id (connector_def_id)
) engine=innodb comment='数据总线连接管理表';

-- ----------------------------
-- 菜单与权限：正本已收敛至 script/sql/databus_menu.sql
--   （2026-10-23 tabs 收敛终态，全量重建型：开头按三段 id 范围清旧、再全量 insert，
--   1 条 M 目录 20000 + 54 条 F 行直接挂靠，含 5 条 list 载体行；本脚本只管 DDL 与连接种子数据）
-- ----------------------------

-- ----------------------------
-- BPM HTTP 连接实例种子数据（三层物料第二层：Connection 实例）
-- connection_id = bpm-default，与前端 mock-presets / CmpProps.vue 引用的 ID 对齐；
-- config 字段名与 BpmHttpConnectionCfg / BpmHttpConnector describe() 的 configSchema 对齐，
-- apiSecret 属敏感字段（describe 标 sensitive），落 credentials 列。
-- 鉴权：2026-09-20 起唯一通道 /portal/openapi（access_key + HmacMD5 签名），
--       种子值 databus/databus 为现场 CC 身份策略弱值，仅本地开发用，上线前必须轮换强随机串。
-- 注意：手写 INSERT 不经过 MyBatis @EncryptField 加密拦截器，credentials 为明文 JSON；
--       无密文头值读取时原样返回（兼容），在连接管理页重新保存一次即转为 AES 密文。
--       endpoint/access_key/apiSecret 按实际 BPM 容器环境修改。
-- 幂等：先按主键删旧种子（旧 jd 形态 config 一并清掉），再插入 openapi 形态。
-- ----------------------------
delete from databus_connection where id = 1762000000000020001;
insert into databus_connection
  (id, connection_id, connection_name, connector_type, config, credentials, enabled, create_time, del_flag, remark)
values
  (1762000000000020001, 'bpm-default', 'BPM 本地容器', 'bpmHttp',
   '{"endpoint":"http://localhost:8088","accessKey":"databus","timeoutMs":30000,"retryCount":0}',
   '{"apiSecret":"databus"}',
   'Y', sysdate(), '0', 'BPM 端总线 app 种子连接（OpenAPI 签名网关）；endpoint/密钥按实际环境修改');

-- ----------------------------
-- JDBC 示例连接种子（阶段 B 第 9 步，正本 docs/databus-jdbc-connector-plan.md §10.2）
-- connection_id = jdbc-default，与 databus_component_seed.sql 里 dbQuery/dbExecute/dbBatch
--   三件的 data_example 引用对齐（同 bpm-default 与 mock-presets 对齐的口径）。
-- connector_type 存**具体 type**（jdbc-postgresql），不是能力族 jdbc——族在连接器包的
--   ConnectorDescriptor.family 里，连接行只认 type，运行时由 type 找实例（正本 §8.3）。
-- config 键名与 AbstractJdbcConnector.configSchema() 对齐；不写 urlMode：
--   host/port/database 的 showWhen 是「urlOverride 为空才显示」，旧 urlMode 键已从契约里删除。
-- enabled = 'N'：默认停用。JDBC 连接一旦启用就会真建池出网，示例值指向 localhost:5432
--   多半连不上；改成实际库地址、并在连接管理页重存一次（转 AES）后再手工启用。
-- 安全提醒：password 属敏感字段（describe 标 sensitive），落 credentials 列；
--   同 bpm-default，手写 INSERT 不经 @EncryptField 拦截器，此处为明文 JSON，
--   在页面重存一次即转 AES 密文。建议账号只读——连接的 readOnly 只是弱防线，账号权限才是主防线。
-- 幂等：先按主键删旧种子再插入（同 bpm-default 段口径）。
-- ----------------------------
delete from databus_connection where id = 1762000000000020002;
insert into databus_connection
  (id, connection_id, connection_name, connector_type, config, credentials, enabled, create_time, del_flag, remark)
values
  (1762000000000020002, 'jdbc-default', 'PostgreSQL 示例库', 'jdbc-postgresql',
   '{"host":"localhost","port":5432,"database":"databus","username":"databus"}',
   '{"password":"databus"}',
   'N', sysdate(), '0', 'JDBC 示例连接（默认停用）；依赖已上传并启用的 jdbc-postgresql 连接器包，库地址/账号按实际环境修改后在页面重存一次');

-- ----------------------------
-- JDBC 实测靶连接：MySQL（本地免安装即可跑通全机制）
-- connection_id = jdbc-mysql-demo，与 databus_chain_mock_data.sql 里 jdbc-* 测试链的
--   connectionId 引用对齐；靶库建表料见同目录 databus_jdbc_demo_mysql.sql（先跑它再跑本行）。
-- connector_type = 'jdbc-mysql'：具体 type，不是能力族 jdbc（同 jdbc-default 段口径）。
-- enabled = 'Y'：与 jdbc-default 相反，本行指向的本地 MySQL 靶库是真能连上的，
--   直接启用省一次页面操作；连接池按需惰性创建，靶库脚本没跑时也只是执行链路时报连接失败，
--   不会拖启动。不想让它出现在链路的连接下拉里就改回 'N'。
-- driverProps 两个键是必需的，不是可选装饰：
--   characterEncoding=UTF-8 —— JdbcUrlBuilder 不注入任何默认参数（只注超时与凭证），
--     字符集全靠这里给，否则中文列值可能按平台默认字符集解码成乱码；
--   connectionTimeZone=Asia/Shanghai —— 本机 MySQL 的 time_zone 多为 SYSTEM，
--     驱动解析不出会报 "The server time zone value 'CST' is unrecognized"。
--   两个键都不在 MYSQL 黑名单内，也不含通用高危字样，能正常通过 filter。
-- 密码为什么明文：手写 INSERT 不经 MyBatis @EncryptField 拦截器，无密文头值读取时原样返回；
--   在连接管理页重存一次即转 AES。账号 databus_demo 只授权 databus_jdbc_demo 一个库。
-- ----------------------------
delete from databus_connection where id = 1762000000000020003;
insert into databus_connection
  (id, connection_id, connection_name, connector_type, config, credentials, enabled, create_time, del_flag, remark)
values
  (1762000000000020003, 'jdbc-mysql-demo', 'MySQL 实测靶库', 'jdbc-mysql',
   '{"host":"localhost","port":3306,"database":"databus_jdbc_demo","username":"databus_demo","driverProps":{"characterEncoding":"UTF-8","connectionTimeZone":"Asia/Shanghai"},"maxRows":500,"decimalAsString":true,"logSql":true}',
   '{"password":"Databus@Demo1"}',
   'Y', sysdate(), '0', 'JDBC 实测靶连接：先执行 script/sql/databus_jdbc_demo_mysql.sql 建库建账号，再跑本行；依赖 jdbc-mysql 连接器包（dev 走 dev-plugin-dir，生产走市场上传）');

-- ----------------------------
-- 大模型连接种子（连接即模型）：协议 / 地址 / 密钥 / 供应商模型名全在连接里，
-- AI 节点只引用 connection_id；connector_def_id 留空，运行时按 type=llm 最新启用版本兜底。
-- 绑定给 test 账号（账号不存在时 create_by/create_dept 为 null，不影响连接可用）。
-- enabled = 'Y'：连接列表与 AI 节点下拉只展示启用连接。
-- 前置：llm 连接器包已安装并启用（databus_connector_def 里有 type=llm 的版本）。
-- 凭据口径同上方连接种子：手写 INSERT 不经 @EncryptField，值为同一套 mybatis-encryptor
--   参数生成的 AES 密文，可被正常解密；换密钥时在连接管理页重填，脚本不覆盖已改过的凭据。
-- config 显式写入各参数的生效默认值（键名与 LlmConnector.describe() 的 configSchema 对齐），
--   让连接管理页直接显示实际生效值，而不是空着靠运行期兜底；
--   真正可选的开关（topK / stopSequences / extraBody / 思考模式参数名与可选值）保持不写，
--   写入会把「未启用」变成有值的假启用。
-- 幂等：先按主键或 connection_id 删旧种子再插入。
-- ----------------------------
delete from databus_connection
 where id in (1762000000000020011, 1762000000000020012)
    or connection_id in ('llm-qwen-flash', 'llm-deepseek');

insert into databus_connection
  (id, connection_id, connection_name, connector_type, config, credentials, enabled,
   create_dept, create_by, create_time, del_flag, remark)
values
  (1762000000000020011, 'llm-qwen-flash', 'qwen3.8-flash', 'llm',
   '{"protocol":"openai","modelFamily":"generic","model":"qwen3.8-flash","baseUrl":"https://token-plan.cn-beijing.maas.aliyuncs.com/compatible-mode/v1","temperature":0.2,"topP":1.0,"maxTokens":1024,"presencePenalty":0,"frequencyPenalty":0,"contextWindow":128000,"timeoutSeconds":60,"supportsVision":false,"jsonCapability":"object"}',
   '{"apiKey":"sk-sp-H.DYERDI.9Yp5.MEQCIARoVM48k0oMmiQYkqRgQkjx0Lkpe1fhL7wQU4PgAiajAiAVyhSIweOv4KsMSkr8_16wDZKgTRsMBs6ubqdRvGjjQA"}',
   'Y',
   (select dept_id from sys_user where user_name = 'test'),
   (select user_id from sys_user where user_name = 'test'),
   sysdate(), '0', '示例：阿里云百炼 OpenAI 兼容接口；地址/密钥/模型名按实际环境在连接管理页修改'),
  (1762000000000020012, 'llm-deepseek', 'deepseek-flash', 'llm',
   '{"protocol":"openai","modelFamily":"generic","model":"deepseek-flash","baseUrl":"https://api.deepseek.com","temperature":0.2,"topP":1.0,"maxTokens":1024,"presencePenalty":0,"frequencyPenalty":0,"contextWindow":128000,"timeoutSeconds":60,"supportsVision":false,"jsonCapability":"object"}',
   '{"apiKey":"sk-5e113357998b4a0e826d153c2f2d0e51"}',
   'Y',
   (select dept_id from sys_user where user_name = 'test'),
   (select user_id from sys_user where user_name = 'test'),
   sysdate(), '0', '示例：DeepSeek 官方接口；地址/密钥/模型名按实际环境在连接管理页修改');
