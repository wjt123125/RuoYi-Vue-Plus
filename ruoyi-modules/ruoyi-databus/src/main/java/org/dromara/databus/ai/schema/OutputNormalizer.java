package org.dromara.databus.ai.schema;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.ai.llm.ChatResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * 模型输出清洗与结束原因检查。
 * <p>
 * 只处理「模型已正常返回」之后的文本，不负责传输重试。
 * 解析结果使用 Jackson 3 节点（{@code tools.jackson}），与下层校验库 3.0.x
 * 及工程主 JSON 工具 {@code JsonCodec} 保持一致。
 *
 * @author databus
 */
public final class OutputNormalizer {

    /**
     * 输出被截断（finish_reason=length）的错误码，接入层可据此提示用户调大 maxTokens。
     */
    public static final int ERROR_CODE_FINISH_LENGTH = 5001;

    /**
     * 输出被内容安全策略拦截（finish_reason=content_filter）的错误码。
     */
    public static final int ERROR_CODE_CONTENT_FILTER = 5002;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private OutputNormalizer() {
    }

    /**
     * 去掉代码围栏与前后空白后解析 JSON。
     *
     * @param content 模型输出
     * @return 解析后的 JSON 节点
     * @throws SchemaValidationException 不是合法 JSON；消息只带首行片段，不打印全文
     */
    public static JsonNode parseJson(String content) {
        String cleaned = stripCodeFence(content);
        if (cleaned.isBlank()) {
            String message = "输出不是合法 JSON: 内容为空";
            throw new SchemaValidationException(message, List.of(message));
        }
        try {
            return MAPPER.readTree(cleaned);
        } catch (JacksonException e) {
            String message = "输出不是合法 JSON: " + firstLine(cleaned);
            throw new SchemaValidationException(message, List.of(message));
        }
    }

    /**
     * 检查 finish_reason：截断与内容拦截都是不可修复的终止态，直接抛出业务异常。
     * 其它值（stop、null、end_turn 等）放行。
     *
     * @param response 模型响应
     */
    public static void checkFinishReason(ChatResponse response) {
        if (response == null) {
            return;
        }
        String reason = response.getFinishReason();
        if ("length".equalsIgnoreCase(reason)) {
            throw new ServiceException("输出被截断（finish_reason=length），请增大 maxTokens 或缩短输出",
                ERROR_CODE_FINISH_LENGTH);
        }
        if ("content_filter".equalsIgnoreCase(reason)) {
            throw new ServiceException("输出被内容安全策略拦截（content_filter）",
                ERROR_CODE_CONTENT_FILTER);
        }
    }

    /**
     * 去掉 ```json ... ``` 或 ``` ... ``` 围栏。
     */
    private static String stripCodeFence(String content) {
        if (content == null) {
            return "";
        }
        String text = content.trim();
        if (!text.startsWith("```")) {
            return text;
        }
        int firstNewline = text.indexOf('\n');
        if (firstNewline < 0) {
            return "";
        }
        String body = text.substring(firstNewline + 1);
        int lastFence = body.lastIndexOf("```");
        if (lastFence >= 0) {
            body = body.substring(0, lastFence);
        }
        return body.trim();
    }

    /**
     * 只取首行并截断，避免把整段输出写进异常。
     */
    private static String firstLine(String text) {
        int newline = text.indexOf('\n');
        String first = newline >= 0 ? text.substring(0, newline) : text;
        return first.length() <= 80 ? first : first.substring(0, 80) + "…";
    }
}