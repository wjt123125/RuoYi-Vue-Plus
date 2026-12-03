package org.dromara.databus.ai.schema;

import java.util.List;

/**
 * 输出不符合 Schema（含「输出不是合法 JSON」）的异常。
 * <p>
 * 与传输异常（{@code LlmException}）分开：本异常表示模型已经正常返回，
 * 只是内容结构不可用；{@link #getErrors()} 保留字段级错误，供节点直接展示。
 *
 * @author databus
 */
public class SchemaValidationException extends RuntimeException {

    /**
     * 字段级错误（可能为空，例如输出为空或解析失败）。
     */
    private final List<String> errors;

    public SchemaValidationException(String message) {
        this(message, List.of());
    }

    public SchemaValidationException(String message, List<String> errors) {
        super(message);
        this.errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public List<String> getErrors() {
        return errors;
    }
}