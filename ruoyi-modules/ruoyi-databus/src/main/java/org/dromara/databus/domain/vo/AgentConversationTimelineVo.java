package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 记录会话时间线：用户提问与 AI 回答合并为一条有序列表，执行事实由记录详情界面承载。
 *
 * @author databus
 */
@Data
public class AgentConversationTimelineVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 会话 id
     */
    private String conversationId;

    /**
     * 会话类型：AI / RECORD
     */
    private String conversationType;

    /**
     * 绑定类型（记录会话非空）
     */
    private String bindType;

    /**
     * 绑定对象 id
     */
    private String bindId;

    /**
     * 会话标题
     */
    private String title;

    /**
     * 是否有运行中的 run
     */
    private Boolean running;

    /**
     * 是否因 200 条上限被截断
     */
    private Boolean truncated;

    /**
     * 绑定记录是否已被清理
     */
    private Boolean recordMissing;

    /**
     * 有序消息
     */
    private List<AgentTimelineMessageVo> messages;

}