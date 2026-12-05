package org.dromara.databus.ai.llm;

import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.util.JsonCodec;

/**
 * OpenAI 兼容协议客户端。
 * <p>
 * 请求 {@code {baseUrl}/chat/completions}，报文与主流兼容网关（OpenAI / 通义 / DeepSeek /
 * vLLM 等）一致：model + messages + stream=false，可选 temperature / max_tokens /
 * top_p / presence_penalty / frequency_penalty / stop / response_format，连接上的
 * extraBody 透传到报文但不会覆盖上述字段。只发一次 HTTP，重试由 {@link LlmRetryExecutor} 负责。
 *
 * @author databus
 */
public class OpenAiCompatLlmClient implements LlmClient {

    /**
     * OpenAI 兼容对话接口后缀。
     */
    private static final String CHAT_SUFFIX = "/chat/completions";

    @Override
    public ChatResponse chat(LlmModelConfig cfg, ChatRequest req) {
        String url = LlmHttpSupport.endpoint(cfg.baseUrl(), CHAT_SUFFIX);
        // 报文在 try 外构建：Schema 非法属于配置错误，不能被误判成网络异常
        String body = buildBody(cfg, req);
        long begin = System.currentTimeMillis();
        HttpResponse response;
        try {
            response = LlmHttpSupport.postJson(url, body, cfg.apiKey(), req.getExtraHeaders(),
                LlmHttpSupport.readTimeoutSeconds(req));
        } catch (RuntimeException e) {
            throw LlmHttpSupport.networkError(e, cfg.apiKey(), System.currentTimeMillis() - begin);
        }
        long latencyMs = System.currentTimeMillis() - begin;
        if (!response.isOk()) {
            throw LlmHttpSupport.httpError(response.getStatus(), response.body(),
                response.header("Retry-After"), cfg.apiKey(), latencyMs);
        }
        return parse(response.body(), latencyMs);
    }

    /**
     * 组装请求报文。
     */
    private String buildBody(LlmModelConfig cfg, ChatRequest req) {
        JSONObject body = new JSONObject();
        body.set("model", cfg.model());
        JSONArray messages = new JSONArray();
        if (req.getMessages() != null) {
            for (ChatMessage message : req.getMessages()) {
                messages.add(new JSONObject()
                    .set("role", message.role())
                    .set("content", message.content()));
            }
        }
        body.set("messages", messages);
        body.set("stream", false);
        if (req.getTemperature() != null) {
            body.set("temperature", req.getTemperature());
        }
        if (req.getMaxTokens() != null) {
            body.set("max_tokens", req.getMaxTokens());
        }
        if (cfg.topP() != null) {
            body.set("top_p", cfg.topP());
        }
        if (cfg.presencePenalty() != null) {
            body.set("presence_penalty", cfg.presencePenalty());
        }
        if (cfg.frequencyPenalty() != null) {
            body.set("frequency_penalty", cfg.frequencyPenalty());
        }
        if (cfg.stopSequences() != null && !cfg.stopSequences().isEmpty()) {
            body.set("stop", cfg.stopSequences());
        }
        ResponseFormat format = req.getResponseFormat() == null ? ResponseFormat.TEXT : req.getResponseFormat();
        if (format == ResponseFormat.JSON_OBJECT) {
            body.set("response_format", new JSONObject().set("type", "json_object"));
        } else if (format == ResponseFormat.JSON_SCHEMA) {
            body.set("response_format", new JSONObject()
                .set("type", "json_schema")
                .set("json_schema", new JSONObject()
                    .set("name", "output")
                    .set("strict", true)
                    .set("schema", parseSchema(req.getJsonSchema()))));
        }
        LlmHttpSupport.mergeExtraBody(body, cfg);
        return body.toString();
    }

    /**
     * JSON_SCHEMA 模式下解析 Schema 字符串为 JSON 对象。
     */
    private Object parseSchema(String jsonSchema) {
        if (jsonSchema == null || jsonSchema.isBlank()) {
            throw new ServiceException("JSON_SCHEMA 响应格式必须提供 jsonSchema");
        }
        try {
            return JsonCodec.parseStrict(jsonSchema);
        } catch (RuntimeException e) {
            throw new ServiceException("jsonSchema 不是合法 JSON: " + e.getMessage(), e);
        }
    }

    /**
     * 解析 2xx 响应：取 choices[0].message.content 与 usage。
     */
    private ChatResponse parse(String raw, long latencyMs) {
        try {
            JSONObject json = JSONUtil.parseObj(raw);
            JSONArray choices = json.getJSONArray("choices");
            if (choices == null || choices.isEmpty()) {
                throw badResponse("响应缺少 choices", latencyMs);
            }
            JSONObject choice = choices.getJSONObject(0);
            String content = choice == null ? null : choice.getByPath("message.content", String.class);
            if (content == null) {
                throw badResponse("响应缺少 choices[0].message.content", latencyMs);
            }
            String finishReason = choice.getStr("finish_reason");
            JSONObject usage = json.getJSONObject("usage");
            Integer promptTokens = usage == null ? null : usage.getInt("prompt_tokens");
            Integer completionTokens = usage == null ? null : usage.getInt("completion_tokens");
            Integer totalTokens = usage == null ? null : usage.getInt("total_tokens");
            return new ChatResponse(content, finishReason, promptTokens, completionTokens, totalTokens, latencyMs);
        } catch (LlmException e) {
            throw e;
        } catch (Exception e) {
            throw new LlmException("响应解析失败: " + LlmHttpSupport.sanitize(e.getMessage(), null),
                "BAD_RESPONSE", 200, false, null, latencyMs, e);
        }
    }

    private LlmException badResponse(String message, long latencyMs) {
        return new LlmException(message, "BAD_RESPONSE", 200, false, null, latencyMs);
    }
}