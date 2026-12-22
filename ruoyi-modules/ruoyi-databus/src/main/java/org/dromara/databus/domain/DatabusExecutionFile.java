package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 执行与文件引用（databus_execution_file）。
 * <p>
 * 只增不改：执行删除后由文件清理任务回收残留行；文件是否可回收以本表
 * 是否仍有存活执行引用为准。
 *
 * @author databus
 */
@Data
@TableName("databus_execution_file")
public class DatabusExecutionFile implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键。
     */
    @TableId(value = "id")
    private Long id;

    /**
     * 执行记录 id（databus_execution.id）。
     */
    private Long executionId;

    /**
     * 文件 id（databus_file.id）。
     */
    private Long fileId;

    /**
     * 方向：INPUT / OUTPUT。
     */
    private String direction;

    /**
     * 首次绑定的入参 JSON 路径（相对 payloadJson 根，如 $.files[0]；不是运行时上下文根区）。
     */
    private String path;

    /**
     * 创建时间。
     */
    private LocalDateTime createTime;

}