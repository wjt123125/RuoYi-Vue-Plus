package org.dromara.databus.script;

import jakarta.annotation.Resource;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.ai.audit.AiCallAuditor;
import org.dromara.databus.ai.audit.PromptHasher;
import org.dromara.databus.ai.budget.AiInputTooLargeException;
import org.dromara.databus.ai.budget.InputBudgetGuard;
import org.dromara.databus.ai.llm.ChatMessage;
import org.dromara.databus.ai.llm.ChatRequest;
import org.dromara.databus.ai.llm.ChatResponse;
import org.dromara.databus.ai.llm.LlmClientFactory;
import org.dromara.databus.ai.llm.LlmClientFactory.LlmHandle;
import org.dromara.databus.ai.llm.LlmException;
import org.dromara.databus.ai.llm.LlmModelConfig;
import org.dromara.databus.ai.llm.LlmRetryExecutor;
import org.dromara.databus.ai.llm.ResponseFormat;
import org.dromara.databus.ai.prompt.PromptRenderer;
import org.dromara.databus.ai.prompt.RenderedPrompt;
import org.dromara.databus.ai.schema.AbilityDowngradeService;
import org.dromara.databus.ai.schema.AiOutputResult;
import org.dromara.databus.ai.schema.JsonSchemaGuard;
import org.dromara.databus.ai.schema.JsonSchemaValidatorService;
import org.dromara.databus.ai.schema.SchemaInPromptBuilder;
import org.dromara.databus.ai.schema.SchemaRepairLoop;
import org.dromara.databus.ai.schema.SchemaRepairLoop.RepairRequest;
import org.dromara.databus.ai.schema.SchemaValidationException;
import org.dromara.databus.component.DatabusNodeComponent;
import org.dromara.databus.component.schema.annotation.DatabusCmp;
import org.dromara.databus.component.schema.annotation.DatabusProp;
import org.dromara.databus.component.schema.enums.ExprRole;
import org.dromara.databus.component.schema.enums.WidgetKind;
import org.dromara.databus.domain.DatabusAiCall;
import org.dromara.databus.executor.trace.ExecutionTrace;
import org.dromara.databus.util.JsonCodec;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * AI 推理组件（注册名 {@code aiChat}）。
 * <p>
 * 调用连接管理里配置的大模型连接：按 Prompt 模板渲染上游数据，输出纯文本或
 * 符合 JSON Schema 的结构化对象，写入数据空间指定路径。
 * <p>
 * 关键约束：
 * <ul>
 *     <li>节点内只有大模型连接 connectionId 与 Prompt，不含密钥/地址/模型名；连接停用或不存在由工厂拒绝；</li>
 *     <li>输入预算在最终 system（可能已追加 Schema 指令）确定后再算，超限直接失败；</li>
 *     <li>模型不支持 {@code response_format} 时按能力只降一档（schema→object→none），
 *     清缓存后重试一次；降级重试与校验修复重试分开计数；</li>
 *     <li>每次 API 尝试都写一行 databus_ai_call 审计，审计失败只 warn，绝不影响节点结果；</li>
 *     <li>任何失败都不写数据空间，确保下游拿不到半成品。</li>
 * </ul>
 *
 * @author databus
 */
@Slf4j
@DatabusCmp(
    code = "aiChat",
    name = "AI 推理",
    shortName = "AI 推理",
    icon = "ph:sparkle",
    color = "#8b5cf6",
    group = "ai",
    sort = 10,
    description = "调用连接管理里配置的大模型连接，按 Prompt 渲染上游数据，输出文本或结构化 JSON 并写入数据空间",
    cfg = AiChatComponent.Cfg.class,
    dataExample = "{\"title\":\"示例标题\",\"sentiment\":\"positive\"}"
)
public class AiChatComponent extends DatabusNodeComponent {

    /**
     * 纯文本输出模式。
     */
    private static final String MODE_TEXT = "text";

