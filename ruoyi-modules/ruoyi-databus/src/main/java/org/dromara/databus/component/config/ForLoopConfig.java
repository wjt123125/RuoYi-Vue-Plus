package org.dromara.databus.component.config;

import lombok.Data;
import org.dromara.databus.component.schema.annotation.DatabusProp;
import org.dromara.databus.component.schema.enums.ExprRole;
import org.dromara.databus.component.schema.enums.WidgetKind;

/**
 * 计数循环组件（forLoop）的节点参数。
 * <pre>
 * { "count": 3 }
 * { "count": "{{ $.vars.total }}" }
 * </pre>
 *
 * @author databus
 */
@Data
public class ForLoopConfig {

    /**
     * 循环次数。两种写法：
     * <ul>
     *     <li>数字常量（如 {@code 3}，JSON number）；</li>
     *     <li>字符串纯数字（如 {@code "3"}）；</li>
     *     <li>表达式（如 {@code "{{ $.vars.total }}"}），resolve 求值取数字，
     *     表达式中可用外层循环产出（嵌套场景，如 {@code "{{ $.nodes.groups.index }}"）。</li>
     * </ul>
     * 0 表示循环体零次执行；不允许负数。
     */
    @DatabusProp(
        label = "循环次数", required = true, widget = WidgetKind.JSON, exprRole = ExprRole.DATA, order = 1,
        placeholder = "3 或 {{ $.nodes.<节点>.<字段> }}",
        description = "整数常量（JSON 高级模式写数字）或 {{ $.nodes.<节点>.<字段> }} 表达式；0 表示循环体零次执行，不允许负数"
    )
    private Object count;
}
