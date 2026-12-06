package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.time.LocalDateTime;

/**
 * 链路运行文件台账。
 * <p>
 * 上下文只保存 {@code {"$file":"<id>"}} 描述符，字节存私有对象存储，按
 * {@code storage_key} 定位；执行期由 {@code DatabusFileResolver} 在组件边界物化。
 * 同用户、同内容重复上传复用同一行（命中 {@code sha256 + file_size}），因此
 * 一行对应一个对象，删行即可删对象（除非另有人共用同一 key）。
 *
 * @author databus
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("databus_file")
public class DatabusFile extends BaseEntity {

    /**
     * 主键，同时也是上下文描述符里的 fileId。
     */
    @TableId(value = "id")
    private Long id;

    /**
     * 原始文件名（展示与下载名，不参与存储路径）。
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
     * 内容 sha256，用于同用户去重复用。
     */
    private String sha256;

    /**
     * 对象存储 key（私有桶）。
     */
    private String storageKey;

    /**
     * 来源：UPLOAD / AGENT / EXECUTION / EXTERNAL。
     */
    private String source;

    /**
     * 状态：READY / QUARANTINED / DELETED。
     */
    private String status;

    /**
     * 回收时间：过期且无存活执行引用时由清理任务回收。
     */
    private LocalDateTime expireTime;

    /**
     * 逻辑删除标记。
     */
    @TableLogic
    private String delFlag;

}