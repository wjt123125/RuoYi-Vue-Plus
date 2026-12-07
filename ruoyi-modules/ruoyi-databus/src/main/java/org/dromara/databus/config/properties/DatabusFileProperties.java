package org.dromara.databus.config.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 链路运行文件配置（databus.file.*）。
 * <p>
 * 文件是链路一等入参：上传只落台账 + 私有对象存储，执行时上下文只传 fileId 描述符。
 * 本类集中限额定长与生命周期，见 docs/databus-file-io-plan.md §4.4。
 *
 * @author databus
 */
@Data
@Component
@ConfigurationProperties(prefix = "databus.file")
public class DatabusFileProperties {

    /**
     * 单文件大小上限（MB）；multipart 传输层上限需同时调高。
     */
    private int maxSizeMb = 50;

    /**
     * 文本抽取上限（MB）：{@code text()} 只允许不超过该大小的文本文件，避免把大文本读进内存。
     */
    private int maxTextMb = 10;

    /**
     * 单次执行允许引用的文件数上限。
     */
    private int maxFilesPerRun = 20;

    /**
     * 上传后未绑定执行的保留小时数，超时由清理任务回收。
     */
    private int unboundTtlHours = 24;

    /**
     * 绑定执行后的保留天数（输入与产物同一口径）。
     */
    private int retentionDays = 30;

    /**
     * 用户撤回后物理回收的保留天数。
     */
    private int deletedRetainDays = 7;

    /**
     * 清理任务单批条数；分批 + 主键游标，避免一次扫全表。
     */
    private int cleanupBatchSize = 200;

}