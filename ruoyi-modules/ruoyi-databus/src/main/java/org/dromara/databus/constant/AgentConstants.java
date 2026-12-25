package org.dromara.databus.constant;

/**
 * AI Agent 域常量：业务事件码、对话级 SSE 事件名、卡片协议、工具名、权限码、错误码与长度阈值。
 * <p>
 * 事件码遵循 {@code databus:agent:<域>:<对象>:<动作>} 全冒号五段式，动作一律过去式（事件是已发生的事实，
 * 不是命令），字段名与事件码的动作段保持一致；命名正本见 docs/databus-agent-runtime.md §9.1。
 * <p>
 * 对话级 SSE 事件名（{@code card} / {@code card_reply}）走按 run 的流，不带 {@code databus:agent:} 前缀。
 *
 * @author databus
 */
public final class AgentConstants {

    private AgentConstants() {
    }

    /* ---------------- 业务事件码（全局推送通道） ---------------- */

    /**
     * 链路画布已更新（全量 cmpProperty 快照）
     */
    public static final String EVENT_CHAIN_CANVAS_UPDATED = "databus:agent:chain:canvas:updated";

    /**
     * 链路草稿已落库（chainId）
     */
    public static final String EVENT_CHAIN_DRAFT_SAVED = "databus:agent:chain:draft:saved";

    /**
     * 组件草稿已落库（componentId）
     */
    public static final String EVENT_COMPONENT_DRAFT_SAVED = "databus:agent:component:draft:saved";

    /**
     * run 生命周期结束（成功 / 失败 / 中止 / 过期）
     */
    public static final String EVENT_RUN_LIFECYCLE_ENDED = "databus:agent:run:lifecycle:ended";

    /* ---------------- 对话级 SSE 事件名（按 run 的流，无前缀） ---------------- */

    /**
     * 交互卡片下发
     */
    public static final String EVENT_CARD = "card";

    /**
     * 卡片回执
     */
    public static final String EVENT_CARD_REPLY = "card_reply";

    /**
     * 系统事件（草稿采纳 / 拒绝等）：前端上报事实，只进模型上下文，不进用户气泡
     */
    public static final String EVENT_SYSTEM_EVENT = "system_event";

    /**
     * 工具阶段开始（运行中）：data 是 AgentStepEvent，前端据此把当前阶段行置为运行中
     */
    public static final String EVENT_STEP_START = "step_start";

    /**
     * 工具阶段结束（完成 / 失败）：data 是同一 stepId 的 AgentStepEvent 终态，前端累加计数
     */
    public static final String EVENT_STEP_END = "step_end";

    /**
     * 用户可见错误信封落库（message.event_code）：只存脱敏后的 AgentError，不存原始异常
     */
    public static final String EVENT_ERROR = "error";

    /**
     * 追问建议（message.event_code + SSE 事件类型）：content 是 JSON 字符串数组。
     * 只在非空时落库与推送，空数组即「本轮没有合适的下一步」。
     */
    public static final String EVENT_FOLLOW_UPS = "followups";

    /**
     * 会话标题（仅 SSE 事件类型）：载荷 {@code {"title": "..."}}。
     * 标题是会话属性、不是 run 产物，由会话列表持久化，这里只负责即时通知侧栏。
     */
    public static final String EVENT_TITLE = "title";

    /**
     * 卡片动作：确认
     */
    public static final String ACTION_CONFIRM = "confirm";

    /**
     * 卡片动作：用户取消整张卡（一项都不选）。协议保留键，不对应任何选项
     */
    public static final String ACTION_CANCEL = "cancel";

    /* ---------------- 卡片协议 ---------------- */

    /**
     * 卡片类型：确认卡
     */
    public static final String KIND_CONFIRM = "confirm";

    /**
     * 卡片类型：选择卡
     */
    public static final String KIND_CHOICE = "choice";

    /**
     * 卡片类型：资源跳转卡（只做跳转，不回执）
     */
    public static final String KIND_REF = "ref";

    /**
     * 卡片呈现方式：会话内联
     */
    public static final String PRESENTATION_INLINE = "inline";

    /**
     * 卡片呈现方式：弹层。前端把它从消息流抽出，顶替输入区等用户回执
     */
    public static final String PRESENTATION_DIALOG = "dialog";

    /**
     * 卡片协议版本：缺省按 1 处理
     */
    public static final int CARD_PROTOCOL_VERSION = 1;

    /**
     * 选择卡单次最多选项数，超过则拒绝
     */
    public static final int MAX_CARD_OPTIONS = 6;

    /**
     * 卡片自由输入内容长度上限
     */
    public static final int MAX_CARD_FREE_TEXT = 500;

    /**
     * 资源类型：组件
     */
    public static final String RESOURCE_TYPE_COMPONENT = "component";

    /**
     * 资源类型：链路
     */
    public static final String RESOURCE_TYPE_CHAIN = "chain";

    /* ---------------- 审批档位 ---------------- */

    /**
     * 审批档位：只读工具
     */
    public static final String KIND_READ = "READ";

    /**
     * 审批档位：写工具
     */
    public static final String KIND_WRITE = "WRITE";

    /**
     * 审批档位：外部副作用
     */
    public static final String KIND_EXTERNAL = "EXTERNAL";

    /**
     * 审批档位：中性（不需要授权）
     */
    public static final String KIND_NEUTRAL = "NEUTRAL";

    /* ---------------- 工具名 ---------------- */

    public static final String TOOL_CHAIN_SEARCH = "databus_chain_search";

    public static final String TOOL_CHAIN_GET = "databus_chain_get";

    public static final String TOOL_COMPONENT_SEARCH = "databus_component_search";