    /**
     * 读取超时上限（秒）。
     */
    private static final int MAX_TIMEOUT_SECONDS = 600;

    /**
     * 默认采样温度。
     */
    private static final double DEFAULT_TEMPERATURE = 0.2;

    /**
     * 默认单次输出上限（token）。
     */
    private static final int DEFAULT_MAX_TOKENS = 1024;

    /**
     * 默认读取超时（秒）。
     */
    private static final int DEFAULT_TIMEOUT_SECONDS = 60;

    /**
     * 默认校验修复次数。
     */
    private static final int DEFAULT_REPAIR_RETRIES = 1;

    /**
     * 错误原因展示长度。
     */
    private static final int MAX_ERROR_REASON_LENGTH = 200;

    /**
     * 模型不支持 response_format 的错误码。
     */
    private static final String ERROR_FORMAT_UNSUPPORTED = "RESPONSE_FORMAT_UNSUPPORTED";

    /**
     * 审计状态（成功响应）。
     */
    private static final String STATUS_SUCCESS = "SUCCESS";

    /**
     * 审计状态（输出不符合 Schema）。
     */
    private static final String STATUS_INVALID = "INVALID";

    /**
     * 审计状态（调用失败）。
     */
    private static final String STATUS_ERROR = "ERROR";

    /**
     * Jackson 用于把 Schema 文本转 JsonNode 与节点结果转 Map（与校验库 3.0.x 同为 Jackson 3）。
     */
    private static final ObjectMapper JACKSON = new ObjectMapper();

    @Resource
    private LlmClientFactory llmClientFactory;

    @Resource
    private LlmRetryExecutor llmRetryExecutor;

    @Resource
    private PromptRenderer promptRenderer;

    @Resource
    private InputBudgetGuard inputBudgetGuard;

    @Resource
    private JsonSchemaValidatorService jsonSchemaValidatorService;

    @Resource
    private AbilityDowngradeService abilityDowngradeService;

    @Resource
    private AiCallAuditor aiCallAuditor;

    @Override
    public void process() throws Exception {
        Cfg cfg = this.getCmpData(Cfg.class);
        validateConfig(cfg);

        String connectionId = trim(cfg.getConnectionId());
        boolean textMode = MODE_TEXT.equalsIgnoreCase(trim(cfg.getOutputMode()));
        JsonNode outputSchema = textMode ? null : parseOutputSchema(cfg.getOutputSchema());
        if (!textMode) {
            JsonSchemaGuard.check(outputSchema);
        }

        LlmHandle handle = llmClientFactory.getHandle(connectionId);
        Double temperature = resolveTemperature(cfg, handle.config());
        Integer maxTokens = resolveMaxTokens(cfg, handle.config());
        Integer timeoutSeconds = resolveTimeout(cfg.getTimeoutSeconds(), handle.config());
        int repairRetries = cfg.getRepairRetries() == null ? DEFAULT_REPAIR_RETRIES : cfg.getRepairRetries();

        RenderedPrompt rendered = promptRenderer.render(cfg.getSystemPrompt(), cfg.getUserPrompt(),
            this.getDatabusContext(), buildBuiltins());
        AuditState audit = new AuditState(executionId(), recordId(), chainCode(), this.getTag());

        try {
            CallPlan plan = buildPlan(handle, rendered, outputSchema, textMode,
                temperature, maxTokens, timeoutSeconds, repairRetries);
            AiOutputResult result;
            try {
                result = executePlan(plan, audit);
            } catch (LlmException e) {
                // 模型不支持所请求的 response_format：能力降一档、清缓存、按新能力重试一次
                if (!ERROR_FORMAT_UNSUPPORTED.equals(e.getErrorCode())
                    || !abilityDowngradeService.downgradeOnUnsupported(plan.handle().config(), plan.capability())) {
                    throw e;
                }
                llmClientFactory.evict(connectionId);
                LlmHandle downgraded = llmClientFactory.getHandle(connectionId);
                plan = buildPlan(downgraded, rendered, outputSchema, textMode,
                    temperature, maxTokens, timeoutSeconds, repairRetries);
                result = executePlan(plan, audit);
            }

            Map<String, Object> value = textMode
                ? Map.of("text", result.rawText() == null ? "" : result.rawText())
                : toResultMap(result);
            // 修复过程中产生的前序成功行只是「拿到了响应」，最终结果以下一次为准
            markSupersededSuccessRows(audit);
            save(cfg.getPath().trim(), value);
            resultSummary("AI 输出 " + length(result.rawText()) + " 字符");
        } catch (SchemaValidationException e) {
            markSuccessRowsInvalid(audit, joinErrors(e.getErrors()));
            throw new ServiceException("输出不符合 Schema：" + joinErrors(e.getErrors()) + "；请检查模型输出或调大 maxTokens");
        } catch (AiInputTooLargeException e) {
            // 消息已含输入预算与占用最大的变量，原样交给上层展示
            throw e;
        } catch (LlmException e) {
            throw new ServiceException("AI 调用失败：" + e.getErrorCode()
                + "，HTTP " + e.getHttpStatus() + "，latencyMs=" + e.getLatencyMs());
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            // 不打印 Prompt / 响应正文 / 密钥；只记录异常类型与简短原因
            log.error("[databus] aiChat 执行异常 tag={}, connectionId={}, type={}",
                this.getTag(), connectionId, e.getClass().getName(), e);
            throw new ServiceException("AI 节点内部异常：" + e.getClass().getSimpleName()
                + "，" + brief(e.getMessage()));
        }
    }

