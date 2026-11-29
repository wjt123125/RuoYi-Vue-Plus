package org.dromara.databus.agent.attachment;

/**
 * 估算文本 token 数，用来判断一份文档能否整段塞进上下文。
 * <p>
 * 公式沿用 SnailAI {@code TokenAwareChunker} 的启发式：CJK 汉字按 1.5 计，
 * 连续 ASCII 字母数字按「词」计 1。它是估算不是分词，不追求和具体模型分词器一致——
 * 因为 SnailAI 后端可以绑定不同厂商的模型，固定某一款分词器反而对另一部分模型不准。
 *
 * @author databus
 */
public final class AgentTokenEstimator {

    /**
     * CJK 汉字相对 ASCII 词的权重。
     */
    private static final double CJK_WEIGHT = 1.5D;

    private AgentTokenEstimator() {
    }

    /**
     * 估算 token 数。
     *
     * @param text 文本，可为空
     * @return 估算值；空文本返回 0
     */
    public static int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int cjk = 0;
        int words = 0;
        boolean inAsciiWord = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isCjk(c)) {
                cjk++;
                inAsciiWord = false;
            } else if (isAsciiAlnum(c)) {
                if (!inAsciiWord) {
                    words++;
                    inAsciiWord = true;
                }
            } else {
                inAsciiWord = false;
            }
        }
        return (int) Math.ceil(cjk * CJK_WEIGHT) + words;
    }

    private static boolean isCjk(char c) {
        Character.UnicodeBlock block = Character.UnicodeBlock.of(c);
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
            || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
            || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
            || block == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION
            || block == Character.UnicodeBlock.HIRAGANA
            || block == Character.UnicodeBlock.KATAKANA
            || block == Character.UnicodeBlock.HANGUL_SYLLABLES;
    }

    private static boolean isAsciiAlnum(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }
}