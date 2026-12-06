package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 运行文件上传/查询结果。
 * <p>
 * {@code descriptor} 是可直接塞进链路入参 JSON 的引用对象：
 * {@code {"$file":"<id>"}}；前端不需要自己拼字符串。
 *
 * @author databus
 */
@Data
public class DatabusFileVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 文件 id（即描述符里的 $file）。
     */
    private Long id;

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
     * 来源：UPLOAD / AGENT / EXECUTION / EXTERNAL。
     */
    private String source;

    /**
     * 状态：READY / QUARANTINED / DELETED。
     */
    private String status;

    /**
     * 回收时间。
     */
    private LocalDateTime expireTime;

    /**
     * 上下文引用描述符。
     *
     * @return {"$file":"<id>"}
     */
    public Map<String, String> getDescriptor() {
        Map<String, String> descriptor = new LinkedHashMap<>(2);
        descriptor.put("$file", String.valueOf(id));
        return descriptor;
    }

}