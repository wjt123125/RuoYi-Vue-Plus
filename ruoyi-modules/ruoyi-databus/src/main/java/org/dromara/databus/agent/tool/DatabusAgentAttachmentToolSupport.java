package org.dromara.databus.agent.tool;

import lombok.RequiredArgsConstructor;
import org.dromara.databus.agent.attachment.AgentContextBudget;
import org.dromara.databus.agent.run.AgentRunContext;
import org.dromara.databus.domain.DatabusAgentAttachment;
import org.dromara.databus.mapper.DatabusAgentAttachmentMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 附件正文读取工具的业务实现。
 * <p>
 * 上下文里只保留附件清单，模型需要细节时再按 attachmentId 取回正文；正文仍走
 * {@link AgentContextBudget} 的预算节选，避免一次把整份长文档塞进窗口。
 * 归属校验只认服务端会话：附件创建时绑定了 conversationId 的，必须与当前会话一致。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class DatabusAgentAttachmentToolSupport {

    private static final String STATUS_READY = "READY";

    private final DatabusAgentAttachmentMapper attachmentMapper;
    private final AgentContextBudget contextBudget;

    /**
     * 读取附件正文。
     *
     * @param context      当前 run 上下文
     * @param attachmentId 附件 id
     * @param query        想从文档里找的内容，为空时按文档顺序取
     * @return 工具结果
     */
    public Map<String, Object> doAttachmentRead(AgentRunContext context, Long attachmentId, String query) {
        if (attachmentId == null) {
            return error("attachmentId 必填");
        }
        DatabusAgentAttachment row = attachmentMapper.selectById(attachmentId);
        if (row == null) {
            return error("附件不存在：" + attachmentId);
        }
        if (StringUtils.hasText(row.getConversationId())
            && !row.getConversationId().equals(context.conversationId())) {
            return error("无权读取该附件");
        }
        if (!STATUS_READY.equalsIgnoreCase(row.getStatus())
            || !StringUtils.hasText(row.getParsedContent())) {
            return error("该附件还没有可读正文（状态：" + row.getStatus() + "）");
        }
        String body = contextBudget.fit(row.getParsedContent(), query);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("attachmentId", attachmentId);
        result.put("name", row.getOriginalName());
        result.put("truncated", body.length() < row.getParsedContent().length());
        result.put("content", body);
        return result;
    }

    private static Map<String, Object> error(String message) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("error", message);
        return result;
    }
}