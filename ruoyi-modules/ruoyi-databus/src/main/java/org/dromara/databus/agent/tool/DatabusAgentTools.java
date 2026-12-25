package org.dromara.databus.agent.tool;

import org.dromara.databus.agent.run.AgentStepRecorder;
import org.dromara.databus.agent.run.AgentRunContext;
import org.dromara.databus.agent.event.AgentCardChannel;
import org.dromara.databus.agent.event.AgentCard;
import org.dromara.databus.agent.support.AgentGuard;
import lombok.RequiredArgsConstructor;
import static org.dromara.databus.agent.support.AgentToolText.trimToNull;
import org.dromara.common.core.domain.PageResult;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.databus.component.schema.model.CmpSchema;
import org.dromara.databus.component.schema.model.ComponentSchemaBody;
import org.dromara.databus.component.schema.registry.ComponentSchemaRegistry;
import org.dromara.databus.domain.bo.DatabusComponentBo;
import org.dromara.databus.domain.vo.DatabusComponentVo;
import org.dromara.databus.enums.OwnerTypeEnum;
import org.dromara.databus.service.IDatabusComponentService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static org.dromara.databus.constant.AgentConstants.MAX_CARD_OPTIONS;
import static org.dromara.databus.constant.AgentConstants.MAX_PAGE_SIZE;
import static org.dromara.databus.constant.AgentConstants.PERMISSION_ADD;
import static org.dromara.databus.constant.AgentConstants.PERMISSION_EXECUTION_LIST;
import static org.dromara.databus.constant.AgentConstants.PERMISSION_EXECUTION_QUERY;
import static org.dromara.databus.constant.AgentConstants.PERMISSION_MONITOR_QUERY;
import static org.dromara.databus.constant.AgentConstants.PERMISSION_RUN;
import static org.dromara.databus.constant.AgentConstants.PERMISSION_WRITE;
import static org.dromara.databus.constant.AgentConstants.TOOL_ASK_USER;
import static org.dromara.databus.constant.AgentConstants.TOOL_ATTACHMENT_READ;
import static org.dromara.databus.constant.AgentConstants.TOOL_EXECUTION_RECORD_READ;
import static org.dromara.databus.constant.AgentConstants.TOOL_EXECUTION_RECORD_SEARCH;
import static org.dromara.databus.constant.AgentConstants.TOOL_MONITOR_METRIC_READ;
import static org.dromara.databus.constant.AgentConstants.TOOL_CHAIN_DRAFT_SAVE;
import static org.dromara.databus.constant.AgentConstants.TOOL_CHAIN_GET;
import static org.dromara.databus.constant.AgentConstants.TOOL_CHAIN_RUN;
import static org.dromara.databus.constant.AgentConstants.TOOL_CHAIN_SEARCH;
import static org.dromara.databus.constant.AgentConstants.TOOL_COMPONENT_DRAFT_SAVE;
import static org.dromara.databus.constant.AgentConstants.TOOL_COMPONENT_GET;
import static org.dromara.databus.constant.AgentConstants.TOOL_COMPONENT_SEARCH;
import static org.dromara.databus.constant.AgentConstants.TOOL_CONNECTION_SEARCH;
import static org.dromara.databus.constant.AgentConstants.TOOL_CONNECTOR_SEARCH;
import static org.dromara.databus.constant.AgentConstants.TOOL_DB_SCHEMA_SEARCH;
import static org.dromara.databus.constant.CommonConstants.STATUS_DRAFT;
import static org.dromara.databus.constant.ComponentConstants.FIELD_META;
import static org.dromara.databus.constant.ComponentConstants.FIELD_SCHEMA;
import static org.dromara.databus.constant.ComponentConstants.FIELD_SCRIPT;

