package org.dromara.databus.validation;

import org.dromara.databus.component.schema.model.CmpSchema;
import org.dromara.databus.component.schema.model.OutSchema;
import org.dromara.databus.component.schema.registry.ComponentSchemaRegistry;
import org.dromara.databus.el.bean.ChainVariable;
import org.dromara.databus.el.bean.CmpProperty;
import org.dromara.databus.el.bean.ELProperties;
import org.dromara.databus.expression.ExpressionEngine;
import org.dromara.databus.util.JsonCodec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 静态引用校验单测：根区合法、节点可达（并行分支/循环体外）、
 * 字段存在硬查（object 深层放行）、变量存在与穿透绑定查可达、类型只警告、
 * 表达式抽取路径并做语法校验、保存拒绝 {@code $.input}。
 *
 * @author databus
 */
@Tag("dev")
@DisplayName("ReferenceValidator 静态引用校验")
class ReferenceValidatorTest {

    private static final ComponentSchemaRegistry REGISTRY = stubRegistry();
    private final ReferenceValidator validator = new ReferenceValidator(REGISTRY, new ExpressionEngine());

    // ==================== 测试夹具 ====================

    private static ComponentSchemaRegistry stubRegistry() {
        Map<String, CmpSchema> map = new LinkedHashMap<>();
        map.put("orderQuery", schema("orderQuery",
            new OutSchema("金额", "number", "订单金额"),
            new OutSchema("状态", "string", "订单状态"),
            new OutSchema("原始响应", "object", "接口原文")));
        map.put("forLoop", schema("forLoop",
            new OutSchema("index", "number", null),
            new OutSchema("item", "object", null)));
        map.put("condition", schema("condition", new OutSchema("result", "boolean", null)));
        return new ComponentSchemaRegistry() {
            @Override
            public CmpSchema get(String code) {
                return map.get(code);
            }

            @Override
            public Collection<CmpSchema> all() {
                return map.values();
            }
        };
    }

    private static CmpSchema schema(String code, OutSchema... outputs) {
        return new CmpSchema(code, code, null, "test", null, null, null, null, null, 0, null,
            List.of(), List.of(outputs));
    }

    private static CmpProperty leaf(String componentCode, String tag, String dataJson) {
        return CmpProperty.builder().id(componentCode).type("NodeComponent")
            .properties(ELProperties.builder().tag(tag).data(dataJson).build())
            .build();
    }

    private static CmpProperty leaf(String componentCode, String tag, Map<String, Object> data) {
        return leaf(componentCode, tag, JsonCodec.toJson(data));
    }

    private static CmpProperty then(CmpProperty... children) {
        return CmpProperty.builder().type("THEN").children(List.of(children)).build();
    }

    private static CmpProperty when(CmpProperty... children) {
        return CmpProperty.builder().type("WHEN").children(List.of(children)).build();
    }

    private static CmpProperty forLoop(CmpProperty condition, CmpProperty... body) {
        return CmpProperty.builder().type("FOR").condition(condition).children(List.of(body)).build();
    }

    private static ChainVariable input(String name, boolean required) {
        ChainVariable v = new ChainVariable();
        v.setName(name);
        v.setType("string");
        v.setSource(ChainVariable.SOURCE_INPUT);
        v.setRequired(required);
        return v;
    }

    private static ChainVariable bind(String name, String type, String nodeId, String field) {
        ChainVariable v = new ChainVariable();
        v.setName(name);
        v.setType(type);
        v.setSource(ChainVariable.SOURCE_BIND);
        v.setNodeId(nodeId);
        v.setField(field);
        return v;
    }

    private static boolean hasError(ReferenceValidator.Result r, String keyword) {
        return r.errors().stream().anyMatch(e -> e.contains(keyword));
    }

    // ==================== 用例 ====================

    @Test
    void validChainShouldPass() {
        CmpProperty tree = then(
            leaf("orderQuery", "查订单", Map.of("orderId", "{{ $.vars.订单号 }}")),
            leaf("condition", "判断", Map.of("条件", "{{ $.nodes.查订单.金额 > 1000 && $.vars.订单号 != '' }}")),
            leaf("orderQuery", "通知", Map.of("内容", "订单 {{ $.vars.订单号 }} 金额 {{ $.nodes.查订单.金额 }} 元"))
        );
        ReferenceValidator.Result result = validator.validate(tree,
            List.of(input("订单号", true)), false);
        assertFalse(result.hasErrors(), result.errors().toString());
    }

