package org.dromara.databus.ai.budget;

import org.dromara.databus.ai.llm.ChatRequest;
import org.dromara.databus.ai.llm.ChatMessage;
import org.dromara.databus.ai.llm.LlmModelConfig;
import org.dromara.databus.ai.prompt.PromptVariable;
import org.dromara.databus.ai.prompt.RenderedPrompt;
import org.dromara.databus.connector.Connection;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 输入预算守卫单测：超限报错需含估算值、预算值与占用最大的 3 个变量。
 *
 * @author databus
 */
@Tag("dev")
class InputBudgetGuardTest {

    /**
     * 连接快照固定上下文窗口 128K；预算 = 128000 - 输出 - 512。
     */
    private static final int BUDGET = 128000 - 1024 - 512;

    private final InputBudgetGuard guard = new InputBudgetGuard();

    @Test
    void shouldThrowWhenInputExceedsBudget() {
        LlmModelConfig config = config();
        ChatRequest request = ChatRequest.builder()
            .message(ChatMessage.of("user", "hi"))
            .maxTokens(1024)
            .build();
        // 600000 个 ASCII 字符 ≈ 150000 token，超过预算 126464
        String longText = "a".repeat(600_000);
        RenderedPrompt rendered = new RenderedPrompt("", longText, List.of(
            new PromptVariable("$.http.body", 600_000),
            new PromptVariable("$.db.rows", 2100),
            new PromptVariable("$.user.name", 120),
            new PromptVariable("$.tiny", 10)
        ), longText.length());

        int expectedEstimate = TokenEstimator.estimateMessages("", longText);
        AiInputTooLargeException error = assertThrows(AiInputTooLargeException.class,
            () -> guard.check(config, request, rendered));

        assertEquals("INPUT_TOO_LARGE", error.getCode());
        assertTrue(error.getMessage().contains("估算 " + expectedEstimate + " token"));
        assertTrue(error.getMessage().contains("预算 " + BUDGET + " token"));
        assertTrue(error.getMessage().contains("上下文 128000 - 输出 1024 - 安全余量 512"));
        assertTrue(error.getMessage().contains("$.http.body(600000 字符)"));
        assertTrue(error.getMessage().contains("$.db.rows(2100 字符)"));
        assertTrue(error.getMessage().contains("$.user.name(120 字符)"));
        // 只展示占用最大的 3 个
        assertFalse(error.getMessage().contains("$.tiny"));
    }

    /**
     * 阶段6 回归：40 万字符的上游结果必须在发请求前被预算守卫拦下，并点名超限变量。
     * 守卫是纯本地估算（不触网），check() 通过即代表尚未向供应商发请求。
     */
    @Test
    void shouldRejectLargeUpstreamBeforeRequest() {
        LlmModelConfig config = config();
        ChatRequest request = ChatRequest.builder()
            .message(ChatMessage.of("user", "hi"))
            .maxTokens(1024)
            .build();
        String hugeText = "x".repeat(600_000);
        RenderedPrompt rendered = new RenderedPrompt("", hugeText, List.of(
            new PromptVariable("$.http.body", 600_000),
            new PromptVariable("$.user.name", 6)
        ), hugeText.length());

        AiInputTooLargeException error = assertThrows(AiInputTooLargeException.class,
            () -> guard.check(config, request, rendered));

        assertEquals("INPUT_TOO_LARGE", error.getCode());
        assertTrue(error.getMessage().contains("$.http.body(600000 字符)"),
            "超限变量必须点名，实际：" + error.getMessage());
        assertTrue(error.getMessage().contains("预算 " + BUDGET + " token"));
    }

    @Test
    void shouldPassWhenWithinBudget() {
        LlmModelConfig config = config();
        RenderedPrompt rendered = new RenderedPrompt("system", "hello", List.of(), 11);

        assertDoesNotThrow(() -> guard.check(config,
            ChatRequest.builder().maxTokens(1024).build(), rendered));
    }

    private LlmModelConfig config() {
        Connection connection = new Connection();
        connection.setId("llm-test");
        connection.setName("测试连接");
        connection.setConnectorType("llm");
        connection.setConfig(Map.of(
            "protocol", "openai",
            "baseUrl", "http://127.0.0.1:1",
            "model", "test"
        ));
        return LlmModelConfig.from(connection);
    }
}