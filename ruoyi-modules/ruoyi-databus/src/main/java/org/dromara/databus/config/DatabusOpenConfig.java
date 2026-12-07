package org.dromara.databus.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 开放接口异步执行线程池。
 * <p>
 * 只承载 {@code sync=false} 的链路执行，队列满时由调用线程兜底执行，
 * 保证请求不会被静默丢弃。
 *
 * @author databus
 */
@Configuration
public class DatabusOpenConfig {

    @Bean(name = "databusOpenExecutor")
    public ThreadPoolTaskExecutor databusOpenExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setKeepAliveSeconds(60);
        executor.setThreadNamePrefix("databus-open-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }

}