package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 局部调试输入上下文（取所选历史记录中首个选中节点的执行前快照）。
 *
 * @author databus
 */
@Data
public class DebugInputVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 是否取到输入快照
     */
    private Boolean available;

    /**
     * 不可用原因
     */
    private String reason;

    /**
     * 来源执行记录 id
     */
    private Long recordId;

    /**
     * 来源执行记录开始时间
     */
    private LocalDateTime recordStartTime;

    /**
     * 节点执行前上下文 JSON（可手工修改后随调试请求回传）
     */
    private String inputJson;

    public static DebugInputVo unavailable(String reason) {
        DebugInputVo vo = new DebugInputVo();
        vo.setAvailable(Boolean.FALSE);
        vo.setReason(reason);
        return vo;
    }

    public static DebugInputVo available(Long recordId, LocalDateTime recordStartTime, String inputJson) {
        DebugInputVo vo = new DebugInputVo();
        vo.setAvailable(Boolean.TRUE);
        vo.setRecordId(recordId);
        vo.setRecordStartTime(recordStartTime);
        vo.setInputJson(inputJson);
        return vo;
    }

}
