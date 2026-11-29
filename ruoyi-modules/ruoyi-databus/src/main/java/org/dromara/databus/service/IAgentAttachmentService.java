package org.dromara.databus.service;

import org.dromara.databus.domain.vo.AgentAttachmentVo;
import org.springframework.web.multipart.MultipartFile;

/**
 * 会话附件服务：上传、查询、撤回与过期清理。
 *
 * @author databus
 */
public interface IAgentAttachmentService {

    /**
     * 上传一个附件。
     *
     * @param file           文件
     * @param kind           image / document；为空时按 MIME 推断
     * @param conversationId 会话 id，可为空（发出消息后自动回填）
     * @return 附件信息
     */
    AgentAttachmentVo upload(MultipartFile file, String kind, String conversationId);

    /**
     * 查询附件详情。
     *
     * @param id 主键
     * @return 附件信息
     */
    AgentAttachmentVo get(Long id);

    /**
     * 撤回附件（逻辑删除；文档原文件尽力删除）。
     *
     * @param id 主键
     */
    void delete(Long id);

    /**
     * 消息发出后，把附件回填到 run 与会话，避免被孤儿清理误收。
     *
     * @param runId           run id
     * @param conversationId  会话 id
     * @param attachmentsJson databus_agent_run.attachments
     */
    void bindToRun(String runId, String conversationId, String attachmentsJson);

    /**
     * 清理过期附件：孤儿立即回收，软删按保留期物理回收。
     *
     * @return 处理的条数
     */
    int cleanup();
}