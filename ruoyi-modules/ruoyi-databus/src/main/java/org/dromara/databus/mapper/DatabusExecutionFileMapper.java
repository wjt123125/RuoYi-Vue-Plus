package org.dromara.databus.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.databus.domain.DatabusExecutionFile;
import org.dromara.databus.domain.vo.ExecutionFileVo;

import java.util.List;

/**
 * 执行文件引用 Mapper。
 * <p>
 * 引用只增不减（执行保留期清理后由文件清理任务回收残留行），
 * 写入口依赖 {@code (execution_id, file_id, direction)} 唯一键做幂等。
 *
 * @author databus
 */
public interface DatabusExecutionFileMapper extends BaseMapperPlus<DatabusExecutionFile, DatabusExecutionFile> {

    /**
     * 批量写引用；同一执行重复引用同一文件同一方向由唯一键忽略，不抛异常。
     *
     * @param rows 引用行
     * @return 实际写入条数
     */
    @Insert("<script>"
        + "INSERT IGNORE INTO databus_execution_file "
        + "(id, execution_id, file_id, direction, path, create_time) VALUES "
        + "<foreach collection='rows' item='row' separator=','>"
        + "(#{row.id}, #{row.executionId}, #{row.fileId}, #{row.direction}, #{row.path}, #{row.createTime})"
        + "</foreach>"
        + "</script>")
    int insertIgnoreBatch(@Param("rows") List<DatabusExecutionFile> rows);

    /**
     * 查询一次执行关联的文件清单（入参 + 产物），按方向、绑定顺序排列。
     *
     * @param executionId 执行记录 id
     * @return 文件元数据清单
     */
    @Select("SELECT ef.file_id AS fileId, f.file_name AS fileName, f.mime_type AS mimeType, "
        + "f.file_size AS fileSize, f.sha256 AS sha256, ef.direction AS direction, "
        + "ef.path AS path, f.source AS source "
        + "FROM databus_execution_file ef "
        + "JOIN databus_file f ON f.id = ef.file_id AND f.del_flag = '0' "
        + "WHERE ef.execution_id = #{executionId} "
        + "ORDER BY ef.direction, ef.create_time, ef.id")
    List<ExecutionFileVo> selectFilesByExecutionId(@Param("executionId") Long executionId);

    /**
     * 回收执行记录已不存在的残留引用（执行保留期清理后的顺带回收）。
     *
     * @return 删除条数
     */
    @Delete("DELETE ef FROM databus_execution_file ef "
        + "WHERE NOT EXISTS (SELECT 1 FROM databus_execution e WHERE e.id = ef.execution_id)")
    int deleteDangling();

}