package org.dromara.databus;

import com.jayway.jsonpath.TypeRef;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.context.DatabusContext;
import org.dromara.databus.executor.DatabusExecutionResult;
import org.dromara.databus.executor.DatabusExecutor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 数据总线执行引擎骨架测试。
 * <p>
 * 覆盖阶段 1B 交付物：
 * <ul>
 *     <li>{@link DatabusContext} JSONPath 读写、混合路径解析</li>
 *     <li>{@link org.dromara.databus.component.DatabusNodeComponent} 取参/写参</li>
 *     <li>{@link DatabusExecutor} 执行编排、节点步骤、上下文快照</li>
 *     <li>节点执行拦截器（日志埋点）</li>
 * </ul>
 * 使用 {@link DatabusSmokeTestApplication} 隔离上下文，只装配 LiteFlow 三件套，不依赖数据库 / Redis / sa-token。
 *
 * @author databus
 */
@Tag("dev")
@DisplayName("数据总线执行引擎骨架")
@Slf4j
@SpringBootTest(
    classes = DatabusSmokeTestApplication.class,
    properties = {
        "liteflow.enable=true",
        "liteflow.rule-source=classpath:liteflow/*.el.xml",
        // rule-db-sql 已进 classpath（生产走 Rule-DB），测试继续用本地规则文件需显式关掉 rule-db（官方逃生开关，二者互斥）
        "liteflow.rule-db.enabled=false"
    }
)
public class DatabusEngineSkeletonTest {

    @Autowired
    private DatabusExecutor databusExecutor;

    // ==================== DatabusContext 纯单元测试 ====================