    /**
     * 必填项校验：模型、用户提示词、输出路径；json 模式额外校验 Schema。
     */
    private void validateConfig(Cfg cfg) {
        if (cfg == null) {
            throw new ServiceException("AI 推理组件缺少配置（tag=" + this.getTag() + "）");
        }
        if (isBlank(cfg.getConnectionId())) {
            throw new ServiceException("AI 推理组件未选择大模型连接（tag=" + this.getTag() + "）");
        }
        if (isBlank(cfg.getUserPrompt())) {
            throw new ServiceException("AI 推理组件缺少 User Prompt（tag=" + this.getTag() + "）");
        }
        if (isBlank(cfg.getPath())) {
            throw new ServiceException("AI 推理组件缺少输出路径（tag=" + this.getTag() + "）");
        }
        boolean textMode = MODE_TEXT.equalsIgnoreCase(trim(cfg.getOutputMode()));
        if (!textMode && isBlank(cfg.getOutputSchema())) {
            throw new ServiceException("JSON 模式必须配置输出 Schema（tag=" + this.getTag() + "）");
        }
    }

    /**
     * 解析输出 Schema：必须能解析为 JSON 对象，否则视为配置错误。
     */
    private JsonNode parseOutputSchema(String schemaText) {
        Object parsed;
        try {
            parsed = JsonCodec.parseStrict(schemaText);
        } catch (IllegalArgumentException e) {
            throw new ServiceException("outputSchema 不是合法 JSON");
        }
        if (!(parsed instanceof Map<?, ?>)) {
            throw new ServiceException("outputSchema 必须是一个 JSON 对象");
        }
        return JACKSON.valueToTree(parsed);
    }

    /**
     * 组装本次调用计划：最终 system、响应格式、指纹与请求字符数。
     * <p>
     * capability=none 时把 Schema 指令追加进 system，实际请求格式退回 TEXT。
     */
    private CallPlan buildPlan(LlmHandle handle, RenderedPrompt base, JsonNode schema, boolean textMode,
                               Double temperature, Integer maxTokens, Integer timeoutSeconds,
                               int repairRetries) {
        LlmModelConfig config = handle.config();
        String capability = abilityDowngradeService.currentCapability(config);
        String system = base.system();
        ResponseFormat format;
        if (textMode) {
            format = ResponseFormat.TEXT;
        } else {
            format = abilityDowngradeService.resolveFormat(config);
            if (format == ResponseFormat.TEXT) {
                system = SchemaInPromptBuilder.appendSchemaInstruction(system, schema);
            }
        }
        RenderedPrompt finalRendered = new RenderedPrompt(system, base.user(), base.variables(),
            system.length() + base.user().length());
        String schemaText = schema == null ? "" : schema.toString();
        String promptHash = PromptHasher.hash(system, base.user(), schemaText, config.model());
        return new CallPlan(handle, schema, textMode, system, finalRendered, format,
            capability, temperature, maxTokens, timeoutSeconds, repairRetries, promptHash);
    }

