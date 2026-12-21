/**
 * 执行记录采集骨架（追踪牌模式）：
 * <ul>
 *     <li>{@link org.dromara.databus.executor.trace.ExecutionTrace}——一次正式执行一块牌，
 *     挂在 DatabusContext 上，持记录 id/档位/入参快照/起点与 FULL 档按节点线程安全 IO 缓冲
 *     （循环同节点多轮存最后一轮）；</li>
 *     <li>{@link org.dromara.databus.executor.trace.NodeTraceItem}——节点级 IO 快照纯数据对象；</li>
 *     <li>{@link org.dromara.databus.executor.trace.ExecutionTraceRecorder}——独立事务落库
 *     （总账必达、明细尽力）。</li>
 * </ul>
 * 钩子在 executor 包：NodeStepResultCollector（节点采集）/ FlowExecutionTraceLifeCycle（总账与
 * FULL 节点明细落库）。
 *
 * @author databus
 */
package org.dromara.databus.executor.trace;
