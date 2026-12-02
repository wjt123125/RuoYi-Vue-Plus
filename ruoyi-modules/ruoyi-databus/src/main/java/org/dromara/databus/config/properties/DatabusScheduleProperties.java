package org.dromara.databus.config.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 链路定时调度配置（databus.schedule.*）。
 * <p>
 * 调度器每 tickIntervalMs 扫一次到期行；runningTimeoutSeconds 必须明显大于链路执行耗时的 P99
 * （默认 1800 秒），阈值内不回收 RUNNING，避免正常长任务被误判为崩溃后重复执行；
 * misfireGraceSeconds 是错过窗口的宽限期，超过即跳过不补跑。
 *
 * @author databus
 */
@Data
@Component
@ConfigurationProperties(prefix = "databus.schedule")
public class DatabusScheduleProperties {

    /**
     * 调度开关。false 时不注册调度配置、扫描任务与执行线程池（已保存的配置保留，重新开启后恢复）。
     */
    private boolean enabled = true;

    /**
     * 扫描间隔（毫秒），默认 10 秒。
     */
    private long tickIntervalMs = 10000;

    /**
     * 首次扫描延迟（毫秒），等应用启动完成后再开始扫表。
     */
    private long initialDelayMs = 30000;

    /**
     * 执行线程池大小（core = max = 本值；不按「队列满了才扩线程」的默认行为，避免 max 永不生效）。
     */
    private int poolSize = 4;

    /**
     * 执行线程池队列容量。小队列 + AbortPolicy：放不下就明确拒绝并记 SKIPPED_REJECTED，
     * 不把触发堆积成延迟执行。
     */
    private int queueCapacity = 20;

    /**
     * RUNNING 超时秒数：last_start_time 早于 now - 本值视为进程已崩溃/卡死，允许重新抢占。
     */
    private long runningTimeoutSeconds = 1800;

    /**
     * 错过窗口宽限秒数：触发点已过超过本值即跳过不补跑（默认 300 秒）。
     */
    private long misfireGraceSeconds = 300;

    /**
     * 最小触发间隔秒数：校验 cron 连续触发时间的最小相邻间隔，防止误配秒级高频表达式。
     */
    private long minIntervalSeconds = 60;

    /**
     * 单次扫描最多处理的行数。
     */
    private int batchSize = 200;

}