    @Test
    void illegalRootZoneShouldFail() {
        CmpProperty tree = then(leaf("orderQuery", "查订单", Map.of("orderId", "{{ $.request.orderId }}")));
        ReferenceValidator.Result result = validator.validate(tree, List.of(), false);
        assertTrue(hasError(result, "根区不合法"), result.errors().toString());
    }

    @Test
    void filterExpressionShouldBeRejected() {
        CmpProperty tree = then(
            leaf("orderQuery", "查订单", Map.of("orderId", "A1")),
            leaf("orderQuery", "判断", Map.of("x", "{{ $.nodes.查订单.金额[?(@ > 1)] }}"))
        );
        ReferenceValidator.Result result = validator.validate(tree, List.of(), false);
        assertTrue(hasError(result, "不合规范"), result.errors().toString());
    }

    @Test
    void whenBranchesShouldNotSeeEachOther() {
        CmpProperty branchA = then(leaf("orderQuery", "分支A", Map.of("x", "A")));
        CmpProperty branchB = then(
            leaf("orderQuery", "分支B", Map.of("x", "{{ $.nodes.分支A.金额 }}"))
        );
        CmpProperty tree = when(branchA, branchB);
        ReferenceValidator.Result result = validator.validate(tree, List.of(), false);
        assertTrue(hasError(result, "不可达节点「分支A」"), result.errors().toString());

        // WHEN 汇合后下游能引用分支产出（分支本身合法，只在汇合点引用分支 A 的产出）
        CmpProperty validA = then(leaf("orderQuery", "分支A", Map.of("x", "A")));
        CmpProperty validB = then(leaf("orderQuery", "分支B", Map.of("x", "B")));
        CmpProperty merge = leaf("orderQuery", "汇合", Map.of("x", "{{ $.nodes.分支A.金额 }}"));
        ReferenceValidator.Result merged = validator.validate(then(when(validA, validB), merge), List.of(), false);
        assertFalse(merged.hasErrors(), merged.errors().toString());
    }

    @Test
    void loopOutputsOnlyVisibleInsideBody() {
        CmpProperty loopCond = leaf("forLoop", "循环1", Map.of("count", "3"));
        CmpProperty body = leaf("orderQuery", "体内", Map.of("x", "{{ $.nodes.循环1.index }}"));
        CmpProperty loop = forLoop(loopCond, body);
        ReferenceValidator.Result inside = validator.validate(loop, List.of(), false);
        assertFalse(inside.hasErrors(), inside.errors().toString());

        CmpProperty afterLoop = leaf("orderQuery", "循环后", Map.of("x", "{{ $.nodes.循环1.index }}"));
        ReferenceValidator.Result outside = validator.validate(then(loop, afterLoop), List.of(), false);
        assertTrue(hasError(outside, "不可达节点「循环1」"), outside.errors().toString());
    }

    @Test
    void undeclaredFieldShouldFail() {
        CmpProperty tree = then(
            leaf("orderQuery", "查订单", Map.of("orderId", "A1")),
            leaf("orderQuery", "判断", Map.of("x", "{{ $.nodes.查订单.不存在的字段 }}"))
        );
        ReferenceValidator.Result result = validator.validate(tree, List.of(), false);
        assertTrue(hasError(result, "未声明的产出字段「不存在的字段」"), result.errors().toString());
    }

    @Test
    void objectDeepPathShouldBeAllowed() {
        CmpProperty tree = then(
            leaf("orderQuery", "查订单", Map.of("orderId", "A1")),
            leaf("orderQuery", "判断", Map.of("x", "{{ $.nodes.查订单.原始响应.data.amount }}"))
        );
        ReferenceValidator.Result result = validator.validate(tree, List.of(), false);
        assertFalse(result.hasErrors(), result.errors().toString());
        assertFalse(result.hasWarnings(), result.warnings().toString());
    }

    @Test
    void unknownNodeShouldFail() {
        CmpProperty tree = then(leaf("orderQuery", "查订单", Map.of("x", "{{ $.nodes.没这个节点.金额 }}")));
        ReferenceValidator.Result result = validator.validate(tree, List.of(), false);
        assertTrue(hasError(result, "不存在的节点「没这个节点」"), result.errors().toString());
    }

