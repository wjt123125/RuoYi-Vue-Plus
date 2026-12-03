package org.dromara.databus.component.ai;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import jakarta.annotation.Resource;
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
import org.dromara.databus.component.config.AiChatConfig;
import org.dromara.databus.component.schema.annotation.DatabusCmp;
import org.dromara.databus.domain.DatabusAiCall;
import org.dromara.databus.executor.trace.ExecutionTrace;
import org.dromara.databus.util.JsonCodec;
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
@LiteflowComponent("aiChat")
@DatabusCmp(
    code = "aiChat",
    name = "AI 推理",
    shortName = "AI 推理",
    icon = "ph:sparkle",
    color = "#8b5cf6",
    group = "ai",
    sort = 10,
    description = "调用连接管理里配置的大模型连接，按 Prompt 渲染上游数据，输出文本或结构化 JSON 并写入数据空间",
    cfg = AiChatConfig.class,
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
        AiChatConfig cfg = this.getCmpData(AiChatConfig.class);
        validateConfig(cfg);

        String connectionId = trim(cfg.getConnectionId());
        boolean textMode = MODE_TEXT.equalsIgnoreCase(trim(cfg.getOutputMode()));
        JsonNode outputSchema = textMode ? null : parseOutputSchema(cfg.getOutputSchema());
        if (!textMode) {
            JsonSchemaGuard.check(outputSchema);
        }

        LlmHandle handle = llmClientFactory.getHandle(connectionId);
        Double temperature = resolveTemperature(cfg);
        Integer maxTokens = resolveMaxTokens(cfg);
        Integer timeoutSeconds = resolveTimeout(cfg.getTimeoutSeconds());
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
    private void validateConfig(AiChatConfig cfg) {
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
     * 采样温度：节点配置优先，未配置时兜底 0.2。
     */
    private Double resolveTemperature(AiChatConfig cfg) {
        return cfg.getTemperature() == null ? DEFAULT_TEMPERATURE : cfg.getTemperature();
    }

    /**
     * 输出上限：节点配置优先，未配置时兜底 1024。
     */
    private Integer resolveMaxTokens(AiChatConfig cfg) {
        return cfg.getMaxTokens() == null ? DEFAULT_MAX_TOKENS : cfg.getMaxTokens();
    }

    /**
     * 超时：未配置或 <=0 取默认 60 秒，>600 截到 600。
     */
    private Integer resolveTimeout(Integer timeoutSeconds) {
        if (timeoutSeconds == null || timeoutSeconds <= 0) {
            return DEFAULT_TIMEOUT_SECONDS;
        }
        return Math.min(timeoutSeconds, MAX_TIMEOUT_SECONDS);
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
}