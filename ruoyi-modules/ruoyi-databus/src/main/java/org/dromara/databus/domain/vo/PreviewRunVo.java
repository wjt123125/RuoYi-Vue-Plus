package org.dromara.databus.domain.vo;

import lombok.Data;
import org.dromara.databus.executor.DatabusExecutionResult;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 试运行结果视图对象。
 * <p>
 * 生成并校验 EL 后直接按 EL 真执行（不写执行记录历史），
 * 返回每步成败耗时与上下文快照。
 *
 * @author databus
 */
@Data
public class PreviewRunVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 由画布生成的 EL 表达式
     */
    private String elStr;

    /**
     * 本次试跑的执行 id（仅用于串联日志；试运行不落 databus_execution）
     */
    private String executionId;

    /**
     * 端到端耗时（毫秒），仅 executed=true 时有值
     */
    private Long costTime;

    /**
     * EL 是否校验通过
     */
    private Boolean valid;

    /**
     * 校验失败或生成异常时的提示信息（成功为 null）
     */
    private String message;

    /**
     * 是否已真正执行（EL 校验通过并调用引擎）。
     */
    private Boolean executed;

    /**
     * 执行是否成功（仅 executed=true 时有意义）。
     */
    private Boolean success;

    /**
     * 节点执行步骤（按执行顺序）。
     */
    private List<DatabusExecutionResult.NodeStep> steps;

    /**
     * 执行结束后上下文的 JSON 快照。
     */
    private String contextJson;

    /**
     * 执行失败时的错误信息。
     */
    private String errorMessage;

    /**
     * 是否局部调试运行（与试运行共用结果结构，前端据此展示调试来源）
     */
    private Boolean debugMode;

    /**
     * 局部调试选用的历史执行记录 id（仅 debugMode=true 时有值）
     */
    private Long debugSourceRecordId;

    /**
     * 局部调试选用的历史执行记录开始时间（仅 debugMode=true 时有值）
     */
    private LocalDateTime debugSourceStartTime;

    public static PreviewRunVo ok(String elStr) {
        PreviewRunVo vo = new PreviewRunVo();
        vo.setElStr(elStr);
        vo.setValid(Boolean.TRUE);
        return vo;
    }

    public static PreviewRunVo fail(String elStr, String message) {
        PreviewRunVo vo = new PreviewRunVo();
        vo.setElStr(elStr);
        vo.setValid(Boolean.FALSE);
        vo.setMessage(message);
        return vo;
    }

    /**
     * EL 校验通过且已真执行：回填执行结果（成功失败都走这里，HTTP 始终 200）。
     */
    public static PreviewRunVo executed(String elStr, DatabusExecutionResult result) {
        PreviewRunVo vo = new PreviewRunVo();
        vo.setElStr(elStr);
        vo.setExecutionId(result.getExecutionId());
        vo.setCostTime(result.getCostTime());
        vo.setValid(Boolean.TRUE);
        vo.setExecuted(Boolean.TRUE);
        vo.setSuccess(result.isSuccess());
        vo.setSteps(result.getSteps());
        vo.setContextJson(result.getContextJson());
        if (!result.isSuccess()) {
            vo.setErrorMessage(result.getMessage());
        }
        return vo;
    }

}
