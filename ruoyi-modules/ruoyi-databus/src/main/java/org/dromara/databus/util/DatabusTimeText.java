package org.dromara.databus.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 模块内统一的时间文本格式：{@code yyyy-MM-dd HH:mm:ss}。
 * <p>
 * 前端列表与详情、告警事件载荷、定时下一次触发时间、agent 工具回给模型的文本都用这一种。
 * 各处自己 {@code ofPattern} 一份迟早走偏，而走偏的代价是实打实的：换成 ISO 的 {@code T} 分隔
 * 或直接给 {@code LocalDateTime}，MySQL 的 between 字符串比较与前端解析都会失效。
 *
 * @author databus
 */
public final class DatabusTimeText {

    /**
     * 唯一的时间文本格式。
     */
    public static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private DatabusTimeText() {
    }

    /**
     * 时间转文本；null 透传——运行中的执行记录没有 endTime，未执行的节点没有开始时间，
     * 告警触发事件没有恢复时间，定时预览算不出下一次触发时也回 null。
     *
     * @param time 时间
     * @return {@code yyyy-MM-dd HH:mm:ss} 文本，入参为 null 时返回 null
     */
    public static String formatTime(LocalDateTime time) {
        return time == null ? null : TIME_FORMATTER.format(time);
    }
}
