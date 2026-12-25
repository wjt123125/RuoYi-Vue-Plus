package org.dromara.databus.agent.support;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * agent 域内共享的文本小工具，与 {@link SensitiveMasker} 同属无状态静态工具。
 * <p>
 * 工具层多个协作者都需要「空白串转 null」「时间转文本」，集中一处，避免各文件重复定义同名 helper
 * 或让不相干的类互相静态引用。
 */
public final class AgentToolText {

    /**
     * 工具回给模型的时间文本格式：与前端列表、记录详情用的是同一格式，模型看到的和用户在界面上看到的一致。
     */
    public static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private AgentToolText() {
    }

    /**
     * 去首尾空白；null、空串、全空白统一返回 null。
     *
     * @param text 原始文本
     * @return 去空白后的文本，无有效内容返回 null
     */
    public static String trimToNull(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 时间转文本；null 透传（运行中的记录没有 endTime，未执行的节点没有开始时间）。
     *
     * @param time 时间
     * @return {@code yyyy-MM-dd HH:mm:ss} 文本，入参为 null 时返回 null
     */
    public static String formatTime(LocalDateTime time) {
        return time == null ? null : TIME_FORMATTER.format(time);
    }
}
