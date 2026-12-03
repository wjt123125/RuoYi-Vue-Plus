package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;

/**
 * AI 模型调用排行行（监控大盘 AI 区块排行表）。
 *
 * @author databus
 */
@Data
public class AiModelMetricRankVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 供应商模型名
     */
    private String model;

    /**
     * 调用次数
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
     * 成功率（百分比，两位小数）
     */
    private BigDecimal successRate;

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