    public static final String TOOL_COMPONENT_GET = "databus_component_get";

    public static final String TOOL_CHAIN_DRAFT_SAVE = "databus_chain_draft_save";

    public static final String TOOL_CHAIN_RUN = "databus_chain_run";

    public static final String TOOL_COMPONENT_DRAFT_SAVE = "databus_component_draft_save";

    public static final String TOOL_CONNECTION_SEARCH = "databus_connection_search";

    public static final String TOOL_CONNECTOR_SEARCH = "databus_connector_search";

    public static final String TOOL_DB_SCHEMA_SEARCH = "databus_db_schema_search";

    public static final String TOOL_ASK_USER = "databus_ask_user";

    /**
     * 读取本会话附件正文（按问题相关度节选）
     */
    public static final String TOOL_ATTACHMENT_READ = "databus_attachment_read";

    /**
     * 读取一条链路执行记录（总账与节点摘要 / 单节点片段）
     */
    public static final String TOOL_EXECUTION_RECORD_READ = "databus_execution_record_read";

    /**
     * 检索链路执行记录（按链路 / 状态 / 时间窗找记录，只回摘要行）
     */
    public static final String TOOL_EXECUTION_RECORD_SEARCH = "databus_execution_record_search";

    /**
     * 读取监控指标（概览 / 趋势 / 排行 / 错误流 / 链路健康）
     */
    public static final String TOOL_MONITOR_METRIC_READ = "databus_monitor_metric_read";

    /* ---------------- 权限码 ---------------- */

    /**
     * 通配权限（超管）
     */
    public static final String PERMISSION_ALL = "*:*:*";

    /**
     * 读工具权限点
     */
    public static final String PERMISSION_READ = "databus:editor:list";

    /**
     * 写工具权限点
     */
    public static final String PERMISSION_WRITE = "databus:editor:edit";

    /**
     * 新建工具权限点
     */
    public static final String PERMISSION_ADD = "databus:editor:add";

    /**
     * 试跑工具权限点
     */
    public static final String PERMISSION_RUN = "databus:editor:run";

    /**
     * 执行记录查询权限点（读取执行记录工具复用）
     */
    public static final String PERMISSION_EXECUTION_QUERY = "databus:execution:query";

    /**
     * 执行记录列表权限点（检索执行记录工具复用）
     */
    public static final String PERMISSION_EXECUTION_LIST = "databus:execution:list";

    /**
     * 监控查询权限点（读取监控指标工具复用）
     */
    public static final String PERMISSION_MONITOR_QUERY = "databus:monitor:query";

    /* ---------------- 工具回执错误码 ---------------- */

    public static final String ERROR_VALIDATION = "VALIDATION";

    public static final String ERROR_CONFIG = "CONFIG";

    public static final String ERROR_PERMISSION = "PERMISSION";

    public static final String ERROR_ENVIRONMENT = "ENVIRONMENT";

    public static final String ERROR_EXTERNAL = "EXTERNAL";

    public static final String ERROR_TIMEOUT = "TIMEOUT";

    public static final String ERROR_RUNTIME = "RUNTIME";

    /**
     * 待用户确认（试跑审批卡）：不是执行失败，不参与 retryable 语义
     */
    public static final String ERROR_REQUIRE_APPROVAL = "REQUIRE_APPROVAL";

    /* ---------------- 回给模型的内容上限与会话窗口 ---------------- */

    /**
     * 单次最多回给模型的节点错误条数
     */
    public static final int MAX_NODE_ERRORS = 10;

    /**
     * 单条错误文本截断长度
     */
    public static final int MAX_ERROR_TEXT = 300;

    /**
     * 试跑输出值回传上限（字节）
     */
    public static final int MAX_OUTPUT_VALUE_BYTES = 4096;

    /**
     * 分页上限：检索工具一次最多回给模型的行数
     */
    public static final int MAX_PAGE_SIZE = 20;

    /**
     * 一次会话回放 / 索引回看的 run 条数上限：回放列表与会话索引必须用同一窗口
     */
    public static final int CONVERSATION_HISTORY_LIMIT = 50;

    /* ---------------- 其他 ---------------- */

    /**
     * SnailAI 调用成功返回码
     */
    public static final int SNAIL_AI_SUCCESS = 1;

    /**
     * 快照记录的操作类型：新建
     */
    public static final String OPERATION_CREATE = "CREATE";

    /**
     * 快照记录的操作类型：修改
     */
    public static final String OPERATION_UPDATE = "UPDATE";

    /**
     * 快照资源类型：链路（payload.resourceType，回滚按类型分派）
     */
    public static final String SNAPSHOT_RESOURCE_CHAIN = "CHAIN";

    /**
     * 快照资源类型：组件草稿（databus_component_draft_save 落的 DRAFT 行，含脚本正文）
     */
    public static final String SNAPSHOT_RESOURCE_COMPONENT_DRAFT = "COMPONENT_DRAFT";

    /* ---------------- 回退预检 / 回退结果的动作 ---------------- */

    /**
     * 回退动作：删除本对话新建的资源
     */
    public static final String REVERT_ACTION_DELETE = "DELETE";

    /**
     * 回退动作：把资源写回对话前的快照
     */
    public static final String REVERT_ACTION_RESTORE = "RESTORE";

    /**
     * 回退动作：资源已不可撤销（已采纳 / 已发布 / 已被引用等），跳过并附原因
     */
    public static final String REVERT_ACTION_SKIP = "SKIP";

    /**
     * 预检附加项：链路引用了本次将被删除的资源，删除后需要重新编排
     */
    public static final String REVERT_ACTION_REFERENCE = "REFERENCE";
}
