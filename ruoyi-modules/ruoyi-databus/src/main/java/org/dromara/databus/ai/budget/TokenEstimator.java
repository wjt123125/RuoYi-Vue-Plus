package org.dromara.databus.ai.budget;

/**
 * Token 估算工具（无状态）。
 * <p>
 * 不依赖 tokenizer（各家不同、引入成本高），按字符类近似：
 * <ul>
 *     <li>CJK 字符（中日韩统一表意文字、扩展 A、CJK 符号与标点、全角字符）每字 1 token；</li>
 *     <li>其余非空白字符每 4 个 1 token（向上取整）；</li>
 *     <li>空白不计。</li>
 * </ul>
 * 估算只要用于「拦截明显超限」，偏保守即可，不用于精确计费。
 *
 * @author databus
 */
public final class TokenEstimator {

    private TokenEstimator() {
    }

    /**
     * 估算单段文本的 token 数。
     */
    public static int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int cjk = 0;
        int other = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isCjk(c)) {
                cjk++;
            } else if (!Character.isWhitespace(c)) {
                other++;
            }
        }
        return cjk + (other + 3) / 4;
    }

    /**
     * 估算一次对话输入的 token 数：system + user，另加每条消息 4 token 的结构开销（共两条消息 8）。
     */
    public static int estimateMessages(String system, String user) {
        return estimate(system) + estimate(user) + 8;
    }

    /**
     * 是否 CJK 字符（含全角）。
     */
    private static boolean isCjk(char c) {
        return (c >= '\u4E00' && c <= '\u9FFF')
            || (c >= '\u3400' && c <= '\u4DBF')
            || (c >= '\u3000' && c <= '\u303F')
            || (c >= '\uFF00' && c <= '\uFFEF');
    }
}