package org.dromara.databus.ai.llm;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONObject;
import org.dromara.common.core.exception.ServiceException;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * LLM 客户端共用的 HTTP 与错误映射支持（包内工具，不暴露给业务层）。
 * <p>
 * OpenAI 兼容与 Ollama 原生只在「报文结构」和「响应字段」上不同，HTTP 超时、
 * 非 2xx 错误码、超时/网络异常归类、消息脱敏截断的口径完全一致，统一收敛到这里，
 * 避免两个客户端各写一套后判定不一致。
 * <p>
 * 脱敏红线：异常消息里抹掉 apiKey 原文，响应体最多保留 300 字符；不打印 Prompt 正文。
 *
 * @author databus
 */
final class LlmHttpSupport {

    /**
     * 连接超时固定 5 秒：建连失败与读取超时是两类问题，建连不应跟随模型的长读取超时。
     */
    private static final int CONNECT_TIMEOUT_MILLIS = 5000;

    /**
     * 模型未配置读取超时时的兜底秒数。
     */
    private static final int DEFAULT_TIMEOUT_SECONDS = 60;

    /**
     * 异常消息里响应体最多保留的字符数。
     */
    private static final int MAX_MESSAGE_CHARS = 300;

    private LlmHttpSupport() {
    }

    /**
     * 拼接请求地址：去掉 baseUrl 末尾斜杠；若已以目标后缀结尾则不重复拼接。
     *
     * @param baseUrl 服务地址
     * @param suffix  接口后缀，如 {@code /chat/completions}
     */
    static String endpoint(String baseUrl, String suffix) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new ServiceException("AI 模型服务地址为空");
        }
        String trimmed = baseUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.endsWith(suffix) ? trimmed : trimmed + suffix;
    }

    /**
     * 读取超时秒数：请求级优先，未指定时兜底 60 秒。
     */
    static int readTimeoutSeconds(ChatRequest req) {
        Integer seconds = req.getTimeoutSeconds();
        if (seconds == null || seconds <= 0) {
            return DEFAULT_TIMEOUT_SECONDS;
        }
        return seconds;
    }

    /**
     * 把连接上配置的额外请求字段透传进报文：已存在的键不覆盖，避免覆盖平台生成的核心字段。
     */
    static void mergeExtraBody(JSONObject body, LlmModelConfig cfg) {
        if (cfg == null || cfg.extraBody() == null || cfg.extraBody().isEmpty()) {
            return;
        }
        cfg.extraBody().forEach((key, value) -> {
            if (key != null && !key.isBlank() && !body.containsKey(key)) {
                body.set(key, value);
            }
        });
    }

    /**
     * 发送 JSON POST：连接超时固定 5 秒，读取超时按秒换算；apiKey 非空才带 Bearer 头。
     * <p>只发一次，不做任何重试。
     */
    static HttpResponse postJson(String url, String jsonBody, String apiKey,
                                 Map<String, String> extraHeaders, int readTimeoutSeconds) {
        long readMillis = Math.min(Integer.MAX_VALUE, readTimeoutSeconds * 1000L);
        HttpRequest request = HttpRequest.post(url)
            .header("Content-Type", "application/json")
            .body(jsonBody)
            // timeout 会同时覆盖连接与读取超时，随后把连接超时改回固定 5 秒
            .timeout((int) readMillis)
            .setConnectionTimeout(CONNECT_TIMEOUT_MILLIS);
        if (apiKey != null && !apiKey.isBlank()) {
            request.header("Authorization", "Bearer " + apiKey);
        }
        if (extraHeaders != null) {
            extraHeaders.forEach(request::header);
        }
        return request.execute();
    }

    /**
     * 非 2xx 响应折算为 {@link LlmException}。
     *
     * @param status          HTTP 状态码
     * @param body            响应体（用于识别 response_format 不支持与生成片段）
     * @param retryAfterValue Retry-After 头原值，可为空
     * @param apiKey          apiKey 原文（仅用于脱敏替换）
     * @param latencyMs       本次尝试耗时
     */
    static LlmException httpError(int status, String body, String retryAfterValue,
                                  String apiKey, long latencyMs) {
        String snippet = snippet(body, apiKey);
        String suffix = snippet.isEmpty() ? "" : "：" + snippet;
        if (status == 401) {
            return new LlmException("调用鉴权失败（HTTP 401），请检查 API Key" + suffix,
                "HTTP_401", status, false, null, latencyMs);
        }
        if (status == 403) {
            return new LlmException("调用无权限（HTTP 403），请检查账号或模型权限" + suffix,
                "HTTP_403", status, false, null, latencyMs);
        }
        if (status == 400) {
            if (body != null && body.contains("response_format")) {
                return new LlmException("模型不支持所请求的 response_format（HTTP 400）" + suffix,
                    "RESPONSE_FORMAT_UNSUPPORTED", status, false, null, latencyMs);
            }
            return new LlmException("调用参数错误（HTTP 400）" + suffix,
                "HTTP_400", status, false, null, latencyMs);
        }
        if (status == 429) {
            return new LlmException("调用被限流（HTTP 429）" + suffix,
                "HTTP_429", status, true, parseRetryAfterSeconds(retryAfterValue), latencyMs);
        }
        if (status >= 500) {
            return new LlmException("模型服务异常（HTTP " + status + "）" + suffix,
                "HTTP_5XX", status, true, parseRetryAfterSeconds(retryAfterValue), latencyMs);
        }
        // 其余状态（如 404 地址错误）：按不可重试的请求错误处理
        return new LlmException("调用失败（HTTP " + status + "）" + suffix,
            "HTTP_400", status, false, null, latencyMs);
    }

    /**
     * 网络层异常折算：超时归 TIMEOUT，其余归 NETWORK_ERROR，二者均可重试。
     */
    static LlmException networkError(Throwable cause, String apiKey, long latencyMs) {
        String message = sanitize(cause == null ? null : cause.getMessage(), apiKey);
        if (isTimeout(cause)) {
            return new LlmException("调用超时" + (message.isEmpty() ? "" : "：" + message),
                "TIMEOUT", null, true, null, latencyMs, cause);
        }
        String detail = message.isEmpty() && cause != null ? cause.getClass().getSimpleName() : message;
        return new LlmException("网络异常" + (detail.isEmpty() ? "" : "：" + detail),
            "NETWORK_ERROR", null, true, null, latencyMs, cause);
    }

    /**
     * 响应体片段：抹掉 apiKey、压缩空白并截断 300 字符。
     */
    static String snippet(String text, String apiKey) {
        String safe = sanitize(text, apiKey);
        return safe.length() > MAX_MESSAGE_CHARS ? safe.substring(0, MAX_MESSAGE_CHARS) + "..." : safe;
    }

    /**
     * 消息脱敏：抹掉 apiKey 原文。
     */
    static String sanitize(String text, String apiKey) {
        if (text == null) {
            return "";
        }
        String safe = text;
        if (apiKey != null && !apiKey.isBlank()) {
            safe = safe.replace(apiKey, "***");
        }
        return safe;
    }

    /**
     * 解析 Retry-After：支持秒数与 HTTP-date；解析失败返回 null（调用方按自身退避执行）。
     */
    private static Long parseRetryAfterSeconds(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        try {
            long seconds = Long.parseLong(trimmed);
            return Math.max(0L, seconds);
        } catch (NumberFormatException ignored) {
            // 非数字，继续按 HTTP-date 解析
        }
        try {
            ZonedDateTime retryAt = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME);
            long diff = Duration.between(ZonedDateTime.now(retryAt.getZone()), retryAt).getSeconds();
            return Math.max(0L, diff);
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * 判断异常链中是否存在超时特征。
     */
    private static boolean isTimeout(Throwable cause) {
        Throwable current = cause;
        int guard = 0;
        while (current != null && guard++ < 10) {
            if (current instanceof SocketTimeoutException) {
                return true;
            }
            String name = current.getClass().getSimpleName().toLowerCase(Locale.ROOT);
            String message = current.getMessage() == null ? "" : current.getMessage().toLowerCase(Locale.ROOT);
            if (name.contains("timeout") || message.contains("timeout") || message.contains("timed out")
                || message.contains("超时")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}