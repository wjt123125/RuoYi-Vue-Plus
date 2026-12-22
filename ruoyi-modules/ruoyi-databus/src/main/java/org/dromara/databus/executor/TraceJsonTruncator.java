package org.dromara.databus.executor;

import org.dromara.databus.util.JsonCodec;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 执行记录 JSON 截断器。
 * <p>
 * 节点输入/输出快照可能包含整树数据。落库列是 longtext，64KB 是自设阈值，
 * 目的是防单行膨胀与批量落库放大；超过阈值时替换为仍可被 JSON 解析的摘要对象：
 * {@code _truncated / originalChars / sha256 / preview}。
 * 只截断执行记录里的 JSON 文本，业务数据空间与明细 payload 不受影响。
 *
 * @author databus
 */
public final class TraceJsonTruncator {

    /**
     * 原样保留的字节阈值（64KB；自设上限，不是列的存储上限）。
     */
    private static final int MAX_BYTES = 65536;

    /**
     * 截断摘要中保留的前缀字符数。
     */
    private static final int PREVIEW_CHARS = 60000;

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private TraceJsonTruncator() {
    }

    /**
     * 按 UTF-8 字节数截断 JSON 文本。
     *
     * @param json 原始 JSON（可为 null/空）
     * @return 未超限时原样返回；超限时返回合法的截断摘要 JSON
     */
    public static String truncate(String json) {
        if (json == null || json.isEmpty()) {
            return json;
        }
        if (json.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES) {
            return json;
        }
        Map<String, Object> wrapper = new LinkedHashMap<>(4);
        wrapper.put("_truncated", true);
        wrapper.put("originalChars", json.length());
        wrapper.put("sha256", sha256Hex(json));
        wrapper.put("preview", preview(json));
        return JsonCodec.toJson(wrapper);
    }

    /**
     * 取前 60000 个字符；若恰好切到代理对中间则少取一个，保证预览本身是合法字符串。
     */
    private static String preview(String json) {
        int end = Math.min(PREVIEW_CHARS, json.length());
        if (end < json.length() && Character.isHighSurrogate(json.charAt(end - 1))) {
            end--;
        }
        return json.substring(0, end);
    }

    /**
     * 计算原串的 SHA-256 十六进制串（小写）。
     */
    private static String sha256Hex(String text) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8));
            char[] result = new char[bytes.length * 2];
            for (int i = 0; i < bytes.length; i++) {
                int value = bytes[i] & 0xFF;
                result[i * 2] = HEX[value >>> 4];
                result[i * 2 + 1] = HEX[value & 0x0F];
            }
            return new String(result);
        } catch (NoSuchAlgorithmException e) {
            // JDK 必然内置 SHA-256，走到这里属于运行环境异常
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}