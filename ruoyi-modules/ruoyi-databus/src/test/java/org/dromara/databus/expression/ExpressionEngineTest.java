package org.dromara.databus.expression;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.context.DatabusContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 表达式引擎（QLExpress4）单测：路径片段先替换绑定变量再求值、比较/逻辑/算术/拼接、
 * 白名单函数、未知函数拒绝、非法语法与超时快速失败。
 *
 * @author databus
 */
@Tag("dev")
@DisplayName("表达式引擎 QLExpress4")
class ExpressionEngineTest {

    private final ExpressionEngine engine = new ExpressionEngine();

    private DatabusContext sampleContext() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.write("$.vars.订单金额", 3800);
        ctx.write("$.vars.订单号", "A1001");
        ctx.write("$.vars.状态", "PAID");
        ctx.write("$.vars.数量", 2);
        ctx.write("$.vars.单价", 19.5);
        return ctx;
    }

    @Test
    void shouldEvaluateComparisonWithPathSnippets() {
        DatabusContext ctx = sampleContext();
        assertEquals(true, engine.evaluate("{{ $.vars.订单金额 }} > 1000", ctx));
        assertEquals(false, engine.evaluate("{{ $.vars.订单金额 }} < 1000", ctx));
    }

    @Test
    void shouldEvaluateLogicExpression() {
        DatabusContext ctx = sampleContext();
        assertEquals(true,
            engine.evaluate("{{ $.vars.订单金额 }} > 1000 && {{ $.vars.状态 }} == 'PAID'", ctx));
        assertEquals(false,
            engine.evaluate("{{ $.vars.订单金额 }} > 1000 && {{ $.vars.状态 }} == 'CANCELLED'", ctx));
        assertEquals(true,
            engine.evaluate("{{ $.vars.订单金额 }} < 1000 || {{ $.vars.状态 }} == 'PAID'", ctx));
        assertEquals(false, engine.evaluate("!({{ $.vars.订单金额 }} > 1000)", ctx));
    }

    @Test
    void shouldEvaluateArithmeticAndStringConcat() {
        DatabusContext ctx = sampleContext();
        Object sum = engine.evaluate("{{ $.vars.数量 }} * {{ $.vars.单价 }}", ctx);
        assertEquals(0, new java.math.BigDecimal(String.valueOf(sum)).compareTo(new java.math.BigDecimal("39.0")));
        Object text = engine.evaluate("{{ $.vars.订单号 }} + '-OK'", ctx);
        assertEquals("A1001-OK", String.valueOf(text));
    }

    @Test
    void shouldEvaluateWhitelistFunctions() {
        DatabusContext ctx = sampleContext();
        assertEquals(true, engine.evaluate("contains({{ $.vars.状态 }}, 'PA')", ctx));
        assertEquals("ABC", engine.evaluate("upper('abc')", ctx));
        Object max = engine.evaluate("max(3, 5)", ctx);
        assertEquals(0, new java.math.BigDecimal(String.valueOf(max)).compareTo(new java.math.BigDecimal("5")));
        assertEquals("A1001", engine.evaluate("trim(' A1001 ')", ctx));
        assertEquals(5, engine.evaluate("length({{ $.vars.订单号 }})", ctx));
    }

    @Test
    void shouldRejectUnknownFunction() {
        DatabusContext ctx = sampleContext();
        ServiceException error = assertThrows(ServiceException.class,
            () -> engine.evaluate("openConnection({{ $.vars.订单号 }})", ctx));
        assertTrue(error.getMessage().contains("表达式求值失败"));
    }

    @Test
    void shouldRejectBlankOrInvalidExpression() {
        DatabusContext ctx = sampleContext();
        assertThrows(ServiceException.class, () -> engine.evaluate("  ", ctx));
        assertThrows(ServiceException.class, () -> engine.evaluate("1 +", ctx));
    }

    @Test
    void shouldFailFastWhenPathMissing() {
        DatabusContext ctx = sampleContext();
        ServiceException error = assertThrows(ServiceException.class,
            () -> engine.evaluate("{{ $.vars.不存在的变量 }} > 0", ctx));
        assertTrue(error.getMessage().contains("引用求值失败"), error.getMessage());
        assertTrue(error.getMessage().contains("路径不存在"), error.getMessage());
        assertTrue(error.getMessage().contains("$.vars.不存在的变量"), error.getMessage());
    }

    @Test
    void shouldTimeoutInfiniteLoop() {
        DatabusContext ctx = sampleContext();
        long start = System.currentTimeMillis();
        assertThrows(ServiceException.class,
            () -> engine.evaluate("for(i=0;i<100000000;i++){x=x+1;}", ctx, 300L));
        long cost = System.currentTimeMillis() - start;
        assertTrue(cost < 5000, "超时应快速返回，实际耗时 " + cost + "ms");
    }
}
