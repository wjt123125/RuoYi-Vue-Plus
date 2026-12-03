package org.dromara.databus.ai.schema;

import java.util.List;

/**
 * JSON Schema 校验结果。
 * <p>
 * {@code errors} 每条形如 {@code items[0].sentiment: 缺少必填字段}，
 * 供组件直接写入错误信息，不打印实例正文。
 *
 * @param valid  是否通过校验
 * @param errors 字段级错误（通过时为空列表）
 * @author databus
 */
public record SchemaValidationResult(boolean valid, List<String> errors) {

    public SchemaValidationResult {
        errors = errors == null ? List.of() : List.copyOf(errors);
    }

    /**
     * 校验通过。
     */
    public static SchemaValidationResult ok() {
        return new SchemaValidationResult(true, List.of());
    }

    /**
     * 校验失败。
     *
     * @param errors 字段级错误
     */
    public static SchemaValidationResult fail(List<String> errors) {
        return new SchemaValidationResult(false, errors);
    }
}