package org.dromara.databus.config;

import org.dromara.databus.config.properties.DatabusScheduleProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 链路定时调度的 Spring 原生调度开关与执行线程池。
 * <p>
 * 调度扫描是「到期判断 + 条件 UPDATE 抢占 + 派发」，多实例靠数据库抢占保证只派发一次，
 * 不需要 Redis 锁或选主；执行线程池必须显式定义：
 * core = max = poolSize，小队列 + AbortPolicy。若沿用默认「core 小、队列大」，
 * 队列未满时永远不会扩到 max，实际并发只有 core，长任务会把队列排满并表现为整体延迟。
 * <p>
 * 演进路径：将来把扫描换成 SnailJob 的触发时，本配置与扫描任务一并删除，执行线程池与业务代码不动。
 *
 * @author databus
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "databus.schedule", name = "enabled", havingValue = "true",
    matchIfMissing = true)
public class DatabusScheduleConfig {

    /**
     * 定时执行线程池：提交即执行，拒绝即失败（AbortPolicy），由扫描器当场捕获并记 SKIPPED_REJECTED。
     */
    @Bean("databusScheduleExecutor")
    public ThreadPoolTaskExecutor databusScheduleExecutor(DatabusScheduleProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.getPoolSize());
        executor.setMaxPoolSize(properties.getPoolSize());
        executor.setQueueCapacity(properties.getQueueCapacity());
        executor.setThreadNamePrefix("databus-schedule-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

}