package org.dromara.databus.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.databus.domain.DatabusChainSchedule;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 链路定时调度配置视图对象 databus_chain_schedule
 *
 * @author databus
 */
@Data
@AutoMapper(target = DatabusChainSchedule.class)
public class DatabusChainScheduleVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键id
     */
    private Long id;

    /**
     * 链路id
     */
    private Long chainId;

    /**
     * 链路编码
     */
    private String chainCode;

    /**
     * Cron 表达式
     */
    private String cronExpression;

    /**
     * Cron 解释时区
     */
    private String timezone;

    /**
     * 启停（1启用 0停用）
     */
    private String enabled;

    /**
     * 错过策略（本期只支持 SKIP）
     */
    private String misfirePolicy;

    /**
     * 调度入参 JSON
     */
    private String inputParams;

    /**
     * 下次计划触发时间（UTC 墙钟）
     */
    private LocalDateTime nextFireTime;

    /**
     * 上次计划触发时间（UTC 墙钟）
     */
    private LocalDateTime lastFireTime;

    /**
     * 上次实际开始执行时间（UTC 墙钟）
     */
    private LocalDateTime lastStartTime;

    /**
     * 上次执行记录id（OFF 档为空）
     */
    private Long lastRecordId;

    /**
     * 上次触发结果
     */
    private String lastResult;

    /**
     * 版本号
     */
    private Integer version;

    /**
     * 备注
     */
    private String remark;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

}