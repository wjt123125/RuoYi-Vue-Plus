package org.dromara.databus.ai.llm;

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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ollama 原生客户端单测：本地 HttpServer 假服务，不连真实模型。
 *
 * @author databus
 */
@Tag("dev")
class OllamaLlmClientTest {

    private static final String RESPONSE_BODY = """
        {"message":{"role":"assistant","content":"{\\"k\\":1}"},"done_reason":"stop",
         "prompt_eval_count":3,"eval_count":5}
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
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void shouldSendSchemaAsFormatObjectAndParseUsage() {
        LlmModelConfig config = config();
        ChatRequest request = ChatRequest.builder()
            .message(ChatMessage.of("user", "输出 JSON"))
            .maxTokens(128)
            .responseFormat(ResponseFormat.JSON_SCHEMA)
            .jsonSchema("{\"type\":\"object\",\"properties\":{\"answer\":{\"type\":\"string\"}}}")
            .build();

        ChatResponse response = new OllamaLlmClient().chat(config, request);

        assertEquals("/api/chat", requestPath);
        assertNull(requestAuth, "Ollama 无鉴权，不应带 Authorization 头");

        JSONObject body = JSONUtil.parseObj(requestBody);
        assertEquals("qwen2.5", body.getStr("model"));
        assertFalse(body.getBool("stream"));
        JSONObject format = body.getJSONObject("format");
        assertNotNull(format);
        assertEquals("object", format.getStr("type"));
        assertEquals("string",
            format.getJSONObject("properties").getJSONObject("answer").getStr("type"));

        assertEquals("{\"k\":1}", response.getContent());
        assertEquals("stop", response.getFinishReason());
        assertEquals(3, response.getPromptTokens());
        assertEquals(5, response.getCompletionTokens());
        assertEquals(8, response.getTotalTokens());
        assertFalse(response.isUsageMissing());
        assertTrue(response.getLatencyMs() >= 0);
    }

    @Test
    void shouldUseJsonStringForJsonObjectFormat() {
        new OllamaLlmClient().chat(config(), ChatRequest.builder()
            .message(ChatMessage.of("user", "hi"))
            .responseFormat(ResponseFormat.JSON_OBJECT)
            .build());

        JSONObject body = JSONUtil.parseObj(requestBody);
        assertEquals("json", body.getStr("format"));
    }

    private LlmModelConfig config() {
        Connection connection = new Connection();
        connection.setId("llm-local");
        connection.setName("Ollama 本地连接");
        connection.setConnectorType("llm");
        connection.setConfig(Map.of(
            "protocol", "ollama",
            "baseUrl", baseUrl,
            "model", "qwen2.5"
        ));
        return LlmModelConfig.from(connection);
    }
}