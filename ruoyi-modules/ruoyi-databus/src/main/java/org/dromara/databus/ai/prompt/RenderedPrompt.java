package org.dromara.databus.ai.prompt;

import java.util.List;

/**
 * Prompt 渲染结果。
 *
 * @param system     渲染后的 system 文本（不为 null）
 * @param user       渲染后的 user 文本（不为 null）
 * @param variables  变量列表（按首次出现顺序去重）
 * @param totalChars 渲染后 system + user 的总字符数
 * @author databus
 */
public record RenderedPrompt(String system, String user, List<PromptVariable> variables, int totalChars) {

    public RenderedPrompt {
        system = system == null ? "" : system;
        user = user == null ? "" : user;
        variables = variables == null ? List.of() : List.copyOf(variables);
    }
}