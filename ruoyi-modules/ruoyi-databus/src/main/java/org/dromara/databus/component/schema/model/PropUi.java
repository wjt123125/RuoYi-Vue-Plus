package org.dromara.databus.component.schema.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 字段展示补充约定（schema JSON 契约 §5.1 字段对象的可选 ui 块）。
 * <p>
 * 只承载「控件选型」与「布局」两类元信息，不参与取值与校验：
 * <ul>
 *   <li>{@code widgetKey}：{@link org.dromara.databus.component.schema.enums.WidgetKind#CUSTOM} 字段
 *       在前端控件注册表里的键（如 {@code promptEditor} / {@code schemaBuilder}）；
 *       未注册时前端降级为文本输入，不白屏。</li>
 *   <li>{@code group}：表单分组名；前端把连续同组字段收进一个分组块。</li>
 *   <li>{@code columns}：分组内栅格列数；空表示由前端面板取默认列数（当前为 2 列）。</li>
 * </ul>
 * 三项全空时反射器不产出该块（NON_NULL 不落 JSON）。
 *
 * @param widgetKey 自定义控件注册键
 * @param group     表单分组名
 * @param columns   分组内栅格列数
 * @author databus
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PropUi(String widgetKey, String group, Integer columns) {

    public PropUi {
        widgetKey = emptyToNull(widgetKey);
        group = emptyToNull(group);
        columns = columns == null || columns <= 0 ? null : columns;
    }

    /** 是否无任何有效约定（反射器据此不输出 ui 块）。 */
    public boolean isEmpty() {
        return widgetKey == null && group == null && columns == null;
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}