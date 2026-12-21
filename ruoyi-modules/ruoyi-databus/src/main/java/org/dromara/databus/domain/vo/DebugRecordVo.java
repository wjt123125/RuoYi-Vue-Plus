package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 局部调试可选的 FULL 档历史执行记录摘要。
 *
 * @author databus
 */
@Data
public class DebugRecordVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 执行记录 id
     */
    private Long id;

    /**
     * 执行状态（SUCCESS/FAILED）
     */
    private String status;

    /**
     * 触发来源（MANUAL/API/ALERT/SCHEDULED）
     */
    private String triggerSource;

    /**
     * 执行开始时间
     */
    private LocalDateTime startTime;

    /**
     * 执行耗时（毫秒）
     */
    private Long duration;

    /**
     * 该记录节点明细行数量（仅含节点数据 > 0 的记录会出现在列表中）
     */
    private Integer nodeCount;

}
