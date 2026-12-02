package org.dromara.databus.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 链路定时调度上次触发结果（databus_chain_schedule.last_result）。
 * <p>
 * RUNNING 同时承担「在跑标记」：与抢占的 next_fire_time 推进在同一条条件 UPDATE 里写入，
 * 调度扫描据此判断上一轮是否结束（执行记录是流程结束后才落库的，表里没有 RUNNING 行可用）。
 * <p>
 * SKIPPED_* 一律不补跑：错过窗口、上一轮未结束、链路不可执行、线程池满都只推进下次时间，
 * 避免应用停机或长任务后积压一串补偿执行。
 *
 * @author databus
 */
@Getter
@AllArgsConstructor
public enum ScheduleResultEnum {

    /**
     * 已抢占、执行中
     */
    RUNNING("RUNNING", "执行中"),

    /**
     * 执行成功
     */
    SUCCESS("SUCCESS", "执行成功"),

    /**
     * 执行失败（含执行入口抛出的必填校验异常）
     */
    FAILED("FAILED", "执行失败"),

    /**
     * 上一轮未结束，本次触发跳过
     */
    SKIPPED_RUNNING("SKIPPED_RUNNING", "上轮未结束跳过"),

    /**
     * 错过触发窗口（超过宽限期），不补跑
     */
    SKIPPED_MISFIRE("SKIPPED_MISFIRE", "错过窗口跳过"),

    /**
     * 链路未发布/已下线/已删除，调度跳过
     */
    SKIPPED_DISABLED("SKIPPED_DISABLED", "链路不可用跳过"),

    /**
     * 执行线程池已满，本次触发拒绝
     */
    SKIPPED_REJECTED("SKIPPED_REJECTED", "线程池满拒绝");

    /**
     * 结果编码。
     */
    private final String code;

    /**
     * 结果说明。
     */
    private final String info;

}