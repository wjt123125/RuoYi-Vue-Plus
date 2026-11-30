package org.dromara.databus.agent.attachment;

import cn.hutool.core.collection.CollUtil;
import com.aizuda.snail.ai.common.openapi.dto.OpenApiChatAttachmentRequest;
import lombok.RequiredArgsConstructor;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.databus.agent.run.AgentContextAssembler;
import org.dromara.databus.domain.DatabusAgentAttachment;
import org.dromara.databus.domain.bo.DatabusAgentAttachmentMediaBo;
import org.dromara.databus.domain.bo.AgentContextItemBo;
import org.dromara.databus.mapper.DatabusAgentAttachmentMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 把前端附件 JSON 解析成「给模型的文本 + 给 SnailAI 的图片附件」。
 * <p>
 * 文档正文存在 {@code databus_agent_attachment.parsed_content}，回放时按附件 id 取出来，
 * 经 {@link AgentContextBudget} 按本轮问题做预算裁剪后注入；图片只把 resourceId 交给
 * SnailAI 的对话接口，由模型自己看图。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class DatabusAgentAttachmentResolver {

    private static final String TYPE_IMAGE = "image";
    private static final String TYPE_DOCUMENT = "document";
    private static final String CHAT_ATTACHMENT_IMAGE = "IMAGE";
    private static final String STATUS_READY = "READY";

    private final DatabusAgentAttachmentMapper attachmentMapper;
    private final AgentContextBudget contextBudget;

    /**
     * 装配上下文文本块。
     *
     * @param attachmentsJson databus_agent_run.attachments
     * @param question        本轮用户问题，用于文档超预算时的选段
     * @return 文本块，可为 null
     */
    public String assemble(String attachmentsJson, String question) {
        return assemble(attachmentsJson, question, Set.of());
    }

    /**
     * 装配上下文文本块，跳过本会话前序轮次已经注入过正文的文档。
     *
     * @param attachmentsJson   databus_agent_run.attachments
     * @param question          本轮用户问题
     * @param omittedBodyIds    已在前序轮次注入过正文的附件 id，不再重复取正文
     * @return 文本块，可为 null
     */
    public String assemble(String attachmentsJson, String question, Set<Long> omittedBodyIds) {
        List<AgentContextItemBo> items = parse(attachmentsJson);
        if (CollUtil.isEmpty(items)) {
            return null;
        }
        Map<String, String> documentBodies = resolveDocumentBodies(items, question, omittedBodyIds);
        return AgentContextAssembler.assemble(attachmentsJson, documentBodies, omittedBodyIds);
    }

    /**
     * 收集需要随对话请求发送的图片附件。
     *
     * @param attachmentsJson databus_agent_run.attachments
     * @return SnailAI 对话附件列表，没有图片时返回空列表
     */
    public List<OpenApiChatAttachmentRequest> chatAttachments(String attachmentsJson) {
        List<AgentContextItemBo> items = parse(attachmentsJson);
        if (CollUtil.isEmpty(items)) {
            return List.of();
        }
        List<OpenApiChatAttachmentRequest> result = new ArrayList<>();
        for (AgentContextItemBo item : items) {
            if (item == null || !TYPE_IMAGE.equalsIgnoreCase(item.getType())) {
                continue;
            }
            DatabusAgentAttachmentMediaBo media = item.getMedia();
            if (media == null || !StringUtils.hasText(media.getResourceId())) {
                continue;
            }
            try {
                OpenApiChatAttachmentRequest request = new OpenApiChatAttachmentRequest();
                request.setResourceId(Long.valueOf(media.getResourceId().trim()));
                request.setType(CHAT_ATTACHMENT_IMAGE);
                result.add(request);
            } catch (NumberFormatException e) {
                // 脏数据不阻断对话：这张图只是不会被模型看到
            }
        }
        return result;
    }

    /**
     * 提取附件 JSON 里引用的文件附件 id（图片 + 文档），用于回填 run 归属。
     *
     * @param attachmentsJson databus_agent_run.attachments
     * @return 附件 id 列表
     */
    public List<Long> attachmentIds(String attachmentsJson) {
        List<AgentContextItemBo> items = parse(attachmentsJson);
        if (CollUtil.isEmpty(items)) {
            return List.of();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (AgentContextItemBo item : items) {
            if (item != null && item.getMedia() != null && item.getMedia().getAttachmentId() != null) {
                ids.add(item.getMedia().getAttachmentId());
            }
        }
        return new ArrayList<>(ids);
    }

    /**
     * 提取附件 id → 展示名（标题优先，其次摘要），用于生成会话级附件清单。
     * <p>
     * 清单常驻 content 后，即使附件正文随历史窗口滑出，模型仍知道 attachmentId，
     * 可以继续调用 {@code databus_attachment_read} 重新取正文。
     *
     * @param attachmentsJson databus_agent_run.attachments
     * @return 附件 id → 展示名，按出现顺序；没有文件类附件时返回空 Map
     */
    public Map<Long, String> attachmentNames(String attachmentsJson) {
        List<AgentContextItemBo> items = parse(attachmentsJson);
        if (CollUtil.isEmpty(items)) {
            return Map.of();
        }
        Map<Long, String> names = new LinkedHashMap<>();
        for (AgentContextItemBo item : items) {
            if (item == null || item.getMedia() == null || item.getMedia().getAttachmentId() == null) {
                continue;
            }
            String label = StringUtils.hasText(item.getTitle()) ? item.getTitle().trim()
                : (StringUtils.hasText(item.getPreview()) ? item.getPreview().trim() : "附件");
            if (label.length() > 40) {
                label = label.substring(0, 40) + "…";
            }
            names.putIfAbsent(item.getMedia().getAttachmentId(), label);
        }
        return names;
    }

    /**
     * 按附件 id 取文档正文并按预算裁剪。
     *
     * @param items    附件列表
     * @param question 本轮问题
     * @return 附件 id → 正文
     */
    private Map<String, String> resolveDocumentBodies(List<AgentContextItemBo> items, String question) {
        return resolveDocumentBodies(items, question, Set.of());
    }

    /**
     * 按附件 id 取文档正文并按预算裁剪，跳过已注入过的附件。
     *
     * @param items           附件列表
     * @param question        本轮问题
     * @param omittedBodyIds  已在前序轮次注入过正文的附件 id
     * @return 附件 id → 正文
     */
    private Map<String, String> resolveDocumentBodies(List<AgentContextItemBo> items, String question,
                                                      Set<Long> omittedBodyIds) {
        Set<Long> ids = new LinkedHashSet<>();
        for (AgentContextItemBo item : items) {
            if (item != null && TYPE_DOCUMENT.equalsIgnoreCase(item.getType())
                && item.getMedia() != null && item.getMedia().getAttachmentId() != null
                && !omittedBodyIds.contains(item.getMedia().getAttachmentId())) {
                ids.add(item.getMedia().getAttachmentId());
            }
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<DatabusAgentAttachment> rows = attachmentMapper.selectBatchIds(ids);
        if (CollUtil.isEmpty(rows)) {
            return Map.of();
        }
        Map<Long, DatabusAgentAttachment> byId = new HashMap<>(rows.size());
        for (DatabusAgentAttachment row : rows) {
            byId.put(row.getId(), row);
        }
        Map<String, String> bodies = new HashMap<>(ids.size());
        for (AgentContextItemBo item : items) {
            if (item == null || !TYPE_DOCUMENT.equalsIgnoreCase(item.getType())
                || item.getMedia() == null || item.getMedia().getAttachmentId() == null) {
                continue;
            }
            DatabusAgentAttachment row = byId.get(item.getMedia().getAttachmentId());
            if (row == null || !STATUS_READY.equalsIgnoreCase(row.getStatus())
                || !StringUtils.hasText(row.getParsedContent())) {
                continue;
            }
            bodies.put(item.getId(), contextBudget.fit(row.getParsedContent(), question));
        }
        return bodies;
    }

    /**
     * 宽松解析附件 JSON：坏数据按空处理，不阻断对话。
     *
     * @param attachmentsJson 附件 JSON
     * @return 附件列表
     */
    private static List<AgentContextItemBo> parse(String attachmentsJson) {
        if (!StringUtils.hasText(attachmentsJson)) {
            return List.of();
        }
        try {
            List<AgentContextItemBo> items = JsonUtils.parseArray(attachmentsJson, AgentContextItemBo.class);
            return items == null ? List.of() : items;
        } catch (Exception e) {
            return List.of();
        }
    }
}