    @Test
    void missingVariableShouldFail() {
        CmpProperty tree = then(leaf("orderQuery", "查订单", Map.of("x", "{{ $.vars.没定义 }}")));
        ReferenceValidator.Result result = validator.validate(tree, List.of(), false);
        assertTrue(hasError(result, "不存在的变量「没定义」"), result.errors().toString());
    }

    @Test
    void boundVariableSourceMustBeReachable() {
        // 变量绑定到下游节点「通知」，上游「判断」引用它就不可达
        CmpProperty tree = then(
            leaf("orderQuery", "查订单", Map.of("orderId", "A1")),
            leaf("condition", "判断", Map.of("条件", "{{ $.vars.金额文本 }}")),
            leaf("orderQuery", "通知", Map.of("内容", "x"))
        );
        List<ChainVariable> vars = List.of(bind("金额文本", "string", "通知", "金额"));
        ReferenceValidator.Result result = validator.validate(tree, vars, false);
        assertTrue(hasError(result, "来源节点 通知 不可达"), result.errors().toString());
    }

    @Test
    void typeMismatchShouldOnlyWarn() {
        CmpProperty tree = then(
            leaf("orderQuery", "查订单", Map.of("orderId", "A1")),
            leaf("condition", "判断", Map.of("条件", "{{ $.vars.金额文本 }}"))
        );
        // 查订单.金额 声明 number，变量声明 string：只警告不拦截
        List<ChainVariable> vars = List.of(bind("金额文本", "string", "查订单", "金额"));
        ReferenceValidator.Result result = validator.validate(tree, vars, false);
        assertFalse(result.hasErrors(), result.errors().toString());
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("不一致")), result.warnings().toString());
    }

    @Test
    void inputSugarRejectedOnSaveButAllowedInPreview() {
        CmpProperty tree = then(
            leaf("orderQuery", "查订单", Map.of("orderId", "A1")),
            leaf("condition", "判断", Map.of("条件", "{{ $.input.金额 }}"))
        );
        ReferenceValidator.Result saveResult = validator.validate(tree, List.of(), false);
        assertTrue(hasError(saveResult, "$.input"), saveResult.errors().toString());

        ReferenceValidator.Result previewResult = validator.validate(tree, List.of(), true);
        assertFalse(previewResult.hasErrors(), previewResult.errors().toString());
    }

    @Test
    void invalidExpressionSyntaxShouldFail() {
        CmpProperty tree = then(
            leaf("orderQuery", "查订单", Map.of("orderId", "A1")),
            leaf("condition", "判断", Map.of("条件", "{{ $.nodes.查订单.金额 > 1000 && }}"))
        );
        ReferenceValidator.Result result = validator.validate(tree, List.of(), false);
        assertTrue(hasError(result, "表达式语法错误"), result.errors().toString());
    }

    @Test
    void scriptNodeSelfReportedOutputsShouldBeChecked() {
        String scriptData = JsonCodec.toJson(Map.of(
            "script", "return true;",
            "outputs", List.of(Map.of("name", "result", "type", "boolean"))));
        CmpProperty tree = then(
            leaf("script", "计算1", scriptData),
            leaf("orderQuery", "下游", Map.of("x", "{{ $.nodes.计算1.result }}")),
            leaf("orderQuery", "下游2", Map.of("x", "{{ $.nodes.计算1.瞎写 }}"))
        );
        ReferenceValidator.Result result = validator.validate(tree, List.of(), false);
        assertTrue(hasError(result, "未声明的产出字段「瞎写」"), result.errors().toString());
        assertFalse(hasError(result, "「result」"), result.errors().toString());
    }

    @Test
    void nodeReferenceWithoutFieldShouldFail() {
        CmpProperty tree = then(
            leaf("orderQuery", "查订单", Map.of("orderId", "A1")),
            leaf("orderQuery", "判断", Map.of("x", "{{ $.nodes.查订单 }}"))
        );
        ReferenceValidator.Result result = validator.validate(tree, List.of(), false);
        assertTrue(hasError(result, "缺少节点标识或产出字段"), result.errors().toString());
    }
}
