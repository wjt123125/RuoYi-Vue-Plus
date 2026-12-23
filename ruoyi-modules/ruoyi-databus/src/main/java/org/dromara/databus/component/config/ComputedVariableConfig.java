package org.dromara.databus.component.config;

import lombok.Data;
import org.dromara.databus.component.schema.annotation.DatabusProp;
import org.dromara.databus.component.schema.enums.WidgetKind;

/**
 * 计算变量组件（computedVariable）的节点参数。
 * <pre>
 * {
 *   "expression": "{{ $.vars.订单金额 }} > 1000"
 * }
 * </pre>
 * 表达式由 QLExpress4 求值，结果写到本节点产出区的 {@code result} 字段；
 * 在变量清单里把某个变量绑定到 {@code 本节点.result} 即可作为计算变量使用。
 *
 * @author databus
 */
@Data
public class ComputedVariableConfig {

    /**
     * 计算表达式：路径片段用 {@code {{ $.vars.xxx }}} / {@code {{ $.nodes.xxx.yyy }}} 写法，
     * 支持比较、逻辑（&& || !）、算术、字符串拼接与白名单函数。
     */
    @DatabusProp(label = "表达式", widget = WidgetKind.TEXTAREA, required = true,
        placeholder = "{{ $.vars.订单金额 }} > 1000",
        description = "支持比较、逻辑（&& || !）、算术、字符串拼接；路径用 {{ $.vars.变量名 }} 写法")
    private String expression;

    /**
     * 计算说明（仅界面展示，不参与求值）。
     */
    @DatabusProp(label = "说明", widget = WidgetKind.TEXT)
    private String remark;
}
