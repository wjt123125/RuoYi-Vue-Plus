package org.dromara.databus.agent.support;

/**
 * agent 域内共享的文本小工具，与 {@link SensitiveMasker} 同属无状态静态工具。
 * <p>
 * 工具层多个协作者都要把「用户没填的空白串」统一成 null 再往下传，集中一处，避免各文件重复定义
 * 同名 helper 或让不相干的类互相静态引用。时间转文本不在此处：那是全模块统一口径，
 * 见 {@code org.dromara.databus.util.DatabusTimeText}。
 */
public final class AgentToolText {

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
}
