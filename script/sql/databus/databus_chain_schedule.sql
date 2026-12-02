-- ----------------------------
-- 数据总线链路定时调度配置表 databus_chain_schedule（阶段 7）
-- 2026-12-02 按 docs/databus-chain-schedule-plan.md §4 建表。
--
-- 设计取舍（为什么不是每条链路在 SnailJob 建任务）：
--   · 调度配置是用户随时增删的业务数据，而 SnailJob 的模型是「开发者注册固定任务、运维管理」，
--     生命周期对不上，用它的完整能力就必须双写一份影子任务、每个环境多装一个服务端；
--   · 本功能真正的工作量在「配置表 + 到点抢占 + 防重入 + 执行记录口径」，SnailJob 一样都替不了；
--   · 私有化交付零新增组件：一张表 + 进程内 @Scheduled 扫表即可，重启后按 next_fire_time 恢复。
--
-- 核心列：
--   next_fire_time 是唯一调度依据——调度器只按它判断到期，不存内存 cron 列表，重启即恢复；
--   version 参与条件 UPDATE 抢占（谁改成功谁派发），多实例部署不需要 Redis 锁和选主；
--   last_start_time 是在跑标记的配套列，用于判断 RUNNING 是否超时（进程崩溃/卡死可回收）。
--
-- 时间列统一存 UTC 墙钟：写入与比较都用 utc_timestamp()，不受 MySQL 会话时区、
-- 应用 JVM 时区影响；timezone 只用于把 cron 表达式解释成具体时刻，
-- 换算链路是「cron + timezone → ZonedDateTime → Instant → UTC LocalDateTime」。
--
-- 唯一键 uk_schedule_chain：本期一条链路最多一个调度配置；将来要多时间点，
-- 去掉唯一键即可，不需要改表结构。
-- 索引 idx_schedule_due：扫描只走它（enabled + next_fire_time），不碰全表。
-- ----------------------------
drop table if exists databus_chain_schedule;
create table databus_chain_schedule (
    id                bigint(20)   not null                  comment '主键id',
    chain_id          bigint(20)   not null                  comment '链路id（databus_chain.id）',
    chain_code        varchar(100) not null                  comment '链路编码（冗余，日志与排查用）',
    cron_expression   varchar(100) not null                  comment 'Cron 表达式（Spring 6 段，秒在前；5 段写入时自动补秒）',
    timezone          varchar(64)  not null default 'Asia/Shanghai' comment 'Cron 解释时区（只用于换算触发时刻，不影响时间列存储）',
    enabled           char(1)      not null default '0'      comment '启停（1启用 0停用）',
    misfire_policy    varchar(16)  not null default 'SKIP'   comment '错过策略（本期只支持 SKIP：错过窗口不补跑）',
    input_params      longtext     default null              comment '调度入参 JSON（执行时作为数据树根；无入参为 null）',
    next_fire_time    datetime     not null                  comment '下次计划触发时间（UTC 墙钟，扫描与抢占依据）',
    last_fire_time    datetime     default null              comment '上次计划触发时间（UTC 墙钟）',
    last_start_time   datetime     default null              comment '上次实际开始执行时间（UTC 墙钟，RUNNING 超时回收依据）',
    last_record_id    bigint(20)   default null              comment '上次执行记录id（databus_execution.id；OFF 档为空）',
    last_result       varchar(24)  default null              comment '上次触发结果（RUNNING/SUCCESS/FAILED/SKIPPED_RUNNING/SKIPPED_MISFIRE/SKIPPED_DISABLED/SKIPPED_REJECTED）',
    version           int(8)       not null default 0        comment '版本号（条件 UPDATE 抢占依据）',
    remark            varchar(500) default null              comment '备注',
    create_dept       bigint(20)   default null              comment '创建部门',
    create_by         bigint(20)   default null              comment '创建者',
    create_time       datetime     default null              comment '创建时间',
    update_by         bigint(20)   default null              comment '更新者',
    update_time       datetime     default null              comment '更新时间',
    primary key (id),
    unique key uk_schedule_chain (chain_id),
    key idx_schedule_due (enabled, next_fire_time)
) engine=innodb comment='数据总线链路定时调度配置';

-- ----------------------------
-- 存量库升级说明：本表为阶段 7 新增，直接执行本脚本即可；
-- databus_execution.trigger_source 为 varchar(16)，新增取值 SCHEDULED 不需要改表结构，
-- 仅列注释同步补充（重建注释可选）：
--   alter table databus_execution modify column trigger_source varchar(16) not null default 'MANUAL'
--     comment '触发来源（MANUAL页面手动/API接口调用/ALERT告警通知链/SCHEDULED定时调度）';
-- ----------------------------