package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 局部调试可选历史记录列表。
 *
 * @author databus
 */
@Data
public class DebugRecordsVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 当前链路是否具备局部调试条件
     */
    private Boolean available;

    /**
     * 不可用原因（available=false 时给出，如草稿链路、非 FULL 档）
     */
    private String reason;

    /**
     * 链路当前执行记录档位
     */
    private String logLevel;

    /**
     * 可挑选的 FULL 档执行记录（按开始时间倒序，仅包含有节点明细的记录）
     */
    private List<DebugRecordVo> records = new ArrayList<>();

    public static DebugRecordsVo unavailable(String logLevel, String reason) {
        DebugRecordsVo vo = new DebugRecordsVo();
        vo.setAvailable(Boolean.FALSE);
        vo.setLogLevel(logLevel);
        vo.setReason(reason);
        return vo;
    }

    public static DebugRecordsVo available(String logLevel, List<DebugRecordVo> records) {
        DebugRecordsVo vo = new DebugRecordsVo();
        vo.setAvailable(Boolean.TRUE);
        vo.setLogLevel(logLevel);
        vo.setRecords(records == null ? new ArrayList<>() : records);
        return vo;
    }

}
