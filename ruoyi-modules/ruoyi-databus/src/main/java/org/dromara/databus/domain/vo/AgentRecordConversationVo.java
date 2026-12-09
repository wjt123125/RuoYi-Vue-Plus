package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 打开执行记录会话的结果：前端据此在 AI 栏打开对应会话。
 *
 * @author databus
 */
@Data
public class AgentRecordConversationVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 会话 id（幂等：同一用户同一记录只会得到同一个 id）
     */
    private String conversationId;

    /**
     * 会话标题：链路编码 · 执行时间
     */
    private String title;

    /**
     * 绑定类型（EXECUTION_RECORD）
     */
    private String bindType;

    /**
     * 绑定对象 id（执行记录 id）
     */
    private String bindId;

    /**
     * 执行记录 id
     */
    private Long executionId;

}