package org.dromara.databus.validation;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.databus.component.schema.model.CmpSchema;
import org.dromara.databus.component.schema.model.OutSchema;
import org.dromara.databus.component.schema.registry.ComponentSchemaRegistry;
import org.dromara.databus.el.bean.ChainVariable;
import org.dromara.databus.el.bean.CmpProperty;
import org.dromara.databus.el.bean.ELProperties;
import org.dromara.databus.expression.ExpressionEngine;
import org.dromara.databus.util.JsonCodec;
import org.dromara.databus.util.JsonPathSyntax;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 引用静态校验器：保存与试运行前检查根区、节点可达性、字段存在与变量存在。
 * <p>
 * 把节点参数里 {@code {{ }}} 片段中的引用按标准 JSONPath 子集解析成 AST，逐项检查：
 * <ol>
 *     <li>根区合法：只允许 {@code nodes} / {@code vars}（{@code input} 仅编辑期放行，保存期拒绝）；</li>
 *     <li>节点可达：按编排树计算上游可见集，下游/并行分支/循环体外引用一律报错；</li>
 *     <li>字段存在：硬查产出声明（节点配置级 outputs 优先，其次组件注册表）；声明为 object/array 时深层段放行；</li>
 *     <li>变量存在：{@code $.vars.x} 的 x 必须在变量清单里；绑定/计算来源节点必须可达（穿透绑定查可达）；</li>
 *     <li>类型匹配：只在类型不一致时给警告，不拦截。</li>
 * </ol>
 * 表达式片段（含运算符的 {@code {{ }}}）先抽 {@code $.nodes.<节点>.<字段>} 片段走同一套检查，再用 QLExpress 做语法校验。
 *
 * @author databus
 */
public class ReferenceValidator {

    /** 表达式片段标记：{{ ... }} */
    private static final Pattern EXPR_MARKER = Pattern.compile("\\{\\{(.*?)}}", Pattern.DOTALL);

    /** 表达式内的路径片段（供从表达式里抽取路径做 AST 校验） */
    private static final Pattern PATH_TOKEN = Pattern.compile(
        "\\$\\.(?:[A-Za-z0-9_\\-\\u4e00-\\u9fa5]+|\\[[^\\]]*\\])(?:\\.(?:[A-Za-z0-9_\\-\\u4e00-\\u9fa5]+)|\\[[^\\]]*\\])*");

    /** 编排操作符类型（其余一律按叶子节点处理） */
    private static final Set<String> OPERATOR_TYPES = Set.of(
        "THEN", "WHEN", "IF", "SWITCH", "FOR", "WHILE", "ITERATOR", "CATCH", "AND", "OR", "NOT");

    private final ComponentSchemaRegistry registry;

    private final ExpressionEngine expressionEngine;

    public ReferenceValidator(ComponentSchemaRegistry registry, ExpressionEngine expressionEngine) {
        this.registry = registry;
        this.expressionEngine = expressionEngine;
    }

    /**
     * 校验结果：错误拦截，警告放行。
     */
    public record Result(List<String> errors, List<String> warnings) {
        public boolean hasErrors() {
            return errors != null && !errors.isEmpty();
        }

        public boolean hasWarnings() {
            return warnings != null && !warnings.isEmpty();
        }

        public void throwIfInvalid() {
            if (hasErrors()) {
                throw new ServiceException("引用校验未通过：" + String.join("；", errors));
            }
        }
    }

    /**
     * 保存期校验（不允许 {@code $.input}，校验失败抛业务异常）。
     */
    public static void validateForSave(CmpProperty root, List<ChainVariable> variables) {
        newInstance().validate(root, variables, false).throwIfInvalid();
    }

    /**
     * 试运行期校验（允许编辑期 {@code $.input} 糖，返回错误与警告不抛）。
     */
    public static Result validateForPreview(CmpProperty root, List<ChainVariable> variables) {
        return newInstance().validate(root, variables, true);
    }

