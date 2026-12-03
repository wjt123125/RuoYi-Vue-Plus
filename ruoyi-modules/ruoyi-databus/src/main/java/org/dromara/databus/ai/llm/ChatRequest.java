package org.dromara.databus.ai.llm;

import lombok.Builder;
import lombok.Getter;
import lombok.Singular;

import java.util.List;
import java.util.Map;

/**
 * 一次对话请求（协议无关）。
 * <p>
 * 由 AI 节点组装后交给具体客户端；各字段为空时的语义：
 * <ul>
 *     <li>{@link #temperature} 为空 → 不传，使用供应商默认值；</li>
 *     <li>{@link #maxTokens} 为空 → 不传；</li>
 *     <li>{@link #timeoutSeconds} 为空 → 使用默认读取超时 60 秒；</li>
 *     <li>{@link #responseFormat} 为空 → 按 {@link ResponseFormat#TEXT} 处理；</li>
 *     <li>{@link #extraHeaders} 预留给个别网关的自定义头，默认不使用。</li>
 * </ul>
 *
 * @author databus
 */
@Getter
@Builder
public class ChatRequest {

    /**
     * 对话消息（按顺序发送）。
     */
    @Singular("message")
    private final List<ChatMessage> messages;

    /**
     * 采样温度，可空。
     */
    private final Double temperature;

    /**
     * 单次输出上限（token），可空。
     */
    private final Integer maxTokens;

    /**
     * 本次调用的读取超时（秒），可空（空取默认 60 秒）。
     */
    private final Integer timeoutSeconds;

    /**
     * 期望的响应格式，可空（空按 TEXT）。
     */
    private final ResponseFormat responseFormat;

    /**
     * JSON Schema（{@link ResponseFormat#JSON_SCHEMA} 时必填）。
     */
    private final String jsonSchema;

    /**
     * 额外请求头（预留）。
     */
    private final Map<String, String> extraHeaders;
}