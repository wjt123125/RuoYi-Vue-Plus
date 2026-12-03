package org.dromara.databus.ai.prompt;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.context.DatabusContext;
import org.dromara.databus.util.JsonCodec;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prompt 模板渲染器。
 * <p>
 * 渲染分两步，顺序不能颠倒：
 * <ol>
 *     <li>替换内置变量 {@code {{_executionId}} / {{_nodeId}} / {{_chainCode}} / {{_now}}}
 *     （允许花括号内有空格），缺失时用空串，不算错误；</li>
 *     <li>替换数据空间表达式 {@code {{ $.path }} / {{ $i }}}，逐个交给
 *     {@link DatabusContext#resolve(Object)} 求值（它处理循环索引）。</li>
 * </ol>
 * 内置变量先替换掉，后续路径正则只匹配 {@code $} 开头，不会被误伤。
 * <p>
 * 不打印 Prompt 正文；只记录变量路径与字符数用于输入预算。
 *
 * @author databus
 */
@Component
public class PromptRenderer {

    /**
     * 内置变量：{{ _executionId }}，允许花括号内空格。
     */
    private static final Pattern BUILTIN_PATTERN = Pattern.compile("\\{\\{\\s*(_[A-Za-z0-9_]+)\\s*}}");

    /**
     * 数据空间表达式：{{ $.a.b }} / {{ $i }}，内部不允许再出现花括号。
     */
    private static final Pattern PATH_PATTERN = Pattern.compile("\\{\\{\\s*(\\$[^{}]*?)\\s*}}");

    /**
     * 自动填充的当前时间变量名。
     */
    private static final String NOW_KEY = "_now";

    /**
     * 渲染 Prompt。
     *
     * @param systemTemplate system 模板
     * @param userTemplate   user 模板
     * @param context        数据上下文
     * @param builtins       内置变量（_executionId/_nodeId/_chainCode/_now 等），可空
     * @return 渲染结果，含变量统计
     * @throws ServiceException 路径不存在或取值为空
     */
    public RenderedPrompt render(String systemTemplate, String userTemplate,
                                 DatabusContext context, Map<String, String> builtins) {
        Map<String, String> builtinValues = builtins == null ? Map.of() : builtins;
        Map<String, Integer> charTotals = new LinkedHashMap<>();
        String system = renderText(systemTemplate, context, builtinValues, charTotals);
        String user = renderText(userTemplate, context, builtinValues, charTotals);
        List<PromptVariable> variables = charTotals.entrySet().stream()
            .map(entry -> new PromptVariable(entry.getKey(), entry.getValue()))
            .toList();
        return new RenderedPrompt(system, user, variables, system.length() + user.length());
    }

    /**
     * 渲染单个模板：先内置变量，再数据空间表达式。
     */
    private String renderText(String template, DatabusContext context,
                              Map<String, String> builtins, Map<String, Integer> charTotals) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        return replacePaths(replaceBuiltins(template, builtins), context, charTotals);
    }

    /**
     * 替换内置变量；map 无该 key 时用空串，_now 未提供时自动取当前时间。
     */
    private String replaceBuiltins(String template, Map<String, String> builtins) {
        Matcher matcher = BUILTIN_PATTERN.matcher(template);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String value = builtins.get(name);
            if (value == null && NOW_KEY.equals(name)) {
                value = LocalDateTime.now().toString();
            }
            matcher.appendReplacement(builder, Matcher.quoteReplacement(value == null ? "" : value));
        }
        matcher.appendTail(builder);
        return builder.toString();
    }

    /**
     * 替换数据空间表达式；同一路径多次出现累加 chars 但只保留一条。
     */
    private String replacePaths(String text, DatabusContext context, Map<String, Integer> charTotals) {
        Matcher matcher = PATH_PATTERN.matcher(text);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            String expr = matcher.group(1);
            Object value;
            try {
                // context.resolve 约定传入完整片段（含 {{ }}）：整字段单表达式会保留原始类型
                // 循环下标 $i 需先直接取值，包进 {{ }} 后会被当成 JSONPath 而报错
                Integer loopIndex = context.directLoopIndex(expr);
                value = loopIndex != null ? loopIndex : context.resolve(matcher.group());
            } catch (RuntimeException e) {
                // 保留原始异常（含 JSONPath 细节），并把表达式带进消息便于定位
                throw new ServiceException("Prompt 变量解析失败: " + expr, e);
            }
            String replacement = toText(expr, value);
            charTotals.merge(expr, replacement.length(), Integer::sum);
            matcher.appendReplacement(builder, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(builder);
        return builder.toString();
    }

    /**
     * 求值结果转文本：字符串原样，数字/布尔 toString，其余对象序列化为 JSON。
     */
    private String toText(String expr, Object value) {
        if (value == null) {
            throw new ServiceException("Prompt 变量取值为空: " + expr);
        }
        if (value instanceof String str) {
            if (str.isEmpty()) {
                throw new ServiceException("Prompt 变量取值为空: " + expr);
            }
            return str;
        }
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        return JsonCodec.toJson(value);
    }
}