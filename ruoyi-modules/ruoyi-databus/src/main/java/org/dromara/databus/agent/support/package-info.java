/**
 * AI agent 的域内协作者与共享工具：身份守卫、身份解析、错误信封组装、会话元信息、执行记录投影装配，
 * 外加脱敏与空白串归一两个无状态工具。
 * <p>
 * 后缀按职责取：{@code *Support}（领域步骤）、{@code *Guard}（身份与权限守卫）、
 * {@code *Resolver}（解析与归类）、{@code *Assembler}（多表数据装配成统一投影）。
 * {@link SensitiveMasker}、{@link AgentToolText} 是无状态静态工具，不注册为 bean：
 * 脱敏口径与「空白串一律当没填」的归一规则必须全域一致，各文件自己写一份迟早走偏。
 * 时间转文本不在这里，全模块统一走 {@code org.dromara.databus.util.DatabusTimeText}。
 * <p>
 * 值对象与异常不放这里：{@code AgentError} 在 {@code agent.event}，
 * {@code AgentGuardRejectedException} 在 {@code agent} 根包。
 *
 * @author databus
 */
package org.dromara.databus.agent.support;