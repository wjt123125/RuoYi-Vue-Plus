package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 记录会话时间线里的一条消息。
 * <p>
 * 发言者只有两类：人 / AI，均来自 run 存储。
 *
 * @author databus
 */
@Data
public class AgentTimelineMessageVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 稳定消息 id：run:{runId} / run:{runId}:ai
     */
    private String id;

    /**
     * 发言者：HUMAN / AI
     */
    private String role;

    /**
     * 消息来源，固定为 RUN
     */
    private String sourceType;

    /**
     * 来源 id：run id
     */
    private String sourceId;

    /**
     * 发言者标题：我 / AI
     */
    private String title;

    /**
     * 脱敏后的文本内容
     */
    private String content;

    /**
     * 关联文件（会话附件），统一描述
     */
    private List<AgentFileDescriptorVo> files;

    /**
     * 是否默认折叠
     */
    private Boolean collapsed;

    /**
     * 消息对应的 run 状态
     */
    private String status;

    /**
     * 产生该消息的 run id（人和 AI 消息有值）
     */
    private String runId;

    /**
     * 时间
     */
    private LocalDateTime createTime;

}