package org.dromara.databus.executor.trace;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * 节点执行轨迹行（节点级 IO 快照的<b>纯数据</b>对象）。
 * <p>
 * 由 {@code NodeStepResultCollector} 在节点 after 钩子里当场填充，按节点登记进
 * {@link ExecutionTrace} 的线程安全 Map（循环同节点多轮覆盖为最后一轮）；流程结束后
 * 由落库钩子写入历史 FULL 节点明细（databus_execution_node）。
 * <p>
 * 红线：只存可序列化的纯数据，<b>禁止持有 NodeComponent/Slot/CmpStep 引用</b>——
 * WHEN 并行的工作线程来自公共线程池，引用残留会拖住整条执行对象图。
 *
 * @author databus
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NodeTraceItem {

    /**
     * 节点实例id（取 CmpStep.refNode.nodeInstanceId，需开 enable-node-instance-id；
     * 区分同一 nodeId 在链中的多次出现；循环多轮已按节点覆盖只留最后一轮，branchInfo 记该轮次）
     */
    private String nodeInstanceId;

    /**
     * 节点 tag（组件实例标识/数据空间名；tag 缺失时回退 nodeId 兜底）
     */
    private String tag;

    /**
     * 组件注册类型名（httpRequest/condition/forLoop 等）
     */
    private String nodeType;

    /**
     * 节点输入快照：节点执行前上下文数据树（before 钩子拍摄，after 消费）
     */
    private String inputJson;

    /**
     * 节点输出快照：节点执行后 {@code $.nodes.<tag>} 产出区快照（布尔组件记判定结果）
     */
    private String outputJson;

    /**
     * 节点状态（SUCCESS/FAILED）
     */
    private String status;

    /**
     * 失败时错误信息
     */
    private String errorMsg;

    /**
     * 节点开始时间
     */
    private Date startTime;

    /**
     * 节点结束时间
     */
    private Date endTime;

    /**
     * 节点耗时（毫秒）
     */
    private Long duration;

    /**
     * 分支标记（IF 真假/SWITCH 命中 case/循环轮次，可多段拼接）
     */
    private String branchInfo;

    /**
     * 链路嵌套深度：主链步骤=0，子链步骤按层级递增（执行明细的缩进依据）
     */
    private Integer depth;

    /**
     * 该步所属链的 chainCode（子链步骤标明归属；主链步骤即执行链本身）
     */
    private String ownerChain;

}
