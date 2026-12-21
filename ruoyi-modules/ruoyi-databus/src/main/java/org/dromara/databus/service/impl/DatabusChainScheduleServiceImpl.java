package org.dromara.databus.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.MapstructUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.databus.context.InputParamValidator;
import org.dromara.databus.domain.DatabusChain;
import org.dromara.databus.domain.DatabusChainSchedule;
import org.dromara.databus.domain.bo.DatabusChainScheduleBo;
import org.dromara.databus.domain.vo.DatabusChainScheduleVo;
import org.dromara.databus.enums.ChainStatusEnum;
import org.dromara.databus.enums.OwnerTypeEnum;
import org.dromara.databus.mapper.DatabusChainMapper;
import org.dromara.databus.mapper.DatabusChainScheduleMapper;
import org.dromara.databus.service.IDatabusChainScheduleService;
import org.dromara.databus.service.support.schedule.ChainScheduleCronSupport;
import org.dromara.databus.util.JsonCodec;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 链路定时调度配置服务实现。
 * <p>
 * 保存口径：
 * <ul>
 *   <li>cron 规整为 6 段入库，并立即重算 next_fire_time（修改配置不等下一轮扫描）；</li>
 *   <li>调度入参按链路最新 inputParams 定义做必填校验，与手动执行同一套校验；</li>
 *   <li>启停即启即校验链路已发布；下线、删除时的自动处理在生命周期钩子里，不在这里；</li>
 *   <li>更新带 version 条件，防止两个页面同时保存互相覆盖。</li>
 * </ul>
 *
 * @author databus
 */
@Service
@RequiredArgsConstructor
public class DatabusChainScheduleServiceImpl implements IDatabusChainScheduleService {

    /**
     * 启用标记（表列 char(1)）。
     */
    private static final String ENABLED_FLAG = "1";

    /**
     * 停用标记。
     */
    private static final String DISABLED_FLAG = "0";

    /**
     * 错过策略本期固定 SKIP。
     */
    private static final String MISFIRE_POLICY_SKIP = "SKIP";

    /**
     * 预览条数。
     */
    private static final int PREVIEW_COUNT = 5;

    private final DatabusChainMapper chainMapper;

    private final DatabusChainScheduleMapper scheduleMapper;

    private final ChainScheduleCronSupport cronSupport;

    @Override
    public DatabusChainScheduleVo queryByChainId(Long chainId) {
        DatabusChainSchedule existing = scheduleMapper.selectOne(Wrappers.<DatabusChainSchedule>lambdaQuery()
            .eq(DatabusChainSchedule::getChainId, chainId));
        if (existing != null) {
            return MapstructUtils.convert(existing, DatabusChainScheduleVo.class);
        }
        // 未配置过：返回骨架，前端打开弹窗不用自己拼默认值
        DatabusChainScheduleVo skeleton = new DatabusChainScheduleVo();
        skeleton.setChainId(chainId);
        skeleton.setTimezone(ChainScheduleCronSupport.DEFAULT_TIMEZONE);
        skeleton.setEnabled(DISABLED_FLAG);
        skeleton.setMisfirePolicy(MISFIRE_POLICY_SKIP);
        return skeleton;
    }