    /**
     * 执行一次「预算检查 + 校验修复循环」，每次尝试都通过回调写审计。
     */
    private AiOutputResult executePlan(CallPlan plan, AuditState audit) {
        ChatRequest probe = buildProbeRequest(plan);
        // 预算必须在最终 system（可能已追加 Schema 指令）确定之后计算
        inputBudgetGuard.check(plan.handle().config(), probe, plan.rendered());

        RepairRequest request = new RepairRequest(
            plan.handle().config(),
            plan.systemPrompt(),
            plan.rendered().user(),
            plan.schema(),
            plan.repairRetries(),
            plan.temperature(),
            plan.maxTokens(),
            plan.timeoutSeconds(),
            plan.initialFormat(),
            plan.textMode());
        SchemaRepairLoop loop = new SchemaRepairLoop(jsonSchemaValidatorService);
        return loop.run(request, chatRequest -> llmRetryExecutor.execute(
            plan.handle().client(), plan.handle().config(), chatRequest,
            (attemptNo, response, error) -> onAttempt(audit, plan, response, error)));
    }

    /**
     * 构造预算检查用的请求（与实际首发请求一致）。
     */
    private ChatRequest buildProbeRequest(CallPlan plan) {
        ChatRequest.ChatRequestBuilder builder = ChatRequest.builder()
            .temperature(plan.temperature())
            .maxTokens(plan.maxTokens())
            .timeoutSeconds(plan.timeoutSeconds())
            .responseFormat(plan.initialFormat());
        if (plan.initialFormat() == ResponseFormat.JSON_SCHEMA && plan.schema() != null) {
            builder.jsonSchema(plan.schema().toString());
        }
        if (!isBlank(plan.systemPrompt())) {
            builder.message(ChatMessage.of("system", plan.systemPrompt()));
        }
        builder.message(ChatMessage.of("user", plan.rendered().user()));
        return builder.build();
    }

    /**
     * 单次尝试回调：成功写 SUCCESS 行并收集主键，失败写 ERROR 行。
     * 审计写入异常由 {@link AiCallAuditor} 内部吞掉，不会打断重试。
     */
    private void onAttempt(AuditState audit, CallPlan plan, ChatResponse response, LlmException error) {
        LlmModelConfig config = plan.handle().config();
        DatabusAiCall row = new DatabusAiCall();
        row.setExecutionId(audit.executionId());
        row.setRecordId(audit.recordId());
        row.setChainCode(audit.chainCode());
        row.setNodeTag(audit.nodeTag());
        row.setModel(config.model());
        row.setConnectionId(config.connectionId());
        row.setProtocol(config.protocol());
        // 全局尝试序号：跨传输重试与校验修复轮次持续递增
        row.setAttemptNo(audit.attemptNo().incrementAndGet());
        row.setPromptHash(plan.promptHash());
        row.setRequestChars(plan.rendered().totalChars());

        if (response != null) {
            String content = response.getContent();
            row.setStatus(STATUS_SUCCESS);
            row.setFinishReason(response.getFinishReason());
            row.setLatencyMs(response.getLatencyMs());
            row.setResponseChars(content == null ? 0 : content.length());
            applyUsage(row, response);
        } else {
            row.setStatus(STATUS_ERROR);
            row.setUsageMissing(1);
            row.setResponseChars(0);
            row.setLatencyMs(error == null ? null : Long.valueOf(error.getLatencyMs()));
            row.setErrorCode(error == null ? null : error.getErrorCode());
            row.setErrorMsg(AiCallAuditor.truncate(error == null ? null : error.getMessage()));
        }

        Long id = aiCallAuditor.record(row);
        if (id != null && response != null) {
            audit.successRowIds().add(id);
        }
    }

