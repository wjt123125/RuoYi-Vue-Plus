-- ----------------------------
-- 数据总线运行时 AI 节点数据层
-- 设计依据：docs/databus-ai-node-plan.md §3.2（连接即模型）/ §3.6（审计与指标）。
--
-- 两张表职责：
--   databus_ai_call           AI 调用审计：一次 API 尝试一行（重试每次单独一行），字段口径对齐 OTel GenAI。
--                             只存供应商返回的 token；供应商未返回则相应 token 列留空且 usage_missing=1，
--                             不估算、不编造。
--   databus_metric_ai_hourly  小时级聚合：小时 × 模型 × 链路（chain_code='' 表示试运行等无链路调用）。
--
-- 大模型不再单独建表：「连接即模型」。协议、地址、密钥、供应商模型名都在
--   databus_connection（connector_type=llm）的 config 里，AI 节点只存 connection_id。
--   模型名以供应商模型名（config.model）作为审计与聚合口径。
-- 本模块既有表均不带 tenant_id，本脚本保持一致。
-- 幂等：drop/create；本脚本只管 DDL，菜单正本见 script/sql/databus_menu.sql。
-- ----------------------------
set names utf8mb4;
-- ----------------------------
-- AI 调用审计表（一次 API 尝试一行）
-- ----------------------------
drop table if exists databus_ai_call;
create table databus_ai_call (
    id                bigint(20)     not null                  comment '主键id',
    execution_id      bigint(20)     default null              comment '执行记录id（databus_execution.id）',
    record_id         bigint(20)     default null              comment '节点执行记录id',
    chain_code        varchar(100)   default null              comment '链路编码',
    node_tag          varchar(100)   default null              comment '节点数据空间 tag',
    model             varchar(128)   default null              comment '供应商模型名快照（大模型连接 config.model）',
    connection_id     varchar(64)    default null              comment '大模型连接标识快照（databus_connection.connection_id）',
    protocol          varchar(16)    default null              comment '协议快照（openai/ollama）',
    attempt_no        int(11)        not null default 1        comment '尝试序号（传输重试/校验修复重试均递增）',
    prompt_tokens     int(11)        default null              comment '输入 token（供应商返回；未返回留空）',
    completion_tokens int(11)        default null              comment '输出 token（供应商返回；未返回留空）',
    total_tokens      int(11)        default null              comment '总 token（供应商返回；未返回留空）',
    usage_missing     tinyint(1)     default 0                 comment '用量缺失标记（1=供应商未返回 usage，token 列留空不估算）',
    latency_ms        bigint(20)     default null              comment '本次调用耗时（毫秒）',
    status            varchar(16)    not null                  comment '本次尝试结果（SUCCESS成功 / INVALID输出不合 Schema / ERROR调用失败）',
    finish_reason     varchar(32)    default null              comment '结束原因（stop/length/content_filter 等，供应商返回）',
    prompt_hash       varchar(64)    default null              comment 'Prompt 指纹（system+user+schema+model 的 SHA-256，不存原文）',
    request_chars     int(11)        default null              comment '请求正文字符数',
    response_chars    int(11)        default null              comment '响应正文字符数',
    error_code        varchar(64)    default null              comment '错误码（HTTP 状态或自定义错误码）',
    error_msg         varchar(1000)  default null              comment '错误说明（脱敏，不含密钥与正文）',
    create_dept       bigint(20)     default null              comment '创建部门',
    create_by         bigint(20)     default null              comment '创建者',
    create_time       datetime       default null              comment '创建时间',
    update_by         bigint(20)     default null              comment '更新者',
    update_time       datetime       default null              comment '更新时间',
    primary key (id),
    key idx_ai_call_exec (execution_id),
    key idx_ai_call_model_time (model, create_time),
    key idx_ai_call_chain_time (chain_code, create_time)
) engine=innodb comment='数据总线AI调用审计表';

-- ----------------------------
-- AI 小时聚合表（小时 × 模型 × 链路）
-- chain_code 用空串而非 NULL 表示「试运行等无链路调用」：
--   MySQL 唯一键对 NULL 不做相等判定，统一落空串才能保证同小时同模型只有一行。
--   模型级排行/趋势由查询时按 model 上卷，不预存合计行。
-- ----------------------------
drop table if exists databus_metric_ai_hourly;
create table databus_metric_ai_hourly (
    id                bigint(20)     not null                  comment '主键id',
    bucket_hour       datetime       not null                  comment '小时桶（整点，如 2026-12-03 10:00:00）',
    model             varchar(128)   not null                  comment '供应商模型名',
    chain_code        varchar(100)   not null default ''       comment '链路编码（空串＝试运行等无链路调用）',
    calls             bigint(20)     default 0                 comment '调用次数（API 尝试次数）',
    success_count     bigint(20)     default 0                 comment '成功次数',
    invalid_count     bigint(20)     default 0                 comment '输出不合 Schema 次数',
    error_count       bigint(20)     default 0                 comment '调用失败次数',
    prompt_tokens     bigint(20)     default 0                 comment '输入 token 合计',
    completion_tokens bigint(20)     default 0                 comment '输出 token 合计',
    total_tokens      bigint(20)     default 0                 comment '总 token 合计',
    avg_latency_ms    bigint(20)     default 0                 comment '平均耗时（毫秒）',
    create_dept       bigint(20)     default null              comment '创建部门',
    create_by         bigint(20)     default null              comment '创建者',
    create_time       datetime       default null              comment '创建时间',
    update_by         bigint(20)     default null              comment '更新者',
    update_time       datetime       default null              comment '更新时间',
    primary key (id),
    unique key uk_ai_hourly (bucket_hour, model, chain_code),
    key idx_ai_hourly_bucket (bucket_hour)
) engine=innodb comment='数据总线AI小时聚合表';