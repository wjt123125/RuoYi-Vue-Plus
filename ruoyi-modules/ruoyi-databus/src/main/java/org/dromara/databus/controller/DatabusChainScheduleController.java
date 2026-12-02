package org.dromara.databus.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.redis.annotation.RepeatSubmit;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.common.web.core.BaseController;
import org.dromara.databus.domain.bo.DatabusChainScheduleBo;
import org.dromara.databus.domain.vo.DatabusChainScheduleVo;
import org.dromara.databus.service.IDatabusChainScheduleService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 链路定时调度配置接口。
 * <p>
 * 路径挂在 /databus/chain 下，与链路资源同前缀；预览接口独立于保存，
 * 前端编辑 cron 时即时展示未来 5 次触发时间，不在前端重复实现 cron 计算。
 *
 * @author databus
 */
@Validated
@RequiredArgsConstructor
@RestController
@RequestMapping("/databus/chain")
public class DatabusChainScheduleController extends BaseController {

    private final IDatabusChainScheduleService scheduleService;

    /**
     * 查询链路调度配置（未配置返回停用骨架）。
     *
     * @param chainId 链路id
     * @return 调度配置
     */
    @SaCheckPermission("databus:editor:edit")
    @GetMapping("/{chainId}/schedule")
    public R<DatabusChainScheduleVo> getSchedule(@PathVariable Long chainId) {
        return R.ok(scheduleService.queryByChainId(chainId));
    }

    /**
     * 保存调度配置。启用时要求链路已发布且具备发布权限（服务层校验）。
     *
     * @param chainId 链路id
     * @param bo      配置
     * @return 是否保存成功
     */
    @SaCheckPermission("databus:editor:edit")
    @Log(title = "链路定时调度", businessType = BusinessType.UPDATE)
    @RepeatSubmit
    @PutMapping("/{chainId}/schedule")
    public R<Void> saveSchedule(@PathVariable Long chainId,
                                @Validated @RequestBody DatabusChainScheduleBo bo) {
        return toAjax(scheduleService.save(chainId, bo, LoginHelper.getUserId()));
    }

    /**
     * 预览接下来 5 次触发时间（按配置时区格式化）。
     *
     * @param bo 表达式与时区
     * @return 触发时间列表
     */
    @SaCheckPermission("databus:editor:edit")
    @PostMapping("/schedule/preview")
    public R<List<String>> preview(@Validated @RequestBody DatabusChainScheduleBo bo) {
        return R.ok(scheduleService.preview(bo.getCronExpression(), bo.getTimezone()));
    }

}