    /**
     * 写入 usage；供应商未返回 usage 时 token 列全空、usage_missing=1，不估算。
     */
    private void applyUsage(DatabusAiCall row, ChatResponse response) {
        if (response.isUsageMissing()) {
            row.setUsageMissing(1);
            return;
        }
        row.setUsageMissing(0);
        row.setPromptTokens(response.getPromptTokens());
        row.setCompletionTokens(response.getCompletionTokens());
        row.setTotalTokens(response.getTotalTokens());
    }

    /**
     * 最终成功时，把修复过程中此前的成功尝试行标记为 INVALID；最后一次保留 SUCCESS。
     */
    private void markSupersededSuccessRows(AuditState audit) {
        List<Long> ids = audit.successRowIds();
        for (int i = 0; i < ids.size() - 1; i++) {
            aiCallAuditor.markStatus(ids.get(i), STATUS_INVALID, "输出不符合 Schema，已修复重试");
        }
    }

    /**
     * 校验失败时，把本次所有成功响应行标记为 INVALID（末次带字段级错误）。
     */
    private void markSuccessRowsInvalid(AuditState audit, String detail) {
        List<Long> ids = audit.successRowIds();
        for (int i = 0; i < ids.size(); i++) {
            String errorMsg = i == ids.size() - 1 ? detail : "输出不符合 Schema，已修复重试";
            aiCallAuditor.markStatus(ids.get(i), STATUS_INVALID, errorMsg);
        }
    }

    /**
     * JSON 模式结果转 Map：优先按原始正文用 JsonCodec 解析；代码围栏等场景回退到已校验节点。
     * 根必须是对象，否则视为内部异常（Schema 校验已保证对象，走到这里说明实现异常）。
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> toResultMap(AiOutputResult result) {
        Object parsed = null;
        try {
            parsed = JsonCodec.parseStrict(result.rawText());
        } catch (IllegalArgumentException ignored) {
            // 允许模型输出带代码围栏：回退用 OutputNormalizer 已解析的节点
        }
        if (!(parsed instanceof Map<?, ?>)) {
            Object value = result.value();
            if (value instanceof JsonNode node) {
                parsed = JACKSON.convertValue(node, Map.class);
            }
        }
        if (!(parsed instanceof Map<?, ?> map)) {
            throw new IllegalStateException("AI 输出不是 JSON 对象");
        }
        Map<String, Object> value = new LinkedHashMap<>(map.size());
        map.forEach((key, item) -> value.put(String.valueOf(key), item));
        return value;
    }

    /**
     * 内置变量：执行记录 id / 链路编码 / 节点 id / 当前时间。
     */
    private Map<String, String> buildBuiltins() {
        ExecutionTrace trace = this.getDatabusContext().getExecutionTrace();
        Map<String, String> builtins = new LinkedHashMap<>(4);
        builtins.put("_executionId", trace == null || trace.getRecordId() == null
            ? "" : String.valueOf(trace.getRecordId()));
        builtins.put("_chainCode", trace == null || trace.getChainCode() == null
            ? "" : trace.getChainCode());
        builtins.put("_nodeId", this.getNodeId() == null ? "" : this.getNodeId());
        builtins.put("_now", LocalDateTime.now().toString());
        return builtins;
    }

    /**
     * 执行记录 id：追踪牌缺失（试运行/未挂牌）时为空。
     */
    private Long executionId() {
        ExecutionTrace trace = this.getDatabusContext().getExecutionTrace();
        return trace == null ? null : trace.getRecordId();
    }

