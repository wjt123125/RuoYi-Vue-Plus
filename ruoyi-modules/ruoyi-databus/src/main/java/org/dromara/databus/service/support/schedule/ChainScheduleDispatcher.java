package org.dromara.databus.service.support.schedule;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.domain.DatabusChain;
import org.dromara.databus.domain.DatabusChainSchedule;
import org.dromara.databus.enums.ChainStatusEnum;
import org.dromara.databus.enums.ScheduleResultEnum;
import org.dromara.databus.enums.TriggerSourceEnum;
import org.dromara.databus.executor.DatabusExecutionResult;
import org.dromara.databus.executor.DatabusExecutor;
import org.dromara.databus.mapper.DatabusChainMapper;
import org.dromara.databus.mapper.DatabusChainScheduleMapper;
import org.dromara.databus.util.JsonCodec;
import org.springframework.stereotype.Component;

/**
 * 定时调度执行派发器：在线程池线程里跑一次链路，并回写本次触发结果。
 * <p>
 * 执行复用 {@link DatabusExecutor}（来源记为 SCHEDULED），执行记录、指标、告警全部沿用现有体系；
 * 回写用「id + 抢占后的 version」条件更新，防止「RUNNING 超时被回收、旧任务晚到」
 * 把新一轮的 RUNNING 状态覆盖掉。
 * <p>
 * 后台线程没有登录态，执行记录的 create_by 由框架自动填 -1，来源靠 trigger_source 区分，不伪造执行人。
 * 任何异常只记日志并落 FAILED，不向调度线程抛回。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChainScheduleDispatcher {

    private final DatabusChainMapper chainMapper;

    private final DatabusChainScheduleMapper scheduleMapper;

    private final DatabusExecutor databusExecutor;

    /**
     * 执行一次已抢占的调度配置。
     *
     * @param scheduleId     调度配置id
     * @param chainId        链路id
     * @param claimedVersion 抢占成功后的 version（回写条件）
     */
    public void dispatch(Long scheduleId, Long chainId, int claimedVersion) {
        DatabusChain chain = chainMapper.selectById(chainId);
        if (chain == null) {
            // 链路已被删除：停用调度，避免扫描器每轮反复取到这条孤儿配置
            log.warn("定时执行跳过：链路已删除 scheduleId={} chainId={}", scheduleId, chainId);
            disable(scheduleId, ScheduleResultEnum.SKIPPED_DISABLED);
            return;
        }
        if (!ChainStatusEnum.ENABLED.getCode().equals(chain.getStatus())) {
            // 下线时已主动停用；这里是兜底（直接改库/竞态），只记结果不改 enabled
            log.info("定时执行跳过：链路未发布 scheduleId={} chainCode={} status={}",
                scheduleId, chain.getChainCode(), chain.getStatus());
            finish(scheduleId, claimedVersion, null, ScheduleResultEnum.SKIPPED_DISABLED);
            return;
        }
        DatabusChainSchedule schedule = scheduleMapper.selectById(scheduleId);
        Object requestData;
        try {
            requestData = JsonCodec.parseStrict(schedule == null ? null : schedule.getInputParams());
        } catch (IllegalArgumentException e) {
            log.error("定时执行失败：调度入参 JSON 非法 scheduleId={} chainCode={} err={}",
                scheduleId, chain.getChainCode(), e.getMessage());
            finish(scheduleId, claimedVersion, null, ScheduleResultEnum.FAILED);
            return;
        }
        try {
            DatabusExecutionResult result = databusExecutor.execute(
                chain.getChainCode(), requestData, TriggerSourceEnum.SCHEDULED);
            finish(scheduleId, claimedVersion, result.getRecordId(),
                result.isSuccess() ? ScheduleResultEnum.SUCCESS : ScheduleResultEnum.FAILED);
        } catch (ServiceException e) {
            // 必填校验等执行入口前置异常（此时尚未落执行记录）
            log.warn("定时执行失败 scheduleId={} chainCode={} err={}", scheduleId, chain.getChainCode(), e.getMessage());
            finish(scheduleId, claimedVersion, null, ScheduleResultEnum.FAILED);
        } catch (Throwable e) {
            log.error("定时执行异常 scheduleId={} chainCode={}", scheduleId, chain.getChainCode(), e);
            finish(scheduleId, claimedVersion, null, ScheduleResultEnum.FAILED);
        }
    }

    /**
     * 回写执行结果（条件：抢占后的 version 未被新一轮覆盖）。
     */
    private void finish(Long scheduleId, int claimedVersion, Long recordId, ScheduleResultEnum result) {
        var wrapper = Wrappers.<DatabusChainSchedule>lambdaUpdate()
            .eq(DatabusChainSchedule::getId, scheduleId)
            .eq(DatabusChainSchedule::getVersion, claimedVersion)
            .set(DatabusChainSchedule::getLastResult, result.getCode())
            .setSql("update_time = utc_timestamp()");
        if (recordId != null) {
            wrapper.set(DatabusChainSchedule::getLastRecordId, recordId);
        }
        int rows = scheduleMapper.update(null, wrapper);
        if (rows == 0) {
            // 超时被回收后旧任务晚到，或用户在执行期间改了配置：保留新一轮状态，不覆盖
            log.warn("定时执行结果未回写（version 已变化） scheduleId={} version={} result={}",
                scheduleId, claimedVersion, result.getCode());
        }
    }

    /**
     * 停用调度（链路已删除时不可恢复）。
     */
    private void disable(Long scheduleId, ScheduleResultEnum result) {
        scheduleMapper.update(null, Wrappers.<DatabusChainSchedule>lambdaUpdate()
            .eq(DatabusChainSchedule::getId, scheduleId)
            .set(DatabusChainSchedule::getEnabled, "0")
            .set(DatabusChainSchedule::getLastResult, result.getCode())
            .setSql("version = version + 1")
            .setSql("update_time = utc_timestamp()"));
    }

}