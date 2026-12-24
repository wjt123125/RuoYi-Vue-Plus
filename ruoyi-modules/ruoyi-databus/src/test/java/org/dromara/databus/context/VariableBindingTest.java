package org.dromara.databus.context;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.el.bean.ChainVariable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 声明式变量绑定单测：读 {@code $.vars.<变量名>} 时解析到来源节点产出；
 * 来源节点未执行时快速失败并写明「来源节点未执行」；计算变量绑定与括号名字同样生效。
 *
 * @author databus
 */
@Tag("dev")
@DisplayName("变量清单：声明式绑定读时解析")
class VariableBindingTest {

    private static ChainVariable bind(String name, String nodeId, String field) {
        ChainVariable v = new ChainVariable();
        v.setName(name);
        v.setType("number");
        v.setSource(ChainVariable.SOURCE_BIND);
        v.setNodeId(nodeId);
        v.setField(field);
        return v;
    }

    private static ChainVariable input(String name, boolean required) {
        ChainVariable v = new ChainVariable();
        v.setName(name);
        v.setType("string");
        v.setSource(ChainVariable.SOURCE_INPUT);
        v.setRequired(required);
        return v;
    }

    @Test
    void seedInputVariablesShouldWriteVarsAndReadByName() {
        DatabusContext child = DatabusContext.empty();
        child.seedInputVariables(Map.of("订单号", "A1001", "金额", 3800));
        assertTrue(child.hasVariable("订单号"));
        assertEquals("A1001", child.readVariable("订单号"));
        assertEquals(3800, child.readVariable("金额"));
        assertTrue(!child.hasVariable("不存在"));
        assertNull(child.readVariable("不存在"));
    }

    @Test
    void outputVariableShouldBeReadableAfterBind() {
        DatabusContext child = DatabusContext.empty();
        child.output("计算", "result", 42);
        ChainVariable out = bind("结果", "计算", "result");
        out.setOutput(true);
        child.bindVariables(List.of(out));
        assertTrue(child.hasVariable("结果"));
        assertEquals(42, child.readVariable("结果"));
    }

    @Test
    void boundVariableShouldResolveToNodeOutput() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.write("$.vars.订单号", "A1001");
        ctx.output("查订单", "金额", 3800);
        ctx.bindVariables(List.of(input("订单号", true), bind("订单金额", "查订单", "金额")));

        Integer amount = ctx.read("$.vars.订单金额");
        assertEquals(Integer.valueOf(3800), amount);
        assertEquals("A1001", ctx.read("$.vars.订单号"));
        Long whole = ctx.resolve("{{ $.vars.订单金额 }}") instanceof Number n ? n.longValue() : null;
        assertEquals(3800L, whole);
    }

    @Test
    void boundVariableShouldWorkInEmbeddedTemplateAndExists() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.output("查订单", "金额", 3800);
        ctx.bindVariables(List.of(bind("订单金额", "查订单", "金额")));

        String text = ctx.resolveMixedPath("金额={{ $.vars.订单金额 }} 元");
        assertEquals("金额=3800 元", text);
        assertTrue(ctx.exists("$.vars.订单金额"));
    }

    @Test
    void missingSourceNodeShouldFailWithClearMessage() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.bindVariables(List.of(bind("订单金额", "查订单", "金额")));

        ServiceException readError = assertThrows(ServiceException.class, () -> ctx.read("$.vars.订单金额"));
        assertTrue(readError.getMessage().contains("未执行"), "报错应写明来源节点未执行: " + readError.getMessage());
        assertTrue(readError.getMessage().contains("查订单"), "报错应指明来源节点: " + readError.getMessage());

        ServiceException resolveError = assertThrows(ServiceException.class,
            () -> ctx.resolve("{{ $.vars.订单金额 }}"));
        assertTrue(resolveError.getMessage().contains("未执行"));

        ServiceException mixedError = assertThrows(ServiceException.class,
            () -> ctx.resolveMixedPath("金额={{ $.vars.订单金额 }}"));
        assertTrue(mixedError.getMessage().contains("未执行"));

        // 探测类读取不抛错，返回 null / false
        assertNull(ctx.readOptional("$.vars.订单金额"));
        assertEquals(false, ctx.exists("$.vars.订单金额"));
    }

    @Test
    void computedVariableShouldBindToComputedComponentOutput() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.output("计算变量1", "result", true);
        ChainVariable v = new ChainVariable();
        v.setName("是否大额");
        v.setType("boolean");
        v.setSource(ChainVariable.SOURCE_COMPUTED);
        v.setNodeId("计算变量1");
        v.setField("result");
        ctx.bindVariables(List.of(v));

        assertEquals(true, ctx.read("$.vars.是否大额"));
    }

    @Test
    void bracketVariableNameShouldBind() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.output("查订单", "金额", 3800);
        ctx.bindVariables(List.of(bind("本月 总额", "查订单", "金额")));

        Integer amount = ctx.read("$.vars['本月 总额']");
        assertEquals(Integer.valueOf(3800), amount);
        assertEquals("x=3800", ctx.resolveMixedPath("x={{ $.vars['本月 总额'] }}"));
    }

    @Test
    void boundVariableShouldSupportSubPathSuffix() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.output("查订单", "收货信息", Map.of("城市", "北京"));
        ctx.bindVariables(List.of(bind("收货信息", "查订单", "收货信息")));

        assertEquals("北京", ctx.read("$.vars.收货信息.城市"));
    }
}
