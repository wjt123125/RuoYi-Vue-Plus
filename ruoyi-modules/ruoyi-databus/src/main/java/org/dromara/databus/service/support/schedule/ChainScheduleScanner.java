package org.dromara.databus.service.support.schedule;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.extern.slf4j.Slf4j;
import org.dromara.databus.config.properties.DatabusScheduleProperties;
import org.dromara.databus.domain.DatabusChainSchedule;
import org.dromara.databus.enums.ScheduleResultEnum;
import org.dromara.databus.mapper.DatabusChainScheduleMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 定时调度扫描器：到期判断 + 条件 UPDATE 抢占 + 提交执行线程池。
 * <p>
 * 分两批取到期行：
 * <ol>
 *   <li>可执行行（不在跑或已超时）：逐行算下次时间、抢占，抢占成功才派发；</li>
 *   <li>在跑且已到期行：只做跳过（推进下次时间并记 SKIPPED_RUNNING），不排队、不补跑。</li>
 * </ol>
 * 多实例安全靠抢占 SQL 的「id + next_fire_time + version + 非 RUNNING（或已超时）」条件，
 * 影响行数 = 1 的实例才拿到本轮触发权，不需要分布式锁或选主。
 *
 * @author databus
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "databus.schedule", name = "enabled", havingValue = "true",
    matchIfMissing = true)
public class ChainScheduleScanner {

    /**
     * 启用标记（表列 char(1)）。
     */
    private static final String ENABLED_FLAG = "1";

    private final DatabusChainScheduleMapper scheduleMapper;

    private final ChainScheduleCronSupport cronSupport;

    private final ChainScheduleDispatcher dispatcher;

    private final DatabusScheduleProperties properties;

    private final ThreadPoolTaskExecutor scheduleExecutor;

    public ChainScheduleScanner(DatabusChainScheduleMapper scheduleMapper,
                                ChainScheduleCronSupport cronSupport,
                                ChainScheduleDispatcher dispatcher,
                                DatabusScheduleProperties properties,
                                @Qualifier("databusScheduleExecutor") ThreadPoolTaskExecutor scheduleExecutor) {
        this.scheduleMapper = scheduleMapper;
        this.cronSupport = cronSupport;
        this.dispatcher = dispatcher;
        this.properties = properties;
        this.scheduleExecutor = scheduleExecutor;
    }

    /**
     * 扫一轮到期配置：先处理可执行行，再跳过「上一轮还在跑」的行。
     */
    public void dispatchDue() {
        LocalDateTime now = scheduleMapper.selectUtcNow();
        if (now == null) {
            // 数据库时钟取不到时宁可整轮不跑，也不退回 JVM 时钟导致重复触发
            log.warn("定时调度扫描跳过：无法获取数据库 UTC 时间");
            return;
        }
        dispatchExecutable(now);
        skipRunning(now);
    }

    /**
     * 第一批：可执行行 → 算下次时间 → 抢占 → 派发。
     */
    private void dispatchExecutable(LocalDateTime now) {
        long timeout = properties.getRunningTimeoutSeconds();
        List<DatabusChainSchedule> due = scheduleMapper.selectList(Wrappers.<DatabusChainSchedule>lambdaQuery()
            .eq(DatabusChainSchedule::getEnabled, ENABLED_FLAG)
            .apply("next_fire_time <= utc_timestamp()")
            .and(w -> w.isNull(DatabusChainSchedule::getLastResult)
                .or().ne(DatabusChainSchedule::getLastResult, ScheduleResultEnum.RUNNING.getCode())
                .or().apply("last_start_time < utc_timestamp() - interval {0} second", timeout))
            .orderByAsc(DatabusChainSchedule::getNextFireTime)
            .last("limit " + properties.getBatchSize()));
        for (DatabusChainSchedule row : due) {
            LocalDateTime fireTime = row.getNextFireTime();
            if (fireTime == null) {
                continue;
            }
            LocalDateTime next;
            try {
                next = cronSupport.nextFireTime(row.getCronExpression(), row.getTimezone(), fireTime, now);
            } catch (RuntimeException e) {
                // 表达式在保存时已校验，这里兜底：配置被直接改库改坏时停用，避免每轮刷错误
                log.warn("定时调度表达式非法，停用调度 scheduleId={} chainCode={} err={}",
                    row.getId(), row.getChainCode(), e.getMessage());
                disable(row, ScheduleResultEnum.SKIPPED_MISFIRE);
                continue;
            }
            if (next == null) {
                log.warn("定时调度无后续触发点，停用调度 scheduleId={} chainCode={}", row.getId(), row.getChainCode());
                disable(row, ScheduleResultEnum.SKIPPED_MISFIRE);
                continue;
            }
            if (Duration.between(fireTime, now).getSeconds() > properties.getMisfireGraceSeconds()) {
                // 错过窗口不补跑：只推进下次时间并留痕
                skip(row, fireTime, next, ScheduleResultEnum.SKIPPED_MISFIRE);
                continue;
            }
            // 抢占与「在跑标记」在同一条 UPDATE 里原子完成
            int version = row.getVersion() == null ? 0 : row.getVersion();
            if (!claim(row.getId(), fireTime, next, version, timeout)) {
                continue;
            }
            int claimedVersion = version + 1;
            try {
                scheduleExecutor.execute(() ->
                    dispatcher.dispatch(row.getId(), row.getChainId(), claimedVersion));
            } catch (TaskRejectedException e) {
                log.warn("定时执行线程池已满，本次触发拒绝 scheduleId={} chainCode={}",
                    row.getId(), row.getChainCode());
                finish(row.getId(), claimedVersion, ScheduleResultEnum.SKIPPED_REJECTED);
            }
        }
    }

