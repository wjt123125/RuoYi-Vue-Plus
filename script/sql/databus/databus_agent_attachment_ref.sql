-- ----------------------------
-- AI agent 会话附件引用表 databus_agent_attachment_ref
-- 2026-11-30 按 docs/databus-agent-attachment-plan.md §12.2 阶段 B 建表：
--   附件是可复用资产，一条附件可被多轮消息引用；归属真源从资产行的 run_id 迁到本表。
--   资产仍保留 run_id 字段，但只作「首次引用」记录，不再作为孤儿判定依据。
--   本阶段只写入不切换读取：读取继续走 databus_agent_run.attachments 的 JSON 快照。
-- 孤儿判定：资产在本表无任何引用，且已过 expire_time。
-- 本脚本为先 drop 再 create：开发/初始化环境直接执行，会清空表内已有数据。
-- ----------------------------

drop table if exists databus_agent_attachment_ref;

create table databus_agent_attachment_ref (
    id              bigint(20)      not null                   comment '主键',
    attachment_id   bigint(20)      not null                   comment '被引用的附件 id',
    conversation_id varchar(64)     default null               comment '引用时所在会话',
    run_id          varchar(64)     not null                   comment '引用它的 run（同一次发送内幂等）',
    create_time     datetime        default null               comment '引用时间',
    primary key (id),
    unique key uk_ref_run_attachment (run_id, attachment_id),
    key idx_ref_attachment (attachment_id),
    key idx_ref_conversation (conversation_id)
) engine=innodb comment = 'AI agent 会话附件引用（谁在哪些消息里用了附件）';