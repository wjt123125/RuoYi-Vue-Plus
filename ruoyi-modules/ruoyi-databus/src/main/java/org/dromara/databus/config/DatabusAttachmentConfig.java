package org.dromara.databus.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 附件解析线程池。
 * <p>
 * 不借用 {@code scheduledExecutorService}：那个池与定时清理共用，单个文档解析可能跑几分钟，
 * 混用会拖住清理任务。队列满时回落到调用线程执行，宁可拖慢上传响应，也不静默丢掉解析任务。
 *
 * @author databus
 */
@Configuration
public class DatabusAttachmentConfig {

    /**
     * 文档解析专用线程池。
     *
     * @return 解析线程池
     */
    @Bean(name = "attachmentParseExecutor")
    public ThreadPoolTaskExecutor attachmentParseExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("attachment-parse-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}