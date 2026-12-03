package org.dromara.databus.ai.llm;

import lombok.Getter;

/**
 * 一次对话响应（协议无关）。
 * <p>
 * {@link #usageMissing} 在三个 token 字段全为空时为 true：部分 OpenAI 兼容网关
 * 不回 usage，审计侧据此标记「用量缺失」而不是记 0，避免把缺失当成真实 0 计费。
 *
 * @author databus
 */
@Getter
public class ChatResponse {

    /**
     * 模型回复正文。
     */
    private final String content;

    /**
     * 结束原因（OpenAI 的 finish_reason / Ollama 的 done_reason），可能为空。
     */
    private final String finishReason;

    /**
     * 输入 token 数，可空。
     */
    private final Integer promptTokens;

    /**
     * 输出 token 数，可空。
     */
    private final Integer completionTokens;

    /**
     * 总 token 数，可空。
     */
    private final Integer totalTokens;

    /**
     * 用量是否缺失（三项 token 全空）。
     */
    private final boolean usageMissing;

    /**
     * 调用耗时（毫秒）。
     */
    private final long latencyMs;

    public ChatResponse(String content, String finishReason, Integer promptTokens,
                        Integer completionTokens, Integer totalTokens, long latencyMs) {
        this.content = content;
        this.finishReason = finishReason;
        this.promptTokens = promptTokens;
        this.completionTokens = completionTokens;
        this.totalTokens = totalTokens;
        this.usageMissing = promptTokens == null && completionTokens == null && totalTokens == null;
        this.latencyMs = latencyMs;
    }
}