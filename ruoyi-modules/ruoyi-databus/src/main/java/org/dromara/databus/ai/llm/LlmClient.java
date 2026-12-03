package org.dromara.databus.ai.llm;

/**
 * 大模型客户端（协议实现）。
 * <p>
 * 契约：<b>只发一次 HTTP，不做重试</b>。重试由 {@link LlmRetryExecutor} 统一编排，
 * 保证每次尝试都能单独回调落审计（第几次、错误码、耗时）。
 *
 * @author databus
 */
public interface LlmClient {

    /**
     * 发起一次对话请求。
     *
     * @param cfg 模型配置快照
     * @param req 对话请求
     * @return 对话响应
     * @throws LlmException 调用失败（错误码与可重试性见 {@link LlmException}）
     */
    ChatResponse chat(LlmModelConfig cfg, ChatRequest req);
}