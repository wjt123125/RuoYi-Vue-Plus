package org.dromara.databus.component.schema.annotation;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 组件产出字段声明（嵌套在 {@link DatabusCmp#outputs()} 里，描述节点会往产出区写什么字段）。
 * <p>
 * 类型只有五种：{@code string / number / boolean / object / array}。
 * 前端、静态校验、AI 填参读同一份声明。
 *
 * @author databus
 */
@Target({})
@Retention(RetentionPolicy.RUNTIME)
public @interface DatabusOut {

    /**
     * 产出字段名（相对于本节点的产出区，即 {@code $.nodes.<节点标识>.<字段>} 的字段段）。
     */
    String name();

    /**
     * 产出类型：string / number / boolean / object / array，缺省 string。
     */
    String type() default "string";

    /**
     * 说明文案。
     */
    String description() default "";
}
