package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * AI 调用概览（监控大盘 AI 区块顶部数字卡）。
 *
 * @author databus
 */
@Data
public class AiMetricOverviewVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 统计窗口起点
     */
    private LocalDateTime begin;

    /**
     * 统计窗口终点
     */
    private LocalDateTime end;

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

    /**
     * 有调用的模型数
     */
    private Long activeModelCount;

    /**
     * 上一等长窗口调用次数
     */
    private Long prevCalls;

    /**
     * 上一等长窗口成功次数
     */
    private Long prevSuccessCount;

    /**
     * 上一等长窗口输出不合 Schema 次数
     */
    private Long prevInvalidCount;

    /**
     * 上一等长窗口调用失败次数
     */
    private Long prevErrorCount;

    /**
     * 上一等长窗口成功率
     */
    private BigDecimal prevSuccessRate;

    /**
     * 上一等长窗口输入 token
     */
    private Long prevPromptTokens;

    /**
     * 上一等长窗口输出 token
     */
    private Long prevCompletionTokens;

    /**
     * 上一等长窗口总 token
     */
    private Long prevTotalTokens;

    /**
     * 上一等长窗口平均耗时（毫秒）
     */
    private Long prevAvgLatencyMs;

}