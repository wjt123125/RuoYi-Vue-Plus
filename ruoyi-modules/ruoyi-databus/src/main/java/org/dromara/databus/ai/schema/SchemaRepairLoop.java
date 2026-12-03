package org.dromara.databus.ai.schema;

import org.dromara.common.core.exception.ServiceException;
import tools.jackson.databind.JsonNode;
import org.dromara.databus.ai.llm.ChatMessage;
import org.dromara.databus.ai.llm.ChatRequest;
import org.dromara.databus.ai.llm.ChatResponse;
import org.dromara.databus.ai.llm.LlmModelConfig;
import org.dromara.databus.ai.llm.ResponseFormat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 「调用 → 解析 → 校验 → 修复重试」闭环。
 * <p>
 * 只处理校验修复，不负责传输重试（传输重试由 {@code LlmRetryExecutor} 单独完成），
 * 两者计数互不影响。传输/鉴权异常（{@code LlmException}）原样向上抛，
 * 不会被当成结构错误吞掉或转成校验失败。
 *
 * @author databus
 */
public class SchemaRepairLoop {

    /**
     * 最大修复次数（不含首次请求）。
     */
    private static final int MAX_REPAIR_RETRIES = 2;

    private final JsonSchemaValidatorService validator;

    public SchemaRepairLoop(JsonSchemaValidatorService validator) {
        this.validator = validator;
    }

    /**
     * 执行一次带校验修复的调用。
     *
     * @param request 请求描述
     * @param invoker 实际调用入口（通常绑定某个模型客户端）
     * @return 最终结果
     * @throws SchemaValidationException 修复次数耗尽仍不符合 Schema，或输出不是合法 JSON
     * @throws org.dromara.common.core.exception.ServiceException 输出被截断/内容拦截等终止态
     */
    public AiOutputResult run(RepairRequest request, RepairInvoker invoker) {
        if (request == null || invoker == null) {
            throw new ServiceException("AI 结构化输出请求不能为空");
        }
        if (!request.textMode() && request.outputSchema() == null) {
            throw new ServiceException("JSON 模式必须提供 outputSchema");
        }
        String schemaText = request.outputSchema() == null ? null : request.outputSchema().toString();
        ResponseFormat format = resolveInitialFormat(request);

        List<ChatMessage> messages = new ArrayList<>(3);
        if (request.systemPrompt() != null && !request.systemPrompt().isBlank()) {
            messages.add(ChatMessage.of("system", request.systemPrompt()));
        }
        messages.add(ChatMessage.of("user", request.userPrompt() == null ? "" : request.userPrompt()));

        ChatRequest chatRequest = buildRequest(messages, request, format, schemaText);
        int repairAttempts = 0;

        while (true) {
            ChatResponse response = invoker.invoke(chatRequest);
            // 截断/内容拦截是不可修复的终止态，直接抛出，不进入修复循环
            OutputNormalizer.checkFinishReason(response);

            String rawText = response.getContent() == null ? "" : response.getContent();
            if (request.textMode()) {
                return new AiOutputResult(Map.of("text", rawText), rawText, repairAttempts, response);
            }

            List<String> errors;
            try {
                JsonNode node = OutputNormalizer.parseJson(rawText);
                SchemaValidationResult result = validator.validate(request.outputSchema(), node);
                if (result.valid()) {
                    return new AiOutputResult(node, rawText, repairAttempts, response);
                }
                errors = result.errors();
            } catch (SchemaValidationException e) {
                // 解析失败也按「不符合 Schema」处理，把片段错误交给下一轮修复
                errors = e.getErrors().isEmpty() ? List.of(e.getMessage()) : e.getErrors();
            }

            if (repairAttempts >= request.repairRetries()) {
                throw new SchemaValidationException("输出不符合 Schema：" + String.join("；", errors), errors);
            }

            repairAttempts++;
            messages.add(ChatMessage.of("assistant", rawText));
            messages.add(ChatMessage.of("user", buildRepairInstruction(errors, schemaText)));
            chatRequest = buildRequest(messages, request, format, schemaText);
        }
    }

    /**
     * 首次格式：未指定时，text 模式用 TEXT，JSON 模式用 JSON_SCHEMA。
     */
    private ResponseFormat resolveInitialFormat(RepairRequest request) {
        if (request.initialFormat() != null) {
            return request.initialFormat();
        }
        return request.textMode() ? ResponseFormat.TEXT : ResponseFormat.JSON_SCHEMA;
    }

    /**
     * 构造一次请求；schemaText 只在 JSON_SCHEMA 格式下随请求发送。
     */
    private ChatRequest buildRequest(List<ChatMessage> messages, RepairRequest request,
                                     ResponseFormat format, String schemaText) {
        return ChatRequest.builder()
            .messages(messages)
            .temperature(request.temperature())
            .maxTokens(request.maxTokens())
            .timeoutSeconds(request.timeoutSeconds())
            .responseFormat(format)
            .jsonSchema(format == ResponseFormat.JSON_SCHEMA ? schemaText : null)
            .build();
    }

    /**
     * 修复指令：带全部字段级错误 + 再贴一遍 Schema，要求只输出完整 JSON。
     */
    private String buildRepairInstruction(List<String> errors, String schemaText) {
        String errorText = errors.isEmpty() ? "输出无法解析" : String.join("；", errors);
        return "上次输出不符合以下 JSON Schema：" + errorText
            + "。请只输出修正后的完整 JSON，不要解释、不要代码围栏。\n"
            + "Schema：" + schemaText;
    }

    /**
     * 一次模型调用；由调用方绑定具体客户端与模型配置。
     */
    @FunctionalInterface
    public interface RepairInvoker {

        /**
         * 执行一次对话请求。
         *
         * @param request 请求
         * @return 模型响应
         */
        ChatResponse invoke(ChatRequest request);
    }

    /**
     * 修复循环入参。
     *
     * @param cfg            模型配置快照（由调用方用于绑定客户端，本类只透传场景信息）
     * @param systemPrompt   系统提示词，可空
     * @param userPrompt     用户提示词
     * @param outputSchema   输出 Schema；text 模式可空
     * @param repairRetries  校验修复次数，自动截断到 0~2
     * @param temperature    采样温度，可空
     * @param maxTokens      输出上限，可空
     * @param timeoutSeconds 读取超时（秒），可空
     * @param initialFormat  首次请求格式，可空（text 模式默认 TEXT，JSON 模式默认 JSON_SCHEMA）
     * @param textMode       是否纯文本模式
     */
    public record RepairRequest(
        LlmModelConfig cfg,
        String systemPrompt,
        String userPrompt,
        JsonNode outputSchema,
        int repairRetries,
        Double temperature,
        Integer maxTokens,
        Integer timeoutSeconds,
        ResponseFormat initialFormat,
        boolean textMode
    ) {

        public RepairRequest {
            repairRetries = Math.max(0, Math.min(MAX_REPAIR_RETRIES, repairRetries));
        }
    }
}