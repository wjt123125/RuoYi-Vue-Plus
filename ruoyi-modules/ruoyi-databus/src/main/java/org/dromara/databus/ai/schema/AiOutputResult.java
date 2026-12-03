package org.dromara.databus.ai.schema;

import org.dromara.databus.ai.llm.ChatResponse;

/**
 * AI 节点一次调用的最终结果。
 *
 * @param value         JSON 模式为解析后的 {@code JsonNode}（Jackson 2），
 *                      text 模式为 {@code Map.of("text", content)}；
 *                      调用方自行决定落库形态
 * @param rawText       模型原始输出（未做任何改写）
 * @param repairAttempts 校验修复次数，0 表示首次即通过
 * @param lastResponse  最后一次模型响应（含耗时、usage、finishReason 等）
 * @author databus
 */
public record AiOutputResult(Object value, String rawText, int repairAttempts, ChatResponse lastResponse) {
}