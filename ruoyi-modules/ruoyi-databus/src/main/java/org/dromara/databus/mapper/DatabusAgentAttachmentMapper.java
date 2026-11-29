package org.dromara.databus.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.databus.domain.DatabusAgentAttachment;

import java.util.Date;
import java.util.List;

/**
 * 会话附件 Mapper。
 * <p>
 * 清理任务需要越过逻辑删除读取「已软删」的行并物理回收，因此这里保留了少量原生 SQL；
 * 其余增删改查一律走 MyBatis-Plus。
 *
 * @author databus
 */
public interface DatabusAgentAttachmentMapper extends BaseMapperPlus<DatabusAgentAttachment, DatabusAgentAttachment> {

    /**
     * 查询未被任何 run 引用、且已过保留期的孤儿附件。
     *
     * @param now 当前时间
     * @return 孤儿附件（只带清理必需字段）
     */
    @Select("SELECT id, type, storage_key FROM databus_agent_attachment "
        + "WHERE del_flag = '0' AND run_id IS NULL AND expire_time IS NOT NULL AND expire_time < #{now}")
    List<DatabusAgentAttachment> selectOrphans(@Param("now") Date now);

    /**
     * 查询软删超过保留期、待物理回收的附件。
     *
     * @param deadline 回收截止时间（update_time 早于该值）
     * @return 待回收附件（只带清理必需字段）
     */
    @Select("SELECT id, type, storage_key FROM databus_agent_attachment "
        + "WHERE del_flag = '1' AND update_time < #{deadline}")
    List<DatabusAgentAttachment> selectDeletedBefore(@Param("deadline") Date deadline);

    /**
     * 物理删除软删超过保留期的附件记录。
     *
     * @param deadline 回收截止时间
     * @return 删除条数
     */
    @Delete("DELETE FROM databus_agent_attachment WHERE del_flag = '1' AND update_time < #{deadline}")
    int purgeDeleted(@Param("deadline") Date deadline);

    /**
     * 物理删除单条附件记录（孤儿清理用，绕开逻辑删除）。
     *
     * @param id 主键
     * @return 删除条数
     */
    @Delete("DELETE FROM databus_agent_attachment WHERE id = #{id}")
    int hardDeleteById(@Param("id") Long id);
}