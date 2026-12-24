package org.dromara.databus.executor.trace;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 执行追踪牌单测：按节点存储（循环同节点多轮只留最后一轮）与 FULL/BASIC 档判定。
 *
 * @author databus
 */
@Tag("dev")
@DisplayName("执行追踪牌：按节点存与档位规则")
class ExecutionTraceTest {

    private static ExecutionTrace trace(String level) {
        return new ExecutionTrace(1L, 1L, "chainA", level, "{}", new Date(), "MANUAL");
    }

    private static NodeTraceItem row(String tag, long startMillis, String outputJson) {
        NodeTraceItem item = new NodeTraceItem();
        item.setTag(tag);
        item.setNodeType("httpRequest");
        item.setOutputJson(outputJson);
        item.setStatus("SUCCESS");
        item.setStartTime(new Date(startMillis));
        item.setDepth(0);
        item.setOwnerChain("chainA");
        return item;
    }

    @Test
    @DisplayName("循环同节点多轮：按节点覆盖，只保留最后一轮")
    void loopSameNodeShouldKeepLastRound() {
        ExecutionTrace trace = trace("FULL");
        trace.putNode(row("循环体", 1000L, "{\"round\":1}"));
        trace.putNode(row("循环体", 2000L, "{\"round\":2}"));
        trace.putNode(row("循环体", 3000L, "{\"round\":3}"));
        trace.putNode(row("后续节点", 4000L, "{\"done\":true}"));

        List<NodeTraceItem> rows = trace.drainNodes();
        assertEquals(2, rows.size(), "同节点多轮只应留一行");
        assertEquals("循环体", rows.get(0).getTag());
        assertEquals("{\"round\":3}", rows.get(0).getOutputJson(), "应保留最后一轮快照");
        assertEquals(3000L, rows.get(0).getStartTime().getTime());
        assertEquals("后续节点", rows.get(1).getTag());
    }

    @Test
    @DisplayName("子链同名节点：按所属链 + 深度区分，不互相覆盖")
    void subChainSameTagShouldNotOverwriteEachOther() {
        ExecutionTrace trace = trace("FULL");
        NodeTraceItem main = row("查订单", 1000L, "{\"from\":\"main\"}");
        NodeTraceItem sub = row("查订单", 1500L, "{\"from\":\"sub\"}");
        sub.setOwnerChain("subChain");
        sub.setDepth(1);
        trace.putNode(main);
        trace.putNode(sub);

        List<NodeTraceItem> rows = trace.drainNodes();
        assertEquals(2, rows.size());
        assertEquals("chainA", rows.get(0).getOwnerChain());
        assertEquals("subChain", rows.get(1).getOwnerChain());
    }

    @Test
    @DisplayName("嵌套快照：按栈后进先出取回，子链标记嵌套期间不外溢")
    void captureInputShouldBeStackedForNestedChain() {
        ExecutionTrace trace = trace("FULL");
        trace.captureInput("{\"parent\":true}");
        trace.captureInput("{\"child\":true}");
        assertEquals("{\"child\":true}", trace.consumeInput(), "子链节点先消费自己的快照");
        assertEquals("{\"parent\":true}", trace.consumeInput(), "父链节点后取回自己的快照");
        assertEquals(null, trace.consumeInput());

        assertFalse(trace.isNested());
        trace.enterNested();
        assertTrue(trace.isNested());
        trace.exitNested();
        assertFalse(trace.isNested());
    }

    @Test
    @DisplayName("档位判定：仅 FULL 档采集并保存按节点 IO")
    void fullShouldCaptureNodes() {
        assertTrue(trace("FULL").isFull());
        assertFalse(trace("BASIC").isFull());
        assertFalse(trace("OFF").isFull());
    }

}
