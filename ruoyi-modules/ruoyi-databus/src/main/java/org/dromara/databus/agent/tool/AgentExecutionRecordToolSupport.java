package org.dromara.databus.agent.tool;

import lombok.RequiredArgsConstructor;
import org.dromara.databus.agent.support.ExecutionRecordViewAssembler;
import org.dromara.databus.agent.support.SensitiveMasker;
import org.dromara.databus.domain.DatabusExecutionNode;
import org.dromara.databus.domain.vo.ExecutionFileVo;
import org.dromara.databus.domain.vo.ExecutionRecordView;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.dromara.databus.constant.AgentConstants.MAX_ERROR_TEXT;

/**
 * 读取执行记录工具的业务实现（只读）。
 * <p>
 * 数据统一从 {@link ExecutionRecordViewAssembler} 取，与记录会话（标题 / 建议）同一份投影，
 * 这里只决定「讲给模型多少」：不带 nodeId 回总账摘要（执行级入参 / 出参、状态、耗时、错误）、
 * 节点摘要与文件清单；带 nodeId 才回该节点的入参 / 出参 / 错误片段，
 * 避免一次把整棵数据树塞进模型上下文。所有文本先经 {@link SensitiveMasker} 脱敏，再按字节上限裁剪。
 * <p>
 * 权限由工具执行壳按 {@code databus:execution:query} 校验，这里只处理记录本身是否存在。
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

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ExecutionRecordViewAssembler recordAssembler;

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

    private static String formatTime(LocalDateTime time) {
        return time == null ? null : time.format(TIME_FORMATTER);
    }
}