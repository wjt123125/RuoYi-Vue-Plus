package org.dromara.databus.component.schema.model;


import java.util.List;

/**
 * 物料 /options schema 体（schema JSON 契约 §5.1：fields 嵌在 schema 对象下）。
 *
 * @param fields  配置字段 schema（要填的）
 * @param outputs 产出字段声明（会给出的；空值归一为空列表）
 * @author databus
 */
public record ComponentSchemaBody(List<PropSchema> fields, List<OutSchema> outputs) {

    public ComponentSchemaBody {
        fields = fields == null ? List.of() : List.copyOf(fields);
        outputs = outputs == null ? List.of() : List.copyOf(outputs);
    }
}