    /**
     * 取 Spring 容器里的注册表与表达式引擎（无 Spring 环境如纯单测时退化为 null，跳过对应检查）。
     */
    private static ReferenceValidator newInstance() {
        ComponentSchemaRegistry registry = null;
        ExpressionEngine engine = null;
        try {
            registry = SpringUtils.getBean(ComponentSchemaRegistry.class);
        } catch (Exception ignored) {
            // 无 Spring 环境：跳过组件产出声明查询
        }
        try {
            engine = SpringUtils.getBean(ExpressionEngine.class);
        } catch (Exception ignored) {
            // 无 Spring 环境：跳过 QLExpress 语法校验
        }
        return new ReferenceValidator(registry, engine);
    }

    /**
     * 校验整条链（节点树 + 变量清单）。
     *
     * @param root       编排树根
     * @param variables  变量清单（可空）
     * @param allowInput 是否允许 {@code $.input}（编辑/试运行期 true，保存期 false）
     * @return 错误与警告清单
     */
    public Result validate(CmpProperty root, List<ChainVariable> variables, boolean allowInput) {
        Ctx ctx = new Ctx(allowInput);
        collectNodes(root, ctx);
        registerVariables(variables, ctx);
        validateVariables(ctx);
        if (root != null) {
            walk(root, new LinkedHashSet<>(), ctx);
        }
        return new Result(List.copyOf(ctx.errors), List.copyOf(ctx.warnings));
    }

    // ==================== 节点收集与产出声明 ====================

    private record NodeInfo(String tag, String componentCode, List<OutSchema> outputs) {
    }

    private static final class Ctx {
        final boolean allowInput;
        final List<String> errors = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();
        final Map<String, NodeInfo> nodes = new LinkedHashMap<>();
        final Map<String, ChainVariable> variables = new LinkedHashMap<>();

        Ctx(boolean allowInput) {
            this.allowInput = allowInput;
        }

        void error(String message) {
            errors.add(message);
        }

        void warn(String message) {
            if (!warnings.contains(message)) {
                warnings.add(message);
            }
        }
    }

    private void collectNodes(CmpProperty node, Ctx ctx) {
        if (node == null) {
            return;
        }
        if (!isOperator(node)) {
            String tag = tagOf(node);
            if (tag != null && !ctx.nodes.containsKey(tag)) {
                ELProperties props = node.getProperties();
                // 组件编码在 CmpProperty.id（叶子节点的 id 即组件注册名）
                String code = node.getId() != null && !node.getId().isBlank()
                    ? node.getId().trim()
                    : null;
                String data = props == null ? null : props.getData();
                ctx.nodes.put(tag, new NodeInfo(tag, code, outputsOf(code, data)));
            }
            return;
        }
        collectNodes(node.getCondition(), ctx);
        if (node.getChildren() != null) {
            for (CmpProperty child : node.getChildren()) {
                collectNodes(child, ctx);
            }
        }
    }

