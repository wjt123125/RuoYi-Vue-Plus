package org.dromara.databus.expression;

import com.ql.util.express.DefaultContext;
import com.ql.util.express.ExpressRunner;
import com.ql.util.express.config.QLExpressRunStrategy;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.context.DatabusContext;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 表达式求值引擎（QLExpress）。
 * <p>
 * 实现规矩：
 * <ul>
 *     <li>JSONPath 不交给引擎：先把表达式里的 {@code {{ $.nodes.<节点>.<字段> }}} 片段按上下文求值，
 *     替换成绑定变量（{@code __p0} 等）再喂给 QLExpress；</li>
 *     <li>安全：开启禁反射 / 禁危险方法 / 禁危险构造开关，只注册白名单函数
 *     （{@link ExpressionFunctions}）；</li>
 *     <li>超时：默认 {@value #DEFAULT_TIMEOUT_MS} 毫秒，防止死循环拖垮执行线程。</li>
 * </ul>
 * v1 能力：比较、逻辑（{@code && || !}）、算术、字符串拼接 + 白名单函数。
 *
 * @author databus
 */
@Slf4j
@Component
public class ExpressionEngine {

    /** 默认求值超时（毫秒） */
    public static final long DEFAULT_TIMEOUT_MS = 3000L;

    /** 路径片段标记：{{ $.nodes.<节点>.<字段> }} */
    private static final Pattern PATH_MARKER = Pattern.compile("\\{\\{(.*?)}}", Pattern.DOTALL);

    private final ExpressRunner runner;

    public ExpressionEngine() {
        // 安全开关：禁反射 / 危险方法 / 危险构造（全局静态开关，与 LiteFlow 的 EL 求值不冲突）
        QLExpressRunStrategy.setForbidInvokeSecurityRiskMethods(true);
        QLExpressRunStrategy.setForbidInvokeSecurityRiskConstructors(true);
        this.runner = new ExpressRunner();
        registerWhitelistFunctions(this.runner);
    }

    /**
     * 按默认超时求值表达式。
     *
     * @param expression 表达式文本，路径用 {@code {{ $.vars.x }}} / {@code {{ $.nodes.n.f }}} 片段
     * @param context    数据总线上下文（用于求值路径片段）
     * @return 求值结果（保留原始类型：布尔/数字/字符串/对象）
     */
    public Object evaluate(String expression, DatabusContext context) {
        return evaluate(expression, context, DEFAULT_TIMEOUT_MS);
    }

    /**
     * 只做语法校验（编译期检查，不执行、不读上下文），合法返回 null，不合法返回原因。
     * <p>
     * 调用方需先把表达式里的 {@code {{ $.nodes.<节点>.<字段> }}} 片段替换成占位变量名（如 {@code __p0}）。
     */
    public String validateSyntax(String expression) {
        if (expression == null || expression.isBlank()) {
            return "表达式不能为空";
        }
        try {
            runner.parseInstructionSet(expression);
            return null;
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    /**
     * 按指定超时求值表达式。
     */
    public Object evaluate(String expression, DatabusContext context, long timeoutMs) {
        if (expression == null || expression.isBlank()) {
            throw new ServiceException("表达式不能为空");
        }
        Map<String, Object> bindings = new LinkedHashMap<>();
        String processed = bindPathSnippets(expression, context, bindings);
        return execute(processed, bindings, expression, timeoutMs);
    }

    /**
     * 把表达式里的 {@code {{ $.nodes.<节点>.<字段> }}} 片段逐个求值，替换成引擎变量名（{@code __p0}、{@code __p1}…）。
     * <p>
     * 路径求值失败（路径不存在 / 来源节点未执行）直接抛出，快速失败。
     */
    private String bindPathSnippets(String expression, DatabusContext context, Map<String, Object> bindings) {
        Matcher matcher = PATH_MARKER.matcher(expression);
        StringBuilder sb = new StringBuilder();
        int index = 0;
        while (matcher.find()) {
            String path = matcher.group(1) == null ? "" : matcher.group(1).trim();
            String varName = "__p" + index++;
            Object value;
            try {
                value = context.resolve("{{ " + path + " }}");
            } catch (ServiceException e) {
                // 来源节点未执行等业务异常原样上抛，保留明确原因
                throw e;
            } catch (RuntimeException e) {
                throw new ServiceException("表达式路径求值失败: " + path + "（" + e.getMessage() + "）", e);
            }
            bindings.put(varName, value);
            matcher.appendReplacement(sb, Matcher.quoteReplacement(varName));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    /**
     * 执行已替换路径片段的表达式（供内部与单测直接调用）。
     */
    Object execute(String processedExpression, Map<String, Object> bindings, String original, long timeoutMs) {
        DefaultContext<String, Object> expressContext = new DefaultContext<>();
        expressContext.putAll(bindings);
        List<String> errors = new ArrayList<>();
        try {
            Object result = runner.execute(processedExpression, expressContext, errors, true, false, timeoutMs);
            if (errors != null && !errors.isEmpty()) {
                throw new ServiceException("表达式求值失败: " + String.join("; ", errors) + "，表达式: " + original);
            }
            return result;
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            log.warn("[databus-expression] 求值失败 expression={}, error={}", original, e.getMessage());
            throw new ServiceException("表达式求值失败: " + e.getMessage() + "，表达式: " + original, e);
        }
    }

    /**
     * 注册 v1 函数白名单（string 常用 / 日期格式化 / math），引擎里不存在其它可调用方法。
     */
    private static void registerWhitelistFunctions(ExpressRunner runner) {
        ExpressionFunctions fn = ExpressionFunctions.INSTANCE;
        Class<?>[] two = {Object.class, Object.class};
        Class<?>[] one = {Object.class};
        try {
            register(runner, "contains", fn, "contains", two);
            register(runner, "startsWith", fn, "startsWith", two);
            register(runner, "endsWith", fn, "endsWith", two);
            register(runner, "length", fn, "length", one);
            register(runner, "trim", fn, "trim", one);
            register(runner, "lower", fn, "lower", one);
            register(runner, "upper", fn, "upper", one);
            register(runner, "substring", fn, "substring", new Class<?>[]{Object.class, Object.class, Object.class});
            register(runner, "concat", fn, "concat", two);
            register(runner, "formatDate", fn, "formatDate", two);
            register(runner, "now", fn, "now", new Class<?>[0]);
            register(runner, "abs", fn, "abs", one);
            register(runner, "round", fn, "round", one);
            register(runner, "floor", fn, "floor", one);
            register(runner, "ceil", fn, "ceil", one);
            register(runner, "max", fn, "max", two);
            register(runner, "min", fn, "min", two);
        } catch (Exception e) {
            throw new IllegalStateException("表达式函数白名单注册失败: " + e.getMessage(), e);
        }
    }

    /**
     * 注册单个白名单函数；引擎内置同名函数（如 round / abs / max）已安全存在时跳过，不重复注册。
     */
    private static void register(ExpressRunner runner, String name, Object service, String method,
                                 Class<?>[] argTypes) throws Exception {
        if (runner.getFunction(name) != null) {
            return;
        }
        runner.addFunctionOfServiceMethod(name, service, method, argTypes, null);
    }
}
