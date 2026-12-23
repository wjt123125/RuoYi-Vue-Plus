package org.dromara.databus.context;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 根区封闭与写入收口的纯单测（不依赖 Spring）：
 * 空上下文只有 {@code $.nodes} / {@code $.vars} 两个根区；写路径封闭；
 * {@code output(field, value)} 固定写 {@code $.nodes.<节点标识>.<字段>}；执行入参落入 {@code $.vars}。
 *
 * @author databus
 */
@Tag("dev")
@DisplayName("DatabusContext 根区与写入收口")
class DatabusContextRootZoneTest {

    @Test
    void emptyContextShouldOnlyContainNodesAndVars() {
        DatabusContext ctx = DatabusContext.empty();
        Map<String, Object> root = ctx.read("$");
        assertEquals(2, root.size());
        assertTrue(root.containsKey("nodes"));
        assertTrue(root.containsKey("vars"));
    }

    @Test
    void writeShouldRejectPathsOutsideClosedRoots() {
        DatabusContext ctx = DatabusContext.empty();
        assertThrows(ServiceException.class, () -> ctx.write("$.user.name", "alice"));
        assertThrows(ServiceException.class, () -> ctx.write("$.request.orderId", "A1"));
        assertThrows(ServiceException.class, () -> ctx.write("$.response.echo", "x"));
        assertNull(ctx.readOptional("$.user.name"));
    }

    @Test
    void writeShouldAllowNodesAndVarsZones() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.write("$.vars.orderId", "A1001");
        ctx.write("$.nodes.orderQuery.amount", 3800);

