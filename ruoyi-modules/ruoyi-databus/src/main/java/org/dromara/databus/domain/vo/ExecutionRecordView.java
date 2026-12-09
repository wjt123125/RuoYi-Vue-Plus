package org.dromara.databus.domain.vo;

import lombok.Data;
import org.dromara.databus.domain.DatabusExecutionNode;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 执行记录统一投影：记录会话（标题 / 建议）与 AI 读取工具共用的读取模型。
 * <p>
 * 入参 / 出参只从 {@code databus_execution} 取一次，节点与文件也由同一个装配器一次查全；
 * 两边消费方只做各自的展示策略（建议问题摘要、工具 JSON 片段），不再各自查表、各自列字段，
 * 因此不会出现「会话懂、模型不懂」的取数差异。新增一个事实只需扩这里和装配器。
 * <p>
 * 文本保留原始内容（含敏感字段），脱敏与截断由消费方在输出边界执行：
 * 建议问题按字符数截断，工具按字节数截断并按需只取节点片段。
 *
 * @author databus
 */
@Data
public class ExecutionRecordView implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 执行记录 id。
     */
    private Long executionId;

    /**
     * 链路 id（会话标题取链路名称用）。
     */
    private Long chainId;

    /**
     * 链路编码。
     */
    private String chainCode;

    /**
     * 执行状态。
     */
    private String status;

    /**
     * 触发方式。
     */
    private String triggerSource;

    /**
     * 开始时间。
     */
    private LocalDateTime startTime;

    /**
     * 结束时间。
     */
    private LocalDateTime endTime;

    /**
     * 记录创建时间（开始时间缺失时兜底）。
     */
    private LocalDateTime createTime;

    /**
     * 耗时（毫秒）。
     */
    private Long duration;

    /**
     * 执行级错误信息。
     */
    private String errorMsg;

    /**
     * 执行级入参（{@code databus_execution.request_data}）。
     */
    private String input;

    /**
     * 执行级出参（{@code databus_execution.response_data}）。
     */
    private String output;

    /**
     * 节点记录（BASIC 档为空，FULL 档带节点快照）。
     */
    private List<DatabusExecutionNode> nodes = List.of();

    /**
     * 运行文件（入参 / 产出，按方向区分）。
     */
    private List<ExecutionFileVo> files = List.of();

}