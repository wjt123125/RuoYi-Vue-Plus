package org.dromara.databus.component.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeForComponent;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.component.config.ForLoopConfig;
import org.dromara.databus.component.schema.annotation.DatabusCmp;
import org.dromara.databus.component.schema.annotation.DatabusOut;
import org.dromara.databus.component.schema.enums.NodeTypeKind;
import org.dromara.databus.context.DatabusContext;

/**
 * 计数循环组件（注册名 {@code forLoop}）。
 * <p>
 * FOR 算子的条件位节点：EL 形态
 * {@code FOR(forLoop.tag("forLoop1").data("{...}")).DO(...)}，
 * {@link #processFor()} 返回循环次数，LiteFlow 从 0 开始逐轮执行 DO 表达式；
 * 每轮当前轮序号写本节点产出的 {@code index} 字段，循环体内用
 * {@code $.nodes.<循环节点标识>.index} 读取。
 *
 * @author databus
 */
@Slf4j
@LiteflowComponent("forLoop")
@DatabusCmp(
    code = "forLoop", name = "计数循环组件", icon = "ph:number-circle-one", color = "#67c23a",
    description = "FOR 算子条件位：count 填循环次数（整数或 {{ $.nodes.<节点>.<字段> }} 表达式），体内用 {{ $.nodes.循环标识.index }} 引用当前轮下标",
    nodeType = NodeTypeKind.FOR, cfg = ForLoopConfig.class, sort = 40,
    outputs = {
        @DatabusOut(name = "index", type = "number", description = "当前轮序号（从 0 开始）"),
        @DatabusOut(name = "item", type = "object", description = "当前遍历到的元素（计数循环无元素，取值为空）")
    }
)
public class ForLoopComponent extends NodeForComponent {

    @Override
    public int processFor() {
        ForLoopConfig cfg = this.getCmpData(ForLoopConfig.class);
        if (cfg == null || cfg.getCount() == null) {
            throw new ServiceException("计数循环缺少 count 配置（tag=" + this.getTag() + "）");
        }
        DatabusContext ctx = this.getContextBean(DatabusContext.class);
        // 先登记本层循环节点标识：超深校验在此抛错，早于循环体执行
        LoopSupport.registerLoopTag(this, ctx);

        int count = resolveCount(cfg.getCount(), ctx);
        if (count < 0) {
            throw new ServiceException("计数循环次数不能为负数: " + count);
        }
        ctx.reportStepSummary("共 " + count + " 次");
        return count;
    }

    /**
     * 解析循环次数：数字常量 / 数字字符串 / {@code {{ $.nodes.<节点>.<字段> }}} 表达式求值（数字）。
     */
    private int resolveCount(Object raw, DatabusContext ctx) {
        if (raw instanceof Number number) {
            return number.intValue();
        }
        if (raw instanceof String str) {
            String trimmed = str.trim();
            if (trimmed.matches("-?\\d+")) {
                return Integer.parseInt(trimmed);
            }
            // 表达式（可引用外层循环产出）走上下文统一解析
            Object value = ctx.resolve(trimmed);
            if (value instanceof Number number) {
                return number.intValue();
            }
            throw new ServiceException("计数循环次数表达式取到的值不是数字: " + trimmed + "，实际=" + value);
        }
        throw new ServiceException("计数循环 count 只支持整数或表达式字符串，实际类型: "
            + raw.getClass().getSimpleName());
    }
}
