package org.dromara.databus.component.schema.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Set;

/**
 * 组件产出字段声明（schema 契约内的 outputs 项，与 {@link org.dromara.databus.component.schema.annotation.DatabusOut} 同构）。
 * <p>
 * 类型只允许五种：string / number / boolean / object / array。
 *
 * @param name        产出字段名
 * @param type        产出类型（五选一）
 * @param description 说明文案（空串归一为 null）
 * @author databus
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OutSchema(String name, String type, String description) {

    /**
     * 允许的产出类型集合（封闭集合，改这里要同步改方案文档与前端）。
     */
    public static final Set<String> ALLOWED_TYPES = Set.of("string", "number", "boolean", "object", "array");

    public OutSchema {
        if (description != null && description.isBlank()) {
            description = null;
        }
    }
}
