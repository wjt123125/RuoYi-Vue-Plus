package org.dromara.databus.component.schema.enums;

/**
 * 配置字段的表达式角色（与 project_memory 字段角色铁律同源）。
 *
 * @author databus
 */
public enum ExprRole {

    /** 普通字面量（缺省），不做表达式求值。 */
    LITERAL,

    /** 要数据：值为常量或 {@code {{ $.nodes.<节点>.<字段> }}} 表达式，渲染 ExprInput/ExprValue。 */
    DATA,

    /**
     * 路径文本：值是 JSONPath，但不做 {@code {{ }}} 求值（这是它与 DATA 的唯一区别），渲染 PathInput。
     * <p>
     * 是「读取定位路径」（如 dataPatch 的 target）还是「结果字段路径」（如 fieldMap 的 to），
     * 由各字段自己的 description 说明，角色本身不表态。
     */
    TARGET
}
