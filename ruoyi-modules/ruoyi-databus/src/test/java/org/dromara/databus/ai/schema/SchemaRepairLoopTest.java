package org.dromara.databus.ai.schema;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.ai.llm.ChatRequest;
import org.dromara.databus.ai.llm.ChatResponse;
import org.dromara.databus.ai.llm.LlmException;
import org.dromara.databus.ai.llm.LlmModelConfig;
import org.dromara.databus.ai.llm.ResponseFormat;
import org.dromara.databus.connector.Connection;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;


import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 校验修复循环单测：首轮命中、修复成功、修复耗尽、截断不重试、text 模式与传输异常透传。
 *
 * @author databus
 */
@Tag("dev")
class SchemaRepairLoopTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String FIRST_INVALID = "{\"items\":[{\"confidence\":0.5}]}";

    private static final String VALID = "{\"items\":[{\"sentiment\":\"positive\",\"confidence\":0.9}]}";

    private final SchemaRepairLoop loop = new SchemaRepairLoop(new JsonSchemaValidatorService());

    @Test
    void shouldRepairOnceAndSucceed() {
        List<ChatRequest> captured = new ArrayList<>();
        AtomicInteger calls = new AtomicInteger();
        SchemaRepairLoop.RepairInvoker invoker = request -> {
            captured.add(request);
            return calls.incrementAndGet() == 1 ? response(FIRST_INVALID, "stop") : response(VALID, "stop");
        };

        AiOutputResult result = loop.run(jsonRequest(1), invoker);

        assertEquals(1, result.repairAttempts());
        assertEquals(2, calls.get());
        JsonNode value = (JsonNode) result.value();
        assertEquals(0.9, value.get("items").get(0).get("confidence").asDouble(), 0.0001);

        // 第二轮在原 system/user 后追加 assistant（上次原始输出）与 user（字段错误 + Schema）
        List<org.dromara.databus.ai.llm.ChatMessage> messages = captured.get(1).getMessages();
        assertEquals(4, messages.size());
        assertEquals("assistant", messages.get(2).role());
        assertEquals(FIRST_INVALID, messages.get(2).content());
        assertEquals("user", messages.get(3).role());
        String repairPrompt = messages.get(3).content();
        assertTrue(repairPrompt.contains("items[0].sentiment"), repairPrompt);
        assertTrue(repairPrompt.contains("缺少必填字段"), repairPrompt);
        assertTrue(repairPrompt.contains("只输出修正后的完整 JSON"), repairPrompt);
        assertTrue(repairPrompt.contains("不要代码围栏"), repairPrompt);
        assertTrue(repairPrompt.contains("\"sentiment\""), repairPrompt);
    }

    @Test
    void shouldThrowWithAllFieldErrorsWhenRepairExhausted() {
        AtomicInteger calls = new AtomicInteger();
        SchemaRepairLoop.RepairInvoker invoker = request -> {
            calls.incrementAndGet();
            return response("{\"items\":[{\"confidence\":\"high\"}]}", "stop");
        };

        SchemaValidationException error = assertThrows(SchemaValidationException.class,
            () -> loop.run(jsonRequest(1), invoker));

        assertEquals(2, calls.get());
        assertTrue(error.getMessage().startsWith("输出不符合 Schema："), error.getMessage());
        String errors = String.join("\n", error.getErrors());
        assertTrue(errors.contains("items[0].sentiment"), errors);
        assertTrue(errors.contains("缺少必填字段"), errors);
        assertTrue(errors.contains("items[0].confidence"), errors);
        assertTrue(errors.contains("应为 number，实际 string"), errors);
    }

    @Test
    void shouldNotRepairWhenTruncated() {
        AtomicInteger calls = new AtomicInteger();
        SchemaRepairLoop.RepairInvoker invoker = request -> {
            calls.incrementAndGet();
            return response("{\"items\":[", "length");
        };

        ServiceException error = assertThrows(ServiceException.class, () -> loop.run(jsonRequest(2), invoker));

        assertEquals(1, calls.get());
        assertTrue(error.getMessage().contains("截断"));
        assertTrue(error.getMessage().contains("maxTokens"));
        assertEquals(OutputNormalizer.ERROR_CODE_FINISH_LENGTH, error.getCode());
    }

    @Test
    void shouldReturnTextDirectlyInTextMode() {
        SchemaRepairLoop.RepairRequest request = new SchemaRepairLoop.RepairRequest(
            config(), null, "你好", null, 2, null, null, null, ResponseFormat.TEXT, true);
        AtomicInteger calls = new AtomicInteger();

        AiOutputResult result = loop.run(request, req -> {
            calls.incrementAndGet();
            assertEquals(1, req.getMessages().size());
            return response("你好呀", "stop");
        });

        assertEquals(Map.of("text", "你好呀"), result.value());
        assertEquals(0, result.repairAttempts());
        assertEquals(1, calls.get());
    }

    @Test
    void shouldPropagateTransportException() {
        SchemaRepairLoop.RepairInvoker invoker = request -> {
            throw new LlmException("限流", "HTTP_429", 429, true, null, 5L);
        };

        LlmException error = assertThrows(LlmException.class, () -> loop.run(jsonRequest(1), invoker));

        assertEquals("HTTP_429", error.getErrorCode());
    }

    private SchemaRepairLoop.RepairRequest jsonRequest(int repairRetries) {
        return new SchemaRepairLoop.RepairRequest(config(), "你是分类器", "请分析文本", schema(),
            repairRetries, 0.2, 512, 30, ResponseFormat.JSON_SCHEMA, false);
    }

    private ChatResponse response(String content, String finishReason) {
        return new ChatResponse(content, finishReason, 10, 5, 15, 20L);
    }

    private JsonNode schema() {
        try {
            return MAPPER.readTree("""
                {"type":"object","additionalProperties":false,"properties":{
                  "items":{"type":"array","items":{"type":"object","additionalProperties":false,
                    "required":["sentiment"],"properties":{
                      "sentiment":{"type":"string"},
                      "confidence":{"type":"number"}
                    }}}
                }}
                """);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private LlmModelConfig config() {
        Connection connection = new Connection();
        connection.setId("llm-test");
        connection.setName("修复测试连接");
        connection.setConnectorType("llm");
        connection.setConfig(Map.of(
            "protocol", "openai",
            "baseUrl", "http://127.0.0.1:1",
            "model", "test"
        ));
        return LlmModelConfig.from(connection);
    }
}