    /**
     * 第二批：上一轮未结束且已到下次触发点 → 本次触发明确跳过（推进下次时间）。
     */
    private void skipRunning(LocalDateTime now) {
        long timeout = properties.getRunningTimeoutSeconds();
        List<DatabusChainSchedule> running = scheduleMapper.selectList(Wrappers.<DatabusChainSchedule>lambdaQuery()
            .eq(DatabusChainSchedule::getEnabled, ENABLED_FLAG)
            .apply("next_fire_time <= utc_timestamp()")
            .eq(DatabusChainSchedule::getLastResult, ScheduleResultEnum.RUNNING.getCode())
            .apply("last_start_time >= utc_timestamp() - interval {0} second", timeout)
            .orderByAsc(DatabusChainSchedule::getNextFireTime)
            .last("limit " + properties.getBatchSize()));
        for (DatabusChainSchedule row : running) {
            LocalDateTime fireTime = row.getNextFireTime();
            if (fireTime == null) {
                continue;
            }
            LocalDateTime next;
            try {
                next = cronSupport.nextFireTime(row.getCronExpression(), row.getTimezone(), fireTime, now);
            } catch (RuntimeException e) {
                continue;
            }
            if (next == null) {
                disable(row, ScheduleResultEnum.SKIPPED_MISFIRE);
                continue;
            }
            skip(row, fireTime, next, ScheduleResultEnum.SKIPPED_RUNNING);
        }
    }

    /**
     * 条件 UPDATE 抢占本轮触发权；影响行数 = 1 才拿到。
     */
    private boolean claim(Long id, LocalDateTime fireTime, LocalDateTime nextFireTime,
                          int version, long timeoutSeconds) {
        int rows = scheduleMapper.update(null, Wrappers.<DatabusChainSchedule>lambdaUpdate()
            .eq(DatabusChainSchedule::getId, id)
            .eq(DatabusChainSchedule::getNextFireTime, fireTime)
            .eq(DatabusChainSchedule::getVersion, version)
            .eq(DatabusChainSchedule::getEnabled, ENABLED_FLAG)
            .and(w -> w.isNull(DatabusChainSchedule::getLastResult)
                .or().ne(DatabusChainSchedule::getLastResult, ScheduleResultEnum.RUNNING.getCode())
                .or().apply("last_start_time < utc_timestamp() - interval {0} second", timeoutSeconds))
            .set(DatabusChainSchedule::getNextFireTime, nextFireTime)
            .set(DatabusChainSchedule::getLastFireTime, fireTime)
            .set(DatabusChainSchedule::getLastResult, ScheduleResultEnum.RUNNING.getCode())
            .setSql("last_start_time = utc_timestamp()")
            .setSql("version = version + 1")
            .setSql("update_time = utc_timestamp()"));
        return rows == 1;
    }

    /**
     * 跳过本次触发：推进下次时间并记结果，条件与抢占同口径（防覆盖别人刚写入的状态）。
     */
    private void skip(DatabusChainSchedule row, LocalDateTime fireTime, LocalDateTime nextFireTime,
                      ScheduleResultEnum result) {
        scheduleMapper.update(null, Wrappers.<DatabusChainSchedule>lambdaUpdate()
            .eq(DatabusChainSchedule::getId, row.getId())
            .eq(DatabusChainSchedule::getNextFireTime, fireTime)
            .eq(DatabusChainSchedule::getVersion, row.getVersion() == null ? 0 : row.getVersion())
            .eq(DatabusChainSchedule::getEnabled, ENABLED_FLAG)
            .set(DatabusChainSchedule::getNextFireTime, nextFireTime)
            .set(DatabusChainSchedule::getLastFireTime, fireTime)
            .set(DatabusChainSchedule::getLastResult, result.getCode())
            .setSql("version = version + 1")
            .setSql("update_time = utc_timestamp()"));
        log.info("定时调度触发跳过 scheduleId={} chainCode={} result={}",
            row.getId(), row.getChainCode(), result.getCode());
    }

    /**
     * 停用调度（表达式非法/无后续触发点/链路已删等不可恢复场景）。
     */
    private void disable(DatabusChainSchedule row, ScheduleResultEnum result) {
        scheduleMapper.update(null, Wrappers.<DatabusChainSchedule>lambdaUpdate()
            .eq(DatabusChainSchedule::getId, row.getId())
            .eq(DatabusChainSchedule::getVersion, row.getVersion() == null ? 0 : row.getVersion())
            .set(DatabusChainSchedule::getEnabled, "0")
            .set(DatabusChainSchedule::getLastResult, result.getCode())
            .setSql("version = version + 1")
            .setSql("update_time = utc_timestamp()"));
    }

    /**
     * 回写执行结果（线程池拒绝等扫描侧可直接落结果的情况）。
     */
    private void finish(Long scheduleId, int version, ScheduleResultEnum result) {
        scheduleMapper.update(null, Wrappers.<DatabusChainSchedule>lambdaUpdate()
            .eq(DatabusChainSchedule::getId, scheduleId)
            .eq(DatabusChainSchedule::getVersion, version)
            .set(DatabusChainSchedule::getLastResult, result.getCode())
            .setSql("update_time = utc_timestamp()"));
    }

}