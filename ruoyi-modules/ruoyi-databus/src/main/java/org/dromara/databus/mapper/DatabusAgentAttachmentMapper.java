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
     * 按主键游标分批查询孤儿附件：引用表无任何记录，且已过保留期。
     *
     * @param now    当前时间
     * @param cursor 上一批最大主键，首批传 0
     * @param limit  单批条数
     * @return 孤儿附件（只带清理必需字段），按主键升序
     */
    @Select("SELECT a.id, a.type, a.storage_key FROM databus_agent_attachment a "
        + "WHERE a.del_flag = '0' AND a.expire_time IS NOT NULL AND a.expire_time < #{now} "
        + "AND a.id > #{cursor} "
        + "AND NOT EXISTS (SELECT 1 FROM databus_agent_attachment_ref r WHERE r.attachment_id = a.id) "
        + "ORDER BY a.id LIMIT #{limit}")
    List<DatabusAgentAttachment> selectOrphanBatch(@Param("now") Date now, @Param("cursor") long cursor,
                                                   @Param("limit") int limit);

    /**
     * 按主键游标分批查询软删超过保留期、待物理回收的附件。
     *
     * @param deadline 回收截止时间（update_time 早于该值）
     * @param cursor   上一批最大主键，首批传 0
     * @param limit    单批条数
     * @return 待回收附件（只带清理必需字段），按主键升序
     */
    @Select("SELECT id, type, storage_key FROM databus_agent_attachment "
        + "WHERE del_flag = '1' AND update_time < #{deadline} AND id > #{cursor} "
        + "ORDER BY id LIMIT #{limit}")
    List<DatabusAgentAttachment> selectDeletedBatch(@Param("deadline") Date deadline, @Param("cursor") long cursor,
                                                    @Param("limit") int limit);

    /**
     * 查同用户、同类型、同内容且已解析完成的附件，用于去重复用。
     *
     * @param hash   内容 sha256
     * @param userId 创建人
     * @param type   image / document
     * @return 可复用的附件；没有则返回 null
     */
    @Select("SELECT * FROM databus_agent_attachment "
        + "WHERE content_hash = #{hash} AND create_by = #{userId} AND type = #{type} "
        + "AND status = 'READY' AND del_flag = '0' ORDER BY id DESC LIMIT 1")
    DatabusAgentAttachment selectReusableByHash(@Param("hash") String hash, @Param("userId") Long userId,
                                                @Param("type") String type);

    /**
     * 统计仍存活、共用同一存储 key 的附件数；为 0 才允许删对象存储。
     *
     * @param storageKey 存储 key
     * @return 存活条数
     */
    @Select("SELECT COUNT(1) FROM databus_agent_attachment WHERE storage_key = #{storageKey} AND del_flag = '0'")
    long countLiveByStorageKey(@Param("storageKey") String storageKey);

    /**
     * 物理删除单条孤儿附件：SQL 内再次确认无引用，避免与并发发送（写引用）抢占。
     *
     * @param id 主键
     * @return 删除条数；已被引用时返回 0
     */
    @Delete("DELETE FROM databus_agent_attachment WHERE id = #{id} AND NOT EXISTS "
        + "(SELECT 1 FROM databus_agent_attachment_ref r WHERE r.attachment_id = #{id})")
    int deleteOrphanById(@Param("id") Long id);

    /**
     * 物理删除单条附件记录（软删回收用，绕开逻辑删除）。
     *
     * @param id 主键
     * @return 删除条数
     */
    @Delete("DELETE FROM databus_agent_attachment WHERE id = #{id}")
    int hardDeleteById(@Param("id") Long id);
}