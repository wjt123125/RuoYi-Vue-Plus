package org.dromara.databus.ai.llm;

import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.util.JsonCodec;

/**
 * Ollama 原生协议客户端。
 * <p>
 * 请求 {@code {baseUrl}/api/chat}，Ollama 无鉴权头；结构化输出通过 {@code format} 字段：
 * <ul>
 *     <li>{@link ResponseFormat#JSON_OBJECT} → 字符串 {@code "json"}；</li>
 *     <li>{@link ResponseFormat#JSON_SCHEMA} → 直接传 Schema JSON 对象（Ollama 原生支持）。</li>
 * </ul>
 * 用量字段为 {@code prompt_eval_count / eval_count}，无 total，按两者之和补出（缺一留空）。
 *
 * @author databus
 */
public class OllamaLlmClient implements LlmClient {

    /**
     * Ollama 对话接口后缀。
     */
    private static final String CHAT_SUFFIX = "/api/chat";

    @Override
    public ChatResponse chat(LlmModelConfig cfg, ChatRequest req) {
        String url = LlmHttpSupport.endpoint(cfg.baseUrl(), CHAT_SUFFIX);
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
     * 组装请求报文：model / messages / stream=false，按需带 options 与 format。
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

        JSONObject options = new JSONObject();
        if (req.getTemperature() != null) {
            options.set("temperature", req.getTemperature());
        }
        if (req.getMaxTokens() != null) {
            // Ollama 的输出上限参数名为 num_predict
            options.set("num_predict", req.getMaxTokens());
        }
        if (cfg.topP() != null) {
            options.set("top_p", cfg.topP());
        }
        if (cfg.topK() != null) {
            options.set("top_k", cfg.topK());
        }
        if (cfg.presencePenalty() != null) {
            options.set("presence_penalty", cfg.presencePenalty());
        }
        if (cfg.frequencyPenalty() != null) {
            options.set("frequency_penalty", cfg.frequencyPenalty());
        }
        if (cfg.stopSequences() != null && !cfg.stopSequences().isEmpty()) {
            options.set("stop", cfg.stopSequences());
        }
        if (!options.isEmpty()) {
            body.set("options", options);
        }

        ResponseFormat format = req.getResponseFormat() == null ? ResponseFormat.TEXT : req.getResponseFormat();
        if (format == ResponseFormat.JSON_OBJECT) {
            body.set("format", "json");
        } else if (format == ResponseFormat.JSON_SCHEMA) {
            body.set("format", parseSchema(req.getJsonSchema()));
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
     * 解析响应：message.content / done_reason / prompt_eval_count / eval_count。
     */
    private ChatResponse parse(String raw, long latencyMs) {
        try {
            JSONObject json = JSONUtil.parseObj(raw);
            JSONObject message = json.getJSONObject("message");
            String content = message == null ? null : message.getStr("content");
            if (content == null) {
                throw new LlmException("响应缺少 message.content", "BAD_RESPONSE", 200, false, null, latencyMs);
            }
            String finishReason = json.getStr("done_reason");
            Integer promptTokens = json.getInt("prompt_eval_count");
            Integer completionTokens = json.getInt("eval_count");
            Integer totalTokens = promptTokens != null && completionTokens != null
                ? promptTokens + completionTokens
                : null;
            return new ChatResponse(content, finishReason, promptTokens, completionTokens, totalTokens, latencyMs);
        } catch (LlmException e) {
            throw e;
        } catch (Exception e) {
            throw new LlmException("响应解析失败: " + LlmHttpSupport.sanitize(e.getMessage(), null),
                "BAD_RESPONSE", 200, false, null, latencyMs, e);
        }
    }
}