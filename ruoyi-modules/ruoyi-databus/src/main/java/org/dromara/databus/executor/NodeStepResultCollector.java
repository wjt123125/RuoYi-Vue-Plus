package org.dromara.databus.executor;

import com.yomahub.liteflow.core.NodeBooleanComponent;
import com.yomahub.liteflow.core.NodeComponent;
import com.yomahub.liteflow.core.NodeSwitchComponent;
import com.yomahub.liteflow.flow.entity.CmpStep;
import com.yomahub.liteflow.lifecycle.PostProcessNodeExecuteLifeCycle;
import com.yomahub.liteflow.slot.Slot;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.dromara.databus.component.flow.LoopSupport;
import org.dromara.databus.context.DatabusContext;
import org.dromara.databus.enums.ExecutionStatusEnum;
import org.dromara.databus.executor.trace.ExecutionTrace;
import org.dromara.databus.executor.trace.NodeTraceItem;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;

/**
 * 节点执行结果采集器（LiteFlow 2.16.1+ 全局生命周期钩子）。
 * <p>
 * 每个组件执行结束后（成功/失败都回调，after 在 finally 中触发），采集两类观测信息挂到本步
 * {@link CmpStep} 上（{@link StepResultPayload}），供<b>试运行结果弹窗</b>消费：
 * <ul>
 *     <li><b>人话摘要</b>：组件在 process 收尾时通过 DatabusContext 自报的一句话；</li>
 *     <li><b>数据明细</b>：该步节点产出区 {@code $.nodes.<tag>} 的<b>当场</b> JSON 快照，
 *     循环同一组件多轮执行时各保各的现场。</li>
 * </ul>
 * <p>
 * 同时承担<b>执行记录</b>采集：上下文挂了 {@link ExecutionTrace} 且为 FULL 档时，把节点行
 * （类型/tag/状态/耗时/异常/分支/IO 快照）按节点写入追踪牌的线程安全 Map（循环同节点多轮
 * 覆盖为最后一轮），afterFlow 钩子一次性落库。不另注册第二个生命周期 Bean（同接口多实现的
 * 回调顺序框架无保证）。BASIC 档与试运行（无牌）不采集节点级 IO，零额外开销。
 * <p>
 * <b>为什么不直接在钩子里调 {@code cmp.setStepData()}</b>：2.16.3.1 源码中
 * {@code NodeComponent.execute()} 的 finally 顺序为 afterProcess(:163) →
 * {@code cmpStep.setStepData(refNode.getStepData())}(:170) → 本钩子(:186)，
 * 钩子虽在拷贝之后，但直接写 CmpStep 本体即可；写 refNode 则赶不上本次拷贝。
 * 这里从 {@code slot.getExecuteSteps()} 实时队列里反查出当前 CmpStep 直接挂载
 * （同时承担循环多轮/WHEN 并发下同实例多步骤的定位，非仅为绕过拷贝时序）。
 * <p>
 * 该钩子是全局注册的（ruoyi-workflow 等模块也用 LiteFlow），上下文中没有
 * {@link DatabusContext} 时直接跳过，绝不影响其他链路。
 *
 * @author databus
 */
@Slf4j
@Component
public class NodeStepResultCollector implements PostProcessNodeExecuteLifeCycle {

    @Override
    public void postProcessBeforeNodeExecute(NodeComponent cmp) {
        try {
            DatabusContext context = DatabusSlotSupport.findContext(cmp.getSlot());
            if (context == null) {
                return;
            }
            // 按当前节点探测到的循环深度对齐循环槽位，并逐轮刷新各层 index 与 item 产出
            LoopSupport.syncBeforeNode(cmp, context);
            // FULL 档执行记录：拍节点执行前数据树整树快照（ThreadLocal 线程隔离，after 消费）
            ExecutionTrace trace = context.getExecutionTrace();
            if (trace != null && trace.isFull()) {
                trace.captureInput(context.toJsonString());
            }
        } catch (Exception ex) {
            // 观测/循环状态同步任何异常都只记录，绝不影响业务执行
            log.error("[databus] 循环产出同步失败 nodeId={}", cmp.getNodeId(), ex);
        }
    }

    @Override
    public void postProcessAfterNodeExecute(NodeComponent cmp, long timeSpent, Exception e) {
        try {
            Slot slot = cmp.getSlot();
            DatabusContext context = DatabusSlotSupport.findContext(slot);
            if (context == null) {
                return;
            }

            String summary = context.consumeStepSummary();
            String detailJson;
            // 布尔判定结果（IF/WHILE/AND/OR 等条件节点）：同时用于明细快照与分支标记
            Boolean booleanResult = null;
            if (cmp instanceof NodeBooleanComponent booleanCmp) {
                // 条件组件不写数据空间，它的"产出"是布尔判定（循环中 getMetaValueKey 天然带轮次）
                booleanResult = booleanCmp.getItemResultMetaValue(cmp.getSlotIndex());
                detailJson = "{\"conditionResult\":" + booleanResult + "}";
                if (summary == null) {
                    summary = "条件判定为 " + booleanResult;
                }
            } else {
                detailJson = context.snapshotDataSpace(cmp.getTag());
            }

            CmpStep currentStep = findCurrentStep(slot, cmp);
            if (currentStep != null) {
                // depth/ownerChain 取自 Chain 级探针的线程链栈：CmpStep 自身不含层级信息，
                // 扁平步骤队列事后无法还原子链嵌套，只能在此刻就地打戳
                currentStep.setStepData(new StepResultPayload(summary, detailJson,
                    ChainDepthTracker.currentDepth(), ChainDepthTracker.currentChainId()));
            }

            // FULL 档执行记录：按节点登记轨迹行（WHEN 并发安全 Map，循环多轮覆盖为最后一轮）
            ExecutionTrace trace = context.getExecutionTrace();
            if (trace != null && trace.isFull()) {
                trace.putNode(toTraceRow(cmp, e, currentStep, detailJson,
                    trace.consumeInput(), booleanResult));
            }
        } catch (Exception ex) {
            // 观测逻辑任何异常都只记录，绝不影响业务执行
            log.error("[databus] 节点步骤结果采集失败 nodeId={}", cmp.getNodeId(), ex);
        }
    }

