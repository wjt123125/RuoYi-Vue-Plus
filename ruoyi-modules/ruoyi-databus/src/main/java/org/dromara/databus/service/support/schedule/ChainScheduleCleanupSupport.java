package org.dromara.databus.service.support.schedule;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.databus.domain.DatabusChainSchedule;
import org.dromara.databus.enums.ScheduleResultEnum;
import org.dromara.databus.mapper.DatabusChainScheduleMapper;
import org.springframework.stereotype.Component;

import java.util.Collection;

/**
 * 调度配置的生命周期清理：链路下线时停用、链路删除时删除。
 * <p>
 * 抽成共用支撑类是为了覆盖<b>所有</b>删除入口：资源树删除走 ChainWriteSupport，
 * 市场卸载走 MarketUninstallSupport（直接 chainMapper.deleteByIds）。两处共用同一口径，
 * 以后再加删除入口时不容易漏，也不会留下指向已删链路的调度孤儿行。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class ChainScheduleCleanupSupport {

    private final DatabusChainScheduleMapper scheduleMapper;

    /**
     * 按链路id删除调度配置（链路物理/逻辑删除时调用）。
     *
     * @param chainIds 链路id集合
     */
    public void deleteByChainIds(Collection<Long> chainIds) {
        if (chainIds == null || chainIds.isEmpty()) {
            return;
        }
        scheduleMapper.delete(Wrappers.<DatabusChainSchedule>lambdaQuery()
            .in(DatabusChainSchedule::getChainId, chainIds));
    }

    /**
     * 按链路id停用调度（链路下线时调用）。
     * <p>
     * 只改 enabled 与结果标记，保留 cron/入参与下次时间：用户重新发布后可再次启用，
     * 不必重新填写配置；重新发布不会自动恢复，避免「悄悄恢复自动执行」。
     *
     * @param chainIds 链路id集合
     */
    public void disableByChainIds(Collection<Long> chainIds) {
        if (chainIds == null || chainIds.isEmpty()) {
            return;
        }
        scheduleMapper.update(null, Wrappers.<DatabusChainSchedule>lambdaUpdate()
            .in(DatabusChainSchedule::getChainId, chainIds)
            .eq(DatabusChainSchedule::getEnabled, "1")
            .set(DatabusChainSchedule::getEnabled, "0")
            .set(DatabusChainSchedule::getLastResult, ScheduleResultEnum.SKIPPED_DISABLED.getCode())
            .setSql("version = version + 1")
            .setSql("update_time = utc_timestamp()"));
    }

    /**
     * 按链路id停用调度（单条）。
     *
     * @param chainId 链路id
     */
    public void disableByChainId(Long chainId) {
        if (chainId == null) {
            return;
        }
        disableByChainIds(java.util.List.of(chainId));
    }

}