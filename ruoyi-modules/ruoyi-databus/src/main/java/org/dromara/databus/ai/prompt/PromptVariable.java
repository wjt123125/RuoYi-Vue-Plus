package org.dromara.databus.ai.prompt;

/**
 * Prompt 中一个被替换的变量（用于输入预算审计）。
 * <p>
 * 同一路径在模板中多次出现时只保留一条，{@link #chars} 为所有出现位置替换后字符数的累加。
 *
 * @param path  JSONPath 表达式（如 {@code $.nodes.http.body}）
 * @param chars 替换后字符数合计
 * @author databus
 */
public record PromptVariable(String path, int chars) {
}