    @Override
    public Boolean save(Long chainId, DatabusChainScheduleBo bo, Long userId) {
        DatabusChain chain = chainMapper.selectById(chainId);
        if (chain == null) {
            throw new ServiceException("链路不存在或已删除");
        }
        assertCanEdit(chain, userId);
        // Cron 语法 + 最小间隔 + 时区合法性（报错带具体原因）
        cronSupport.validate(bo.getCronExpression(), bo.getTimezone());
        String cronExpression = cronSupport.normalize(bo.getCronExpression());
        String timezone = StringUtils.isBlank(bo.getTimezone())
            ? ChainScheduleCronSupport.DEFAULT_TIMEZONE : bo.getTimezone().trim();
        String enabled = normalizeEnabled(bo.getEnabled());
        if (ENABLED_FLAG.equals(enabled)) {
            // 调度只能执行已发布链路：草稿/已下线没有可运行的规则版本
            if (!ChainStatusEnum.ENABLED.getCode().equals(chain.getStatus())) {
                throw new ServiceException("请先发布链路再启用定时调度");
            }
            if (!StpUtil.hasPermission("databus:editor:publish")) {
                throw new ServiceException("启用定时调度需要链路发布权限");
            }
        }
        // 调度入参：必须是合法 JSON，且满足链路变量清单当前登记的必填项
        Object requestData;
        try {
            requestData = JsonCodec.parseStrict(bo.getInputParams());
        } catch (IllegalArgumentException e) {
            throw new ServiceException("调度入参不是合法 JSON：" + e.getMessage());
        }
        InputParamValidator.validateRequiredVariables(chain.getVariables(), requestData);
        String inputParams = StringUtils.isBlank(bo.getInputParams()) ? null : bo.getInputParams().trim();
        // 立即重算下次触发时间：保存后不等下一轮扫描才生效
        LocalDateTime now = scheduleMapper.selectUtcNow();
        if (now == null) {
            throw new ServiceException("无法获取数据库时间，请稍后重试");
        }
        LocalDateTime nextFireTime = cronSupport.nextFireTime(cronExpression, timezone, now, now);
        if (nextFireTime == null) {
            throw new ServiceException("Cron 表达式无法算出后续触发时间：" + cronExpression);
        }
        DatabusChainSchedule existing = scheduleMapper.selectOne(Wrappers.<DatabusChainSchedule>lambdaQuery()
            .eq(DatabusChainSchedule::getChainId, chainId));
        if (existing == null) {
            DatabusChainSchedule add = new DatabusChainSchedule();
            add.setChainId(chainId);
            add.setChainCode(chain.getChainCode());
            add.setCronExpression(cronExpression);
            add.setTimezone(timezone);
            add.setEnabled(enabled);
            add.setMisfirePolicy(MISFIRE_POLICY_SKIP);
            add.setInputParams(inputParams);
            add.setNextFireTime(nextFireTime);
            add.setVersion(0);
            add.setRemark(bo.getRemark());
            return scheduleMapper.insert(add) > 0;
        }
        int version = existing.getVersion() == null ? 0 : existing.getVersion();
        int rows = scheduleMapper.update(null, Wrappers.<DatabusChainSchedule>lambdaUpdate()
            .eq(DatabusChainSchedule::getId, existing.getId())
            .eq(DatabusChainSchedule::getVersion, version)
            .set(DatabusChainSchedule::getChainCode, chain.getChainCode())
            .set(DatabusChainSchedule::getCronExpression, cronExpression)
            .set(DatabusChainSchedule::getTimezone, timezone)
            .set(DatabusChainSchedule::getEnabled, enabled)
            .set(DatabusChainSchedule::getMisfirePolicy, MISFIRE_POLICY_SKIP)
            .set(DatabusChainSchedule::getInputParams, inputParams)
            .set(DatabusChainSchedule::getNextFireTime, nextFireTime)
            .set(DatabusChainSchedule::getRemark, bo.getRemark())
            .set(DatabusChainSchedule::getVersion, version + 1)
            .setSql("update_time = utc_timestamp()"));
        if (rows == 0) {
            throw new ServiceException("调度配置已被修改，请刷新后重试");
        }
        return true;
    }

    @Override
    public List<String> preview(String cronExpression, String timezone) {
        cronSupport.validate(cronExpression, timezone);
        return cronSupport.preview(cronExpression, timezone, PREVIEW_COUNT);
    }

    /**
     * 归一化启停值：空按停用处理，非 1/0 直接拒绝。
     */
    private String normalizeEnabled(String enabled) {
        if (StringUtils.isBlank(enabled)) {
            return DISABLED_FLAG;
        }
        String value = enabled.trim();
        if (!ENABLED_FLAG.equals(value) && !DISABLED_FLAG.equals(value)) {
            throw new ServiceException("启停标记非法（合法值：1 启用 / 0 停用）");
        }
        return value;
    }

    /**
     * 编辑归属校验（与链路编辑同口径）：系统资源仅治理角色可改，用户资源仅作者本人可改。
     */
    private void assertCanEdit(DatabusChain chain, Long userId) {
        if (OwnerTypeEnum.SYSTEM.getCode().equals(chain.getOwnerType())) {
            if (!StpUtil.hasPermission("databus:market:review")) {
                throw new ServiceException("系统链路仅治理角色可修改");
            }
        } else if (!Objects.equals(chain.getCreateBy(), userId)) {
            throw new ServiceException("只能修改自己创建的链路");
        }
    }

}