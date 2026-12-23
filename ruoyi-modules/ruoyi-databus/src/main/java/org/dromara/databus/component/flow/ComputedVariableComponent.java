package org.dromara.databus.component.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.databus.component.DatabusNodeComponent;
import org.dromara.databus.component.config.ComputedVariableConfig;
import org.dromara.databus.component.schema.annotation.DatabusCmp;
import org.dromara.databus.component.schema.annotation.DatabusOut;
import org.dromara.databus.component.schema.enums.NodeTypeKind;
import org.dromara.databus.context.DatabusContext;
import org.dromara.databus.expression.ExpressionEngine;

/**
 * 计算变量组件（注册名 {@code computedVariable}）：用 QLExpress 算表达式，产出写自己产出区的 {@code result}。
 * <p>
 * 变量清单里把变量（来源选"计算得出"）绑定到 {@code <本节点标识>.result}，读
 * {@code $.vars.<变量名>} 时由系统解析到本节点产出（声明式绑定）。
 * 组件只算数、不碰变量区。
 *
 * @author databus
 */
@Slf4j
@LiteflowComponent("computedVariable")
@DatabusCmp(
    code = "computedVariable", name = "计算变量", icon = "ph:function", color = "#7c3aed",
    description = "用表达式引擎算一个值（布尔/数字/文本），结果写产出区 result；在变量清单绑定成变量给下游用",
    nodeType = NodeTypeKind.NODE, cfg = ComputedVariableConfig.class, sort = 70,
    outputs = {
        @DatabusOut(name = "result", type = "object", description = "表达式求值结果（类型随表达式：布尔/数字/文本等）")
    }
)
public class ComputedVariableComponent extends DatabusNodeComponent {

    @Override
    public void process() {
        ComputedVariableConfig cfg = this.getCmpData(ComputedVariableConfig.class);
        if (cfg == null || cfg.getExpression() == null || cfg.getExpression().isBlank()) {
            throw new ServiceException("计算变量缺少表达式配置（tag=" + this.getTag() + "）");
        }
        DatabusContext ctx = this.getDatabusContext();
        Object result = resolveEngine().evaluate(cfg.getExpression().trim(), ctx);
        output("result", result);
        resultSummary("计算结果已产出");
        log.info("[databus] computedVariable tag={}, result={}", this.getTag(), result);
    }

    /**
     * 取 Spring 容器里的表达式引擎单例（避免每次执行重复创建编译缓存）；无 Spring 环境兜底自建。
     */
    private static ExpressionEngine resolveEngine() {
        try {
            return SpringUtils.getBean(ExpressionEngine.class);
        } catch (Exception e) {
            return new ExpressionEngine();
        }
    }
}
