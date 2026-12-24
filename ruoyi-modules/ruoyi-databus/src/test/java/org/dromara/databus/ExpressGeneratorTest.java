package org.dromara.databus;

import org.dromara.databus.el.bean.CmpProperty;
import org.dromara.databus.el.bean.ELInfo;
import org.dromara.databus.el.bean.ELProperties;
import org.dromara.databus.el.parser.generator.ExpressGenerator;
import com.yomahub.liteflow.builder.el.LiteFlowChainELBuilder;
import com.yomahub.liteflow.common.ChainConstant;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ExpressGenerator 往返测试：画布 JSON ↔ EL 表达式双向转换一致性。
 *
 * @author databus
 */
@Tag("dev")
@SpringBootTest(classes = DatabusSmokeTestApplication.class)
class ExpressGeneratorTest {

    @Autowired
    private ExpressGenerator expressGenerator;

    /**
     * 构造 THEN(hello, delay) 对应的画布 JSON。
     * 节点 type 必须为 NodeComponent（LiteFlow 普通节点的映射类简称），
     * generateNodeComponent 据此判定为普通节点并拼接 id。
     */
    private CmpProperty buildThenHelloDelay() {
        CmpProperty hello = CmpProperty.builder()
                .id("hello")
                .type("NodeComponent")
                .build();
        CmpProperty delay = CmpProperty.builder()
                .id("delay")
                .type("NodeComponent")
                .build();
        return CmpProperty.builder()
                .type("THEN")
                .children(Arrays.asList(hello, delay))
                .build();
    }

    @Test
    void generateEL_then_shouldProduceExpectedExpression() {
        CmpProperty jsonEl = buildThenHelloDelay();
        ELInfo elInfo = expressGenerator.generateEL(jsonEl);

        assertNotNull(elInfo);
        // THEN(hello,delay);
        assertEquals("THEN(hello,delay);", elInfo.getElStr());
    }

    @Test
    void validateEL_then_shouldPass() {
        CmpProperty jsonEl = buildThenHelloDelay();
        assertNull(expressGenerator.validateEL(jsonEl));
    }

    /**
     * 构造 ITERATOR(iteratorCmp).DO(THEN(hello, delay)) 对应的画布 JSON。
     * 迭代条件节点 type 必须为 NodeIteratorComponent（LiteFlow 迭代节点的映射类简称）。
     */
    private CmpProperty buildIteratorDoThen() {
        CmpProperty iteratorNode = CmpProperty.builder()
            .id("iteratorCmp")
            .type("NodeIteratorComponent")
            .build();
        CmpProperty doBody = buildThenHelloDelay();
        return CmpProperty.builder()
            .type("ITERATOR")
            .condition(iteratorNode)
            .children(new ArrayList<>(Arrays.asList(doBody)))
            .build();
    }

    /**
     * 构造 ITERATOR(iteratorCmp).DO(THEN(hello, delay)).BREAK(breakCmp) 对应的画布 JSON。
     * BREAK 子节点为包装节点（type=BREAK），其内部挂一个 NodeBooleanComponent 节点。
     */
    private CmpProperty buildIteratorWithBreak() {
        CmpProperty iterator = buildIteratorDoThen();
        CmpProperty breakNode = CmpProperty.builder()
            .id("breakCmp")
            .type("NodeBooleanComponent")
            .build();
        CmpProperty breakWrapper = CmpProperty.builder()
            .type(ChainConstant.BREAK)
            .children(new ArrayList<>(Arrays.asList(breakNode)))
            .build();
        List<CmpProperty> children = new ArrayList<>(iterator.getChildren());
        children.add(breakWrapper);
        iterator.setChildren(children);
        return iterator;
    }

    @Test
    void generateEL_iterator_shouldProduceExpectedExpression() {
        ELInfo elInfo = expressGenerator.generateEL(buildIteratorDoThen());

        assertNotNull(elInfo);
        assertEquals("ITERATOR(iteratorCmp).DO(THEN(hello,delay));", elInfo.getElStr());
    }

    @Test
    void validateEL_iterator_shouldPass() {
        assertNull(expressGenerator.validateEL(buildIteratorDoThen()));
    }

    @Test
    void roundTrip_iterator_elToJsonToEl_shouldBeConsistent() {
        // EL -> JSON
        ELInfo input = new ELInfo();
        input.setChainId("iteratorRoundTripChain");
        input.setElStr("ITERATOR(iteratorCmp).DO(THEN(hello,delay));");
        CmpProperty jsonEl = expressGenerator.generateJsonEL(input);

        assertNotNull(jsonEl);
        assertEquals("ITERATOR", jsonEl.getType());
        assertNotNull(jsonEl.getCondition());
        assertEquals("iteratorCmp", jsonEl.getCondition().getId());

        // JSON -> EL
        ELInfo output = expressGenerator.generateEL(jsonEl);
        assertNotNull(output);
        assertEquals("ITERATOR(iteratorCmp).DO(THEN(hello,delay));", output.getElStr());
    }