    @DisplayName("DatabusContext：写入与读取变量区简单路径")
    @Test
    public void contextShouldReadAndWrite() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.write("$.vars.user.name", "alice");
        assertEquals("alice", ctx.read("$.vars.user.name"));
    }

    @DisplayName("DatabusContext：自动创建嵌套对象路径")
    @Test
    public void contextShouldAutoCreateNestedPath() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.write("$.vars.a.b.c.d", "deep");
        assertEquals("deep", ctx.read("$.vars.a.b.c.d"));
    }

    @DisplayName("DatabusContext：根区封闭，拒绝 nodes / vars 之外的写入")
    @Test
    public void contextShouldRejectWriteOutsideClosedRoots() {
        DatabusContext ctx = DatabusContext.empty();
        assertThrows(ServiceException.class, () -> ctx.write("$.user.name", "alice"));
        assertThrows(ServiceException.class, () -> ctx.write("$.request.orderId", "A1"));
    }

    @DisplayName("DatabusContext：output 固定写到节点自己的产出区")
    @Test
    public void contextOutputShouldWriteNodeZone() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.output("查订单", "金额", 3800);
        Integer amount = ctx.read("$.nodes.查订单.金额");
        assertEquals(Integer.valueOf(3800), amount);
    }

    @DisplayName("DatabusContext：fromObject 把执行入参落入变量区")
    @Test
    public void contextFromObjectShouldFillVarsZone() {
        DatabusContext ctx = DatabusContext.fromObject(Map.of("订单号", "A1001"));
        assertEquals("A1001", ctx.read("$.vars.订单号"));
    }

    @DisplayName("DatabusContext：readOptional 路径不存在返回默认值")
    @Test
    public void contextShouldReturnDefaultForMissingPath() {
        DatabusContext ctx = DatabusContext.empty();
        assertEquals("fallback", ctx.readOptional("$.vars.missing", "fallback"));
    }

    @DisplayName("DatabusContext：resolveMixedPath 替换 {{ $.xxx }} 片段")
    @Test
    public void contextShouldResolveMixedPath() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.write("$.vars.user.name", "alice");
        ctx.write("$.vars.user.age", 30);
        String result = ctx.resolveMixedPath("name={{ $.vars.user.name }},age={{ $.vars.user.age }}");
        assertEquals("name=alice,age=30", result);
    }

    @DisplayName("DatabusContext：resolve 统一入口按 {{ }} 标记分派")
    @Test
    public void contextResolveShouldDispatchByType() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.write("$.vars.user.name", "alice");

        // 整字段表达式 → 读取（保留原类型）
        assertEquals("alice", ctx.resolve("{{ $.vars.user.name }}"));
        // 嵌入表达式 → 片段替换
        assertEquals("hi-alice", ctx.resolve("hi-{{ $.vars.user.name }}"));
        // 无标记字面量 → 原样返回
        assertEquals(123, ctx.resolve(123));
    }

    @DisplayName("DatabusContext：数组写入与按索引读取")
    @Test
    public void contextShouldWriteAndReadArray() {
        DatabusContext ctx = DatabusContext.empty();
        ctx.write("$.vars.items[0].id", 1);
        ctx.write("$.vars.items[1].id", 2);
        List<Map<String, Object>> items = ctx.read("$.vars.items", new TypeRef<List<Map<String, Object>>>() {
        });
        assertEquals(2, items.size());
        assertEquals(1, items.get(0).get("id"));
        assertEquals(2, items.get(1).get("id"));
    }

    // ==================== DatabusExecutor 集成测试 ====================

    @DisplayName("DatabusExecutor：成功链路返回正确结果与节点步骤")
    @Test
    public void executorShouldReturnSuccessWithSteps() {
        DatabusExecutionResult result = databusExecutor.execute("databusCtxChain", null);
        logExecutionDetail(result);

        assertTrue(result.isSuccess(), () -> "链路应执行成功，错误: " + result.getMessage());
        assertNotNull(result.getExecutionId(), "executionId 不应为空");
        assertEquals("databusCtxChain", result.getChainId());
        assertEquals(2, result.getSteps().size(), "应有 2 个节点步骤");

        // 步骤顺序与状态
        assertEquals("ctxWrite", result.getSteps().get(0).getNodeId());
        assertTrue(result.getSteps().get(0).isSuccess());
        assertEquals("ctxRead", result.getSteps().get(1).getNodeId());
        assertTrue(result.getSteps().get(1).isSuccess());

        // 上下文快照应包含节点写入的数据（新根区：$.nodes.<节点标识>.<字段>）
        String contextJson = result.getContextJson();
        assertNotNull(contextJson);
        assertTrue(contextJson.contains("\"nodes\""), "上下文应包含节点产出根区");
        assertTrue(contextJson.contains("hello-databus"), "上下文应包含 ctxWrite 写入的 greeting");
        assertTrue(contextJson.contains("greeting=hello-databus"), "上下文应包含 ctxRead 回写的拼接结果");
    }

    @DisplayName("DatabusExecutor：失败链路返回失败结果与错误信息")
    @Test
    public void executorShouldReturnFailureForErrorChain() {
        DatabusExecutionResult result = databusExecutor.execute("databusCtxErrorChain", null);
        logExecutionDetail(result);

        assertFalse(result.isSuccess(), "异常链路应执行失败");
        assertNotNull(result.getMessage(), "错误信息不应为空");

        // ctxWrite 成功，ctxError 失败
        assertEquals(2, result.getSteps().size());
        assertTrue(result.getSteps().get(0).isSuccess(), "ctxWrite 应成功");
        assertFalse(result.getSteps().get(1).isSuccess(), "ctxError 应失败");
        assertNotNull(result.getSteps().get(1).getErrorMessage());
    }

    @DisplayName("DatabusExecutor：请求数据被初始化为变量区 $.vars")
    @Test
    public void executorShouldInitContextFromRequestData() {
        Map<String, Object> request = Map.of("orderId", "ORD-001", "amount", 99.5);
        DatabusExecutionResult result = databusExecutor.execute("databusCtxChain", request);
        logExecutionDetail(result);

        assertTrue(result.isSuccess());
        // 请求数据落入变量区，节点写入落入产出区
        String contextJson = result.getContextJson();
        assertTrue(contextJson.contains("ORD-001"), "上下文应包含请求数据 orderId");
        assertTrue(contextJson.contains("hello-databus"), "上下文应包含节点写入数据");
    }

    // ==================== 测试可读性辅助：输出执行中间数据到日志 ====================

    /**
     * 输出执行结果详情到日志，方便跑测试时在 IDE 控制台看到中间数据。
     * <p>
     * 设计动机：assert 只能判定通过/失败，但跑通时看不到执行结果长啥样，
     * 失败时也只能看 assert 报的期望/实际值。加 log.info 后：
     * <ul>
     *     <li>跑通：能在控制台看到 executionId / 链路 / 节点步骤 / 上下文快照，确认行为符合预期</li>
     *     <li>失败：除了 assert 错误，还能看到完整上下文，便于定位</li>
     * </ul>
     */
    private void logExecutionDetail(DatabusExecutionResult result) {
        log.info("[测试] 执行结果 executionId={}, chainId={}, success={}, 耗时={}ms",
            result.getExecutionId(), result.getChainId(), result.isSuccess(), result.getCostTime());
        for (DatabusExecutionResult.NodeStep step : result.getSteps()) {
            log.info("[测试]   节点 nodeId={}, success={}, 耗时={}ms, 错误={}",
                step.getNodeId(), step.isSuccess(), step.getTimeSpent(),
                step.getErrorMessage() == null ? "无" : step.getErrorMessage());
        }
        log.info("[测试] 上下文快照 contextJson={}", result.getContextJson());
    }
}
