package org.dromara.databus.ai.llm;

/**
 * 期望的响应格式（节点配置 → 请求报文）。
 * <p>
 * 只表达「希望模型输出什么结构」，是否真的支持由模型能力与协议决定：
 * 不支持时客户端抛 {@link LlmException#getErrorCode()} = {@code RESPONSE_FORMAT_UNSUPPORTED}，
 * 供上层决定降级策略。
 *
 * @author databus
 */
public enum ResponseFormat {

    /**
     * 纯文本，不带任何结构约束。
     */
    TEXT,

    /**
     * JSON 对象模式：要求模型输出 JSON，但不约束字段结构。
     */
    JSON_OBJECT,

    /**
     * JSON Schema 模式：按给定 Schema 约束输出结构。
     */
    JSON_SCHEMA
}