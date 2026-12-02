package org.dromara.databus.service;

import org.dromara.databus.domain.bo.DatabusChainScheduleBo;
import org.dromara.databus.domain.vo.DatabusChainScheduleVo;

import java.util.List;

/**
 * 链路定时调度配置服务接口
 *
 * @author databus
 */
public interface IDatabusChainScheduleService {

    /**
     * 查询链路的调度配置；未配置时返回默认骨架（停用 + 默认时区），前端无需自行兜底。
     *
     * @param chainId 链路id
     * @return 调度配置
     */
    DatabusChainScheduleVo queryByChainId(Long chainId);

    /**
     * 保存调度配置（一条链路最多一条，按 chainId 新增或更新）。
     * <p>
     * 保存即校验 cron、调度入参与链路发布状态；启用要求链路已发布且操作者具备发布权限。
     *
     * @param chainId 链路id
     * @param bo      配置
     * @param userId  当前用户id（归属校验）
     * @return 是否保存成功
     */
    Boolean save(Long chainId, DatabusChainScheduleBo bo, Long userId);

    /**
     * 预览接下来 5 次触发时间（按配置时区格式化）。
     *
     * @param cronExpression 表达式
     * @param timezone       时区
     * @return 触发时间列表
     */
    List<String> preview(String cronExpression, String timezone);

}