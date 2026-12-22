package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 执行关联的运行文件视图对象。
 * <p>
 * 由 {@code databus_execution_file} 关联 {@code databus_file} 得出展示所需的元数据；
 * 字节不进视图，前端按 {@code fileId} 走内容接口按需下载。
 *
 * @author databus
 */
@Data
public class ExecutionFileVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 文件 id（即上下文描述符里的 {@code $file}）。
     */
    private Long fileId;

    /**
     * 原始文件名。
     */
    private String fileName;

    /**
     * MIME 类型。
     */
    private String mimeType;

    /**
     * 文件大小（字节）。
     */
    private Long fileSize;

    /**
     * 内容 sha256。
     */
    private String sha256;

    /**
     * 方向：INPUT / OUTPUT。
     */
    private String direction;

    /**
     * 首次绑定的入参 JSON 路径（相对 payloadJson 根，如 {@code $.files[0]}；不是运行时上下文根区）。
     */
    private String path;

    /**
     * 来源：UPLOAD / AGENT / EXECUTION / EXTERNAL。
     */
    private String source;

}