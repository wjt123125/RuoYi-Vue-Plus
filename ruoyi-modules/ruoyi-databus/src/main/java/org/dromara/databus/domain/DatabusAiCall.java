package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

/**
 * 数据总线 AI 调用审计表 databus_ai_call。
 * <p>
 * 口径：一次 API 尝试一行（传输重试每次单独一行，校验修复轮次也递增 attempt_no）。
 * 只存供应商返回的 token；供应商未返回时三个 token 列留空且 usage_missing=1，
 * 不估算、不编造。模型名与协议均为调用时的快照。
 * <p>
 * {@code execution_id} 与 {@code record_id} 目前都取执行追踪牌的 recordId（trace 为空时两者均空）。
 *
 * @author databus
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("databus_ai_call")
public class DatabusAiCall extends BaseEntity {

    /**
     * 主键id
     */
    @TableId(value = "id")
    private Long id;

    /**
     * 执行记录id（databus_execution.id）
     */
    private Long executionId;

    /**
     * 节点执行记录id
     */
    private Long recordId;

    /**
     * 链路编码
     */
    private String chainCode;

    /**
     * 节点数据空间 tag
     */
    private String nodeTag;

    /**
     * 供应商模型名快照（大模型连接 config.model）
     */
    private String model;

    /**
     * 大模型连接标识快照（sys_databus_connection.connection_id）
     */
    private String connectionId;

    /**
     * 协议快照（openai/ollama）
     */
    private String protocol;

    /**
     * 尝试序号（传输重试/校验修复重试均递增）
     */
    private Integer attemptNo;

    /**
     * 输入 token（供应商返回；未返回留空）
     */
    private Integer promptTokens;

    /**
     * 输出 token（供应商返回；未返回留空）
     */
    private Integer completionTokens;

    /**
     * 总 token（供应商返回；未返回留空）
     */
    private Integer totalTokens;

    /**
     * 用量缺失标记（1=供应商未返回 usage，token 列留空不估算）
     */
    private Integer usageMissing;

    /**
     * 本次调用耗时（毫秒）
     */
    private Long latencyMs;

    /**
     * 本次尝试结果（SUCCESS成功 / INVALID输出不合 Schema / ERROR调用失败）
     */
    private String status;

    /**
     * 结束原因（stop/length/content_filter 等，供应商返回）
     */
    private String finishReason;

    /**
     * Prompt 指纹（system+user+schema+model 的 SHA-256，不存原文）
     */
    private String promptHash;

    /**
     * 请求正文字符数
     */
    private Integer requestChars;

    /**
     * 响应正文字符数
     */
    private Integer responseChars;

    /**
     * 错误码（HTTP 状态或自定义错误码）
     */
    private String errorCode;

    /**
     * 错误说明（脱敏，不含密钥与正文）
     */
    private String errorMsg;
}