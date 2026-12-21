package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.time.LocalDateTime;

/**
 * 链路执行节点记录（节点级明细）对象 databus_execution_node
 * <p>
 * 仅 FULL 档写入：NodeStepResultCollector 在节点 after 钩子按节点写入追踪牌（循环同节点多轮
 * 覆盖为最后一轮），流程结束后随总账尽力批量插入。字段来源见设计文档 §4.2——标识取 CmpStep，
 * 输入为节点执行前上下文快照，输出取 {@code $.nodes.<tag>} 产出区当场快照（布尔组件记判定）。
 *
 * @author databus
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("databus_execution_node")
public class DatabusExecutionNode extends BaseEntity {

    /**
     * 主键id
     */
    @TableId(value = "id")
    private Long id;

    /**
     * 执行记录id（databus_execution.id）
     */
    private Long executionId;

    /**
     * 节点实例id（取 CmpStep.refNode.nodeInstanceId，需开 liteflow.enable-node-instance-id；
     * 区分同一 nodeId 在链中的多次出现；循环多轮已按节点只留最后一轮，branch_info 记该轮次）
     */
    private String nodeInstanceId;

    /**
     * 节点 tag（组件实例标识/数据空间名）
     */
    private String tag;

    /**
     * 组件注册类型名（httpRequest/condition/forLoop 等）
     */
    private String nodeType;

    /**
     * 节点输入快照：节点执行前上下文数据树（按节点存，循环同节点多轮存最后一轮）
     */
    private String inputJson;

    /**
     * 节点输出快照：{@code $.nodes.<tag>} 产出区（布尔组件记判定结果）
     */
    private String outputJson;

    /**
     * 节点状态（SUCCESS成功/FAILED失败）
     */
    private String status;

    /**
     * 失败时错误信息
     */
    private String errorMsg;

    /**
     * 节点开始时间（CmpStep.startTime）
     */
    private LocalDateTime startTime;

    /**
     * 节点结束时间（CmpStep.endTime）
     */
    private LocalDateTime endTime;

    /**
     * 节点耗时（毫秒，CmpStep.timeSpent）
     */
    private Long duration;

    /**
     * 分支标记（IF 真假/SWITCH 命中 case/循环轮次）
     */
    private String branchInfo;

    /**
     * 链路嵌套深度：主链步骤=0，子链步骤按层级递增（旧数据为 null，前端按 0 处理）
     */
    private Integer depth;

    /**
     * 该步所属链的 chainCode（子链步骤标明归属；主链步骤即执行链本身）
     */
    private String ownerChain;

}
