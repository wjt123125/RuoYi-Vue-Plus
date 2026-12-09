package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 统一文件描述：执行文件与会话附件共用一套字段，前端只按 fileKey 路由下载。
 *
 * @author databus
 */
@Data
public class AgentFileDescriptorVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 统一文件键：exec:{fileId}（执行文件） / att:{attachmentId}（会话附件）
     */
    private String fileKey;

    /**
     * databus_file.id（执行文件时有值）
     */
    private Long fileId;

    /**
     * databus_agent_attachment.id（会话附件时有值）
     */
    private Long attachmentId;

    /**
     * 展示名
     */
    private String fileName;

    /**
     * MIME 类型
     */
    private String mimeType;

    /**
     * 字节大小
     */
    private Long fileSize;

    /**
     * 执行文件方向：INPUT / OUTPUT；会话附件为空
     */
    private String direction;

}