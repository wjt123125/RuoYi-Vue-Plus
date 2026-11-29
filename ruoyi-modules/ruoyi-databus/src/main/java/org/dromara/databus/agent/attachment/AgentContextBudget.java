package org.dromara.databus.agent.attachment;

import lombok.RequiredArgsConstructor;
import org.dromara.databus.config.properties.DatabusAgentProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 上下文预算：判断一份文档能否整段注入，超预算时按段落挑选节选。
 * <p>
 * 这里刻意不做向量检索——SnailAI 的 OpenAPI 没有检索入口，而给每个会话的临时文档
 * 建索引既费 embedding 又要生命周期管理。用「关键词覆盖度 + 贪心装填」足够解决
 * 「文档太长，模型只看到开头」的问题，且零外部依赖、结果可解释。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class AgentContextBudget {

    /**
     * 单个节选块的目标 token 上限：块太大不利于挑选，太小会打碎语义。
     */
    private static final int CHUNK_TARGET_TOKENS = 400;

    /**
     * 预算下限：模型窗口配错时也别让文档一个字都进不去。
     */
    private static final int MIN_BUDGET_TOKENS = 1000;

    private final DatabusAgentProperties properties;

    /**
     * 可用注入预算（token）。
     *
     * @return 预算值
     */
    public int budgetTokens() {
        DatabusAgentProperties.Attachment cfg = properties.getAttachment();
        int window = cfg.getContextWindow();
        int usable = window - cfg.getOutputReserve() - cfg.getFixedOverhead();
        int budget = (int) Math.floor(usable * cfg.getInlineRatio());
        return Math.max(MIN_BUDGET_TOKENS, budget);
    }

    /**
     * 在预算内返回文档正文：放得下就全文，放不下就按问题相关度选段。
     *
     * @param markdown 文档正文
     * @param question 本轮用户问题，可为空（为空时按文档顺序取前面的段落）
     * @return 可直接注入 content 的正文
     */
    public String fit(String markdown, String question) {
        if (!StringUtils.hasText(markdown)) {
            return "";
        }
        int budget = budgetTokens();
        if (AgentTokenEstimator.estimate(markdown) <= budget) {
            return markdown;
        }
        List<String> chunks = split(markdown);
        if (chunks.isEmpty()) {
            return markdown;
        }
        List<Integer> order = rank(chunks, question);
        StringBuilder picked = new StringBuilder();
        int used = 0;
        int count = 0;
        for (Integer index : order) {
            String chunk = chunks.get(index);
            int chunkTokens = AgentTokenEstimator.estimate(chunk);
            if (used + chunkTokens > budget) {
                continue;
            }
            if (picked.length() > 0) {
                picked.append("\n\n");
            }
            picked.append(chunk);
            used += chunkTokens;
            count++;
        }
        if (count == 0) {
            // 一段都装不下时退化为「按顺序截到预算」，但仍明确告知是节选
            String head = markdown.substring(0, Math.min(markdown.length(), budget * 2));
            picked.append(head);
            count = 1;
        }
        return "（文档较长，以下为节选：共 " + chunks.size() + " 段，已选 " + count
            + " 段。如需其他部分请告诉我要看哪一节。）\n\n" + picked;
    }

    /**
     * 按空行切段，段落过大时按行再切，保证每块不超过目标 token。
     */
    private List<String> split(String markdown) {
        List<String> chunks = new ArrayList<>();
        for (String paragraph : markdown.split("\\n\\s*\\n")) {
            String trimmed = paragraph.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (AgentTokenEstimator.estimate(trimmed) <= CHUNK_TARGET_TOKENS) {
                chunks.add(trimmed);
                continue;
            }
            StringBuilder buffer = new StringBuilder();
            for (String line : trimmed.split("\\n")) {
                buffer.append(line).append('\n');
                if (AgentTokenEstimator.estimate(buffer.toString()) >= CHUNK_TARGET_TOKENS) {
                    chunks.add(buffer.toString().trim());
                    buffer.setLength(0);
                }
            }
            if (buffer.length() > 0) {
                chunks.add(buffer.toString().trim());
            }
        }
        return chunks;
    }

    /**
     * 按与问题的关键词重合度排序；问题为空时保持原顺序。
     */
    private List<Integer> rank(List<String> chunks, String question) {
        List<Integer> order = new ArrayList<>(chunks.size());
        if (!StringUtils.hasText(question)) {
            for (int i = 0; i < chunks.size(); i++) {
                order.add(i);
            }
            return order;
        }
        String normalizedQuestion = question.toLowerCase(Locale.ROOT);
        List<String> tokens = tokensOf(normalizedQuestion);
        final double[] scores = new double[chunks.size()];
        for (int i = 0; i < chunks.size(); i++) {
            String chunk = chunks.get(i).toLowerCase(Locale.ROOT);
            double score = 0;
            for (String token : tokens) {
                if (chunk.contains(token)) {
                    score += token.length();
                }
            }
            scores[i] = score;
        }
        for (int i = 0; i < chunks.size(); i++) {
            order.add(i);
        }
        order.sort((a, b) -> Double.compare(scores[b], scores[a]));
        return order;
    }

    /**
     * 关键词切分：拉丁文按空白/标点切词，中文没有空格，补 2-gram。
     */
    private List<String> tokensOf(String text) {
        List<String> tokens = new ArrayList<>();
        for (String token : text.split("[\\s\\p{Punct}]+")) {
            if (token.length() >= 2) {
                tokens.add(token);
            }
        }
        for (int i = 0; i + 1 < text.length(); i++) {
            if (isCjk(text.charAt(i)) && isCjk(text.charAt(i + 1))) {
                tokens.add(text.substring(i, i + 2));
            }
        }
        return tokens;
    }

    private boolean isCjk(char c) {
        return c >= 0x4E00 && c <= 0x9FFF;
    }
}