    /**
     * 节点执行记录 id：当前口径与执行记录 id 同值。
     */
    private Long recordId() {
        return executionId();
    }

    private String chainCode() {
        ExecutionTrace trace = this.getDatabusContext().getExecutionTrace();
        return trace == null ? null : trace.getChainCode();
    }

    /**
     * 采样温度：节点配置优先，其次连接上的默认值，都未配置时兜底 0.2。
     */
    private Double resolveTemperature(Cfg cfg, LlmModelConfig config) {
        if (cfg.getTemperature() != null) {
            return cfg.getTemperature();
        }
        return config.temperature() == null ? DEFAULT_TEMPERATURE : config.temperature();
    }

    /**
     * 输出上限：节点配置优先，其次连接上的默认值，都未配置时兜底 1024。
     */
    private Integer resolveMaxTokens(Cfg cfg, LlmModelConfig config) {
        if (cfg.getMaxTokens() != null) {
            return cfg.getMaxTokens();
        }
        return config.maxTokens() == null ? DEFAULT_MAX_TOKENS : config.maxTokens();
    }

    /**
     * 超时：节点配置优先，其次连接上的默认值；都未配置或 <=0 取 60 秒，>600 截到 600。
     */
    private Integer resolveTimeout(Integer timeoutSeconds, LlmModelConfig config) {
        Integer seconds = timeoutSeconds;
        if (seconds == null || seconds <= 0) {
            seconds = config.timeoutSeconds();
        }
        if (seconds == null || seconds <= 0) {
            return DEFAULT_TIMEOUT_SECONDS;
        }
        return Math.min(seconds, MAX_TIMEOUT_SECONDS);
    }

    private static String joinErrors(List<String> errors) {
        if (errors == null || errors.isEmpty()) {
            return "输出不符合 Schema";
        }
        return String.join("；", errors);
    }

    private static String brief(String message) {
        if (message == null) {
            return "";
        }
        String oneLine = message.replace('\n', ' ').replace('\r', ' ').trim();
        return oneLine.length() <= MAX_ERROR_REASON_LENGTH
            ? oneLine : oneLine.substring(0, MAX_ERROR_REASON_LENGTH);
    }

