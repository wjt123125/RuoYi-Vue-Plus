package org.dromara.databus.agent.support;

import java.util.regex.Pattern;

/**
 * 统一脱敏工具：执行记录展示、会话时间线、AI 工具返回前都必须过这里。
 * <p>
 * 只遮蔽「键名明确」的凭据字段与连接串里的口令，避免误伤正常业务文本。
 *
 * @author databus
 */
public final class SensitiveMasker {

    /**
     * JSON 里键名明确的凭据字段（password / token / secret / apiKey / 连接串账号等）。
     */
    private static final Pattern SECRET_FIELD = Pattern.compile(
        "(?i)\"(password|passwd|pwd|token|secret|api_?key|access_?key|secret_?key|credentials?|authorization)\""
            + "\\s*:\\s*\"[^\"]*\"");

    /**
     * 连接串中的口令段：scheme://user:password@host。
     */
    private static final Pattern CONNECTION_PASSWORD = Pattern.compile(
        "([a-zA-Z][a-zA-Z0-9+.-]*://)([^:/@\\s]+):([^@/\\s]+)@");

    /**
     * 掩码占位。
     */
    private static final String MASK = "***";

    private SensitiveMasker() {
    }

    /**
     * 对文本做脱敏；null / 空串原样返回。
     *
     * @param text 原始文本（通常是 JSON 字符串）
     * @return 脱敏后的文本
     */
    public static String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String masked = SECRET_FIELD.matcher(text).replaceAll("\"$1\":\"" + MASK + "\"");
        return CONNECTION_PASSWORD.matcher(masked).replaceAll("$1$2:" + MASK + "@");
    }

    /**
     * 先脱敏再按字符数截断，超出时在末尾标注「已截断」。
     *
     * @param text   原始文本
     * @param maxLen 最大字符数
     * @return 脱敏并截断后的文本
     */
    public static String maskAndTruncate(String text, int maxLen) {
        String masked = mask(text);
        if (masked == null || masked.length() <= maxLen) {
            return masked;
        }
        return masked.substring(0, Math.max(0, maxLen)) + "…(已截断)";
    }

}