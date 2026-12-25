package org.dromara.databus.agent.tool;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.PageResult;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.databus.agent.support.ExecutionRecordViewAssembler;
import org.dromara.databus.agent.support.SensitiveMasker;
import org.dromara.databus.domain.DatabusExecutionNode;
import org.dromara.databus.domain.bo.DatabusExecutionBo;
import org.dromara.databus.domain.vo.DatabusExecutionVo;
import org.dromara.databus.domain.vo.ExecutionFileVo;
import org.dromara.databus.domain.vo.ExecutionRecordView;
import org.dromara.databus.enums.ExecutionStatusEnum;
import org.dromara.databus.enums.TriggerSourceEnum;
import org.dromara.databus.service.IDatabusChainService;
import org.dromara.databus.service.IDatabusExecutionService;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.dromara.databus.util.DatabusTimeText.TIME_FORMATTER;
import static org.dromara.databus.util.DatabusTimeText.formatTime;
import static org.dromara.databus.constant.AgentConstants.MAX_ERROR_TEXT;
import static org.dromara.databus.constant.AgentConstants.MAX_PAGE_SIZE;

/**
 * 执行记录工具的业务实现（只读）：按条件检索记录 + 读取单条记录。
 * <p>
 * 数据统一从 {@link ExecutionRecordViewAssembler}、{@link IDatabusExecutionService} 与
 * {@link IDatabusChainService} 取，与记录详情页、记录会话（标题 / 建议）同源。
 * 这里只决定「讲给模型多少」：
 * 检索只回摘要行（不含入参出参大字段），读取不带 nodeId 回总账摘要（执行级入参 / 出参、状态、耗时、错误）、
 * 节点摘要与文件清单；带 nodeId 才回该节点的入参 / 出参 / 错误片段，
 * 避免一次把整棵数据树塞进模型上下文。所有文本先经 {@link SensitiveMasker} 脱敏，再按上限裁剪。
 * <p>
 * 权限由工具执行壳校验（检索 {@code databus:execution:list}、读取 {@code databus:execution:query}），
 * 这里只处理参数合法性与记录是否存在。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class AgentExecutionRecordToolSupport {

    /**
     * 节点摘要单次最多回传条数，超出用 nodeSummariesTruncated 标注。
     */
    private static final int MAX_NODE_SUMMARIES = 100;

    /**
     * 单个片段（执行级或节点级入参 / 出参）回传的字节上限。
     */
    private static final int MAX_FRAGMENT_BYTES = 4096;

    /**
     * 截断后缀。
     */
    private static final String TRUNCATED_SUFFIX = "…(已截断)";

    /**
     * 检索默认时间窗（小时）：7 天。
     */
    private static final int DEFAULT_SEARCH_HOURS = 168;

    /**
     * 检索时间窗上限（小时）：30 天，对齐执行记录保留期，再往前查也只有空结果。
     */
    private static final int MAX_SEARCH_HOURS = 720;

    /**
     * 检索默认每页条数（上限复用 {@code MAX_PAGE_SIZE}）。
     */
    private static final int DEFAULT_SEARCH_PAGE_SIZE = 10;

    /**
     * 允许的枚举入参（原样精确匹配，留空表示不筛选）。
     */
    private static final List<String> STATUS_CODES =
        Arrays.stream(ExecutionStatusEnum.values()).map(ExecutionStatusEnum::getCode).toList();

    private static final List<String> TRIGGER_SOURCE_CODES =
        Arrays.stream(TriggerSourceEnum.values()).map(TriggerSourceEnum::getCode).toList();

    /**
     * 检索无结果时给模型的分析指引：查不到不等于没失败。
     * <p>
     * 放 {@code hint} 不放 {@code message}：hint 只给模型做分析用，不要原样转述给用户；
     * message 留给该转述的事实与业务消息。
     */
    private static final String EMPTY_SEARCH_HINT = "窗口内没有匹配的执行记录。可能是这段时间确实没执行、"
        + "链路日志档为 OFF（不写记录）、记录已过 30 天保留期被清理，或筛选条件太窄；"
        + "放宽时间窗或去掉状态条件再查一次，不要把「查不到」当成「没失败」。";

    private final ExecutionRecordViewAssembler recordAssembler;

    private final IDatabusExecutionService executionService;

    private final IDatabusChainService chainService;

    /**
     * 检索执行记录：按链路、状态、触发来源与时间窗列出摘要行。
     * <p>
     * 复用列表接口同一套查询（字段白名单已排除 request_data / response_data 两个大字段，
     * 按开始时间倒序），只额外补 chainId 精确过滤；每行都带 chainId，模型据此调
     * {@code databus_chain_get} 看结构，不必再按编码反查。
     *
     * @param chainId       链路 id，与 chainCode 二选一
     * @param chainCode     链路编码，传入时先解析成链路 id
     * @param status        执行状态，留空不筛选
     * @param triggerSource 触发来源，留空不筛选
     * @param hours         时间窗小时数，默认 7 天、最大 30 天
     * @param pageNum       页码
     * @param pageSize      每页条数
     * @return 工具结果
     */
    public Map<String, Object> doExecutionRecordSearch(Long chainId, String chainCode, String status,
                                                      String triggerSource, Integer hours,
                                                      Integer pageNum, Integer pageSize) {
        String statusFilter = requireCode(status, STATUS_CODES, "status");
        String sourceFilter = requireCode(triggerSource, TRIGGER_SOURCE_CODES, "triggerSource");
        int windowHours = hours == null ? DEFAULT_SEARCH_HOURS : hours;
        if (windowHours < 1 || windowHours > MAX_SEARCH_HOURS) {
            throw new IllegalArgumentException("hours 只能在 1-" + MAX_SEARCH_HOURS + " 之间（对齐执行记录 30 天保留期）");
        }
        Long resolvedChainId = chainId;
        if (resolvedChainId == null && StringUtils.isNotBlank(chainCode)) {
            resolvedChainId = resolveChainId(chainCode.trim());
        }
        int number = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? DEFAULT_SEARCH_PAGE_SIZE : Math.min(pageSize, MAX_PAGE_SIZE);

        LocalDateTime windowEnd = LocalDateTime.now();
        LocalDateTime windowBegin = windowEnd.minusHours(windowHours);

        DatabusExecutionBo bo = new DatabusExecutionBo();
        bo.setChainId(resolvedChainId);
        bo.setStatus(statusFilter);
        bo.setTriggerSource(sourceFilter);
        // 列表查询的时间条件是「起止都非空才生效」，只给一端会静默不过滤（等于全表扫），所以两端都算好
        bo.setBeginTime(windowBegin.format(TIME_FORMATTER));
        bo.setEndTime(windowEnd.format(TIME_FORMATTER));

        PageResult<DatabusExecutionVo> page = executionService.queryPageList(bo, new PageQuery(size, number));

        List<Map<String, Object>> items = new ArrayList<>();
        for (DatabusExecutionVo vo : page.getRows()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("executionId", vo.getId());
            item.put("chainId", vo.getChainId());
            item.put("chainCode", vo.getChainCode());
            item.put("status", vo.getStatus());
            item.put("triggerSource", vo.getTriggerSource());
            item.put("startTime", formatTime(vo.getStartTime()));
            item.put("endTime", formatTime(vo.getEndTime()));
            item.put("duration", vo.getDuration());
            item.put("errorMsg", SensitiveMasker.maskAndTruncate(vo.getErrorMsg(), MAX_ERROR_TEXT));
            items.add(item);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("chainId", resolvedChainId);
        payload.put("status", statusFilter);
        payload.put("triggerSource", sourceFilter);
        payload.put("windowHours", windowHours);
        payload.put("windowBegin", windowBegin.format(TIME_FORMATTER));
        payload.put("windowEnd", windowEnd.format(TIME_FORMATTER));
        payload.put("total", page.getTotal());
        payload.put("pageNum", number);
        payload.put("pageSize", size);
        payload.put("hasMore", (long) number * size < page.getTotal());
        payload.put("items", items);
        if (items.isEmpty()) {
            payload.put("hint", EMPTY_SEARCH_HINT);
        }
        return payload;
    }

    /**
     * 链路编码 → 链路 id。
     * <p>
     * 走链路服务的精确解析（编码全局唯一、只认未删除的行），不走 {@code databus_chain_search} 那条路：
     * 它固定 onlyMine=true，别人创建的、市场安装的和系统链路都解析不到；而执行记录只受列表权限约束，
     * 不必是链路创建人也能查。解析不到就直接报错，不静默当成「无筛选条件」查全量。
     */
    private Long resolveChainId(String chainCode) {
        Long chainId = chainService.findIdByCode(chainCode);
        if (chainId == null) {
            throw new IllegalArgumentException("链路编码 " + chainCode + " 不存在或已删除");
        }
        return chainId;
    }

    /**
     * 枚举型入参校验：留空表示不筛选，非空必须是允许值。
     */
    private static String requireCode(String value, List<String> allowed, String field) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        String trimmed = value.trim();
        if (!allowed.contains(trimmed)) {
            throw new IllegalArgumentException(field + " 只能是 " + String.join(" / ", allowed) + "，收到：" + trimmed);
        }
        return trimmed;
    }

    /**
     * 读取执行记录摘要或单个节点片段。
     *
     * @param executionId 执行记录 id
     * @param nodeId      节点记录 id，为空时回总账摘要
     * @return 工具结果
     */
    public Map<String, Object> doExecutionRecordRead(Long executionId, Long nodeId) {
        if (executionId == null) {
            throw new IllegalArgumentException("executionId 不能为空");
        }
        ExecutionRecordView view = recordAssembler.load(executionId);
        if (view == null) {
            throw new IllegalArgumentException("执行记录 " + executionId + " 不存在或已被清理");
        }
        return nodeId == null ? summary(view) : nodeFragment(view, nodeId);
    }

    /**
     * 总账摘要 + 节点摘要 + 文件清单。
     */
    private Map<String, Object> summary(ExecutionRecordView view) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("executionId", view.getExecutionId());
        // chainId 一起给：模型据此调 databus_chain_get 看当时的链路结构，不必再按编码反查
        payload.put("chainId", view.getChainId());
        payload.put("chainCode", view.getChainCode());
        payload.put("status", view.getStatus());
        payload.put("triggerSource", view.getTriggerSource());
        payload.put("startTime", formatTime(view.getStartTime()));
        payload.put("endTime", formatTime(view.getEndTime()));
        payload.put("duration", view.getDuration());
        payload.put("errorMsg", SensitiveMasker.maskAndTruncate(view.getErrorMsg(), MAX_ERROR_TEXT));
        // 执行级入参/出参：BASIC 档也保存，与界面上「执行入参/执行出参」卡片同源
        payload.put("input", maskAndTruncateBytes(view.getInput(), MAX_FRAGMENT_BYTES));
        payload.put("output", maskAndTruncateBytes(view.getOutput(), MAX_FRAGMENT_BYTES));

        List<DatabusExecutionNode> nodes = view.getNodes();
        payload.put("nodeTotal", nodes.size());
        payload.put("nodeSummariesTruncated", nodes.size() > MAX_NODE_SUMMARIES);
        List<Map<String, Object>> nodeSummaries = new ArrayList<>();
        for (DatabusExecutionNode node : nodes.subList(0, Math.min(nodes.size(), MAX_NODE_SUMMARIES))) {
            nodeSummaries.add(baseNodeMeta(node));
        }
        payload.put("nodes", nodeSummaries);

        List<Map<String, Object>> fileItems = new ArrayList<>();
        for (ExecutionFileVo file : view.getFiles()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("fileKey", "exec:" + file.getFileId());
            item.put("fileName", file.getFileName());
            item.put("mimeType", file.getMimeType());
            item.put("fileSize", file.getFileSize());
            item.put("direction", file.getDirection());
            fileItems.add(item);
        }
        payload.put("fileTotal", fileItems.size());
        payload.put("files", fileItems);
        return payload;
    }

    /**
     * 单个节点的元信息与入参 / 出参片段。
     */
    private Map<String, Object> nodeFragment(ExecutionRecordView view, Long nodeId) {
        DatabusExecutionNode node = view.getNodes().stream()
            .filter(item -> nodeId.equals(item.getId()))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException(
                "执行记录 " + view.getExecutionId() + " 下不存在节点 " + nodeId + "，请先不带 nodeId 取节点摘要"));
        Map<String, Object> meta = baseNodeMeta(node);
        meta.put("endTime", formatTime(node.getEndTime()));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("executionId", view.getExecutionId());
        payload.put("node", meta);
        payload.put("input", maskAndTruncateBytes(node.getInputJson(), MAX_FRAGMENT_BYTES));
        payload.put("output", maskAndTruncateBytes(node.getOutputJson(), MAX_FRAGMENT_BYTES));
        return payload;
    }

    /**
     * 节点元信息：摘要与节点片段共用，字段只在这里列一次。
     */
    private static Map<String, Object> baseNodeMeta(DatabusExecutionNode node) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("id", node.getId());
        meta.put("tag", node.getTag());
        meta.put("nodeType", node.getNodeType());
        meta.put("status", node.getStatus());
        meta.put("branchInfo", node.getBranchInfo());
        meta.put("depth", node.getDepth());
        meta.put("ownerChain", node.getOwnerChain());
        meta.put("startTime", formatTime(node.getStartTime()));
        meta.put("duration", node.getDuration());
        meta.put("errorMsg", SensitiveMasker.maskAndTruncate(node.getErrorMsg(), MAX_ERROR_TEXT));
        return meta;
    }

    /**
     * 先脱敏，再按 UTF-8 字节数裁剪；超出时追加「已截断」。
     */
    private static String maskAndTruncateBytes(String text, int maxBytes) {
        String masked = SensitiveMasker.mask(text);
        if (masked == null || masked.getBytes(StandardCharsets.UTF_8).length <= maxBytes) {
            return masked;
        }
        int budget = maxBytes - TRUNCATED_SUFFIX.getBytes(StandardCharsets.UTF_8).length;
        int end = 0;
        int used = 0;
        while (end < masked.length()) {
            int codePoint = masked.codePointAt(end);
            int bytes = new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8).length;
            if (used + bytes > budget) {
                break;
            }
            used += bytes;
            end += Character.charCount(codePoint);
        }
        return masked.substring(0, end) + TRUNCATED_SUFFIX;
    }
}