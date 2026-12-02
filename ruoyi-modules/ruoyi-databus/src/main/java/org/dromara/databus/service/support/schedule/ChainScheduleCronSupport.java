package org.dromara.databus.service.support.schedule;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.databus.config.properties.DatabusScheduleProperties;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 定时调度的 Cron 校验与时间换算。
 * <p>
 * 语法按 Spring {@link CronExpression} 的 6 段理解（秒 分 时 日 月 周），不是 Quartz：
 * 星期 0–6/7 表示周日（Quartz 是 1–7 且 1=周日，直接照搬会整体错一天），
 * 支持 L / W / #，但语义与 Quartz 有差异，须按 Spring 的规则理解。
 * <p>
 * 时区换算链路：cron + timezone → ZonedDateTime → Instant → UTC {@link LocalDateTime}。
 * 表里的时间列统一存 UTC 墙钟，因此本类的出入口都是 UTC 墙钟。
 *
 * @author databus
 */
@Component
public class ChainScheduleCronSupport {

    /**
     * 默认时区（未填写 timezone 时使用）。
     */
    public static final String DEFAULT_TIMEZONE = "Asia/Shanghai";

    /**
     * 计算下一次触发时防止极端表达式死循环的上限。
     */
    private static final int NEXT_GUARD = 1000;

    /**
     * 校验采样次数（连续取 10 次判断最小相邻间隔）。
     */
    private static final int VALIDATE_SAMPLES = 10;

    private static final DateTimeFormatter DISPLAY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DatabusScheduleProperties properties;

    public ChainScheduleCronSupport(DatabusScheduleProperties properties) {
        this.properties = properties;
    }

    /**
     * 规整为 Spring 6 段表达式：5 段（分 时 日 月 周）自动补秒，6 段原样返回。
     *
     * @param cronExpression 原始表达式
     * @return 6 段表达式
     */
    public String normalize(String cronExpression) {
        if (StringUtils.isBlank(cronExpression)) {
            throw new ServiceException("Cron 表达式不能为空");
        }
        String trimmed = cronExpression.trim();
        int fields = trimmed.split("\\s+").length;
        if (fields == 5) {
            return "0 " + trimmed;
        }
        if (fields != 6) {
            throw new ServiceException("Cron 表达式必须是 5 段或 6 段（秒 分 时 日 月 周）：" + cronExpression);
        }
        return trimmed;
    }

    /**
     * 解析时区，空值按默认时区处理。
     *
     * @param timezone 时区 id
     * @return 时区
     */
    public ZoneId zoneId(String timezone) {
        String tz = StringUtils.isBlank(timezone) ? DEFAULT_TIMEZONE : timezone.trim();
        try {
            return ZoneId.of(tz);
        } catch (DateTimeException e) {
            throw new ServiceException("时区非法：" + tz);
        }
    }

    /**
     * 解析表达式（不做间隔校验）。
     *
     * @param cronExpression 原始表达式
     * @return Spring CronExpression
     */
    public CronExpression parse(String cronExpression) {
        try {
            return CronExpression.parse(normalize(cronExpression));
        } catch (IllegalArgumentException e) {
            throw new ServiceException("Cron 表达式非法：" + e.getMessage());
        }
    }

    /**
     * 保存前校验：表达式可解析、后续触发时间可算出、连续触发的最小相邻间隔不小于配置值。
     * <p>
     * 用「最小相邻间隔」而不是平均值：59s/61s/59s 这种抖动按平均会被放过。
     *
     * @param cronExpression 原始表达式
     * @param timezone       时区
     */
    public void validate(String cronExpression, String timezone) {
        ZoneId zone = zoneId(timezone);
        CronExpression cron = parse(cronExpression);
        ZonedDateTime cursor = ZonedDateTime.now(zone);
        ZonedDateTime previous = null;
        for (int i = 0; i < VALIDATE_SAMPLES; i++) {
            ZonedDateTime next = cron.next(cursor);
            if (next == null) {
                throw new ServiceException("Cron 表达式无法算出后续触发时间：" + cronExpression);
            }
            if (previous != null
                && Duration.between(previous, next).getSeconds() < properties.getMinIntervalSeconds()) {
                throw new ServiceException("Cron 触发间隔不能小于 " + properties.getMinIntervalSeconds()
                    + " 秒：" + cronExpression);
            }
            previous = next;
            cursor = next;
        }
    }

    /**
     * 计算下一次触发时间：从 max(nowUtc, baseUtc) 开始循环取 cron 的 next，直到结果晚于 nowUtc。
     * <p>
     * 循环上限 {@value #NEXT_GUARD} 次，防止极端表达式（如 2 月 30 日）死循环；
     * 返回 null 表示表达式没有后续触发点，调用方应停用调度。
     *
     * @param cronExpression 原始表达式
     * @param timezone       时区
     * @param baseUtc        基准时间（通常是上次计划触发时间）
     * @param nowUtc         当前时间（UTC 墙钟）
     * @return 下一次触发时间（UTC 墙钟），无后续触发点返回 null
     */
    public LocalDateTime nextFireTime(String cronExpression, String timezone,
                                      LocalDateTime baseUtc, LocalDateTime nowUtc) {
        ZoneId zone = zoneId(timezone);
        CronExpression cron = parse(cronExpression);
        Instant now = nowUtc.toInstant(ZoneOffset.UTC);
        Instant base = baseUtc != null && baseUtc.isAfter(nowUtc) ? baseUtc.toInstant(ZoneOffset.UTC) : now;
        ZonedDateTime cursor = ZonedDateTime.ofInstant(base, zone);
        for (int i = 0; i < NEXT_GUARD; i++) {
            ZonedDateTime next = cron.next(cursor);
            if (next == null) {
                return null;
            }
            if (next.toInstant().isAfter(now)) {
                return LocalDateTime.ofInstant(next.toInstant(), ZoneOffset.UTC);
            }
            cursor = next;
        }
        return null;
    }

    /**
     * 预览接下来若干次触发时间（按配置时区格式化，直接给前端展示，前端不重复实现 cron 计算）。
     *
     * @param cronExpression 原始表达式
     * @param timezone       时区
     * @param count          次数
     * @return 格式化后的触发时间列表
     */
    public List<String> preview(String cronExpression, String timezone, int count) {
        ZoneId zone = zoneId(timezone);
        CronExpression cron = parse(cronExpression);
        List<String> result = new ArrayList<>();
        ZonedDateTime cursor = ZonedDateTime.now(zone);
        for (int i = 0; i < count; i++) {
            ZonedDateTime next = cron.next(cursor);
            if (next == null) {
                break;
            }
            result.add(next.format(DISPLAY_FORMAT));
            cursor = next;
        }
        return result;
    }

}