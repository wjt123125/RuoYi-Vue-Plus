package org.dromara.databus.component.config;

import lombok.Data;

import java.util.List;

/**
 * 子链引用组件（chainRef）的节点参数，即画布 CHAIN 节点的 properties.data 加 chainId：
 * <pre>
 * {
 *   "chainId": "子链编码",
 *   "inputs":  [ { "name": "子链入参名", "value": "{{ $.nodes.x.y }} 或字面量" } ],
 *   "outputs": [ { "name": "出参名", "type": "string", "description": "说明" } ]
 * }
 * </pre>
 * inputs 是父链显式映射；outputs 是子链变量清单里 output=true 的快照（只用于父链下游选字段）。
 *
 * @author databus
 */
@Data
public class ChainRefConfig {

    /**
     * 被引用子链编码
     */
    private String chainId;

    /**
     * 父链显式传入子链入参的映射列表
     */
    private List<InputItem> inputs;

    /**
     * 子链声明出参的快照（保存/发布时由后端按子链当前变量清单刷新）
     */
    private List<OutputItem> outputs;

    /**
     * 单条入参映射
     */
    @Data
    public static class InputItem {

        /**
         * 子链变量清单里的 INPUT 变量名
         */
        private String name;

        /**
         * 父链侧取值：字面量或 {{ $.nodes.<节点>.<字段> }} 表达式
         */
        private Object value;
    }

    /**
     * 单条出参声明快照
     */
    @Data
    public static class OutputItem {

        private String name;

        private String type;

        private String description;
    }
}