    /**
     * 组装节点轨迹行（纯数据，不持有 cmp/slot/step 引用）。
     */
    private NodeTraceItem toTraceRow(NodeComponent cmp, Exception e, CmpStep currentStep,
                                    String outputJson, String inputJson, Boolean booleanResult) {
        NodeTraceItem row = new NodeTraceItem();
        // 实例 id 统一取 refNode 通道：真实 id 由框架在开 enable-node-instance-id 时挂到 Node 上；
        // 2.16.3.1 起 CmpStep.setRefNode 已把该 id 同步到 CmpStep 自身（getter 复活），两通道等价，
        // 此处保持 refNode 写法不变。未开开关或动态建链时为 null（列可空；循环多轮按节点只留最后一轮，
        // branch_info 的 LOOP 轮次标记最后一轮）
        row.setNodeInstanceId(currentStep != null && currentStep.getRefNode() != null
            ? currentStep.getRefNode().getNodeInstanceId()
            : null);
        // tag 理论非空（数据总线 EL 每个叶子都打 tag）；双重兜底防非空列插库失败
        row.setTag(StringUtils.defaultIfBlank(cmp.getTag(), cmp.getNodeId()));
        row.setNodeType(StringUtils.defaultIfBlank(cmp.getNodeId(), "UNKNOWN"));
        // 列是 longtext，超 64KB 自设阈值的快照替换为可解析的截断摘要（业务数据不受影响）
        row.setInputJson(TraceJsonTruncator.truncate(inputJson));
        row.setOutputJson(TraceJsonTruncator.truncate(outputJson));
        row.setStatus(e == null
            ? ExecutionStatusEnum.SUCCESS.getCode()
            : ExecutionStatusEnum.FAILED.getCode());
        row.setErrorMsg(e != null ? e.getMessage() : null);
        if (currentStep != null) {
            row.setStartTime(currentStep.getStartTime());
            row.setEndTime(currentStep.getEndTime());
            row.setDuration(currentStep.getTimeSpent());
            row.setBranchInfo(resolveBranchInfo(cmp, currentStep, booleanResult));
        }
        // depth/ownerChain 与上面打戳同线程同时刻，直接取 Chain 级探针的线程链栈
        // （不依赖 currentStep：反查失败时层级信息照样可采）
        row.setDepth(ChainDepthTracker.currentDepth());
        row.setOwnerChain(ChainDepthTracker.currentChainId());
        return row;
    }

    /**
     * 解析分支/循环标记，多段用 {@code "; "} 拼接：
     * <ul>
     *     <li>布尔组件（IF/WHILE/AND/OR 条件）：{@code IF=true/false}，直接复用本钩子
     *     已通过 {@code getItemResultMetaValue} 取到的判定值；</li>
     *     <li>SWITCH 路由：{@code SWITCH=<命中节点>}，取 NodeSwitchComponent 的公开取值通道。</li>
     * </ul>
     * 注意：Slot 的 getIfResult/getSwitchResult 键是 {@code getMetaValueKey()}
     * （组件实现类名，非 tag），外部包拿不到 protected 的键，必须走组件公开方法
     * （按 tag 直取恒为 null）。
     * <ul>
     *     <li>循环体内节点再追加 {@code LOOP=<轮次>}，取 CmpStep.loopIndex（0 基）。</li>
     * </ul>
     * 取不到任何标记时返回 null（普通顺序节点）。
     */
    private String resolveBranchInfo(NodeComponent cmp, CmpStep step, Boolean booleanResult) {
        List<String> parts = new ArrayList<>(2);
        if (booleanResult != null) {
            parts.add("IF=" + booleanResult);
        } else if (cmp instanceof NodeSwitchComponent switchCmp) {
            String target = switchCmp.getItemResultMetaValue(cmp.getSlotIndex());
            if (StringUtils.isNotBlank(target)) {
                parts.add("SWITCH=" + target);
            }
        }
        if (step.getLoopIndex() != null) {
            parts.add("LOOP=" + step.getLoopIndex());
        }
        return parts.isEmpty() ? null : String.join("; ", parts);
    }

    /**
     * 反查当前正在执行（钩子此刻所属）的 CmpStep：
     * 步骤在节点执行前已入 slot 队列（{@code NodeComponent.execute} 约 :109），
     * 从队尾倒序找「同一组件实例 + 同一执行线程 + 尚未挂过本载荷」的第一步。
     * <ul>
     *     <li>循环多轮：同实例旧步骤已挂载荷被跳过，自然定位到本轮；</li>
     *     <li>WHEN 并行：不同工作线程用 threadName 区分；</li>
     *     <li>同线程串行 THEN(a,a)：前一步已挂载荷，定位到后一步。</li>
     * </ul>
     */
    private CmpStep findCurrentStep(Slot slot, NodeComponent cmp) {
        String threadName = Thread.currentThread().getName();
        Deque<CmpStep> steps = slot.getExecuteSteps();
        Iterator<CmpStep> descending = steps.descendingIterator();
        while (descending.hasNext()) {
            CmpStep step = descending.next();
            if (step.getInstance() == cmp
                && threadName.equals(step.getThreadName())
                && !(step.getStepData() instanceof StepResultPayload)) {
                return step;
            }
        }
        return null;
    }
}