    private static int length(String value) {
        return value == null ? 0 : value.length();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * 一次 process 内的审计上下文（局部对象，避免单例组件并发串数据）。
     */
    private record AuditState(Long executionId, Long recordId, String chainCode, String nodeTag,
                              AtomicInteger attemptNo, List<Long> successRowIds) {

        private AuditState(Long executionId, Long recordId, String chainCode, String nodeTag) {
            this(executionId, recordId, chainCode, nodeTag, new AtomicInteger(0), new CopyOnWriteArrayList<>());
        }
    }

    /**
     * 本次调用计划（能力降级后会重建一份）。
     */
    private record CallPlan(LlmHandle handle, JsonNode schema, boolean textMode, String systemPrompt,
                            RenderedPrompt rendered, ResponseFormat initialFormat, String capability,
                            Double temperature, Integer maxTokens, Integer timeoutSeconds,
                            int repairRetries, String promptHash) {
    }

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
     */
    @Data
    public static class Cfg {

        /**
         * 大模型连接 ID：从连接管理里选一条已启用的 type=llm 连接；
         * 协议、地址、密钥、模型名都在连接里，节点内不重复填写。
         */
        @DatabusProp(label = "大模型连接", widget = WidgetKind.CONNECTION_SELECT, connectorFamily = "llm",
            required = true, order = 1,
            description = "选择连接管理里已启用的大模型连接；节点内不填密钥、服务地址和模型名")
        private String connectionId;

        /**
         * 系统提示词，支持 {{ $.路径 }} 与 4 个内置变量。
         */
        @DatabusProp(label = "System Prompt", widget = WidgetKind.CUSTOM, order = 2,
            ui = @DatabusProp.Ui(widgetKey = "promptEditor"),
            placeholder = "你是内容分类助手，只输出 JSON。",
            description = "支持 {{ $.路径 }} 与 4 个内置变量")
        private String systemPrompt;

        /**
         * 用户提示词（必填），支持 {{ $.路径 }} 与 4 个内置变量。
         */
        @DatabusProp(label = "User Prompt", widget = WidgetKind.CUSTOM, required = true, order = 3,
            ui = @DatabusProp.Ui(widgetKey = "promptEditor"),
            placeholder = "标题：{{ $.request.title }}",
            description = "支持 {{ $.路径 }} 与 4 个内置变量")
        private String userPrompt;

        /**
         * 采样温度；为空时取连接上的默认值，连接也未配置则兜底 0.2。
         */
        @DatabusProp(label = "温度", widget = WidgetKind.NUMBER, order = 4, placeholder = "0.2",
            ui = @DatabusProp.Ui(group = "参数", columns = 2))
        private Double temperature;

        /**
         * 单次输出上限（token）；为空时取连接上的默认值，连接也未配置则兜底 1024。
         */
        @DatabusProp(label = "最大 Token", widget = WidgetKind.NUMBER, order = 5, placeholder = "1024",
            ui = @DatabusProp.Ui(group = "参数", columns = 2))
        private Integer maxTokens;

        /**
         * 输出格式：json=结构化输出 / text=纯文本，缺省 json。
         */
        @DatabusProp(label = "输出格式", widget = WidgetKind.SEGMENTED, order = 9,
            options = {
                @DatabusProp.Option(label = "JSON", value = "json"),
                @DatabusProp.Option(label = "纯文本", value = "text")
            })
        private String outputMode = "json";

        /**
         * 输出 JSON Schema（json 模式必填）。字段值应为 JSON 文本；
         * 历史链路和 AI 生成的节点数据可能写成对象，由 {@link OutputSchemaTextDeserializer} 统一收敛。
         */
        @JsonDeserialize(using = OutputSchemaTextDeserializer.class)
        @DatabusProp(label = "输出 Schema", widget = WidgetKind.CUSTOM, order = 10,
            ui = @DatabusProp.Ui(widgetKey = "schemaBuilder"),
            description = "json 模式必填；根必须是 object，最多两层，每个 object 需声明 additionalProperties")
        private String outputSchema;

        /**
         * 兼容对象形态的 outputSchema：LiteFlow 用 Jackson2 读节点参数，
         * 文本原样返回，对象转回 JSON 文本，后续 parseOutputSchema 仍按单一文本入口处理。
         */
        public static class OutputSchemaTextDeserializer extends JsonDeserializer<String> {

            @Override
            public String deserialize(JsonParser parser, DeserializationContext context) throws java.io.IOException {
                com.fasterxml.jackson.databind.JsonNode node = parser.readValueAsTree();
                if (node == null || node.isNull()) {
                    return null;
                }
                return node.isTextual() ? node.asText() : node.toString();
            }
        }

        /**
         * 输出写入数据空间的路径（裸 JSONPath）。
         */
        @DatabusProp(label = "输出路径", exprRole = ExprRole.TARGET, required = true, order = 8,
            placeholder = "$.aiResult")
        private String path;

        /**
         * 读取超时（秒）；0 或空取连接默认值，连接也未配置则 60 秒，上限 600。
         */
        @DatabusProp(label = "超时（秒）", widget = WidgetKind.NUMBER, order = 6,
            ui = @DatabusProp.Ui(group = "参数", columns = 2),
            description = "0 或空取连接默认值，连接也未配置则 60 秒，上限 600")
        private Integer timeoutSeconds;

        /**
         * 校验失败后的修复次数，0~2，缺省 1。
         */
        @DatabusProp(label = "修复重试", widget = WidgetKind.NUMBER, order = 7,
            ui = @DatabusProp.Ui(group = "参数", columns = 2),
            description = "校验失败后的修复次数，0~2，默认 1")
        private Integer repairRetries;
    }
}