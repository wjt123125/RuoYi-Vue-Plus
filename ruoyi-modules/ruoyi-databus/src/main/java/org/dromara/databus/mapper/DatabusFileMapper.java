package org.dromara.databus.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.databus.domain.DatabusFile;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 运行文件台账 Mapper。
 * <p>
 * 清理任务需要绕过逻辑删除读取软删行并物理回收，因此保留少量原生 SQL；
 * 其余增删改查走 MyBatis-Plus。
 *
 * @author databus
 */
public interface DatabusFileMapper extends BaseMapperPlus<DatabusFile, DatabusFile> {

    /**
     * 查同用户、同内容、未删除的文件，用于上传去重。
     * <p>
     * 对外接口等无登录态场景 {@code create_by} 为空，此时只匹配空归属行。
     *
     * @param sha256   内容 sha256
     * @param fileSize 文件大小
     * @param userId   上传人；可为空
     * @return 可复用文件；没有则返回 null
     */
    @Select("<script>SELECT * FROM databus_file "
        + "WHERE sha256 = #{sha256} AND file_size = #{fileSize} AND del_flag = '0' "
        + "<choose><when test='userId != null'>AND create_by = #{userId}</when>"
        + "<otherwise>AND create_by IS NULL</otherwise></choose> "
        + "ORDER BY id DESC LIMIT 1</script>")
    DatabusFile selectOwnedByHash(@Param("sha256") String sha256, @Param("fileSize") Long fileSize,
                                  @Param("userId") Long userId);

    /**
     * 按主键游标分批查询可回收文件：已过回收时间，且没有任何存活执行引用。
     *
     * @param now    当前时间
     * @param cursor 上一批最大主键，首批传 0
     * @param limit  单批条数
     * @return 待回收文件（只带清理必需字段），按主键升序
     */
    @Select("SELECT f.id, f.storage_key FROM databus_file f "
        + "WHERE f.del_flag = '0' AND f.expire_time IS NOT NULL AND f.expire_time < #{now} "
        + "AND f.id > #{cursor} "
        + "AND NOT EXISTS (SELECT 1 FROM databus_execution_file ef "
        + "INNER JOIN databus_execution e ON e.id = ef.execution_id WHERE ef.file_id = f.id) "
        + "ORDER BY f.id LIMIT #{limit}")
    List<DatabusFile> selectReclaimableBatch(@Param("now") LocalDateTime now, @Param("cursor") long cursor,
                                             @Param("limit") int limit);

    /**
     * 物理删除单条可回收文件：SQL 内再次确认无存活执行引用，避免与并发绑定抢占。
     *
     * @param id 主键
     * @return 删除条数；已被引用时返回 0
     */
    @Delete("DELETE FROM databus_file WHERE id = #{id} AND NOT EXISTS "
        + "(SELECT 1 FROM databus_execution_file ef "
        + "INNER JOIN databus_execution e ON e.id = ef.execution_id WHERE ef.file_id = #{id})")
    int deleteReclaimableById(@Param("id") Long id);

    /**
     * 统计仍存活、共用同一存储 key 的文件数；为 0 才允许删对象存储。
     *
     * @param storageKey 存储 key
     * @return 存活条数
     */
    @Select("SELECT COUNT(1) FROM databus_file WHERE storage_key = #{storageKey} AND del_flag = '0'")
    long countLiveByStorageKey(@Param("storageKey") String storageKey);

    /**
     * 按主键游标分批查询软删超过保留期、待物理回收的文件。
     *
     * @param deadline 回收截止时间（update_time 早于该值）
     * @param cursor   上一批最大主键，首批传 0
     * @param limit    单批条数
     * @return 待回收文件（只带清理必需字段），按主键升序
     */
    @Select("SELECT id, storage_key FROM databus_file "
        + "WHERE del_flag = '1' AND update_time < #{deadline} AND id > #{cursor} "
        + "ORDER BY id LIMIT #{limit}")
    List<DatabusFile> selectDeletedBatch(@Param("deadline") LocalDateTime deadline, @Param("cursor") long cursor,
                                         @Param("limit") int limit);

    /**
     * 物理删除单条软删文件（绕开逻辑删除）。
     *
     * @param id 主键
     * @return 删除条数
     */
    @Delete("DELETE FROM databus_file WHERE id = #{id}")
    int hardDeleteById(@Param("id") Long id);

}