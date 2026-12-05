package org.dromara.databus.ai.llm;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.connector.Connection;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 大模型调用配置快照（不可变）。
 * <p>
 * 「连接即模型」：协议、地址、密钥、供应商模型名全部存在 {@code databus_connection} 里
 * （type=llm），AI 节点只引用 {@code connectionId}。调用前把连接配置转成不可变快照，
 * 本次调用全程只读：既避免调用过程中配置被改造成漂移，也便于审计记录当时用的是哪套配置。
 * <p>
 * {@link #version} 取连接配置内容哈希（含生成参数、超时与额外请求字段），
 * 供 {@link LlmClientFactory} 判断缓存是否过期：任一配置项变化都会让版本变化并重建客户端。
 *
 * @author databus
 */
public record LlmModelConfig(
    String connectionId,
    String connectionName,
    String protocol,
    String baseUrl,
    String model,
    String apiKey,
    String jsonCapability,
    Integer contextWindow,
    Double temperature,
    Double topP,
    Integer topK,
    Integer maxTokens,
    Double presencePenalty,
    Double frequencyPenalty,
    List<String> stopSequences,
    Integer timeoutSeconds,
    Map<String, Object> extraBody,
    long version
) {

    /**
     * 结构化输出能力的缺省值：请求带 {@code response_format=json_object}，
     * Schema 由本地校验兜底；网关不支持时运行期降级到 none（把 Schema 写进 Prompt）。
     * 连接的高级配置可覆盖。
     */
    private static final String DEFAULT_JSON_CAPABILITY = "object";

    /**
     * 上下文窗口缺省值：默认按 128K 估算，仅用于输入预算。
     * 连接的高级配置可覆盖。
     */
    private static final int DEFAULT_CONTEXT_WINDOW = 128_000;

    private static final int MIN_CONTEXT_WINDOW = 1_024;

    /**
     * 连接配置转快照。
     * <p>
     * 连接里的 config 已由平台层把 credentials（apiKey）解密后合并进来，
     * 因此这里直接按 key 取即可，不需要再关心加密字段。
     *
     * @param connection 运行时连接，不可为 null
     * @return 不可变配置快照
     */
    public static LlmModelConfig from(Connection connection) {
        if (connection == null) {
            throw new IllegalArgumentException("大模型连接不能为空");
        }
        Map<String, Object> config = connection.getConfig() == null ? Map.of() : connection.getConfig();
        String model = stringValue(config.get("model"), null);
        if (model == null) {
            throw new ServiceException("大模型连接未配置模型名称: " + connection.getName());
        }
        return new LlmModelConfig(
            connection.getId(),
            connection.getName(),
            stringValue(config.get("protocol"), "openai"),
            stringValue(config.get("baseUrl"), null),
            model,
            stringValue(config.get("apiKey"), null),
            capability(config.get("jsonCapability")),
            contextWindow(config.get("contextWindow")),
            rangeDouble(config.get("temperature"), 0, 2),
            rangeDouble(config.get("topP"), 0, 1),
            positiveInt(config.get("topK")),
            positiveInt(config.get("maxTokens")),
            rangeDouble(config.get("presencePenalty"), -2, 2),
            rangeDouble(config.get("frequencyPenalty"), -2, 2),
            stringList(config.get("stopSequences")),
            positiveInt(config.get("timeoutSeconds")),
            objectMap(config.get("extraBody")),
            config.hashCode()
        );
    }

    /**
     * 结构化输出能力：只接受 schema / object / none，其它值或留空按 object。
     */
    private static String capability(Object value) {
        String text = stringValue(value, DEFAULT_JSON_CAPABILITY).toLowerCase();
        return "schema".equals(text) || "object".equals(text) || "none".equals(text)
            ? text : DEFAULT_JSON_CAPABILITY;
    }

    /**
     * 上下文窗口：连接未填或非法时按 128K；低于 1K 视为误填。
     */
    private static int contextWindow(Object value) {
        if (value == null) {
            return DEFAULT_CONTEXT_WINDOW;
        }
        try {
            int parsed = Integer.parseInt(String.valueOf(value).trim());
            return parsed >= MIN_CONTEXT_WINDOW ? parsed : DEFAULT_CONTEXT_WINDOW;
        } catch (NumberFormatException e) {
            return DEFAULT_CONTEXT_WINDOW;
        }
    }

    /**
     * 读取范围内的浮点值：缺省、非法或越界一律返回 null，由调用方按节点默认值兜底。
     */
    private static Double rangeDouble(Object value, double min, double max) {
        if (value == null) {
            return null;
        }
        try {
            double parsed = Double.parseDouble(String.valueOf(value).trim());
            return parsed >= min && parsed <= max ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 读取正整数：缺省或非法返回 null。
     */
    private static Integer positiveInt(Object value) {
        if (value == null) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(String.valueOf(value).trim());
            return parsed > 0 ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 读取字符串列表（停止序列）：兼容数组与逗号/换行分隔的文本，空白项丢弃。
     */
    private static List<String> stringList(Object value) {
        if (value == null) {
            return null;
        }
        List<String> items = new ArrayList<>();
        if (value instanceof Collection<?> collection) {
            for (Object item : collection) {
                addNonBlank(items, item);
            }
        } else if (value instanceof String text) {
            for (String item : text.split("[,，\\n]")) {
                addNonBlank(items, item);
            }
        } else {
            addNonBlank(items, value);
        }
        return items.isEmpty() ? null : List.copyOf(items);
    }

    private static void addNonBlank(List<String> items, Object value) {
        if (value == null) {
            return;
        }
        String text = String.valueOf(value).trim();
        if (!text.isEmpty()) {
            items.add(text);
        }
    }

    /**
     * 读取键值对（额外请求字段）：只接受对象结构，键转字符串。
     */
    private static Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> map) || map.isEmpty()) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, val) -> {
            String text = key == null ? "" : String.valueOf(key).trim();
            if (!text.isEmpty()) {
                result.put(text, val);
            }
        });
        return result.isEmpty() ? null : Collections.unmodifiableMap(result);
    }

    /**
     * 读取连接配置里的字符串值，空白按缺失处理。
     */
    private static String stringValue(Object value, String defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? defaultValue : text;
    }
}