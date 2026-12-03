package org.dromara.databus.ai.llm;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.sun.net.httpserver.HttpServer;
import org.dromara.databus.connector.Connection;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OpenAI 兼容客户端单测：本地 HttpServer 假服务，不连真实模型。
 *
 * @author databus
 */
@Tag("dev")
class OpenAiCompatLlmClientTest {

    private static final String RESPONSE_BODY = """
        {"choices":[{"message":{"role":"assistant","content":"你好，世界"},"finish_reason":"stop"}],
         "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}
        """;

    private static HttpServer server;
    private static String baseUrl;
    private static volatile String requestPath;
    private static volatile String requestAuth;
    private static volatile String requestBody;

    @BeforeAll
    static void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestPath = exchange.getRequestURI().getPath();
            requestAuth = exchange.getRequestHeaders().getFirst("Authorization");
            requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] bytes = RESPONSE_BODY.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void shouldSendRequestBodyAndParseResponse() {
        LlmModelConfig config = config(baseUrl);
        ChatRequest request = ChatRequest.builder()
            .message(ChatMessage.of("user", "你好"))
            .temperature(0.2)
            .maxTokens(64)
            .responseFormat(ResponseFormat.JSON_SCHEMA)
            .jsonSchema("{\"type\":\"object\",\"properties\":{\"answer\":{\"type\":\"string\"}}}")
            .build();

        ChatResponse response = new OpenAiCompatLlmClient().chat(config, request);

        assertEquals("/v1/chat/completions", requestPath);
        assertEquals("Bearer sk-test-123", requestAuth);

        JSONObject body = JSONUtil.parseObj(requestBody);
        assertEquals("gpt-4o-mini", body.getStr("model"));
        assertEquals(64, body.getInt("max_tokens"));
        assertEquals(0.2, body.getDouble("temperature"));
        JSONArray messages = body.getJSONArray("messages");
        assertNotNull(messages);
        assertEquals("user", messages.getJSONObject(0).getStr("role"));
        assertEquals("你好", messages.getJSONObject(0).getStr("content"));
        JSONObject responseFormat = body.getJSONObject("response_format");
        assertEquals("json_schema", responseFormat.getStr("type"));
        assertEquals("output", responseFormat.getJSONObject("json_schema").getStr("name"));
        assertTrue(responseFormat.getJSONObject("json_schema").getBool("strict"));
        assertEquals("string",
            responseFormat.getJSONObject("json_schema").getJSONObject("schema")
                .getJSONObject("properties").getJSONObject("answer").getStr("type"));

        assertEquals("你好，世界", response.getContent());
        assertEquals("stop", response.getFinishReason());
        assertEquals(10, response.getPromptTokens());
        assertEquals(5, response.getCompletionTokens());
        assertEquals(15, response.getTotalTokens());
        assertFalse(response.isUsageMissing());
        assertTrue(response.getLatencyMs() >= 0);
    }

    private LlmModelConfig config(String url) {
        Connection connection = new Connection();
        connection.setId("llm-openai");
        connection.setName("OpenAI 兼容测试连接");
        connection.setConnectorType("llm");
        connection.setConfig(Map.of(
            "protocol", "openai",
            "baseUrl", url,
            "apiKey", "sk-test-123",
            "model", "gpt-4o-mini"
        ));
        return LlmModelConfig.from(connection);
    }
}