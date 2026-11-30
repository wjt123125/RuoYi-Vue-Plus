package org.dromara.databus.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.databus.service.IDatabusAgentAttachmentService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 会话附件过期清理任务。
 * <p>
 * 孤儿附件（引用表无记录且已过保留期）立即回收；已撤回的附件按 7 天保留期物理回收。
 * 清理逻辑全部在 Service（含分布式锁与分批游标），手动入口 POST /databus/agent/attachment/cleanup
 * 与本任务共用。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "databus.agent.attachment", name = "cleanup-enabled",
    havingValue = "true", matchIfMissing = true)
public class DatabusAgentAttachmentCleanupJob {

    private final IDatabusAgentAttachmentService attachmentService;

    /**
     * 按配置 cron 执行清理。
     */
    @Scheduled(cron = "${databus.agent.attachment.cleanup-cron:0 30 3 * * ?}")
    public void cleanup() {
        long start = System.currentTimeMillis();
        int count = attachmentService.cleanup();
        log.info("会话附件过期清理完成：处理 {} 条，耗时 {} ms", count, System.currentTimeMillis() - start);
    }
}