        assertEquals("A1001", ctx.read("$.vars.orderId"));
        Integer amount = ctx.read("$.nodes.orderQuery.amount");
        assertEquals(Integer.valueOf(3800), amount);
    }

    @Test
    void outputShouldAlwaysWriteOwnNodeZone() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.output("查订单", "金额", 3800);
        ctx.output("查订单", "状态", "PAID");
        ctx.output("判断", "result", true);

        Integer amount = ctx.read("$.nodes.查订单.金额");
        assertEquals(Integer.valueOf(3800), amount);
        assertEquals("PAID", ctx.read("$.nodes.查订单.状态"));
        assertEquals(true, ctx.read("$.nodes.判断.result"));
    }

    @Test
    void fromObjectShouldPutRequestDataIntoVars() {
        DatabusContext ctx = DatabusContext.fromObject(Map.of("订单号", "A1001", "金额", 3800));
        assertEquals("A1001", ctx.read("$.vars.订单号"));
        Integer amount = ctx.read("$.vars.金额");
        assertEquals(Integer.valueOf(3800), amount);
        assertTrue(ctx.toJsonString().contains("\"nodes\""));
    }

    @Test
    void snapshotShouldUseNodesZone() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.output("查订单", "金额", 3800);
        String snapshot = ctx.snapshotDataSpace("查订单");
        assertTrue(snapshot != null && snapshot.contains("3800"), "快照应取 $.nodes.<节点标识> 子树");
    }

    @Test
    void resolveShouldFailFastOnMissingReference() {
        DatabusContext ctx = DatabusContext.empty();
        ServiceException whole = assertThrows(ServiceException.class,
            () -> ctx.resolve("{{ $.vars.不存在的变量 }}"));
        assertTrue(whole.getMessage().contains("引用求值失败"), whole.getMessage());

        ServiceException embedded = assertThrows(ServiceException.class,
            () -> ctx.resolveMixedPath("金额={{ $.nodes.没这个节点.金额 }} 元"));
        assertTrue(embedded.getMessage().contains("引用求值失败"), embedded.getMessage());
        assertTrue(embedded.getMessage().contains("$.nodes.没这个节点.金额"), embedded.getMessage());

        // 探测类读取不抛错
        assertNull(ctx.readOptional("$.nodes.没这个节点.金额"));
    }

    @Test
    void resolveShouldWorkWithNewRootZones() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.write("$.vars.订单号", "A1001");
        ctx.output("查订单", "金额", 3800);

        assertEquals("A1001", ctx.resolve("{{ $.vars.订单号 }}"));
        String text = ctx.resolveMixedPath("订单 {{ $.vars.订单号 }} 金额 {{ $.nodes.查订单.金额 }} 元");
        assertEquals("订单 A1001 金额 3800 元", text);
    }

    @Test
    void loopOutputsShouldBeWrittenPerRoundAndLegacyIndexSyntaxRemoved() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.registerLoopTag("forLoop1", 1);
        ctx.reconcileLoopOutputs(1, d -> 2, d -> null);

        Object seq = ctx.resolve("{{ $.nodes.forLoop1.index }}");
        assertEquals(2, ((Number) seq).intValue());
        assertEquals("第2轮", ctx.resolveMixedPath("第{{ $.nodes.forLoop1.index }}轮"));

        // 嵌套循环：外层index保持，内层item独立写入
        ctx.registerLoopTag("iteratorLoop2", 2);
        ctx.reconcileLoopOutputs(2,
            d -> d == 1 ? 2 : 0,
            d -> d == 1 ? null : Map.of("name", "A"));
        Object outerSeq = ctx.resolve("{{ $.nodes.forLoop1.index }}");
        assertEquals(2, ((Number) outerSeq).intValue());
        Map<?, ?> element = ctx.read("$.nodes.iteratorLoop2.item");
        assertEquals("A", element.get("name"));

        // 旧式 $i 不再被解析，按普通字面量原样返回
        assertEquals("$i", ctx.resolve("$i"));

        ctx.clearLoopState();
        ctx.reconcileLoopOutputs(0, d -> null, d -> null);
    }

    @Test
    void nestedLoopControlNodeAsFirstBodyNodeShouldKeepOuterSlot() {
        DatabusContext ctx = DatabusContext.empty();
        // 外层 ITERATOR 的 processIterator 把本层标识写入 1 号槽位
        ctx.registerLoopTag("iteratorLoop1", 1);
        // 内层 ITERATOR 是外层循环体首个节点：其节点前钩子探测到外层深度 1，外层槽位已就位
        ctx.reconcileLoopOutputs(1, d -> 0, d -> Map.of("users", java.util.List.of(Map.of("name", "甲一"))));

        // 外层item已写入，内层 source 引用 $.nodes.iteratorLoop1.item.users 可取到
        Map<?, ?> outerElement = ctx.read("$.nodes.iteratorLoop1.item");
        assertEquals(1, ((java.util.List<?>) outerElement.get("users")).size());

        // 内层循环控制组件把自身标识写入 2 号槽位，进层后两层产出都在
        ctx.registerLoopTag("iteratorLoop2", 2);
        ctx.reconcileLoopOutputs(2,
            d -> d == 1 ? 0 : 1,
            d -> d == 1 ? Map.of("users", java.util.List.of(Map.of("name", "甲一")))
                : Map.of("name", "甲一"));
        assertEquals("甲一", ctx.read("$.nodes.iteratorLoop2.item.name"));
        assertEquals(0, ((Number) ctx.read("$.nodes.iteratorLoop1.index")).intValue());
    }

    @Test
    void staleInnerLoopSlotFromZeroRoundLoopShouldBeClearedByDepth() {
        DatabusContext ctx = DatabusContext.empty();
        // 外层循环已进入：1 号槽位已就位
        ctx.registerLoopTag("outerLoop", 1);
        ctx.reconcileLoopOutputs(1, d -> 0, d -> Map.of("v", 0));
        // 先前一个 0 轮的内层循环登记了 2 号槽位残留
        ctx.registerLoopTag("staleInnerLoop", 2);
        // 同层下一个节点（外层深度 1）执行前对账：只清层 2 残留，外层槽位保留
        ctx.reconcileLoopOutputs(1, d -> 0, d -> Map.of("v", 0));
        // 随后新的内层循环登记自己的 2 号槽位；进层时不会被残留标识错配
        ctx.registerLoopTag("realInnerLoop", 2);
        ctx.reconcileLoopOutputs(2,
            d -> d == 1 ? 0 : 3,
            d -> d == 1 ? Map.of("v", 0) : Map.of("v", 3));
        assertEquals(3, ((Number) ctx.read("$.nodes.realInnerLoop.index")).intValue());
        assertEquals(0, ((Number) ctx.read("$.nodes.outerLoop.index")).intValue());
        assertNull(ctx.readOptional("$.nodes.staleInnerLoop.index"));
    }
}
