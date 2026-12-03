package org.dromara.databus.ai.schema;

import org.dromara.common.core.exception.ServiceException;
import tools.jackson.databind.JsonNode;

/**
 * capability=none 时把 Schema 写进系统提示词。
 * <p>
 * 模型没有原生结构化输出能力，只能靠 Prompt 约束；实际输出仍会走
 * {@link SchemaRepairLoop} 校验，Prompt 只是提高首轮命中率。
 *
 * @author databus
 */
public final class SchemaInPromptBuilder {

    private static final String INSTRUCTION =
        "你必须只输出符合以下 JSON Schema 的 JSON，不要输出解释或代码围栏。\nSchema：";

    private SchemaInPromptBuilder() {
    }

    /**
     * 把 Schema 指令追加到 system prompt 末尾。
     *
     * @param systemPrompt 原 system prompt，可空
     * @param schema       JSON Schema
     * @return 拼接后的 system prompt
     */
    public static String appendSchemaInstruction(String systemPrompt, JsonNode schema) {
        if (schema == null || schema.isNull()) {
            throw new ServiceException("JSON Schema 不能为空");
        }
        String instruction = INSTRUCTION + schema.toString();
        if (systemPrompt == null || systemPrompt.isBlank()) {
            return instruction;
        }
        return systemPrompt + "\n\n" + instruction;
    }
}