package org.dromara.databus.executor.trace;

import lombok.Getter;
import org.dromara.common.mybatis.utils.IdGeneratorUtil;
import org.dromara.databus.enums.LogLevelEnum;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 执行追踪牌：一次正式执行一块，由 {@code DatabusExecutor} 在开跑前挂上
 * DatabusContext，流程结束的 afterFlow 钩子里凭它落库。
 * <p>
 * 挂牌规则：
 * <ul>
 *     <li>正式执行按 chainCode 查到链路且 log_level 非 OFF 才挂牌，档位决定历史记录写到哪一层：
 *     BASIC 只写执行级总账，FULL 总账 + 按节点 IO；</li>
 *     <li>OFF 不挂牌、不落库；</li>
 *     <li>链路查不到：挂 BASIC 牌（chainId 为空），照常执行让 LiteFlow 暴露 ChainNotFound，
 *     同时留一条失败总账；</li>
 *     <li>试运行（executeByEl）不挂牌、不写执行记录历史。</li>
 * </ul>
 * <p>
 * 并发红线：WHEN 并行时节点 after 钩子在 CompletableFuture 工作线程并发触发，
 * {@link #nodeRows} 必须是线程安全 Map；按节点标识存取，循环同节点多轮后写覆盖前写
 * （只留最后一轮）。allOf 的 join 构成 happens-before，afterFlow 排空时数据必齐。
 *
 * @author databus
 */
@Getter
public class ExecutionTrace {

    /**
     * 执行记录id（databus_execution 主键，雪花算法预生成）
     */
    private final Long recordId;

    /**
     * 链路id（链路查不到时为 null）
     */
    private final Long chainId;

    /**
     * 链路编码
     */
    private final String chainCode;

    /**
     * 记录档位（BASIC/FULL）
     */
    private final String logLevel;

    /**
     * 执行入参 JSON（开跑前数据树快照，重跑据此还原）
     */
    private final String requestData;

    /**
     * 执行开始时间（execute2Resp 之前，端到端口径）
     */
    private final Date startTime;

    /**
     * 触发来源（MANUAL/SCHEDULED/API/ALERT；ALERT 产生的执行不参与告警评估，防死循环）
     */
    private final String triggerSource;

    /**
     * 节点级 IO 缓冲：按节点键（所属链 + 深度 + tag）存放，循环同节点多轮覆盖为最后一轮。
     * 并发写用 ConcurrentHashMap，afterFlow 单次排空。
     */
    private final Map<String, NodeTraceItem> nodeRows = new ConcurrentHashMap<>();

    /**
     * 节点执行前整树快照：按线程维护栈（WHEN 并行线程各自一栈），
     * before 钩子压栈、after 钩子弹栈。用栈而非单值是因为子链嵌套：
     * 父链节点 before 压入后，子链节点在本线程里继续压/弹，父链 after 必须取回自己那层。
     * 栈空即 remove，防线程池复用串台。
     */
    private final ThreadLocal<Deque<String>> inputSnapshot =
        ThreadLocal.withInitial(ArrayDeque::new);

    /**
     * 子链嵌套执行计数：chainRef 组件进入子链 execute2Resp 前后 +1/-1；
     * 流程级落库钩子见 {@link #isNested()} 时跳过（子链不单独写执行记录，步骤并入父链）。
     */
    private final AtomicInteger nestedDepth = new AtomicInteger();

    ExecutionTrace(Long recordId, Long chainId, String chainCode, String logLevel,
                   String requestData, Date startTime, String triggerSource) {
        this.recordId = recordId;
        this.chainId = chainId;
        this.chainCode = chainCode;
        this.logLevel = logLevel;
        this.requestData = requestData;
        this.startTime = startTime;
        this.triggerSource = triggerSource;
    }

    /**
     * 开一块正式执行追踪牌（id 在挂牌时生成，保证总账主键与节点行外键执行前就已确定）。
     */
    public static ExecutionTrace start(Long chainId, String chainCode, String logLevel,
                                       String requestData, Date startTime, String triggerSource) {
        return new ExecutionTrace(IdGeneratorUtil.nextLongId(), chainId, chainCode, logLevel,
            requestData, startTime, triggerSource);
    }

    /**
     * 是否 FULL 档（历史记录带按节点 IO）。
     */
    public boolean isFull() {
        return LogLevelEnum.FULL.getCode().equals(logLevel);
    }

    /**
     * before 钩子拍摄节点执行前数据树整树快照（仅 FULL 档由采集器调用）。
     */
    public void captureInput(String json) {
        inputSnapshot.get().push(json);
    }

    /**
     * after 钩子取走本线程栈顶的节点前快照并出栈，未拍到返回 null。
     */
    public String consumeInput() {
        Deque<String> stack = inputSnapshot.get();
        String value = stack.poll();
        if (stack.isEmpty()) {
            inputSnapshot.remove();
        }
        return value;
    }

    /**
     * 标记进入一层子链执行；与 {@link #exitNested()} 成对调用（try/finally）。
     */
    public void enterNested() {
        nestedDepth.incrementAndGet();
    }

    /**
     * 标记退出一层子链执行。
     */
    public void exitNested() {
        nestedDepth.decrementAndGet();
    }

    /**
     * 当前是否处于子链嵌套执行中（流程级落库钩子据此跳过子链，避免重复写总账）。
     */
    public boolean isNested() {
        return nestedDepth.get() > 0;
    }

    /**
     * 按节点登记节点轨迹行（线程安全）：同节点后写覆盖前写，循环多轮只留最后一轮。
     */
    public void putNode(NodeTraceItem row) {
        if (row == null) {
            return;
        }
        nodeRows.put(nodeKey(row), row);
    }

    /**
     * 排空全部节点行（afterFlow 落库时调用一次；并发写在此前已由 join 保证可见）。
     * 按开始时间升序返回，保证界面展示顺序稳定；同时间按 tag 兜底排序。
     */
    public List<NodeTraceItem> drainNodes() {
        List<NodeTraceItem> rows = new ArrayList<>(nodeRows.values());
        nodeRows.clear();
        rows.sort(Comparator
            .comparing(NodeTraceItem::getStartTime, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(NodeTraceItem::getTag, Comparator.nullsLast(Comparator.naturalOrder())));
        return rows;
    }

    /**
     * 节点键：所属链 + 深度 + tag。循环同节点多轮 key 相同，自然覆盖为最后一轮。
     */
    private static String nodeKey(NodeTraceItem row) {
        return (row.getOwnerChain() == null ? "" : row.getOwnerChain()) + "|"
            + (row.getDepth() == null ? 0 : row.getDepth()) + "|"
            + (row.getTag() == null ? "" : row.getTag());
    }

}
