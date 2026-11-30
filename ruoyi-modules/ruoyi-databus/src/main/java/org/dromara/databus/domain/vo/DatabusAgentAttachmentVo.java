package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 会话附件上传/查询结果。
 *
 * @author databus
 */
@Data
public class DatabusAgentAttachmentVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 附件主键。
     */
    private Long id;

    /**
     * image / document / pasted-text。
     */
    private String type;

    /**
     * SnailAI 资源 id（图片）。
     */
    private String resourceId;

    /**
     * SnailAI 访问地址（图片缩略图）。
     */
    private String accessUrl;

    /**
     * 原始文件名。
     */
    private String originalName;

    /**
     * MIME 类型。
     */
    private String mimeType;

    /**
     * 字节数。
     */
    private Long fileSize;

    /**
     * 估算 token 数。
     */
    private Integer tokenCount;

    /**
     * 解析引擎：DOCLING / LOCAL / NONE。
     */
    private String parseEngine;

    /**
     * 状态：PARSING / READY / FAILED。
     */
    private String status;

    /**
     * 解析失败原因（status=FAILED 时有值）。
     */
    private String failReason;

}