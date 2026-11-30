package org.dromara.databus.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.databus.domain.DatabusAgentAttachmentRef;

import java.util.List;

/**
 * 会话附件引用 Mapper。
 * <p>
 * 引用只增不减（附件物理回收时级联删除），写入口依赖 {@code (run_id, attachment_id)} 唯一键做幂等。
 *
 * @author databus
 */
public interface DatabusAgentAttachmentRefMapper extends BaseMapperPlus<DatabusAgentAttachmentRef, DatabusAgentAttachmentRef> {

    /**
     * 批量写引用；同一 run 重复引用同一附件由唯一键忽略，不抛异常。
     *
     * @param rows 引用行
     * @return 实际写入条数
     */
    @Insert("<script>"
        + "INSERT IGNORE INTO databus_agent_attachment_ref "
        + "(id, attachment_id, conversation_id, run_id, create_time) VALUES "
        + "<foreach collection='rows' item='row' separator=','>"
        + "(#{row.id}, #{row.attachmentId}, #{row.conversationId}, #{row.runId}, #{row.createTime})"
        + "</foreach>"
        + "</script>")
    int insertIgnoreBatch(@Param("rows") List<DatabusAgentAttachmentRef> rows);

    /**
     * 按附件删除全部引用（附件物理回收时级联清理）。
     *
     * @param attachmentId 附件 id
     * @return 删除条数
     */
    @Delete("DELETE FROM databus_agent_attachment_ref WHERE attachment_id = #{attachmentId}")
    int deleteByAttachmentId(@Param("attachmentId") Long attachmentId);

}