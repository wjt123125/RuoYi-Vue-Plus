package org.dromara.databus.service;

import org.dromara.databus.domain.vo.DatabusAgentAttachmentVo;
import org.springframework.web.multipart.MultipartFile;

/**
 * 会话附件服务：上传、查询、撤回与过期清理。
 *
 * @author databus
 */
public interface IDatabusAgentAttachmentService {

    /**
     * 上传一个附件。类型与限额由类型注册表按扩展名 / MIME 判定。
     *
     * @param file           文件
     * @param conversationId 会话 id，可为空（发出消息后自动回填）
     * @return 附件信息
     */
    DatabusAgentAttachmentVo upload(MultipartFile file, String conversationId);

    /**
     * 查询附件详情。
     *
     * @param id 主键
     * @return 附件信息
     */
    DatabusAgentAttachmentVo get(Long id);

    /**
     * 重新解析文档附件：解析失败（FAILED）或长时间卡在 PARSING 时由用户触发。
     *
     * @param id 主键
     * @return 重新进入 PARSING 的附件信息
     */
    DatabusAgentAttachmentVo retry(Long id);

    /**
     * 撤回附件（逻辑删除；文档原文件尽力删除）。
     *
     * @param id 主键
     */
    void delete(Long id);

    /**
     * 读取附件原文件内容（预览 / 下载用），调用方需已登录且为附件归属人。
     *
     * @param id 主键
     * @return 文件名、MIME 与字节
     */
    AttachmentContent content(Long id);

    /**
     * 附件原文件内容。
     *
     * @param fileName 原始文件名
     * @param mimeType MIME
     * @param bytes    文件字节
     */
    record AttachmentContent(String fileName, String mimeType, byte[] bytes) {
    }

    /**
     * 消息发出后，把附件回填到 run 与会话，避免被孤儿清理误收。
     *
     * @param runId           run id
     * @param conversationId  会话 id
     * @param attachmentsJson databus_agent_run.attachments
     */
    void bindToRun(String runId, String conversationId, String attachmentsJson);

    /**
     * 清理过期附件：无引用且已过期的孤儿立即回收，软删按保留期物理回收。
     * <p>
     * 全任务由 Redisson 分布式锁互斥，集群内同一时刻只有一个实例执行；删除分批推进。
     *
     * @return 处理的条数
     */
    int cleanup();
}