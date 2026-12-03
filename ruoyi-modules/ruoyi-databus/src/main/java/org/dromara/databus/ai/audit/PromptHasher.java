package org.dromara.databus.ai.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Prompt 指纹计算：只存 SHA-256 十六进制串，不落 Prompt 原文。
 * <p>
 * 指纹口径：{@code system + '\n' + user + '\n' + schema + '\n' + model}，
 * 任一为空按空串参与拼接；schema 在 text 模式下传空串。
 *
 * @author databus
 */
public final class PromptHasher {

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private PromptHasher() {
    }

    /**
     * 计算 Prompt 指纹。
     *
     * @param system    system 正文（可能为空）
     * @param user      user 正文（可能为空）
     * @param schema    Schema 文本（text 模式传空串）
     * @param model 供应商模型名
     * @return 64 位小写十六进制 SHA-256
     */
    public static String hash(String system, String user, String schema, String model) {
        String text = safe(system) + "\n" + safe(user) + "\n" + safe(schema) + "\n" + safe(model);
        return sha256Hex(text);
    }

    /**
     * 计算字符串的 SHA-256 十六进制串（小写）。
     */
    static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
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

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}