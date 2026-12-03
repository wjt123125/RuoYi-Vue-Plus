package org.dromara.databus.ai.llm;

/**
 * 一条对话消息（role + content）。
 * <p>
 * 与 OpenAI 兼容协议 / Ollama 原生协议的 messages 元素同构，不做供应商差异字段。
 *
 * @author databus
 */
public record ChatMessage(String role, String content) {

    /**
     * 快捷构造。
     *
     * @param role    角色，如 {@code system} / {@code user} / {@code assistant}
     * @param content 文本内容
     */
    public static ChatMessage of(String role, String content) {
        return new ChatMessage(role, content);
    }
}