    /**
     * 取节点产出声明：优先节点配置级 outputs（脚本节点自报），其次组件注册表注解声明。
     */
    private List<OutSchema> outputsOf(String componentCode, String dataJson) {
        Object parsed = parseData(dataJson);
        if (parsed instanceof Map<?, ?> map && map.get("outputs") instanceof List<?> list && !list.isEmpty()) {
            List<OutSchema> declared = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> m && m.get("name") != null) {
                    String name = String.valueOf(m.get("name")).trim();
                    String type = m.get("type") == null ? "object" : String.valueOf(m.get("type"));
                    String desc = m.get("description") == null ? null : String.valueOf(m.get("description"));
                    if (!name.isEmpty()) {
                        declared.add(new OutSchema(name, type, desc));
                    }
                }
            }
            if (!declared.isEmpty()) {
                return List.copyOf(declared);
            }
        }
        if (registry != null && componentCode != null && !componentCode.isBlank()) {
            CmpSchema schema = registry.get(componentCode);
            if (schema != null && !schema.outputs().isEmpty()) {
                return schema.outputs();
            }
        }
        return List.of();
    }

    private static boolean isOperator(CmpProperty node) {
        String type = node.getType() == null ? "" : node.getType().trim().toUpperCase();
        return OPERATOR_TYPES.contains(type);
    }

    private static String tagOf(CmpProperty node) {
        ELProperties props = node.getProperties();
        if (props == null) {
            return null;
        }
        if (props.getTag() != null && !props.getTag().isBlank()) {
            return props.getTag().trim();
        }
        if (props.getId() != null && !props.getId().isBlank()) {
            return props.getId().trim();
        }
        return null;
    }

    // ==================== 变量清单校验 ====================

    private void registerVariables(List<ChainVariable> variables, Ctx ctx) {
        if (variables == null) {
            return;
        }
        for (ChainVariable variable : variables) {
            if (variable != null && variable.getName() != null && !variable.getName().isBlank()) {
                ctx.variables.put(variable.getName().trim(), variable);
            }
        }
    }

    private void validateVariables(Ctx ctx) {
        for (ChainVariable variable : ctx.variables.values()) {
            String source = variable.getSource();
            boolean bound = ChainVariable.SOURCE_BIND.equals(source) || ChainVariable.SOURCE_COMPUTED.equals(source);
            if (!bound) {
                continue;
            }
            String nodeId = variable.getNodeId();
            if (nodeId == null || nodeId.isBlank()) {
                continue;
            }
            NodeInfo info = ctx.nodes.get(nodeId);
            if (info == null) {
                ctx.error("变量 " + variable.getName() + " 绑定的来源节点 " + nodeId + " 不存在");
                continue;
            }
            OutSchema out = checkFieldExists(info, variable.getField(), "变量 " + variable.getName(), ctx);
            if (out != null && variable.getType() != null && !variable.getType().isBlank()
                && !variable.getType().equals(out.type())) {
                ctx.warn("变量 " + variable.getName() + " 声明类型 " + variable.getType()
                    + " 与来源字段 " + nodeId + "." + out.name() + " 的类型 " + out.type() + " 不一致（仅警告）");
            }
        }
    }

    /**
     * 硬查字段存在：产出声明为空时无法校验（仅提示一次），声明非空时不在清单里即报错。
     *
     * @return 命中字段的声明；未命中或无声明返回 null
     */
    private OutSchema checkFieldExists(NodeInfo info, String field, String owner, Ctx ctx) {
        if (field == null || field.isBlank()) {
            ctx.error(owner + " 未指定产出字段（来源节点 " + info.tag() + "）");
            return null;
        }
        if (info.outputs().isEmpty()) {
            ctx.warn("组件 " + (info.componentCode() == null ? info.tag() : info.componentCode())
                + " 未声明产出字段，跳过字段存在校验");
            return null;
        }
        for (OutSchema out : info.outputs()) {
            if (out.name().equals(field)) {
                return out;
            }
        }
        ctx.error(owner + " 引用了节点 " + info.tag() + " 未声明的产出字段「" + field + "」");
        return null;
    }

    // ==================== 编排树遍历（可达性） ====================

    /**
     * 遍历编排子树，返回该子树执行完后对外可见的新增节点产出集合。
     *
     * @param node    当前子树
     * @param visible 进入当前子树时的上游可见节点标识集合
     * @param ctx     校验上下文
     */
    private Set<String> walk(CmpProperty node, Set<String> visible, Ctx ctx) {
        if (node == null) {
            return Set.of();
        }
        String type = node.getType() == null ? "" : node.getType().trim().toUpperCase();
        List<CmpProperty> children = node.getChildren() == null ? List.of() : node.getChildren();
        switch (type) {
            case "THEN": {
                Set<String> current = new LinkedHashSet<>(visible);
                for (CmpProperty child : children) {
                    current.addAll(walk(child, current, ctx));
                }
                return minus(current, visible);
            }
            case "WHEN": {
                // 并行分支互不可达：各分支拿到同一份上游可见集，分支内产出互不可见
                Set<String> produced = new LinkedHashSet<>();
                for (CmpProperty child : children) {
                    produced.addAll(walk(child, visible, ctx));
                }
                return produced;
            }
            case "IF":
            case "SWITCH": {
                Set<String> base = new LinkedHashSet<>(visible);
                if (node.getCondition() != null) {
                    base.addAll(walk(node.getCondition(), visible, ctx));
                }
                Set<String> produced = new LinkedHashSet<>();
                for (CmpProperty child : children) {
                    produced.addAll(walk(child, base, ctx));
                }
                return produced;
            }
            case "FOR":
            case "WHILE":
            case "ITERATOR": {
                // 循环节点的产出（index/item）只对循环体内可见，循环体外引用标红
                Set<String> loopOutputs = new LinkedHashSet<>();
                if (node.getCondition() != null) {
                    loopOutputs.addAll(walk(node.getCondition(), visible, ctx));
                }
                Set<String> bodyVisible = new LinkedHashSet<>(visible);
                bodyVisible.addAll(loopOutputs);
                Set<String> produced = new LinkedHashSet<>();
                for (CmpProperty child : children) {
                    produced.addAll(walk(child, bodyVisible, ctx));
                }
                // 循环体产出对外可见，循环节点自身产出不外泄
                return produced;
            }
            case "CATCH": {
                Set<String> produced = new LinkedHashSet<>();
                Set<String> current = new LinkedHashSet<>(visible);
                for (CmpProperty child : children) {
                    Set<String> childProduced = walk(child, current, ctx);
                    produced.addAll(childProduced);
                    current.addAll(childProduced);
                }
                return produced;
            }
            case "AND":
            case "OR":
            case "NOT": {
                Set<String> produced = new LinkedHashSet<>();
                for (CmpProperty child : children) {
                    produced.addAll(walk(child, visible, ctx));
                }
                return produced;
            }
            default: {
                validateLeaf(node, visible, ctx);
                String tag = tagOf(node);
                return tag == null ? Set.of() : Set.of(tag);
            }
        }
    }

    private static Set<String> minus(Set<String> all, Set<String> base) {
        Set<String> result = new LinkedHashSet<>(all);
        result.removeAll(base);
        return result;
    }

    // ==================== 叶子节点参数校验 ====================

    private void validateLeaf(CmpProperty node, Set<String> visible, Ctx ctx) {
        ELProperties props = node.getProperties();
        if (props == null || props.getData() == null || props.getData().isBlank()) {
            return;
        }
        Object parsed = parseData(props.getData());
        if (parsed == null) {
            return;
        }
        String ownerTag = tagOf(node);
        String owner = "节点 " + (ownerTag == null ? "（未命名）" : ownerTag);
        walkValues(parsed, owner, visible, ctx);
    }

    private void walkValues(Object value, String owner, Set<String> visible, Ctx ctx) {
        if (value instanceof Map<?, ?> map) {
            for (Object v : map.values()) {
                walkValues(v, owner, visible, ctx);
            }
        } else if (value instanceof List<?> list) {
            for (Object v : list) {
                walkValues(v, owner, visible, ctx);
            }
        } else if (value instanceof CharSequence text) {
            validateString(text.toString(), owner, visible, ctx);
        }
    }

    /**
     * 校验文本里的 {{ }} 片段：纯路径直接查；含运算符的按表达式处理（抽路径 + 引擎语法校验）。
     */
    private void validateString(String text, String owner, Set<String> visible, Ctx ctx) {
        if (text == null || !text.contains("{{")) {
            return;
        }
        Matcher matcher = EXPR_MARKER.matcher(text);
        while (matcher.find()) {
            String inner = matcher.group(1) == null ? "" : matcher.group(1).trim();
            if (inner.isEmpty()) {
                continue;
            }
            if (inner.startsWith("$") && JsonPathSyntax.isValid(inner)) {
                validatePath(inner, owner, visible, ctx);
            } else {
                validateExpression(inner, owner, visible, ctx);
            }
        }
    }

    /**
     * 表达式校验：抽出其中的 $.nodes.<节点>.<字段> 片段逐条走 AST 校验，再把路径换成占位变量做 QLExpress 语法检查。
     */
    private void validateExpression(String expression, String owner, Set<String> visible, Ctx ctx) {
        Matcher matcher = PATH_TOKEN.matcher(expression);
        StringBuffer placeholder = new StringBuffer();
        int index = 0;
        while (matcher.find()) {
            String token = matcher.group();
            validatePath(token, owner, visible, ctx);
            matcher.appendReplacement(placeholder, Matcher.quoteReplacement("__p" + index++));
        }
        matcher.appendTail(placeholder);
        if (expressionEngine != null) {
            String syntaxError = expressionEngine.validateSyntax(placeholder.toString());
            if (syntaxError != null) {
                ctx.error(owner + " 表达式语法错误：" + syntaxError + "（表达式：" + expression + "）");
            }
        }
    }

    /**
     * 按 AST 段逐项校验一条引用路径。
     */
    private void validatePath(String path, String owner, Set<String> visible, Ctx ctx) {
        List<JsonPathSyntax.Segment> segments;
        try {
            segments = JsonPathSyntax.parse(path);
        } catch (JsonPathSyntax.InvalidPathException e) {
            ctx.error(owner + " 引用的路径不合规范：" + e.getMessage());
            return;
        }
        if (segments.isEmpty() || !(segments.get(0) instanceof JsonPathSyntax.PropertySegment rootSeg)) {
            ctx.error(owner + " 引用的路径缺少根区（" + path + "）");
            return;
        }
        String root = rootSeg.name();
        switch (root) {
            case "input" -> {
                if (!ctx.allowInput) {
                    ctx.error(owner + " 保存时不允许使用 $.input（" + path + "），必须拍平为具体上游节点");
                }
            }
            case "vars" -> validateVarsPath(path, segments, owner, visible, ctx);
            case "nodes" -> validateNodesPath(path, segments, owner, visible, ctx);
            default -> ctx.error(owner + " 的引用根区不合法「" + root + "」，只允许 nodes / vars"
                + (ctx.allowInput ? " / input" : "") + "（" + path + "）");
        }
    }

    private void validateVarsPath(String path, List<JsonPathSyntax.Segment> segments,
                                  String owner, Set<String> visible, Ctx ctx) {
        if (segments.size() < 2 || !(segments.get(1) instanceof JsonPathSyntax.PropertySegment nameSeg)) {
            ctx.error(owner + " 的变量引用缺少变量名（" + path + "）");
            return;
        }
        String name = nameSeg.name();
        ChainVariable variable = ctx.variables.get(name);
        if (variable == null) {
            ctx.error(owner + " 引用了不存在的变量「" + name + "」（" + path + "）");
            return;
        }
        boolean bound = ChainVariable.SOURCE_BIND.equals(variable.getSource())
            || ChainVariable.SOURCE_COMPUTED.equals(variable.getSource());
        if (!bound) {
            return;
        }
        String sourceNode = variable.getNodeId();
        if (sourceNode == null || sourceNode.isBlank()) {
            return;
        }
        if (!ctx.nodes.containsKey(sourceNode)) {
            ctx.error(owner + " 引用的变量「" + name + "」的来源节点 " + sourceNode + " 不存在");
            return;
        }
        if (!visible.contains(sourceNode)) {
            ctx.error(owner + " 引用的变量「" + name + "」来源节点 " + sourceNode + " 不可达（下游、并行分支或循环体外）");
        }
    }

    private void validateNodesPath(String path, List<JsonPathSyntax.Segment> segments,
                                   String owner, Set<String> visible, Ctx ctx) {
        if (segments.size() < 3
            || !(segments.get(1) instanceof JsonPathSyntax.PropertySegment tagSeg)
            || !(segments.get(2) instanceof JsonPathSyntax.PropertySegment fieldSeg)) {
            ctx.error(owner + " 的节点引用缺少节点标识或产出字段（" + path + "）");
            return;
        }
        String tag = tagSeg.name();
        String field = fieldSeg.name();
        NodeInfo info = ctx.nodes.get(tag);
        if (info == null) {
            ctx.error(owner + " 引用了不存在的节点「" + tag + "」（" + path + "）");
            return;
        }
        if (!visible.contains(tag)) {
            ctx.error(owner + " 引用了不可达节点「" + tag + "」的产出（" + path + "）");
        }
        OutSchema out = checkFieldExists(info, field, owner + " 的引用", ctx);
        // 首段声明为 object/array 时深层路径放行不校验；标量做深层访问只警告
        if (out != null && segments.size() > 3
            && !"object".equals(out.type()) && !"array".equals(out.type())) {
            ctx.warn(owner + " 对字段 " + tag + "." + field + "（声明类型 " + out.type()
                + "）做深层访问（" + path + "），类型可能不匹配");
        }
    }

    private static Object parseData(String dataJson) {
        if (dataJson == null || dataJson.isBlank()) {
            return null;
        }
        try {
            return JsonCodec.parse(dataJson);
        } catch (Exception e) {
            return null;
        }
    }
}
