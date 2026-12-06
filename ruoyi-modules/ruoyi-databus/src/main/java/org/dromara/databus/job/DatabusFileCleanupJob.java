package org.dromara.databus.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.databus.service.IDatabusFileService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 运行文件过期清理任务。
 * <p>
 * 默认排在执行记录清理（03:00）之后：先回收执行记录，再删「已过期且无存活执行引用」的文件，
 * 确保执行保留期结束后文件能同轮或次日回收。清理逻辑全部在 Service（含分布式锁与游标分批），
 * 手动入口 {@code POST /databus/file/cleanup} 与本任务共用。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "databus.file", name = "cleanup-enabled",
    havingValue = "true", matchIfMissing = true)
public class DatabusFileCleanupJob {

    private final IDatabusFileService fileService;

    /**
     * 按配置 cron 执行清理。
     */
    @Scheduled(cron = "${databus.file.cleanup-cron:0 45 3 * * ?}")
    public void cleanup() {
        long start = System.currentTimeMillis();
        int count = fileService.cleanup();
        log.info("运行文件过期清理完成：处理 {} 条，耗时 {} ms", count, System.currentTimeMillis() - start);
    }
}