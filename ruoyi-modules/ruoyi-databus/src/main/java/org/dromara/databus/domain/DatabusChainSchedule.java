package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.time.LocalDateTime;

/**
 * 链路定时调度配置对象 databus_chain_schedule
 * <p>
 * 一条链路最多一个调度配置（uk_schedule_chain）。表只存「什么时候该触发、上次跑到哪」，
 * 不存内存 cron 列表：重启后按 next_fire_time 恢复，无需额外的调度恢复逻辑。
 * <p>
 * 时间列（nextFireTime / lastFireTime / lastStartTime）统一为 UTC 墙钟，
 * 读写都用数据库 utc_timestamp()，不受 JVM 与会话时区影响；
 * timezone 只在把 cron 表达式换算成具体时刻时使用。
 *
 * @author databus
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("databus_chain_schedule")
public class DatabusChainSchedule extends BaseEntity {

    /**
     * 主键id
     */
    @TableId(value = "id")
    private Long id;

    /**
     * 链路id（databus_chain.id）
     */
    private Long chainId;

    /**
     * 链路编码（冗余，日志与排查用）
     */
    private String chainCode;

    /**
     * Cron 表达式（Spring 6 段，秒在前；5 段写入时自动补秒）
     */
    private String cronExpression;

    /**
     * Cron 解释时区（只用于换算触发时刻，不影响时间列存储）
     */
    private String timezone;

    /**
     * 启停（1启用 0停用）
     */
    private String enabled;

    /**
     * 错过策略（本期只支持 SKIP：错过窗口不补跑）
     */
    private String misfirePolicy;

    /**
     * 调度入参 JSON（执行时作为数据树根；无入参为 null）
     * <p>
     * 存 JSON 文本而不是对象：保存时按链路最新 inputParams 定义做校验，
     * 执行时原样解析传给 DatabusExecutor，校验与解析共用 InputParamValidator / DatabusContext。
     */
    private String inputParams;

    /**
     * 下次计划触发时间（UTC 墙钟，扫描与抢占依据）
     */
    private LocalDateTime nextFireTime;

    /**
     * 上次计划触发时间（UTC 墙钟）
     */
    private LocalDateTime lastFireTime;

    /**
     * 上次实际开始执行时间（UTC 墙钟，RUNNING 超时回收依据）
     */
    private LocalDateTime lastStartTime;

    /**
     * 上次执行记录id（databus_execution.id；OFF 档不落记录，此列为空）
     * <p>
     * 注意不是 DatabusExecutionResult.executionId——那是 String UUID，与执行记录主键不是一回事。
     */
    private Long lastRecordId;

    /**
     * 上次触发结果（见 ScheduleResultEnum）
     */
    private String lastResult;

    /**
     * 版本号（条件 UPDATE 抢占依据，每次抢占/保存递增）
     */
    private Integer version;

    /**
     * 备注（BaseEntity 不含 remark，表列自持）
     */
    private String remark;

}