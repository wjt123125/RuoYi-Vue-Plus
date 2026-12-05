package org.dromara.databus.connector.llm;

import org.dromara.databus.connector.Connection;
import org.dromara.databus.connector.Connector;
import org.dromara.databus.connector.ConnectorDescriptor;
import org.dromara.databus.connector.ConnectorDescriptor.ConfigField;
import org.dromara.databus.connector.ConnectorDescriptor.ConfigGroup;
import org.dromara.databus.connector.ConnectorDescriptor.Option;
import org.dromara.databus.connector.ConnectorException;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 大模型连接器（type=llm）。
 *
 * <p>职责边界：<b>只做配置载体 + 连通性测试</b>。「连接即模型」：协议、地址、密钥、
 * 供应商模型名（{@code model}）都存在这条连接里，AI 节点只引用 {@code connectionId}；
 * 真正的推理调用仍走平台的 {@code LlmClientFactory}（重试、审计、指标、结构化输出都在平台侧），
 * 不在这里再包一层客户端，避免双重抽象。
 *
 * <p>连通性测试：
 * <ul>
 *   <li>OpenAI 兼容：{@code GET {baseUrl}/models}（带 Bearer），能验证地址与密钥</li>
 *   <li>Ollama 原生：{@code GET {baseUrl}/api/tags}</li>
 * </ul>
 * 这里只验证连通性，不发 chat 请求；模型名是否可用由实际调用时供应商决定。
 *
 * @author databus
 */
public class LlmConnector implements Connector {

    /** 连接器类型标识 */
    public static final String TYPE = "llm";

    private static final String PROTOCOL_OPENAI = "openai";

    private static final String PROTOCOL_OLLAMA = "ollama";

    private static final int TIMEOUT_MS = 10_000;

