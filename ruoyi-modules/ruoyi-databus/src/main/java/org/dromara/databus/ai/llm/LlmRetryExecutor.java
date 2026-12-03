package org.dromara.databus.ai.llm;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/**
 * LLM 调用重试执行器。
 * <p>
 * 最多 3 次尝试（首次 + 2 次重试），仅当 {@link LlmException#isRetryable()} 为 true 才继续；
 * 每次尝试结束（成功或失败）都回调 {@link AttemptCallback}，由调用方落审计——
 * 这是把重试放在客户端之外的原因：每次尝试都能单独记账，不会只看到最终结果。
 * <p>
 * 退避：第 n 次重试等待 {@code min(500 * 2^(n-1), 2000) + random(0..300)} 毫秒；
 * 服务端给了 Retry-After 时取二者较大值，但单次等待不超过 30 秒。
 *
 * @author databus
 */
@Slf4j
@Component
public class LlmRetryExecutor {

    /**
     * 最大尝试次数（含首次）。
     */
    private static final int MAX_ATTEMPTS = 3;

    /**
     * 指数退避基数（毫秒）。
     */
    private static final long BASE_BACKOFF_MILLIS = 500L;

    /**
     * 指数退避上限（毫秒）。
     */
    private static final long MAX_BACKOFF_MILLIS = 2000L;

    /**
     * 随机抖动上限（毫秒，开区间上界）。
     */
    private static final int JITTER_MILLIS = 300;

    /**
     * 单次等待上限（毫秒）。
     */
    private static final long MAX_WAIT_MILLIS = 30_000L;

    /**
     * 执行一次带重试的对话调用。
     *
     * @param client   协议客户端
     * @param cfg      模型配置快照
     * @param req      对话请求
     * @param callback 每次尝试结束后的回调（可为 null）
     * @return 成功响应
     * @throws LlmException 重试耗尽或不可重试时抛最后一次异常
     */
    public ChatResponse execute(LlmClient client, LlmModelConfig cfg, ChatRequest req, AttemptCallback callback) {
        for (int attempt = 1; ; attempt++) {
            try {
                ChatResponse response = client.chat(cfg, req);
                notifyAttempt(callback, attempt, response, null);
                return response;
            } catch (LlmException e) {
                notifyAttempt(callback, attempt, null, e);
                if (!e.isRetryable() || attempt >= MAX_ATTEMPTS) {
                    throw e;
                }
                try {
                    Thread.sleep(backoffMillis(attempt, e.getRetryAfterSeconds()));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /**
     * 计算第 n 次重试的等待毫秒数。
     *
     * @param retryNo           第几次重试（1 基）
     * @param retryAfterSeconds 服务端建议等待秒数，可空
     */
    private long backoffMillis(int retryNo, Long retryAfterSeconds) {
        long exponential = BASE_BACKOFF_MILLIS << Math.min(retryNo - 1, 10);
        long backoff = Math.min(exponential, MAX_BACKOFF_MILLIS)
            + ThreadLocalRandom.current().nextInt(JITTER_MILLIS + 1);
        if (retryAfterSeconds != null) {
            backoff = Math.max(backoff, retryAfterSeconds * 1000L);
        }
        return Math.min(backoff, MAX_WAIT_MILLIS);
    }

    /**
     * 回调通知：回调自身抛异常只记日志，不能吞掉业务异常或打断重试流程。
     */
    private void notifyAttempt(AttemptCallback callback, int attemptNo,
                               ChatResponse response, LlmException error) {
        if (callback == null) {
            return;
        }
        try {
            callback.onAttempt(attemptNo, response, error);
        } catch (RuntimeException e) {
            log.warn("[databus] LLM 尝试回调失败（不影响调用结果）: attempt={} err={}",
                attemptNo, e.getMessage());
        }
    }

    /**
     * 单次尝试结束回调。
     */
    @FunctionalInterface
    public interface AttemptCallback {

        /**
         * @param attemptNo 第几次尝试（1 基）
         * @param response  成功时的响应，失败时为 null
         * @param error     失败时的异常，成功时为 null
         */
        void onAttempt(int attemptNo, ChatResponse response, LlmException error);
    }
}