    @Test
    void generateEL_iteratorWithBreak_shouldProduceExpectedExpression() {
        ELInfo elInfo = expressGenerator.generateEL(buildIteratorWithBreak());

        assertNotNull(elInfo);
        assertEquals("ITERATOR(iteratorCmp).DO(THEN(hello,delay)).BREAK(breakCmp);",
            elInfo.getElStr());
    }

    /**
     * 构造 FOR(forCmp).DO(hello) 对应的画布 JSON——循环体是<b>单个普通节点</b>
     * （id 非空），而不是 THEN(...) 子表达式；计数器节点与循环体节点均带 tag/data，
     * 对齐画布里「FOR 计数循环内直接放 setValue」的真实结构。
     * <p>
     * 回归点：早期 generateDoEL 无条件走 abstractGenerateEL，普通节点类型
     * （NodeComponent）在 ParserSelector 中没有关键字解析器，直接抛 RuntimeException。
     */
    private CmpProperty buildForDoSingleNode() {
        CmpProperty forNode = CmpProperty.builder()
            .id("forCmp")
            .type("NodeForComponent")
            .properties(ELProperties.builder()
                .tag("forLoop1")
                .data("{\"count\":3}")
                .build())
            .build();
        CmpProperty doNode = CmpProperty.builder()
            .id("hello")
            .type("NodeComponent")
            .properties(ELProperties.builder()
                .tag("setValue1")
                .data("{\"path\":\"$.forLoop1.cursor\",\"value\":\"$i\"}")
                .build())
            .build();
        return CmpProperty.builder()
            .type("FOR")
            .condition(forNode)
            .children(new ArrayList<>(Arrays.asList(doNode)))
            .build();
    }

    @Test
    void generateEL_forWithSingleNodeBody_shouldProduceExpectedExpression() {
        ELInfo elInfo = expressGenerator.generateEL(buildForDoSingleNode());

        assertNotNull(elInfo);
        assertEquals(
            "FOR(forCmp.tag(\"forLoop1\").data(\"{\\\"count\\\":3}\")).DO("
                + "hello.tag(\"setValue1\").data(\"{\\\"path\\\":\\\"$.forLoop1.cursor\\\",\\\"value\\\":\\\"$i\\\"}\"));",
            elInfo.getElStr());
    }

    @Test
    void roundTrip_elToJsonToEl_shouldBeConsistent() {
        // EL -> JSON
        ELInfo input = new ELInfo();
        input.setChainId("roundTripChain");
        input.setElStr("THEN(hello,delay);");
        CmpProperty jsonEl = expressGenerator.generateJsonEL(input);

        assertNotNull(jsonEl);
        assertEquals("THEN", jsonEl.getType());
        assertNotNull(jsonEl.getChildren());
        assertEquals(2, jsonEl.getChildren().size());

        // JSON -> EL
        ELInfo output = expressGenerator.generateEL(jsonEl);
        assertNotNull(output);
        assertEquals("THEN(hello,delay);", output.getElStr());
    }

    // ==================== CHAIN 子流程引用（ChainConditionParser） ====================

    /**
     * 构造 THEN(hello, subChain) 对应的画布 JSON——CHAIN 引用叶子 type=CHAIN、id=子链 chainCode。
     */
    private CmpProperty buildThenWithChainLeaf() {
        CmpProperty hello = CmpProperty.builder()
                .id("hello")
                .type("NodeComponent")
                .build();
        CmpProperty subChainLeaf = CmpProperty.builder()
                .id("subChain")
                .type("CHAIN")
                .build();
        return CmpProperty.builder()
                .type("THEN")
                .children(Arrays.asList(hello, subChainLeaf))
                .build();
    }

    /**
     * JSON→EL：THEN 内的 CHAIN 叶子渲染为内置组件 chainRef，data 携带 chainId。
     */
    @Test
    void generateEL_thenWithChainLeaf_shouldProduceExpectedExpression() {
        ELInfo elInfo = expressGenerator.generateEL(buildThenWithChainLeaf());

        assertNotNull(elInfo);
        assertEquals("THEN(hello,chainRef.data(\"{\\\"chainId\\\":\\\"subChain\\\"}\"));",
                elInfo.getElStr());
    }

    /**
     * JSON→EL：根节点是 CHAIN 由 ChainConditionParser 兜底，同样渲染为 chainRef。
     */
    @Test
    void generateEL_rootChain_shouldProduceExpectedExpression() {
        CmpProperty rootChain = CmpProperty.builder()
                .id("subChain")
                .type("CHAIN")
                .build();
        assertEquals("chainRef.data(\"{\\\"chainId\\\":\\\"subChain\\\"}\");",
                expressGenerator.generateEL(rootChain).getElStr());

        CmpProperty taggedChain = CmpProperty.builder()
                .id("subChain")
                .type("CHAIN")
                .properties(ELProperties.builder().tag("chainTag1").build())
                .build();
        assertEquals("chainRef.tag(\"chainTag1\").data(\"{\\\"chainId\\\":\\\"subChain\\\"}\");",
                expressGenerator.generateEL(taggedChain).getElStr());
    }

