package org.dromara.databus.component.config;

import lombok.Data;
import org.dromara.databus.component.schema.annotation.DatabusProp;
import org.dromara.databus.component.schema.enums.ExprRole;
import org.dromara.databus.component.schema.enums.WidgetKind;

/**
 * AI 推理组件（aiChat）的节点参数。
 * <p>
 * 节点只引用连接管理里的一条大模型连接（type=llm），协议、地址、密钥、模型名都在连接里；
 * Prompt 模板支持 {@code {{ $.路径 }}} 与 4 个内置变量
 * （{@code _executionId / _nodeId / _chainCode / _now}）。
 * <pre>
 * {
 *   "connectionId": "llm-3f9a1c07",
 *   "systemPrompt": "你是内容分类助手",
 *   "userPrompt": "标题：{{ $.request.title }}",
 *   "temperature": 0.2,
 *   "maxTokens": 1024,
 *   "outputMode": "json",
 *   "outputSchema": "{\"type\":\"object\",\"additionalProperties\":false,\"required\":[\"sentiment\"],\"properties\":{\"sentiment\":{\"type\":\"string\"}}}",
 *   "path": "$.aiResult",
 *   "timeoutSeconds": 60,
 *   "repairRetries": 1
 * }
 * </pre>
 *
 * @author databus
 */
@Data
public class AiChatConfig {

    /**
     * 大模型连接 ID：从连接管理里选一条已启用的 type=llm 连接；
     * 协议、地址、密钥、模型名都在连接里，节点内不重复填写。
     */
    @DatabusProp(label = "大模型连接", widget = WidgetKind.SELECT, required = true, order = 1,
        description = "选择连接管理里已启用的大模型连接；节点内不填密钥、服务地址和模型名")
    private String connectionId;

    /**
     * 系统提示词，支持 {{ $.路径 }} 与 4 个内置变量。
     */
    @DatabusProp(label = "System Prompt", widget = WidgetKind.TEXTAREA, order = 2,
        description = "支持 {{ $.路径 }} 与 4 个内置变量")
    private String systemPrompt;

    /**
     * 用户提示词（必填），支持 {{ $.路径 }} 与 4 个内置变量。
     */
    @DatabusProp(label = "User Prompt", widget = WidgetKind.TEXTAREA, required = true, order = 3,
        description = "支持 {{ $.路径 }} 与 4 个内置变量")
    private String userPrompt;

    /**
     * 采样温度；为空时兜底 0.2。
     */
    @DatabusProp(label = "温度", widget = WidgetKind.NUMBER, order = 4, placeholder = "0.2")
    private Double temperature;

    /**
     * 单次输出上限（token）；为空时兜底 1024。
     */
    @DatabusProp(label = "最大 Token", widget = WidgetKind.NUMBER, order = 5, placeholder = "1024")
    private Integer maxTokens;

    /**
     * 输出格式：json=结构化输出 / text=纯文本，缺省 json。
     */
    @DatabusProp(label = "输出格式", widget = WidgetKind.SELECT, order = 6,
        options = {
            @DatabusProp.Option(label = "JSON", value = "json"),
            @DatabusProp.Option(label = "纯文本", value = "text")
        })
    private String outputMode = "json";

    /**
     * 输出 JSON Schema（json 模式必填）。
     */
    @DatabusProp(label = "输出 Schema", widget = WidgetKind.JSON, order = 7,
        description = "json 模式必填；根必须是 object，最多两层，每个 object 需声明 additionalProperties")
    private String outputSchema;

    /**
     * 输出写入数据空间的路径（裸 JSONPath）。
     */
    @DatabusProp(label = "输出路径", exprRole = ExprRole.TARGET, required = true, order = 8,
        placeholder = "$.aiResult")
    private String path;

    /**
     * 读取超时（秒）；0 或空取默认 60 秒，上限 600。
     */
    @DatabusProp(label = "超时（秒）", widget = WidgetKind.NUMBER, order = 9,
        description = "0 或空取默认 60 秒，上限 600")
    private Integer timeoutSeconds;

    /**
     * 校验失败后的修复次数，0~2，缺省 1。
     */
    @DatabusProp(label = "修复重试", widget = WidgetKind.NUMBER, order = 10,
        description = "校验失败后的修复次数，0~2，默认 1")
    private Integer repairRetries;
}