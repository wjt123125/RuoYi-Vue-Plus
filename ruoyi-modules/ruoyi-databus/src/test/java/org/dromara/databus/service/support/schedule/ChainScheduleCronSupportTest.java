package org.dromara.databus.service.support.schedule;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.config.properties.DatabusScheduleProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 定时调度 cron 计算单测（设计档 §14）：
 * 5 段补秒、星期 0/7 语义、跨时区换算、最小间隔拦截、无后续触发点。
 */
@Tag("dev")
class ChainScheduleCronSupportTest {

    private ChainScheduleCronSupport support;

    @BeforeEach
    void setUp() {
        DatabusScheduleProperties properties = new DatabusScheduleProperties();
        properties.setMinIntervalSeconds(60);
        support = new ChainScheduleCronSupport(properties);
    }

    @Test
    void normalizeShouldPrependSecondForFiveFields() {
        assertEquals("0 */5 * * * *", support.normalize("*/5 * * * *"));
        assertEquals("0 0 2 * * ?", support.normalize("  0 0 2 * * ?  "));
        assertThrows(ServiceException.class, () -> support.normalize(""));
        assertThrows(ServiceException.class, () -> support.normalize("1 2 3"));
    }

    @Test
    void dayOfWeekZeroAndSevenShouldBothMeanSunday() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime sundayByZero = support.nextFireTime("0 0 9 ? * 0", "UTC", now, now);
        LocalDateTime sundayBySeven = support.nextFireTime("0 0 9 ? * 7", "UTC", now, now);
        // 2026-12-06 是周日：两种写法必须算出同一个时刻，证明没有按 Quartz 的 1=周日错位
        assertEquals(LocalDateTime.of(2026, 12, 6, 9, 0), sundayByZero);
        assertEquals(sundayByZero, sundayBySeven);
    }

    @Test
    void nextFireTimeShouldInterpretCronInConfiguredZoneAndStoreUtc() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 1, 0, 0);
        // 上海时区每天 02:00 = UTC 前一天 18:00
        LocalDateTime shanghai = support.nextFireTime("0 0 2 * * ?", "Asia/Shanghai", now, now);
        assertEquals(LocalDateTime.of(2026, 12, 1, 18, 0), shanghai);
        // 同一表达式按 UTC 解释则是当天 02:00
        LocalDateTime utc = support.nextFireTime("0 0 2 * * ?", "UTC", now, now);
        assertEquals(LocalDateTime.of(2026, 12, 1, 2, 0), utc);
    }

    @Test
    void validateShouldRejectIntervalBelowMinimumIncludingJitter() {
        // 每 30 秒：明显小于 60 秒
        assertThrows(ServiceException.class, () -> support.validate("*/30 * * * * ?", "UTC"));
        // 每秒 0 与 59 触发：平均接近 60 秒，但存在 59 秒的相邻间隔，必须按最小值拦截
        assertThrows(ServiceException.class, () -> support.validate("0,59 * * * * ?", "UTC"));
        // 每分钟一次可以正常通过
        support.validate("0 * * * * ?", "UTC");
    }

    @Test
    void invalidCronOrTimezoneShouldBeRejectedWithReadableMessage() {
        assertThrows(ServiceException.class, () -> support.validate("not a cron", "UTC"));
        assertThrows(ServiceException.class, () -> support.validate("0 0 2 * * ?", "Mars/Olympus"));
    }

    @Test
    void noNextFireTimeShouldReturnNullInsteadOfLooping() {
        // 2 月 30 日永远不存在，Spring 的 next() 返回 null，调用方据此停用调度
        LocalDateTime now = LocalDateTime.of(2026, 12, 1, 0, 0);
        assertNull(support.nextFireTime("0 0 0 30 2 ?", "UTC", now, now));
    }

    @Test
    void previewShouldReturnRequestedCount() {
        assertEquals(5, support.preview("0 0 2 * * ?", "Asia/Shanghai", 5).size());
    }

}