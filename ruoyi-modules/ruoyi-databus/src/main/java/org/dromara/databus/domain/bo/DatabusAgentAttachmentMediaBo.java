package org.dromara.databus.domain.bo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 文件类附件的媒体信息，挂在 {@link AgentContextItemBo#getMedia()} 上随上下文卡片一起回放。
 * <p>
 * 只有 {@code type=image/document/pasted-text} 才有值；历史卡片 JSON 里没有这个字段，
 * 反序列化为 null，回放零改动。
 *
 * @author databus
 */
@Data
public class DatabusAgentAttachmentMediaBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 我们在 {@code databus_agent_attachment} 里的主键。
     */
    private Long attachmentId;

    /**
     * SnailAI 资源 id（仅图片）。
     */
    private String resourceId;

    /**
     * SnailAI 返回的访问地址（仅图片，前端缩略图）。
     */
    private String accessUrl;

    /**
     * 我们自己的存储 key（仅文档原文件）。
     */
    private String storageKey;

    /**
     * MIME 类型。
     */
    private String mimeType;

    /**
     * 字节数。
     */
    private Long size;

    /**
     * 估算 token 数。
     */
    private Integer tokenCount;

    /**
     * 状态：UPLOADING / PARSING / READY / FAILED / DELETED。
     */
    private String status;

}