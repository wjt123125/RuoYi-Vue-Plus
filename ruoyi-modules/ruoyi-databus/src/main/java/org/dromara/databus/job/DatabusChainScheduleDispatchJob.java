package org.dromara.databus.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.databus.service.support.schedule.ChainScheduleScanner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 链路定时调度扫描任务：每 10 秒扫一次到期配置，抢占成功即提交执行线程池。
 * <p>
 * 扫描本身不跑业务、不阻塞；多实例安全靠抢占 SQL，不需要 Redis 锁。
 * tick 间隔与首次延迟走配置（databus.schedule.tick-interval-ms / initial-delay-ms）。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "databus.schedule", name = "enabled", havingValue = "true",
    matchIfMissing = true)
public class DatabusChainScheduleDispatchJob {

    private final ChainScheduleScanner scheduleScanner;

    /**
     * 按固定延迟扫描到期调度配置（上一轮结束后再等固定间隔，不重叠执行）。
     */
    @Scheduled(fixedDelayString = "${databus.schedule.tick-interval-ms:10000}",
        initialDelayString = "${databus.schedule.initial-delay-ms:30000}")
    public void dispatch() {
        try {
            scheduleScanner.dispatchDue();
        } catch (Exception e) {
            // 单轮扫描异常不终止后续调度；数据库短暂不可用时下一轮自动重试
            log.error("定时调度扫描异常", e);
        }
    }

}