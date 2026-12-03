package org.dromara.databus.ai.llm;

import lombok.Getter;

/**
 * 大模型调用异常。
 * <p>
 * 错误码约定：
 * <ul>
 *     <li>{@code HTTP_401} / {@code HTTP_403}：鉴权失败，不可重试；</li>
 *     <li>{@code HTTP_400}：请求参数错误，不可重试；</li>
 *     <li>{@code RESPONSE_FORMAT_UNSUPPORTED}：模型不支持所请求的 response_format，
 *     不可重试，供上层做能力降级；</li>
 *     <li>{@code HTTP_429}：限流，可重试（带 Retry-After 时优先遵守）；</li>
 *     <li>{@code HTTP_5XX}：服务端错误，可重试；</li>
 *     <li>{@code TIMEOUT} / {@code NETWORK_ERROR}：网络问题，可重试；</li>
 *     <li>{@code BAD_RESPONSE}：HTTP 200 但响应体不可用，不可重试。</li>
 * </ul>
 * 异常消息中不得出现 apiKey 原文与完整响应体（由客户端脱敏截断）。
 *
 * @author databus
 */
@Getter
public class LlmException extends RuntimeException {

    /**
     * 错误码（见类注释）。
     */
    private final String errorCode;

    /**
     * HTTP 状态码；网络异常与响应格式错误时为 null。
     */
    private final Integer httpStatus;

    /**
     * 是否可重试。
     */
    private final boolean retryable;

    /**
     * 服务端建议的重试等待秒数（Retry-After），可空。
     */
    private final Long retryAfterSeconds;

    /**
     * 本次尝试耗时（毫秒）。
     */
    private final long latencyMs;

    public LlmException(String message, String errorCode, Integer httpStatus,
                        boolean retryable, Long retryAfterSeconds, long latencyMs) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
        this.retryable = retryable;
        this.retryAfterSeconds = retryAfterSeconds;
        this.latencyMs = latencyMs;
    }

    public LlmException(String message, String errorCode, Integer httpStatus,
                        boolean retryable, Long retryAfterSeconds, long latencyMs,
                        Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
        this.retryable = retryable;
        this.retryAfterSeconds = retryAfterSeconds;
        this.latencyMs = latencyMs;
    }
}