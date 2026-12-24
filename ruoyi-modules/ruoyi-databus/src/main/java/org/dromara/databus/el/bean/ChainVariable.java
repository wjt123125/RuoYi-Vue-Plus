package org.dromara.databus.el.bean;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 链路变量清单条目（变量区 {@code $.vars.<变量名>}）。
 * <p>
 * 三种来源：
 * <ul>
 *     <li>{@link #SOURCE_INPUT}：链路入参，调用方传入，界面声明名字 / 类型 / 是否必填}</li>
 *     <li>{@link #SOURCE_BIND}：绑定节点产出，声明式映射，读 {@code $.vars.<名>} 时解析到
 *     {@code $.nodes.<nodeId>.<field>}（不占 EL 位置）</li>
 *     <li>{@link #SOURCE_COMPUTED}：计算变量组件求值结果，同样绑定到该组件的产出字段</li>
 * </ul>
 * 变量清单是纯声明，系统按清单解析，组件碰不到 {@code $.vars} 区。
 *
 * @author databus
 */
@Data
public class ChainVariable implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 链路入参来源 */
    public static final String SOURCE_INPUT = "INPUT";

    /** 绑定节点产出 */
    public static final String SOURCE_BIND = "BIND";

    /** 计算变量组件产出 */
    public static final String SOURCE_COMPUTED = "COMPUTED";

    /**
     * 变量名（{@code $.vars.<变量名>} 的变量名；不可重复）
     */
    private String name;

    /**
     * 类型（string / number / boolean / object / array 五选一）
     */
    private String type;

    /**
     * 来源：INPUT / BIND / COMPUTED
     */
    private String source;

    /**
     * 是否必填（仅 INPUT 来源有意义：执行前取不到 / 空字符串 / 空集合即拦截）
     */
    private Boolean required;

    /**
     * 默认值（仅 INPUT 来源；试运行预填，真实执行不注入）
     */
    private Object defaultValue;

    /**
     * 来源节点标识（BIND / COMPUTED；对应 {@code $.nodes.<nodeId>.<field>}）
     */
    private String nodeId;

    /**
     * 来源产出字段名（BIND / COMPUTED；对应 {@code $.nodes.<nodeId>.<field>}）
     */
    private String field;

    /**
     * 说明文案
     */
    private String description;

    /**
     * 是否作为子链出参（仅对被 CHAIN 节点引用的子链有意义）：
     * true 时子链执行完把该变量值回传给父链 {@code $.nodes.<CHAIN 节点标识>.<变量名>}；
     * 未标或 false 的变量与节点产出、{@code $.nodes} 均不出链。
     */
    private Boolean output;

}