    /** 失败信息里响应体最多保留的字符数（避免把大段 HTML 带进前端） */
    private static final int MAX_BODY_CHARS = 300;

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public ConnectorDescriptor describe() {
        ConnectorDescriptor descriptor = new ConnectorDescriptor();
        descriptor.setType(TYPE);
        descriptor.setLabel("大模型连接器");
        descriptor.setIcon("ph:brain");
        descriptor.setFamily("llm");

        Map<String, ConfigField> schema = descriptor.getConfigSchema();

        // ── tab：基础（连到哪、用哪个模型）──
        ConfigField protocol = ConfigField.ofString("协议", true, PROTOCOL_OPENAI);
        protocol.setWidget("SELECT");
        protocol.setOptions(List.of(
            new Option("OpenAI 兼容", PROTOCOL_OPENAI),
            new Option("Ollama 原生", PROTOCOL_OLLAMA)
        ));
        protocol.setDescription("OpenAI 兼容填到 /v1 层；Ollama 填根地址，如 http://localhost:11434");
        protocol.setGroup("main");
        protocol.setSpan(1);
        schema.put("protocol", protocol);

        ConfigField modelFamily = ConfigField.ofString("模型系列", false, "generic");
        modelFamily.setWidget("SELECT");
        modelFamily.setOptions(List.of(
            new Option("通用", "generic"),
            new Option("DeepSeek", "deepseek"),
            new Option("通义千问", "qwen"),
            new Option("OpenAI GPT", "openai"),
            new Option("Anthropic Claude", "claude"),
            new Option("Google Gemini", "gemini"),
            new Option("其他", "other")
        ));
        modelFamily.setDescription("模型所属系列，用于按家族套用更合适的提示词与默认参数；不确定时保持通用");
        modelFamily.setGroup("main");
        modelFamily.setSpan(1);
        schema.put("modelFamily", modelFamily);

        ConfigField model = ConfigField.ofString("模型名称", true, null);
        model.setWidget("TEXT");
        model.setPlaceholder("deepseek-chat");
        model.setDescription("供应商侧的模型名，调用时原样作为请求的 model 字段");
        model.setGroup("main");
        model.setSpan(2);
        schema.put("model", model);

        ConfigField baseUrl = ConfigField.ofString("服务地址", true, null);
        baseUrl.setWidget("TEXT");
        baseUrl.setPlaceholder("https://api.deepseek.com/v1");
        baseUrl.setGroup("main");
        baseUrl.setSpan(2);
        schema.put("baseUrl", baseUrl);

        ConfigField apiKey = ConfigField.ofString("API 密钥", false, null);
        apiKey.setWidget("PASSWORD");
        apiKey.sensitive();
        apiKey.setDescription("加密存放，接口不回显原文；本地 Ollama 可留空");
        apiKey.setGroup("main");
        apiKey.setSpan(2);
        schema.put("apiKey", apiKey);

        // ── tab：生成参数（连接级默认值；AI 节点显式设置时以节点为准）──
        ConfigField temperature = ConfigField.ofDouble("温度", false, null);
        temperature.setWidget("NUMBER");
        temperature.setPlaceholder("0.2");
        temperature.setDescription("采样温度，越高越发散；节点未单独设置时生效，留空按 0.2");
        temperature.setGroup("generation");
        temperature.setSpan(1);
        schema.put("temperature", temperature);

        ConfigField topP = ConfigField.ofDouble("Top P", false, null);
        topP.setWidget("NUMBER");
        topP.setPlaceholder("1.0");
        topP.setDescription("核采样阈值（0~1），通常与温度二选一调整；留空按 1.0");
        topP.setGroup("generation");
        topP.setSpan(1);
        schema.put("topP", topP);

        ConfigField topK = ConfigField.ofInt("Top K", false, null);
        topK.setWidget("NUMBER");
        topK.setDescription("仅 Ollama 生效；留空用供应商默认");
        topK.setGroup("generation");
        topK.setSpan(1);
        schema.put("topK", topK);

        ConfigField maxTokens = ConfigField.ofInt("最大输出", false, null);
        maxTokens.setWidget("NUMBER");
        maxTokens.setUnit("tokens");
        maxTokens.setDescription("单次输出上限；节点未单独设置时生效，留空按 1024");
        maxTokens.setGroup("generation");
        maxTokens.setSpan(1);
        schema.put("maxTokens", maxTokens);

        ConfigField presencePenalty = ConfigField.ofDouble("话题新鲜度惩罚", false, null);
        presencePenalty.setWidget("NUMBER");
        presencePenalty.setPlaceholder("0");
        presencePenalty.setDescription("范围 -2~2，正值鼓励引入新话题；留空按 0");
        presencePenalty.setGroup("generation");
        presencePenalty.setSpan(1);
        schema.put("presencePenalty", presencePenalty);

        ConfigField frequencyPenalty = ConfigField.ofDouble("重复词惩罚", false, null);
        frequencyPenalty.setWidget("NUMBER");
        frequencyPenalty.setPlaceholder("0");
        frequencyPenalty.setDescription("范围 -2~2，正值抑制重复用词；留空按 0");
        frequencyPenalty.setGroup("generation");
        frequencyPenalty.setSpan(1);
        schema.put("frequencyPenalty", frequencyPenalty);

        ConfigField stopSequences = ConfigField.ofArray("停止序列", false, null);
        stopSequences.setWidget("MULTISELECT");
        stopSequences.setPlaceholder("输入后回车添加");
        stopSequences.setDescription("生成内容命中任一序列即停止；一般无需填写");
        stopSequences.setGroup("generation");
        stopSequences.setSpan(2);
        schema.put("stopSequences", stopSequences);

        // ── tab：高级（输入预算、结构化能力、超时与请求透传）──
        ConfigField contextWindow = ConfigField.ofInt("上下文窗口", false, 128_000);
        contextWindow.setWidget("NUMBER");
        contextWindow.setUnit("tokens");
        contextWindow.setDescription("仅用于输入预算估算；按供应商实际窗口填写，留空按 128000 处理");
        contextWindow.setGroup("advanced");
        contextWindow.setSpan(1);
        schema.put("contextWindow", contextWindow);

        ConfigField timeoutSeconds = ConfigField.ofInt("读取超时", false, null);
        timeoutSeconds.setWidget("NUMBER");
        timeoutSeconds.setUnit("秒");
        timeoutSeconds.setDescription("节点未单独设置时生效，留空按 60 秒，上限 600 秒");
        timeoutSeconds.setGroup("advanced");
        timeoutSeconds.setSpan(1);
        schema.put("timeoutSeconds", timeoutSeconds);

        ConfigField maxToolRounds = ConfigField.ofInt("工具调用轮数", false, null);
        maxToolRounds.setWidget("NUMBER");
        maxToolRounds.setUnit("轮");
        maxToolRounds.setDescription("Agent 多轮工具调用的最大轮数；留空沿用平台全局配置");
        maxToolRounds.setGroup("advanced");
        maxToolRounds.setSpan(1);
        schema.put("maxToolRounds", maxToolRounds);

        ConfigField supportsVision = new ConfigField();
        supportsVision.setType("boolean");
        supportsVision.setLabel("支持图片输入");
        supportsVision.setDefaultValue(false);
        supportsVision.setWidget("BOOLEAN");
        supportsVision.setDescription("标记该模型能接收图片，视觉类节点据此判断可用性；默认不支持");
        supportsVision.setGroup("advanced");
        supportsVision.setSpan(1);
        schema.put("supportsVision", supportsVision);

        ConfigField jsonCapability = ConfigField.ofString("结构化输出能力", false, "object");
        jsonCapability.setWidget("SELECT");
        jsonCapability.setOptions(List.of(
            new Option("JSON 对象（推荐）", "object"),
            new Option("JSON Schema", "schema"),
            new Option("不支持（Schema 写进 Prompt）", "none")
        ));
        jsonCapability.setDescription("object 由网关保证返回 JSON；被拒绝时运行期自动降级，一般无需修改");
        jsonCapability.setGroup("advanced");
        jsonCapability.setSpan(1);
        schema.put("jsonCapability", jsonCapability);

        ConfigField reasoningParam = ConfigField.ofString("思考模式参数名", false, null);
        reasoningParam.setWidget("TEXT");
        reasoningParam.setPlaceholder("reasoning_effort");
        reasoningParam.setDescription("开启思考时写入请求体的参数名；留空表示不启用思考模式");
        reasoningParam.setGroup("advanced");
        reasoningParam.setSpan(1);
        schema.put("reasoningParam", reasoningParam);

        ConfigField reasoningValues = ConfigField.ofArray("思考模式可选值", false, null);
        reasoningValues.setWidget("MULTISELECT");
        reasoningValues.setPlaceholder("输入后回车添加，如 low / medium / high");
        reasoningValues.setDescription("该参数允许的取值列表，首个作为默认值；与参数名一起写入请求体");
        reasoningValues.setGroup("advanced");
        reasoningValues.setSpan(2);
        schema.put("reasoningValues", reasoningValues);

        ConfigField extraBody = new ConfigField();
        extraBody.setType("object");
        extraBody.setLabel("额外请求字段");
        extraBody.setWidget("JSON");
        extraBody.setPlaceholder("{\"enable_thinking\": true}");
        extraBody.setDescription("透传给供应商的额外请求字段（JSON 对象），不会覆盖平台已生成的参数；一般无需填写");
        extraBody.setGroup("advanced");
        extraBody.setSpan(2);
        schema.put("extraBody", extraBody);

        descriptor.getGroups().add(ConfigGroup.primary("main", "基础").columns(2));
        descriptor.getGroups().add(ConfigGroup.of("generation", "生成参数"));
        descriptor.getGroups().add(ConfigGroup.of("advanced", "高级"));
        return descriptor;
    }

