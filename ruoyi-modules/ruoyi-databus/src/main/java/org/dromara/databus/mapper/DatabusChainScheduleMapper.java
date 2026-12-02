package org.dromara.databus.mapper;

import org.apache.ibatis.annotations.Select;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.databus.domain.DatabusChainSchedule;
import org.dromara.databus.domain.vo.DatabusChainScheduleVo;

import java.time.LocalDateTime;

/**
 * 链路定时调度配置 Mapper 接口
 *
 * @author databus
 */
public interface DatabusChainScheduleMapper extends BaseMapperPlus<DatabusChainSchedule, DatabusChainScheduleVo> {

    /**
     * 取数据库 UTC 墙钟时间：到期判断、抢占与回写统一用数据库时钟，
     * 避免应用与数据库时区配置不一致时触发时间整体偏移。
     *
     * @return 当前 UTC 时间（墙钟）
     */
    @Select("select utc_timestamp()")
    LocalDateTime selectUtcNow();

}