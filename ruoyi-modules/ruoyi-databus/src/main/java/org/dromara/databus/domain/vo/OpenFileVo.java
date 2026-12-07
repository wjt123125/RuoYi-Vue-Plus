package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 开放接口文件信息。
 * <p>
 * {@code descriptor} 可直接填入执行入参：{@code {"$file":"<id>"}}。
 *
 * @author databus
 */
@Data
public class OpenFileVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 文件 id。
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
     * 执行内方向：INPUT / OUTPUT；上传结果为空。
     */
    private String direction;

    /**
     * 下载地址。
     */
    private String downloadUrl;

    /**
     * 上下文引用描述符。
     *
     * @return {"$file":"<id>"}
     */
    public Map<String, String> getDescriptor() {
        Map<String, String> descriptor = new LinkedHashMap<>(2);
        descriptor.put("$file", String.valueOf(fileId));
        return descriptor;
    }

}