    @Override
    public Object testConnection(Connection connection) {
        Map<String, Object> config = connection.getConfig() == null
            ? new LinkedHashMap<>() : connection.getConfig();
        String protocol = stringValue(config.get("protocol"), PROTOCOL_OPENAI);
        String baseUrl = trimTrailingSlash(stringValue(config.get("baseUrl"), null));
        String apiKey = stringValue(config.get("apiKey"), null);
        if (baseUrl == null) {
            throw new ConnectorException("LLM_CONFIG_MISSING", "服务地址（baseUrl）未配置");
        }

        boolean ollama = PROTOCOL_OLLAMA.equalsIgnoreCase(protocol);
        String url = ollama ? baseUrl + "/api/tags" : baseUrl + "/models";

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(TIMEOUT_MS);
        requestFactory.setReadTimeout(TIMEOUT_MS);
        RestClient client = RestClient.builder().requestFactory(requestFactory).build();

        try {
            RestClient.RequestHeadersSpec<?> spec = client.get().uri(url);
            if (!ollama && apiKey != null) {
                spec = spec.header("Authorization", "Bearer " + apiKey);
            }
            spec.retrieve().toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw new ConnectorException("LLM_CONNECT_FAILED",
                "HTTP " + e.getStatusCode().value() + "：" + snippet(e.getResponseBodyAsString()), e);
        } catch (Exception e) {
            // 不把 apiKey 带进异常文案（地址 + 原因足够定位）
            throw new ConnectorException("LLM_CONNECT_FAILED",
                "无法连接 " + baseUrl + "：" + e.getMessage(), e);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("protocol", protocol);
        result.put("baseUrl", baseUrl);
        result.put("message", "连接成功");
        return result;
    }

    private static String stringValue(Object value, String defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? defaultValue : text;
    }

    private static String trimTrailingSlash(String url) {
        if (url == null) {
            return null;
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String snippet(String body) {
        if (body == null) {
            return "";
        }
        String text = body.trim();
        return text.length() <= MAX_BODY_CHARS ? text : text.substring(0, MAX_BODY_CHARS) + "…";
    }
}