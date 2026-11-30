-- ----------------------------
-- AI agent 会话附件表 databus_agent_attachment
-- 2026-11-29 按 docs/databus-agent-attachment-plan.md §6 建表：
--   图片：走 SnailAI 资源上传，本表只记 resource_id / access_url 台账（OpenAPI 无删除接口，撤回仅软删）
--   文档：原文件落对象存储 storage_key，解析结果进 parsed_content，回放时按 id 取出注入，不再重复解析
-- 生命周期跟随会话，不设独立 TTL：
--   孤儿（引用表无记录）按 expire_time 回收，默认 24h；已撤回（del_flag=1）保留 7 天后物理回收。
-- 2026-11-30 阶段A（异步解析）：status 扩为 PARSING / READY / FAILED，新增 fail_reason。
-- 2026-11-30 阶段B（引用表）：归属与孤儿判定改由 databus_agent_attachment_ref 承担，
--   run_id 降级为「首次引用」记录；本阶段只写入引用、不切换读取。
-- 2026-11-30 阶段C（去重）：新增 content_hash，同用户同类型同内容直接复用解析结果与存储 key。
-- 2026-11-30 阶段D（类型注册表）：类型与限额由 databus.agent.attachment.types 配置，本表结构不变。
-- 本脚本为先 drop 再 create：开发/初始化环境直接执行，会清空表内已有数据。
-- ----------------------------

drop table if exists databus_agent_attachment;

create table databus_agent_attachment (
    id              bigint(20)      not null                   comment '主键',
    conversation_id varchar(64)     default null               comment '归属会话；发出消息后回填',
    run_id          varchar(64)     default null               comment '首次引用的 run；归属与孤儿判定见 databus_agent_attachment_ref',
    type            varchar(16)     not null                   comment 'image / document',
    resource_id     varchar(64)     default null               comment 'SnailAI 资源 id（图片）',
    access_url      varchar(1000)   default null               comment 'SnailAI 资源访问地址（图片）',
    storage_key     varchar(255)    default null               comment '对象存储 key（文档原文件）',
    original_name   varchar(255)    default null               comment '原始文件名',
    mime_type       varchar(128)    default null               comment 'MIME 类型',
    file_size       bigint(20)      default null               comment '文件大小（字节）',
    content_hash    varchar(64)     default null               comment '内容 sha256，用于同用户同类型去重复用解析结果',
    parse_engine    varchar(32)     default null               comment '解析引擎：DOCLING / LOCAL / NONE（图片）',
    parsed_content  mediumtext      default null               comment '解析后的 Markdown 正文（文档）',
    token_count     int(11)         default null               comment '解析正文的 token 估算值',
    status          varchar(20)     not null default 'READY'   comment 'PARSING / READY / FAILED',
    fail_reason     varchar(500)    default null               comment '解析失败原因（status=FAILED）',
    expire_time     datetime        default null               comment '孤儿回收时间：超期且引用表无记录时回收',
    create_dept     bigint(20)      default null               comment '创建部门',
    create_by       bigint(20)      default null               comment '创建者',
    create_time     datetime        default null               comment '创建时间',
    update_by       bigint(20)      default null               comment '更新者',
    update_time     datetime        default null               comment '更新时间',
    del_flag        char(1)         default '0'                comment '删除标志（0存在 1删除）',
    remark          varchar(500)    default null               comment '备注',
    primary key (id),
    key idx_attachment_conv (conversation_id),
    key idx_attachment_run (run_id),
    key idx_attachment_orphan (del_flag, expire_time),
    key idx_attachment_purge (del_flag, update_time),
    key idx_attachment_hash (content_hash, status)
) engine=innodb comment = 'AI agent 会话附件（图片台账 / 文档解析结果）';