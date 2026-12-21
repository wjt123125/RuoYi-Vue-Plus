package org.dromara.databus.component.config;

import lombok.Data;
import org.dromara.databus.component.schema.annotation.DatabusProp;
import org.dromara.databus.component.schema.enums.ExprRole;

/**
 * 迭代循环组件（iteratorLoop）的节点参数。
 * <pre>
 * { "source": "{{ $.vars.items }}" }
 * </pre>
 *
 * @author databus
 */
@Data
public class IteratorLoopConfig {

    /**
     * 被迭代数据的表达式（要数据，{@code {{ $.nodes.<节点>.<字段> }}}，resolve 求值）：值必须是数组或集合
     * （{@code List}/{@code Collection}/Java 数组/{@code Iterable}）；值为 null 时按空集合处理
     * （循环体零次执行）。表达式中可用外层循环产出（嵌套场景）。
     */
    @DatabusProp(
        label = "迭代数组表达式", required = true, exprRole = ExprRole.DATA,
        order = 1, placeholder = "{{ $.nodes.<节点>.数组字段 }}",
        description = "求值结果必须是数组/集合；null 按空集合处理（循环体零次执行）"
    )
    private String source;
}
