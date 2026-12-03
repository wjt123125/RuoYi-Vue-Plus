package org.dromara.databus.ai.budget;

import org.dromara.databus.ai.llm.ChatRequest;
import org.dromara.databus.ai.llm.LlmModelConfig;
import org.dromara.databus.ai.prompt.PromptVariable;
import org.dromara.databus.ai.prompt.RenderedPrompt;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 输入预算守卫：在真正调用模型前拦截明显超限的 Prompt。
 * <p>
 * 预算 = 上下文窗口 - 预期输出 - 512 安全余量。上下文窗口为空或非正时跳过检查。
 * <p>
 * 只拦截，不产出 token 数写入审计——预算是估算值，审计以模型返回的 usage 为准。
 *
 * @author databus
 */
@Component
public class InputBudgetGuard {

    /**
     * 请求未指定输出上限时的兜底输出 token。
     */
    private static final int DEFAULT_MAX_OUTPUT_TOKENS = 1024;

    /**
     * 安全余量：给消息结构、模型侧模板等不可见开销留空间。
     */
    private static final int SAFETY_MARGIN_TOKENS = 512;

    /**
     * 报错时展示的最大变量数。
     */
    private static final int TOP_VARIABLE_COUNT = 3;

    /**
     * 检查输入是否超预算。
     *
     * @param cfg      模型配置快照
     * @param req      对话请求（读取输出上限）
     * @param rendered 渲染后的 Prompt
     * @throws AiInputTooLargeException 超预算时抛出
     */
    public void check(LlmModelConfig cfg, ChatRequest req, RenderedPrompt rendered) {
        Integer contextWindow = cfg == null ? null : cfg.contextWindow();
        if (contextWindow == null || contextWindow <= 0) {
            return;
        }
        int outputTokens = resolveOutputTokens(req);
        int budget = contextWindow - outputTokens - SAFETY_MARGIN_TOKENS;
        int estimate = TokenEstimator.estimateMessages(rendered.system(), rendered.user());
        if (estimate <= budget) {
            return;
        }
        throw new AiInputTooLargeException(buildMessage(estimate, budget, contextWindow, outputTokens,
            rendered.variables()));
    }

    /**
     * 输出上限：请求级优先，未指定时按兜底 1024。
     */
    private int resolveOutputTokens(ChatRequest req) {
        if (req != null && req.getMaxTokens() != null) {
            return req.getMaxTokens();
        }
        return DEFAULT_MAX_OUTPUT_TOKENS;
    }

    /**
     * 组装面向使用者的报错消息：估算值、预算构成、占用最大的 3 个变量。
     */
    private String buildMessage(int estimate, int budget, int contextWindow, int outputTokens,
                                List<PromptVariable> variables) {
        String head = String.format(
            "输入超出上下文预算：估算 %d token，预算 %d token（上下文 %d - 输出 %d - 安全余量 %d）",
            estimate, budget, contextWindow, outputTokens, SAFETY_MARGIN_TOKENS);
        if (variables == null || variables.isEmpty()) {
            return head;
        }
        String top = variables.stream()
            .sorted(Comparator.comparingInt(PromptVariable::chars).reversed())
            .limit(TOP_VARIABLE_COUNT)
            .map(variable -> variable.path() + "(" + variable.chars() + " 字符)")
            .collect(Collectors.joining("、"));
        return head + "；占用最大的变量：" + top;
    }
}