    /**
     * JSON→EL：CHAIN 的 inputs/outputs 配置并入 chainRef 的 data，chainId 取节点 id。
     */
    @Test
    void generateEL_chainWithContract_shouldEmbedChainIdInputsOutputs() {
        CmpProperty chain = CmpProperty.builder()
                .id("subChain")
                .type("CHAIN")
                .properties(ELProperties.builder()
                        .tag("c1")
                        .data("{\"inputs\":[{\"name\":\"x\",\"value\":\"{{ $.nodes.a.b }}\"}],"
                                + "\"outputs\":[{\"name\":\"y\",\"type\":\"string\",\"description\":\"d\"}]}")
                        .build())
                .build();
        String el = expressGenerator.generateEL(chain).getElStr();
        assertEquals("chainRef.tag(\"c1\").data(\"{\\\"chainId\\\":\\\"subChain\\\","
                + "\\\"inputs\\\":[{\\\"name\\\":\\\"x\\\",\\\"value\\\":\\\"{{ $.nodes.a.b }}\\\"}],"
                + "\\\"outputs\\\":[{\\\"name\\\":\\\"y\\\",\\\"type\\\":\\\"string\\\",\\\"description\\\":\\\"d\\\"}]}\");",
                el);
    }

    /**
     * EL→JSON：chainRef 节点还原为 CHAIN 叶子（id=chainId，data 去掉 chainId），再往返一致。
     */
    @Test
    void roundTrip_chainRef_elToJsonToEl_shouldBeConsistent() {
        String el = "THEN(hello,chainRef.tag(\"c1\").data(\"{\\\"chainId\\\":\\\"subChain\\\","
                + "\\\"inputs\\\":[{\\\"name\\\":\\\"x\\\",\\\"value\\\":\\\"1\\\"}],"
                + "\\\"outputs\\\":[{\\\"name\\\":\\\"y\\\",\\\"type\\\":\\\"string\\\"}]}\"));";
        ELInfo input = new ELInfo();
        input.setChainId("chainRefRoundTripMain");
        input.setElStr(el);
        CmpProperty jsonEl = expressGenerator.generateJsonEL(input);

        assertNotNull(jsonEl);
        assertEquals("THEN", jsonEl.getType());
        CmpProperty chainLeaf = jsonEl.getChildren().get(1);
        assertEquals("CHAIN", chainLeaf.getType());
        assertEquals("subChain", chainLeaf.getId());
        assertNotNull(chainLeaf.getProperties());
        assertEquals("c1", chainLeaf.getProperties().getTag());
        assertFalse(chainLeaf.getProperties().getData().contains("chainId"));
        assertTrue(chainLeaf.getProperties().getData().contains("\"inputs\""));

        ELInfo output = expressGenerator.generateEL(jsonEl);
        assertEquals(el, output.getElStr());
    }

    /**
     * 老 EL {@code THEN(hello,subChain);} → JSON → EL：解析兼容 buildChildrenChain，
     * 重建统一输出 chainRef 形态。
     * <p>
     * 子链 subChain 用 LiteFlowChainELBuilder 动态注册（hello/delay 为 smoke
     * 测试应用已注册的组件）。generateJsonEL 执行 EL 时上下文预置 FlowBus 全部
     * chain，THEN(…, subChain) 求值结果的 executableList 里是 Chain 引用对象，
     * buildChildrenChain 转成 type=CHAIN 的引用叶子——断言<b>不展开子链内部
     * 编排</b>（condition/children 均为 null）。
     */
    @Test
    void roundTrip_thenWithChainLeaf_shouldBeConsistent() {
        // 动态注册子链 subChain
        LiteFlowChainELBuilder.createChain()
                .setChainId("subChain")
                .setEL("THEN(hello,delay)")
                .build();

        // EL -> JSON
        ELInfo input = new ELInfo();
        input.setChainId("chainRoundTripMain");
        input.setElStr("THEN(hello,subChain);");
        CmpProperty jsonEl = expressGenerator.generateJsonEL(input);

        assertNotNull(jsonEl);
        assertEquals("THEN", jsonEl.getType());
        assertNotNull(jsonEl.getChildren());
        assertEquals(2, jsonEl.getChildren().size());
        assertEquals("NodeComponent", jsonEl.getChildren().get(0).getType());
        // CHAIN 引用叶子：id=子链 chainCode，不展开子链编排
        CmpProperty chainLeaf = jsonEl.getChildren().get(1);
        assertEquals("CHAIN", chainLeaf.getType());
        assertEquals("subChain", chainLeaf.getId());
        assertNull(chainLeaf.getCondition());
        assertNull(chainLeaf.getChildren());

        // JSON -> EL：兼容解析老 EL 的引用叶子，但重建统一输出新形态 chainRef
        ELInfo output = expressGenerator.generateEL(jsonEl);
        assertNotNull(output);
        assertEquals("THEN(hello,chainRef.data(\"{\\\"chainId\\\":\\\"subChain\\\"}\"));",
                output.getElStr());
    }
}
