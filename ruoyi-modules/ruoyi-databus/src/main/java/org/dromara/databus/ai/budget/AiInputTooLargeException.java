package org.dromara.databus.ai.budget;

/**
 * 输入超出上下文预算异常。
 * <p>
 * 只做拦截，不替代模型的真实报错；消息直接面向使用者，需说明估算值、预算值与占用最大的变量。
 *
 * @author databus
 */
public class AiInputTooLargeException extends RuntimeException {

    /**
     * 固定错误码，供上层统一识别。
     */
    public static final String CODE = "INPUT_TOO_LARGE";

    public AiInputTooLargeException(String message) {
        super(message);
    }

    /**
     * 错误码。
     */
    public String getCode() {
        return CODE;
    }
}