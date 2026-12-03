package org.dromara.databus.ai.llm;

import org.dromara.databus.connector.Connection;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;


import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 重试执行器单测：可重试错误重试、不可重试错误直接抛、每次尝试都回调。
 *
 * @author databus
 */
@Tag("dev")
class LlmRetryExecutorTest {

    private final LlmRetryExecutor executor = new LlmRetryExecutor();

    @Test
    void shouldRetryOn429ThenSucceed() {
        AtomicInteger calls = new AtomicInteger();
        LlmClient client = (cfg, req) -> {
            if (calls.incrementAndGet() == 1) {
                throw new LlmException("限流", "HTTP_429", 429, true, null, 5L);
            }
            return new ChatResponse("ok", "stop", 1, 1, 2, 6L);
        };
        List<Integer> attempts = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        ChatResponse response = executor.execute(client, config(), ChatRequest.builder().build(),
            (attemptNo, success, error) -> {
                attempts.add(attemptNo);
                errors.add(error == null ? null : error.getErrorCode());
            });

        assertEquals("ok", response.getContent());
        assertEquals(2, calls.get());
        assertEquals(List.of(1, 2), attempts);
        assertEquals("HTTP_429", errors.get(0));
        assertEquals(null, errors.get(1));
    }

    @Test
    void shouldNotRetryOn401() {
        AtomicInteger calls = new AtomicInteger();
        LlmClient client = (cfg, req) -> {
            calls.incrementAndGet();
            throw new LlmException("鉴权失败", "HTTP_401", 401, false, null, 3L);
        };
        List<Integer> attempts = new ArrayList<>();

        LlmException error = assertThrows(LlmException.class,
            () -> executor.execute(client, config(), ChatRequest.builder().build(),
                (attemptNo, success, ex) -> attempts.add(attemptNo)));

        assertEquals("HTTP_401", error.getErrorCode());
        assertEquals(1, calls.get());
        assertEquals(List.of(1), attempts);
    }

    @Test
    void shouldNotSwallowBusinessErrorWhenCallbackFails() {
        LlmClient client = (cfg, req) -> {
            throw new LlmException("参数错误", "HTTP_400", 400, false, null, 2L);
        };

        LlmException error = assertThrows(LlmException.class,
            () -> executor.execute(client, config(), ChatRequest.builder().build(),
                (attemptNo, success, ex) -> {
                    throw new IllegalStateException("审计落库失败");
                }));

        assertEquals("HTTP_400", error.getErrorCode());
    }

    private LlmModelConfig config() {
        Connection connection = new Connection();
        connection.setId("llm-test");
        connection.setName("重试测试连接");
        connection.setConnectorType("llm");
        connection.setConfig(Map.of(
            "protocol", "openai",
            "baseUrl", "http://127.0.0.1:1",
            "model", "test"
        ));
        return LlmModelConfig.from(connection);
    }
}