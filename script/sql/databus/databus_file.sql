-- ----------------------------
-- 链路运行文件台账 databus_file / databus_execution_file
-- 2026-12-06 按 docs/databus-file-io-plan.md 落地「引用式文件输入/输出」：
--   * 上下文只放描述符 {"$file":"<fileId>"}，字节存对象存储（私有桶），
--     组件边界由 DatabusFileResolver 按需物化；
--   * databus_file 是文件元数据唯一台账，执行与文件多对多由 databus_execution_file 记录；
--   * 去重按 (create_by, sha256, file_size) 在应用层命中复用同一行，不加唯一键——
--     逻辑删除后同一内容允许重新上传，避免唯一键与 del_flag 冲突；
--   * 本模块既有表均不带 tenant_id（见 databus_ai.sql 注释），本表保持一致，归属按 create_by。
-- 生命周期：
--   上传未绑定 expire_time = now + databus.file.unbound-ttl-hours（默认 24h）；
--   绑定执行后延长到 now + databus.file.retention-days（默认 30d）；
--   每日清理任务删除「已过期且无存活执行引用」的文件与对象存储，软删行按 deleted-retain-days 物理回收。
-- 本脚本为先 drop 再 create：开发/初始化环境直接执行，会清空表内已有数据。
-- ----------------------------

drop table if exists databus_file;

create table databus_file (
    id              bigint(20)      not null                   comment '文件ID',
    file_name       varchar(255)    not null                   comment '原始文件名',
    mime_type       varchar(128)    default null               comment 'MIME 类型',
    file_size       bigint(20)      not null                   comment '文件大小（字节）',
    sha256          char(64)        not null                   comment '内容 sha256，用于同用户去重复用',
    storage_key     varchar(512)    not null                   comment '对象存储 key（私有桶）',
    source          varchar(32)     not null default 'UPLOAD'  comment '来源（UPLOAD用户上传/AGENT助手/EXECUTION执行产物/EXTERNAL对外接口）',
    status          varchar(16)     not null default 'READY'   comment '状态（READY可用/QUARANTINED隔离/DELETED已删除）',
    expire_time     datetime        default null               comment '回收时间：过期且无存活执行引用时清理',
    create_dept     bigint(20)      default null               comment '创建部门',
    create_by       bigint(20)      default null               comment '创建者（上传人；对外接口可为空）',
    create_time     datetime        default null               comment '创建时间',
    update_by       bigint(20)      default null               comment '更新者',
    update_time     datetime        default null               comment '更新时间',
    del_flag        char(1)         default '0'                comment '逻辑删除（0存在 1删除）',
    remark          varchar(500)    default null               comment '备注',
    primary key (id),
    key idx_file_orphan (del_flag, expire_time),
    key idx_file_owner_hash (create_by, sha256, file_size),
    key idx_file_storage (storage_key),
    key idx_file_status (status, del_flag)
) engine=innodb comment = '链路运行文件台账（上下文只引用 fileId，字节存对象存储）';

-- ----------------------------
-- 执行与文件引用表：一个文件可被多次执行引用；清理按「是否存在存活执行引用」判断。
-- (execution_id, file_id, direction) 唯一，重复绑定幂等；path 只记首次绑定路径。
-- 执行记录被保留期清理后，本表残留行由文件清理任务一并回收。
-- ----------------------------

drop table if exists databus_execution_file;

create table databus_execution_file (
    id              bigint(20)      not null                   comment '主键',
    execution_id    bigint(20)      not null                   comment '执行记录id（databus_execution.id）',
    file_id         bigint(20)      not null                   comment '文件id（databus_file.id）',
    direction       varchar(16)     not null                   comment '方向（INPUT执行入参/OUTPUT执行产物）',
    path            varchar(500)    default null               comment '上下文路径（如 $.request.files[0]，仅首次绑定记录）',
    create_time     datetime        default null               comment '创建时间',
    primary key (id),
    unique key uk_exec_file (execution_id, file_id, direction),
    key idx_exec_file_file (file_id),
    key idx_exec_file_execution (execution_id)
) engine=innodb comment = '执行文件引用（执行与文件多对多，生命周期判定依据）';