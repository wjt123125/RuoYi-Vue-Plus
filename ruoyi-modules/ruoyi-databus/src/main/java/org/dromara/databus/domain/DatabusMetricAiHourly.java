package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

/**
 * 数据总线 AI 调用小时聚合表 databus_metric_ai_hourly。
 * <p>
 * 一行为「小时 × 模型 × 链路」；chain_code 为空串的行是该模型在该小时的合计，
 * 供模型排行与总额直接读取，免去每次再按链路回卷。模型取供应商模型名快照。
 *
 * @author databus
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("databus_metric_ai_hourly")
public class DatabusMetricAiHourly extends BaseEntity {

    /**
     * 主键id
     */
    @TableId(value = "id")
    private Long id;

    /**
     * 小时桶（整点）
     */
    private java.time.LocalDateTime bucketHour;

    /**
     * 供应商模型名
     */
    private String model;

    /**
     * 链路编码（空串＝该模型合计）
     */
    private String chainCode;

    /**
     * 调用次数（API 尝试次数）
     */
    private Long calls;

    /**
     * 成功次数
     */
    private Long successCount;

    /**
     * 输出不合 Schema 次数
     */
    private Long invalidCount;

    /**
     * 调用失败次数
     */
    private Long errorCount;

    /**
     * 输入 token 合计
     */
    private Long promptTokens;

    /**
     * 输出 token 合计
     */
    private Long completionTokens;

    /**
     * 总 token 合计
     */
    private Long totalTokens;

    /**
     * 平均耗时（毫秒）
     */
    private Long avgLatencyMs;

}