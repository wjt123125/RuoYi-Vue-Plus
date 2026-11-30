package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.Date;

/**
 * 会话附件引用。
 * <p>
 * 一条附件可被多轮消息引用，归属真源在本表；资产行上的 {@code run_id} 只留作首次引用记录。
 * 本阶段只写入不切换读取，读取仍走 {@code databus_agent_run.attachments} 的 JSON 快照。
 *
 * @author databus
 */
@Data
@TableName("databus_agent_attachment_ref")
public class DatabusAgentAttachmentRef {

    /**
     * 主键。
     */
    @TableId(value = "id")
    private Long id;

    /**
     * 被引用的附件 id。
     */
    private Long attachmentId;

    /**
     * 引用时所在会话。
     */
    private String conversationId;

    /**
     * 引用它的 run；同一 run 内对同一附件只保留一条。
     */
    private String runId;

    /**
     * 引用时间。
     */
    private Date createTime;

}