/**
 * Databus 工具集，15 个工具按读写分三类：
 * 只读检索（链路 / 物料 / 连接 / 连接器 / 库表结构 / 附件正文）、
 * 诊断只读（执行记录检索与读取、监控指标）、
 * 写与试跑（{@code databus_chain_draft_save}、{@code databus_component_draft_save}、{@code databus_chain_run}），
 * 外加一个不碰数据的交互工具 {@code databus_ask_user}。
 * <p>
 * 写工具也不拼 EL、不写 canvasData：树交给 {@code IDatabusChainService} 生成 EL，画布交给前端按
 * cmpProperty 全量重画；每次动手前由 {@code IDatabusAgentSnapshotService} 落快照，回滚只认服务端快照。
 * <p>
 * 试跑工具直接复用 {@link org.dromara.databus.service.IDatabusPreviewRunService}（与预览页同一套六步），只回摘要与节点级错误，
 * 不写 databus_execution、不落快照、不占纠错轮数。
 * <p>
 * 工具由 SnailAI Server 经 gRPC 派回本进程执行，身份一律由 {@link AgentGuard}
 * 用 conversationId 反查 run 得到，不接受模型传入的身份参数；每次调用都经
 * {@link AgentStepRecorder} 落 databus_agent_step。
 * <p>
 * 工具异常一律转 JSON 错误串返回（抛异常会被包装成 ToolExecutionException，
 * 模型拿不到可读原因，也不利于自纠错）。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class DatabusAgentTools {

    private final IDatabusComponentService componentService;
    private final AgentCardChannel cardChannel;
    private final AgentToolDispatcher toolExecution;
    private final AgentQueryToolSupport searchSupport;
    private final DatabusAgentAttachmentToolSupport attachmentSupport;
    private final AgentExecutionRecordToolSupport executionRecordSupport;
    private final AgentMonitorMetricToolSupport monitorMetricSupport;
    private final AgentChainDraftToolSupport chainDraftSupport;
    private final AgentChainRunToolSupport chainRunSupport;
    private final AgentComponentDraftToolSupport componentDraftSupport;
    private final ComponentSchemaRegistry componentSchemaRegistry;

    /**
     * 按关键词检索当前用户自己的链路（只读）。
     *
     * @param keyword  链路名称或编码片段，留空按最近更新列出
     * @param pageSize 本页条数
     * @param cursor   上一页游标
     * @return JSON 结果
     */
    @AgentToolStep(title = "检索链路", target = "keyword", fallback = "最近更新")
    @Tool(name = TOOL_CHAIN_SEARCH, description = "检索当前用户自己的链路（只读），用于找现成链路做参考。"
        + "返回 id、编码、名称、状态、版本、更新时间等摘要，不含画布与 EL。"
        + "只列自己创建的链路，搜不到不等于链路不存在（可能是别人创建的、已删除的，或关键词不匹配），"
        + "不要对用户说「这条链路不存在」。用户给的是确切编码时，先用 databus_execution_record_search(chainCode=编码) "
        + "解析出 chainId，再用 databus_chain_get 试读，读不到会明确告诉你是不是归属问题。"
        + "身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String chainSearch(
        @ToolParam(description = "链路名称或编码的关键词片段；留空按最近更新列出", required = false) String keyword,
        @ToolParam(description = "本页条数，默认 10，最大 20", required = false) Integer pageSize,
        @ToolParam(description = "上一页返回的 nextCursor，首页不传", required = false) String cursor) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("keyword", keyword);
        args.put("pageSize", pageSize);
        args.put("cursor", cursor);
        return toolExecution.execute(TOOL_CHAIN_SEARCH, args,
            ctx -> searchSupport.doChainSearch(ctx, keyword, pageSize, cursor));
    }

    /**
     * 读取本会话附件的正文（只读）。
     *
     * @param attachmentId 附件 id
     * @param query        想从文档里找的内容
     * @return JSON 结果
     */
    @AgentToolStep(title = "读取附件", target = "attachmentId")
    @Tool(name = TOOL_ATTACHMENT_READ, description = "读取本会话附件的文档正文（只读）。"
        + "上下文里的附件清单只给标题，正文已在前序轮次提供过或文档较长时，用本工具按 attachmentId 取回；"
        + "query 传想找的内容可让长文档只返回相关段落，返回的 truncated=true 表示仍是节选。"
        + "身份由服务端会话绑定，只能读当前会话的附件。")
    public String attachmentRead(
        @ToolParam(description = "附件 id，取上下文附件清单里的 attachmentId") Long attachmentId,
        @ToolParam(description = "想从文档里找的内容，留空按文档顺序取", required = false) String query) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("attachmentId", attachmentId);
        args.put("query", query);
        return toolExecution.execute(TOOL_ATTACHMENT_READ, args,
            ctx -> attachmentSupport.doAttachmentRead(ctx, attachmentId, query));
    }

    /**
     * 读取一条链路执行记录（只读）。
     *
     * @param executionId 执行记录 id
     * @param nodeId      节点记录 id，为空时回总账与节点摘要
     * @return JSON 结果
     */
    @AgentToolStep(title = "读取执行记录", target = "executionId")
    @Tool(name = TOOL_EXECUTION_RECORD_READ, description = "读取一条链路执行记录（只读）。"
        + "不传 nodeId 返回总账摘要（执行级入参 input、出参 output、状态、耗时、错误）、节点摘要清单与文件清单；"
        + "传 nodeId 返回该节点的入参、出参与错误片段。"
        + "排查「这次为什么失败」先不带 nodeId 看哪个节点失败，再按该节点 id 取片段，不要一次索要全量数据树。"
        + "注意：执行级入参/出参任何日志档位都有；节点级入参/出参快照只有 FULL 档才有，"
        + "BASIC 档 nodes 仍会返回但节点 input/output 为空，这不代表整条记录没有入参出参。"
        + "入参、出参与错误信息均已脱敏，并按上限裁剪，超出会标注「已截断」。"
        + "摘要里的 chainId 可直接喂给 databus_chain_get 看链路结构。"
        + "记录是执行当时的快照，chain_get 返回的是当前链路：链路 updateTime 晚于记录 startTime 时，"
        + "要说明「失败发生在旧配置上、当前链路已改过」，不要拿现在的结构解释过去的失败。"
        + "结论里写清证据：记录 id、节点 tag、节点耗时、错误摘要。"
        + "需要执行记录查询权限，无权限会被直接拒绝。身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String executionRecordRead(
        @ToolParam(description = "执行记录 id") Long executionId,
        @ToolParam(description = "节点记录 id，取总账摘要里 nodes[].id；不传返回摘要", required = false) Long nodeId) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("executionId", executionId);
        args.put("nodeId", nodeId);
        return toolExecution.execute(TOOL_EXECUTION_RECORD_READ, args, PERMISSION_EXECUTION_QUERY,
            ctx -> executionRecordSupport.doExecutionRecordRead(executionId, nodeId));
    }

    /**
     * 检索链路执行记录（只读）。
     *
     * @param chainId       链路 id
     * @param chainCode     链路编码
     * @param status        执行状态
     * @param triggerSource 触发来源
     * @param hours         时间窗小时数
     * @param pageNum       页码
     * @param pageSize      每页条数
     * @return JSON 结果
     */
    @AgentToolStep(title = "检索执行记录", target = {"chainCode", "chainId", "status"}, fallback = "最近记录")
    @Tool(name = TOOL_EXECUTION_RECORD_SEARCH, description = "检索链路执行记录（只读），用来自己找到「哪条记录失败了」，"
        + "不要反过来问用户要记录 id。按链路（chainId 或 chainCode）、状态、触发来源与时间窗查，"
        + "返回摘要行：executionId、chainId、chainCode、status、triggerSource、startTime、duration、错误摘要，"
        + "不含入参出参；要看明细用 databus_execution_record_read。"
        + "排查失败按这个顺序：本工具找记录 → databus_execution_record_read 不带 nodeId 看摘要、定位失败节点 → "
        + "带该节点 id 取入参出参片段 → databus_chain_get(chainId) 看链路结构 → 给结论。"
        + "结论里必须写清证据：记录 id、节点 tag、节点耗时、错误摘要。"
        + "时间窗必带（默认 7 天、最大 30 天，执行记录只保留 30 天）。"
        + "triggerSource=ALERT 是告警通知链自己的执行，排查业务失败先排除。"
        + "查不到记录不等于没失败：日志档 OFF 不写记录、BASIC 档只有总账没有节点明细、过期会被清理、无权限会被拒绝，"
        + "照实说明是哪一种，不要编造。"
        + "只知道链路编码、不知道 id 时，本工具会把编码精确解析成 chainId 并回在结果里（窗口内零记录也照回），"
        + "可拿去 databus_chain_get 看结构；databus_chain_search 只列自己创建的链路，别人的链路在那里搜不到。"
        + "链路结构只有你自己创建的或模板链路能读；读不到时只按执行记录给结论并说明这一点，不要凭节点名猜结构。"
        + "需要执行记录列表权限。身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String executionRecordSearch(
        @ToolParam(description = "链路 id，取上下文引用卡里的 id 或摘要行的 chainId", required = false) Long chainId,
        @ToolParam(description = "链路编码，与 chainId 二选一；编码不存在会直接报错", required = false) String chainCode,
        @ToolParam(description = "执行状态：RUNNING / SUCCESS / FAILED，留空不筛选", required = false) String status,
        @ToolParam(description = "触发来源：MANUAL / API / ALERT / SCHEDULED，留空不筛选", required = false) String triggerSource,
        @ToolParam(description = "最近多少小时，默认 168（7 天），最大 720（30 天）", required = false) Integer hours,
        @ToolParam(description = "页码，默认 1", required = false) Integer pageNum,
        @ToolParam(description = "每页条数，默认 10，最大 20", required = false) Integer pageSize) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("chainId", chainId);
        args.put("chainCode", chainCode);
        args.put("status", status);
        args.put("triggerSource", triggerSource);
        args.put("hours", hours);
        args.put("pageNum", pageNum);
        args.put("pageSize", pageSize);
        return toolExecution.execute(TOOL_EXECUTION_RECORD_SEARCH, args, PERMISSION_EXECUTION_LIST,
            ctx -> executionRecordSupport.doExecutionRecordSearch(chainId, chainCode, status, triggerSource,
                hours, pageNum, pageSize));
    }

    /**
     * 读取监控指标（只读）。
     *
     * @param section   指标段
     * @param hours     窗口小时数
     * @param topN      条数上限
     * @param chainCode 链路编码（仅 chainHealth）
     * @return JSON 结果
     */
    @AgentToolStep(title = "读取监控指标", target = {"section", "chainCode"})
    @Tool(name = TOOL_MONITOR_METRIC_READ, description = "读取监控指标（只读），与监控大盘同一套聚合数据。"
        + "section 决定取哪一段：overview 概览（当前窗口与上一等长窗口，环比自己算）、trend 小时趋势（最多回最近 48 点）、"
        + "ranking 三张排行（链路失败 chainFailures / 节点耗时 slowNodes / 错误热点 hotErrors）、"
        + "errorStream 实时错误流（读原始总账，每行带 executionId 可直接喂给 databus_execution_record_read）、"
        + "chainHealth 链路健康（调用量/成功率/平均/P95，传 chainCode 只取该链路一行）。"
        + "问「哪步慢」用 ranking 的 slowNodes 找候选，再用 chainHealth 看是不是持续问题，"
        + "最后用 databus_execution_record_read 的节点耗时确认单次情况。"
        + "口径：指标按整点聚合，最近一个未结束的小时还没入库，窗口内没数据不代表没执行；"
        + "节点指标按「被执行的链路编码 + 节点 tag + 组件类型」聚合，子链步骤会算到主链编码下，"
        + "要指认子链需回单条记录看 ownerChain 与 depth；节点级指标只有日志档 FULL 的链路才有。"
        + "错误文本已脱敏。需要监控查询权限。身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String monitorMetricRead(
        @ToolParam(description = "指标段：overview / trend / ranking / errorStream / chainHealth") String section,
        @ToolParam(description = "窗口小时数，默认 24，最大 720；errorStream 读实时总账，不看这个参数", required = false) Integer hours,
        @ToolParam(description = "排行与链路健康的条数，默认 10，最大 20；errorStream 用它当条数上限", required = false) Integer topN,
        @ToolParam(description = "链路编码，仅 chainHealth 用：只取该链路一行", required = false) String chainCode) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("section", section);
        args.put("hours", hours);
        args.put("topN", topN);
        args.put("chainCode", chainCode);
        return toolExecution.execute(TOOL_MONITOR_METRIC_READ, args, PERMISSION_MONITOR_QUERY,
            ctx -> monitorMetricSupport.doMonitorMetricRead(section, hours, topN, chainCode));
    }

    /**
     * 检索物料面板里可用的原子物料（只读）。
     *
     * @param keyword  关键词
     * @param tags     标签，逗号分隔
     * @param nodeType 节点类型
     * @param pageSize 本页条数
     * @param cursor   上一页游标
     * @return JSON 结果
     */
    @AgentToolStep(title = "检索物料", target = "keyword")
    @Tool(name = TOOL_COMPONENT_SEARCH, description = "检索物料面板里可用的原子物料（只读），用于先找现成物料再决定要不要新做。"
        + "必须先给 keyword / tags / nodeType 至少一个过滤条件，禁止无过滤全量拉取。"
        + "返回 code、名称、分组、来源、节点类型、标签等摘要，不含完整 schema；"
        + "摘要里的 needsConnector 标识该组件是否要配连接，为 true 时先调 databus_connection_search 拿 connectionId；"
        + "身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String componentSearch(
        @ToolParam(description = "匹配 code / 名称 / 短名 / 描述 / 标签 的关键词片段", required = false) String keyword,
        @ToolParam(description = "标签过滤，多个用逗号分隔，命中任意一个即可", required = false) String tags,
        @ToolParam(description = "LiteFlow 节点类型过滤：NODE / BOOLEAN / FOR / SWITCH", required = false) String nodeType,
        @ToolParam(description = "本页条数，默认 10，最大 20", required = false) Integer pageSize,
        @ToolParam(description = "上一页返回的 nextCursor，首页不传", required = false) String cursor) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("keyword", keyword);
        args.put("tags", tags);
        args.put("nodeType", nodeType);
        args.put("pageSize", pageSize);
        args.put("cursor", cursor);
        return toolExecution.execute(TOOL_COMPONENT_SEARCH, args,
            ctx -> searchSupport.doComponentSearch(keyword, tags, nodeType, pageSize, cursor));
    }

    /**
     * 检索可用的数据连接（只读）。
     *
     * @param keyword         匹配 connectionId / connectionName 的关键词
     * @param connectorFamily 连接器族精确过滤
     * @param pageSize        本页条数
     * @param cursor          上一页游标
     * @return JSON 结果
     */
    @AgentToolStep(title = "检索数据连接", target = "keyword")
    @Tool(name = TOOL_CONNECTION_SEARCH, description = "检索可用的数据连接（只读），配任何 CONNECTION_SELECT 连接字段前必须先调它拿 connectionId，不许猜。"
        + "只列已启用连接，返回 connectionId、connectionName、connectorType、connectorFamily 四个安全字段，不含配置与凭证。"
        + "keyword 与 connectorFamily 都可留空，留空即列出全部可用连接；connectorFamily 按连接器族精确过滤（如 jdbc）。"
        + "老链路上的连接若查不到，说明已停用或连接器未装载，不要照抄老链路。"
        + "身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String connectionSearch(
        @ToolParam(description = "匹配 connectionId / connectionName 的关键词片段，留空列出全部", required = false) String keyword,
        @ToolParam(description = "连接器族精确过滤（如 jdbc），留空不过滤", required = false) String connectorFamily,
        @ToolParam(description = "本页条数，默认 10，最大 20", required = false) Integer pageSize,
        @ToolParam(description = "上一页返回的 nextCursor，首页不传", required = false) String cursor) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("keyword", keyword);
        args.put("connectorFamily", connectorFamily);
        args.put("pageSize", pageSize);
        args.put("cursor", cursor);
        return toolExecution.execute(TOOL_CONNECTION_SEARCH, args,
            ctx -> searchSupport.doConnectionSearch(keyword, connectorFamily, pageSize, cursor));
    }

    /**
     * 检索平台已装载的连接器类型（只读），用于「查不到连接时说清该建什么」。
     *
     * @param keyword 匹配 type / label / family 的关键词
     * @return JSON 结果
     */
    @AgentToolStep(title = "检索连接器类型", target = "keyword")
    @Tool(name = TOOL_CONNECTOR_SEARCH, description = "检索平台已装载的连接器类型（只读），回答「该建什么连接」：给 type、label、能力族 family、"
        + "是否支持 SQL（sqlCapable）、操作清单与配置字段（字段名/标签/类型/必填/是否敏感）。"
        + "只回字段定义，不回任何真实配置值；required=true 且 sensitive=true 的字段需要人准备凭据，必须由人在连接页填写。"
        + "connection_search 查不到可用连接时，先调本工具说清该装/该建哪种连接器，不要自己编造连接器类型。"
        + "身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String connectorSearch(
        @ToolParam(description = "匹配连接器 type / label / family 的关键词片段，留空列出全部", required = false) String keyword) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("keyword", keyword);
        return toolExecution.execute(TOOL_CONNECTOR_SEARCH, args, ctx -> searchSupport.doConnectorSearch(keyword));
    }

    /**
     * 查看某个数据连接背后的库表与字段（只读），是写 SQL 与造组件前的数据依据。
     *
     * @param connectionId connection_search 返回的连接标识
     * @param keyword      表名/表注释/字段名关键词
     * @param pageSize     本页表数量
     * @param cursor       上一页游标
     * @return JSON 结果
     */
    @AgentToolStep(title = "查看库表结构", target = "keyword")
    @Tool(name = TOOL_DB_SCHEMA_SEARCH, description = "查看某个数据连接背后的库表与字段（只读）：返回表名、表注释、字段名、字段类型、是否可空、是否主键、字段注释。"
        + "connectionId 必须来自 databus_connection_search，不许猜；写 SQL、造数据类组件之前必须先调它看真实结构，不许臆造表名与字段。"
        + "keyword 可匹配表名、表注释或字段名（字段名命中时反查所属表）；留空按表名顺序列前 N 张表。"
        + "当前只支持 MySQL / PostgreSQL 连接器；其他连接器会明确报错，此时请让用户直接提供表与字段。"
        + "只回结构，不回任何业务数据行。身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String dbSchemaSearch(
        @ToolParam(description = "databus_connection_search 返回的 connectionId，必填") String connectionId,
        @ToolParam(description = "表名 / 表注释 / 字段名的关键词片段，留空列出前 N 张表", required = false) String keyword,
        @ToolParam(description = "本页表数量，默认 10，最大 20", required = false) Integer pageSize,
        @ToolParam(description = "上一页返回的 nextCursor，首页不传", required = false) String cursor) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("connectionId", connectionId);
        args.put("keyword", keyword);
        args.put("pageSize", pageSize);
        args.put("cursor", cursor);
        return toolExecution.execute(TOOL_DB_SCHEMA_SEARCH, args,
            ctx -> searchSupport.doDbSchemaSearch(connectionId, keyword, pageSize, cursor));
    }

    /**
     * 拿一条链路的整条记录（只读）。
     *
     * @param chainId 链路 id
     * @return JSON 结果
     */
    @AgentToolStep(title = "读取链路")
    @Tool(name = TOOL_CHAIN_GET, description = "拿一条链路的整条记录（只读）：画布结构树 cmpProperty、入参 inputParams、logLevel、编码/名称/状态/版本/归属。"
        + "改现有链路前必须先调它看现状，结构树直接复用，不要凭记忆拼。只能读自己创建的链路或模板链路。"
        + "身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String chainGet(@ToolParam(description = "链路 id") Long chainId) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("chainId", chainId);
        return toolExecution.execute(TOOL_CHAIN_GET, args, ctx -> searchSupport.doChainGet(ctx, chainId));
    }

    /**
     * 拿单个组件的整条记录（只读）。
     *
     * @param componentCode 组件编码
     * @param componentId   组件主键
     * @param fields        裁剪返回段
     * @return JSON 结果
     */
    @AgentToolStep(title = "读取组件", target = "componentCode")
    @Tool(name = TOOL_COMPONENT_GET, description = "拿单个组件的整条记录（只读）：元信息、nodeType、paramSchema 配置项定义、脚本源码、版本与状态。"
        + "拼树前必须先调它确认入参定义，不许凭猜填参数。componentCode 与 componentId 二选一。"
        + "fields 可裁剪返回：meta（元信息与状态）/ schema（配置项定义）/ script（脚本源码），逗号分隔，默认全给。"
        + "也支持读自己本次的组件草稿（status=DRAFT，仅限本人），meta 里 draft=true 表示尚未生效、还不能拼进链路。"
        + "身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String componentGet(
        @ToolParam(description = "组件编码", required = false) String componentCode,
        @ToolParam(description = "组件主键，与 componentCode 二选一", required = false) Long componentId,
        @ToolParam(description = "裁剪返回段：meta/schema/script，逗号分隔，默认全给", required = false) String fields) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("componentCode", componentCode);
        args.put("componentId", componentId);
        args.put("fields", fields);
        return toolExecution.execute(TOOL_COMPONENT_GET, args,
            ctx -> doComponentGet(ctx, componentCode, componentId, fields));
    }

    /**
     * 把 AI 拼好的链路结构存成草稿（status=DRAFT）。
     * <p>
     * EL 一律由 {@link org.dromara.databus.el.parser.generator.ExpressGenerator} 生成并校验，工具层不自己拼；内联脚本节点一律拒绝
     * （必须先落脚本草稿、再把节点换成组件引用）。每次动手前把改之前的整条链路存
     * {@code databus_agent_snapshot}，供「回退到本轮对话发起前」按 run 整体回滚。
     *
     * @param draftId           草稿链路 id；有就是改，没有就是新建
     * @param chainCode         链路编码，新建必填
     * @param chainName         链路名称
     * @param baseChainId       照着哪条链路改（只作参考，保存以 cmpProperty 为唯一依据）
     * @param cmpProperty       画布结构树 JSON（唯一依据）
     * @param inputParams       链路入参登记表 JSON 数组，可空
     * @param logLevel          执行记录档位 OFF/BASIC/FULL，默认 FULL
     * @param note              备注
     * @param expectedUpdateTime 读取时链路的 updateTime，保存时原样回传（乐观锁期望值）
     * @param force             用户已确认覆盖他人改动
     * @return JSON 结果
     */
    @AgentToolStep(title = "保存链路草稿", target = {"chainName", "chainCode"})
    @Tool(name = TOOL_CHAIN_DRAFT_SAVE, description = "把拼好的链路结构存成草稿（status=DRAFT），新建与修改都走这里。"
        + "同一会话可以多次新建或修改：新建不传 draftId，修改传 draftId。"
        + "cmpProperty 是画布结构树 JSON，是保存的唯一依据；EL 由服务端生成并校验，不要自己拼 EL。"
        + "链路里含内联脚本节点会被直接拒绝，必须先调 databus_component_draft_save 落脚本草稿、再把节点换成组件引用。"
        + "修改已发布/已下线的链路、系统链路、别人的链路都会被拒绝。"
        + "修改前必须先调 databus_chain_get 拿到 updateTime，原样作为 expectedUpdateTime 传回；"
        + "若链路在你读取之后被别人改过，会返回 conflict=true 且不写库，此时把 message 转述给用户，"
        + "用户明确同意覆盖后再带 force=true 重试。身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String chainSave(
        @ToolParam(description = "草稿链路 id；有就是改，没有就是新建", required = false) Long draftId,
        @ToolParam(description = "链路编码，新建必填（字母/数字/下划线）", required = false) String chainCode,
        @ToolParam(description = "链路名称；修改时可省略，沿用原名称", required = false) String chainName,
        @ToolParam(description = "照着哪条链路改（只作参考，保存以 cmpProperty 为准）", required = false) Long baseChainId,
        @ToolParam(description = "画布结构树 JSON（唯一依据），根节点通常是 THEN") String cmpProperty,
        @ToolParam(description = "链路入参登记表 JSON 数组，可空；修改时传 [] 表示清空", required = false) String inputParams,
        @ToolParam(description = "执行记录档位 OFF / BASIC / FULL，默认 FULL", required = false) String logLevel,
        @ToolParam(description = "备注", required = false) String note,
        @ToolParam(description = "读取时 databus_chain_get 返回的 updateTime，原样传回", required = false) String expectedUpdateTime,
        @ToolParam(description = "用户已确认覆盖他人改动后才传 true", required = false) Boolean force) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("draftId", draftId);
        args.put("chainCode", chainCode);
        args.put("chainName", chainName);
        args.put("baseChainId", baseChainId);
        args.put("cmpProperty", cmpProperty);
        args.put("inputParams", inputParams);
        args.put("logLevel", logLevel);
        args.put("note", note);
        args.put("expectedUpdateTime", expectedUpdateTime);
        args.put("force", force);
        String permission = draftId == null ? PERMISSION_ADD : PERMISSION_WRITE;
        return toolExecution.execute(TOOL_CHAIN_DRAFT_SAVE, args, permission,
            ctx -> chainDraftSupport.doChainSave(ctx, draftId, chainCode, chainName, cmpProperty, inputParams, logLevel, note,
                expectedUpdateTime, force));
    }

    /**
     * 对当前用户的草稿链路发起一次试跑，只回摘要与节点级错误。
     * <p>
     * 与预览页「试运行」共用 {@link org.dromara.databus.service.IDatabusPreviewRunService#run}：生成 EL → 校验 → 真执行 → 汇总。
     * 试运行不写 {@code databus_execution} 历史记录、不占纠错轮数；整包日志与上下文快照
     * 一律不回传，模型只拿 success / costMs / nodeErrors 做自纠。
     *
     * @param chainId     要试跑的草稿链路 id
     * @param payloadJson 试跑入参 JSON（并入上下文变量区 $.vars）
     * @return JSON 结果
     */
    @AgentToolStep(title = "试跑链路")
    @Tool(name = TOOL_CHAIN_RUN, description = "对草稿链路发起一次试跑：按已存结构生成 EL 并真实执行，"
        + "返回 success、costMs、节点级错误 nodeErrors（含 nodeName 与错误原因）、输出片段 output 与断言结果 checks。"
        + "payloadJson 是试跑入参 JSON（并入上下文变量区 $.vars）；不传按空入参跑。"
        + "outputPaths 是 JSONPath 数组字符串（如 [\"$.vars.user.id\", \"$.nodes.<节点>.<字段>\"]），只回这些路径的值；不传则回上下文各顶层字段摘要。"
        + "files 是文件入参数组，每项 {path, attachmentId 或 fileId}：attachmentId 取自当前会话附件，fileId 为已有运行文件；"
        + "path 指 payloadJson 的入参字段（如 $.files），目标为数组时自动追加。文件以 {\"$file\":\"id\"} 描述符进入上下文，"
        + "字节不会进入模型上下文；返回的 files 只有文件名、大小与下载地址。"
        + "expect 是断言数组字符串（如 [{\"path\":\"$.vars.count\",\"op\":\"gte\",\"value\":1}]），只做判定不落库。"
        + "执行前受会话审批模式约束：需要审批时返回 errorType=REQUIRE_APPROVAL，确认卡片会由前端展示，"
        + "你只需简短说一句「需要你确认」，不要复述影响清单、不要用文字再问一遍；"
        + "userConfirmed 必须对应本轮收到的【卡片回执】，自行判断传 true 会被拒绝。"
        + "只能试跑草稿态、自己创建的链路；试跑不发布、不写执行记录历史，也不占纠错轮数。"
        + "失败时按 nodeErrors 改结构后再调 databus_chain_draft_save，不要原样重跑；"
        + "不返回整包日志和上下文快照。身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String chainRun(
        @ToolParam(description = "要试跑的草稿链路 id") Long chainId,
        @ToolParam(description = "试跑入参 JSON（并入上下文变量区 $.vars）；不传按空入参跑", required = false) String payloadJson,
        @ToolParam(description = "是否已得到用户明确同意（用户回复确认后再传 true）", required = false) Boolean userConfirmed,
        @ToolParam(description = "要回传的输出路径，JSONPath 数组字符串；不传回上下文摘要", required = false) String outputPaths,
        @ToolParam(description = "期望断言，JSON 数组字符串 [{path,op,value}]，只判定不落库", required = false) String expect,
        @ToolParam(description = "文件入参数组 [{path, attachmentId 或 fileId}]；path 为 payloadJson 内路径如 $.files，数组路径自动追加",
            required = false) List<AgentChainRunFileSupport.FileInput> files) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("chainId", chainId);
        args.put("payloadJson", payloadJson);
        args.put("userConfirmed", userConfirmed);
        args.put("outputPaths", outputPaths);
        args.put("expect", expect);
        args.put("files", files);
        return toolExecution.execute(TOOL_CHAIN_RUN, args, PERMISSION_RUN,
            ctx -> chainRunSupport.doChainRun(ctx, chainId, payloadJson, userConfirmed, outputPaths, expect, files));
    }

    /**
     * 向用户提一个需要拍板的问题：单选 / 多选 / 自由输入三合一。
     * <p>
     * 卡片由服务端生成并推送，本轮到此为止；用户点选后回执随下一条消息回来，
     * 服务端会按卡片选项做白名单校验，模型不能伪造 action。
     *
     * @param question      问题正文
     * @param options       选项清单
     * @param multiSelect   是否多选
     * @param allowFreeText 是否允许自由输入
     * @return JSON 结果
     */
    @AgentToolStep(title = "向你提问")
    @Tool(name = TOOL_ASK_USER, description = "向用户提一个需要拍板的问题：单选、多选、自由输入三合一。"
        + "适合「请选一个方案 / 勾选要处理的项 / 还需要用户补充说明」这类必须由人决定的分叉。"
        + "options 给 1-6 个，每项必须带 key（英文短标识）、label（按钮文案）、description（说明点了会发生什么）；"
        + "允许多选把 multiSelect 设为 true，允许用户自己写答案把 allowFreeText 设为 true。"
        + "question 只写要用户决定什么，不要写「可多选」「单选」「请选择」这类选择方式提示，多选会渲染复选框、单选不会，用户自己看得出来。"
        + "调用后本轮必须结束，等待卡片回执；不要再用文字重复同一个问题，也不要在同一轮继续往下做。"
        + "审批放行有专门的确认卡，不要用本工具替代。身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String askUser(
        @ToolParam(description = "问题正文，一句话说清要用户决定什么") String question,
        @ToolParam(description = "选项列表，1-6 个，每项含 key / label / description") List<AskOption> options,
        @ToolParam(description = "是否允许多选，默认 false", required = false) Boolean multiSelect,
        @ToolParam(description = "是否允许用户自由输入（相当于 E 选项），默认 false", required = false) Boolean allowFreeText) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("question", question);
        args.put("options", options);
        args.put("multiSelect", multiSelect);
        args.put("allowFreeText", allowFreeText);
        return toolExecution.execute(TOOL_ASK_USER, args,
            ctx -> doAskUser(ctx, question, options, multiSelect, allowFreeText));
    }

    /**
     * 落脚本草稿（AI 造组件第一步）：编译通过才建 DRAFT 行，不注册、不投放。
     * <p>
     * 「能编译」只是入场券：草稿不进物料面板、不注册 FlowBus，必须由人在审阅页点采纳才生效。
     * 工具只返回草稿 id 与物化契约，模型不得声称「已生效」。
     *
     * @param componentCode 组件编码
     * @param componentName 组件名称
     * @param scriptBody    完整 Java 源码
     * @param category      台账五分类
     * @param groupName     物料面板分组
     * @param description   组件描述
     * @param inputParams   试运行入参登记表 JSON 数组
     * @param componentId   已有草稿 id（更新时传）
     * @return JSON 结果
     */
    @AgentToolStep(title = "落组件草稿", target = {"componentName", "componentCode"})
    @Tool(name = TOOL_COMPONENT_DRAFT_SAVE, description = "把一段 Java 脚本源码落成组件草稿（DRAFT）。"
        + "服务端先编译，编译通过才建草稿行；草稿不注册 FlowBus、不进物料面板，只有发起人能看到和修改，"
        + "必须由人在组件审阅页点「采纳」才生效——落完草稿不要声称组件已可用，要提示用户去审阅页确认。"
        + "scriptBody 必须是完整 Java 类源码：含 @DatabusCmp 主类（继承 NodeComponent）和内嵌 Cfg 配置类；"
        + "动手前先 databus_component_get 看同类脚本的写法，不要凭记忆拼。"
        + "试运行用的那份入参务必通过 inputParams 登记进来——人点草稿卡上的播放钮时，预览链路按登记表预填入参，"
        + "不登记用户就只能对着空对象 {} 自己猜。"
        + "返回 draftId、componentCode、nodeType、参数契约 paramSchema 与危险 API 提示 risks。"
        + "改自己名下的草稿传 componentId，新建不传。身份由服务端会话绑定，不要传 userId 之类的身份参数。")
    public String scriptDraftSave(
        @ToolParam(description = "组件编码，全局唯一；新建必填") String componentCode,
        @ToolParam(description = "组件名称，新建必填") String componentName,
        @ToolParam(description = "完整 Java 类源码（@DatabusCmp 主类 + 内嵌 Cfg）") String scriptBody,
        @ToolParam(description = "台账五分类：PROTOCOL/DATA/FLOW_CONTROL/AI/PLATFORM，缺省 PLATFORM", required = false) String category,
        @ToolParam(description = "物料面板分组 key（flow/sequence/branch/loop/other/subflow/business），可空", required = false) String groupName,
        @ToolParam(description = "组件描述", required = false) String description,
        @ToolParam(description = "试运行入参登记表 JSON 数组，强烈建议填：把组件试运行用的入参按 "
            + "[{\"path\":\"$.vars.name\",\"type\":\"text\",\"defaultValue\":\"张三\",\"required\":true}] 登记，"
            + "path 是变量区 $.vars 下的路径；不传或传 [] 表示不登记。", required = false) String inputParams,
        @ToolParam(description = "已有草稿的组件 id；传了就更新该草稿，不传则新建", required = false) Long componentId) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("componentCode", componentCode);
        args.put("componentName", componentName);
        args.put("scriptBody", scriptBody);
        args.put("category", category);
        args.put("groupName", groupName);
        args.put("description", description);
        args.put("inputParams", inputParams);
        args.put("componentId", componentId);
        return toolExecution.execute(TOOL_COMPONENT_DRAFT_SAVE, args, PERMISSION_WRITE,
            ctx -> componentDraftSupport.doScriptDraftSave(ctx, componentId, componentCode, componentName, scriptBody,
                category, groupName, description, inputParams));
    }

    /**
     * 生成选择卡并推给前端。
     *
     * @param context       调用上下文
     * @param question      问题正文
     * @param options       已校验的选项
     * @param multiSelect   是否多选
     * @param allowFreeText 是否允许自由输入
     * @return 选择卡
     */
    private static AgentCard buildAskUserCard(AgentRunContext context, String question,
                                              List<AgentCard.Option> options, boolean multiSelect,
                                              boolean allowFreeText) {
        String runId = context.runId() == null ? "run" : context.runId();
        String cardId = runId + ":card-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return AgentCard.choice(cardId, question, options, multiSelect, allowFreeText);
    }

    /**
     * 提问工具的业务体：校验选项 → 推卡 → 告诉模型本轮到此为止。
     *
     * @param context       调用上下文
     * @param question      问题正文
     * @param options       选项清单
     * @param multiSelect   是否多选
     * @param allowFreeText 是否允许自由输入
     * @return 结果载荷
     */
    private Map<String, Object> doAskUser(AgentRunContext context, String question, List<AskOption> options,
                                          Boolean multiSelect, Boolean allowFreeText) {
        String title = trimToNull(question);
        if (title == null) {
            throw new IllegalArgumentException("question 不能为空");
        }
        if (options == null || options.isEmpty()) {
            throw new IllegalArgumentException("options 至少给 1 个选项");
        }
        if (options.size() > MAX_CARD_OPTIONS) {
            throw new IllegalArgumentException("options 最多 " + MAX_CARD_OPTIONS + " 个");
        }
        List<AgentCard.Option> cardOptions = new ArrayList<>();
        Set<String> keys = new LinkedHashSet<>();
        for (int i = 0; i < options.size(); i++) {
            AskOption option = options.get(i);
            String label = option == null ? null : trimToNull(option.label());
            if (label == null) {
                throw new IllegalArgumentException("第 " + (i + 1) + " 个选项缺少 label");
            }
            String key = option.key() == null ? "" : option.key().trim();
            // 没给 key 就按 A/B/C 顺序补，保证回执一定有稳定标识
            if (key.isEmpty()) {
                key = String.valueOf((char) ('A' + i));
            }
            if (key.length() > 32) {
                throw new IllegalArgumentException("选项 key 长度不能超过 32：" + key);
            }
            if (!keys.add(key)) {
                throw new IllegalArgumentException("选项 key 重复：" + key);
            }
            String description = trimToNull(option.description());
            cardOptions.add(new AgentCard.Option(key, label,
                description == null ? label : description, "default"));
        }

        AgentCard card = buildAskUserCard(context, title, cardOptions,
            Boolean.TRUE.equals(multiSelect), Boolean.TRUE.equals(allowFreeText));
        boolean delivered = cardChannel.send(context.runId(), card);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("cardId", card.cardId());
        payload.put("cardDelivered", delivered);
        payload.put("awaitingUser", true);
        payload.put("message", delivered
            ? "选择卡片已展示，本轮到此为止：不要再用文字重复提问，收到【卡片回执】后再继续。"
            : "选择卡片未能送达前端（连接可能已断开），本轮到此为止：请提示用户刷新后重试。");
        return payload;
    }

    private Map<String, Object> doComponentGet(AgentRunContext context, String componentCode,
                                               Long componentId, String fields) {
        String code = trimToNull(componentCode);
        if (componentId == null && code == null) {
            throw new IllegalArgumentException("componentCode 与 componentId 至少给一个");
        }

        List<String> parts = splitFields(fields);
        DatabusComponentVo cmp;
        if (componentId != null) {
            cmp = componentService.queryById(componentId);
        } else {
            // 先找生效/停用的正式组件，找不到再回捞自己的草稿，避免草稿与正式同码时把草稿当正式用
            cmp = findComponentByCode(code, null);
            if (cmp == null) {
                cmp = findComponentByCode(code, STATUS_DRAFT);
            }
            if (cmp == null) {
                // 内置件（@DatabusCmp）没有 databus_component 行，回退到注册中心读注解 schema；
                // 否则 component_search 能搜到、component_get 却恒报“组件不存在”
                CmpSchema builtin = findBuiltinSchema(code);
                if (builtin != null) {
                    return buildBuiltinPayload(builtin, parts);
                }
            }
        }
        if (cmp == null) {
            throw new IllegalArgumentException("组件不存在：" + (code == null ? componentId : code)
                + "（他人的草稿不可见；自己的草稿需用 componentCode 查）");
        }
        boolean draft = STATUS_DRAFT.equals(cmp.getStatus());
        if (draft && !Objects.equals(cmp.getCreateBy(), context.userId())) {
            throw new IllegalArgumentException("组件 " + cmp.getComponentCode() + " 是他人的草稿，不可读取");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        if (parts.contains(FIELD_META)) {
            payload.put("id", cmp.getId());
            payload.put("code", cmp.getComponentCode());
            payload.put("name", cmp.getComponentName());
            payload.put("shortName", cmp.getShortName());
            payload.put("group", cmp.getGroupName());
            payload.put("category", cmp.getCategory());
            payload.put("domain", cmp.getDomain());
            payload.put("description", cmp.getDescription());
            payload.put("nodeType", cmp.getNodeType());
            payload.put("editor", cmp.getEditor());
            payload.put("tags", cmp.getTags());
            payload.put("status", cmp.getStatus());
            payload.put("draft", draft);
            payload.put("version", cmp.getVersion());
            payload.put("scriptLang", cmp.getScriptLang());
            payload.put("deprecated", cmp.getDeprecated());
            payload.put("deprecateNote", cmp.getDeprecateNote());
            payload.put("docUrl", cmp.getDocUrl());
            payload.put("remark", cmp.getRemark());
        }
        if (parts.contains(FIELD_SCHEMA)) {
            payload.put("paramSchema", parseJsonQuietly(cmp.getParamSchema()));
            payload.put("dataExample", parseJsonQuietly(cmp.getDataExample()));
            payload.put("inputSchema", cmp.getInputSchema());
            payload.put("outputSchema", cmp.getOutputSchema());
        }
        if (parts.contains(FIELD_SCRIPT)) {
            if (OwnerTypeEnum.SYSTEM.getCode().equals(cmp.getOwnerType())) {
                // 官方件源码随平台 SQL 迁移维护，动辄几十 KB，不能塞进模型上下文；
                // 只需让模型知道「源码存在但被治理侧保留」，契约信息仍由 paramSchema/dataExample 提供
                payload.put("scriptBodyOmitted", true);
                payload.put("scriptBodyOmittedReason", "系统组件源码不通过本工具下发，请读 paramSchema/dataExample 了解用法");
            } else {
                payload.put("scriptBody", cmp.getScriptBody());
            }
        }
        return payload;
    }

    private DatabusComponentVo findComponentByCode(String code, String status) {
        DatabusComponentBo bo = new DatabusComponentBo();
        bo.setComponentCode(code);
        bo.setStatus(status);
        PageResult<DatabusComponentVo> page = componentService.queryPageList(bo, pageQuery(0, MAX_PAGE_SIZE));
        return page.getRows().stream()
            .filter(row -> row.getComponentCode() != null && row.getComponentCode().equalsIgnoreCase(code))
            .findFirst()
            .orElse(null);
    }

    /**
     * 按编码定位内置件 schema；注册名大小写不敏感兜底。
     */
    private CmpSchema findBuiltinSchema(String code) {
        CmpSchema schema = componentSchemaRegistry.get(code);
        if (schema != null) {
            return schema;
        }
        return componentSchemaRegistry.all().stream()
            .filter(item -> item.code() != null && item.code().equalsIgnoreCase(code))
            .findFirst()
            .orElse(null);
    }

    /**
     * 内置件载荷：元信息取注解 schema，参数定义由 fields 现序列化成与库内 param_schema 同构的
     * {"fields":[...]}；scriptBody 为空（源码随 jar，不在组件表）。
     */
    private Map<String, Object> buildBuiltinPayload(CmpSchema schema, List<String> parts) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (parts.contains(FIELD_META)) {
            payload.put("id", null);
            payload.put("code", schema.code());
            payload.put("name", schema.name());
            payload.put("shortName", schema.shortName());
            payload.put("group", schema.group());
            payload.put("category", null);
            payload.put("domain", null);
            payload.put("description", schema.description());
            payload.put("nodeType", schema.nodeType() == null ? null : schema.nodeType().name());
            payload.put("editor", schema.editor() == null ? null : schema.editor().name());
            payload.put("tags", null);
            payload.put("status", "ENABLED");
            payload.put("draft", false);
            payload.put("version", null);
            payload.put("scriptLang", null);
            payload.put("deprecated", null);
            payload.put("deprecateNote", null);
            payload.put("docUrl", null);
            payload.put("remark", null);
            payload.put("source", "SYSTEM");
        }
        if (parts.contains(FIELD_SCHEMA)) {
            payload.put("paramSchema",
                parseJsonQuietly(JsonUtils.toJsonString(new ComponentSchemaBody(schema.fields(), schema.outputs()))));
            payload.put("dataExample", parseJsonQuietly(schema.dataExample()));
            payload.put("inputSchema", null);
            payload.put("outputSchema", null);
        }
        if (parts.contains(FIELD_SCRIPT)) {
            payload.put("scriptBody", null);
        }
        return payload;
    }

    private static PageQuery pageQuery(int offset, int size) {
        return new PageQuery(size, offset / size + 1);
    }

    /**
     * 解析 fields 参数：空值或全是非法值都按「全给」处理。
     */
    private static List<String> splitFields(String fields) {
        List<String> all = List.of(FIELD_META, FIELD_SCHEMA, FIELD_SCRIPT);
        String text = trimToNull(fields);
        if (text == null) {
            return all;
        }
        List<String> parts = new ArrayList<>();
        for (String part : text.split(",")) {
            String item = part.trim().toLowerCase(Locale.ROOT);
            if (all.contains(item) && !parts.contains(item)) {
                parts.add(item);
            }
        }
        return parts.isEmpty() ? all : parts;
    }

    /**
     * paramSchema / dataExample 本身是 JSON 串，解析失败就原样返回，别让整条记录读不出来。
     */
    private static Object parseJsonQuietly(String json) {
        String text = trimToNull(json);
        if (text == null) {
            return null;
        }
        try {
            return JsonUtils.parseMap(text);
        } catch (Exception e) {
            return text;
        }
    }

    /**
     * {@code databus_ask_user} 的选项入参。
     *
     * @param key         回传的动作键，缺省按 A/B/C 生成
     * @param label       按钮文案
     * @param description 选项自述，缺省用 label 兜底
     */
    public record AskOption(String key, String label, String description) {
    }

}
