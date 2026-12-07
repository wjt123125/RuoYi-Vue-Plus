package org.dromara.databus.service;

import org.dromara.databus.domain.bo.OpenExecuteBo;
import org.dromara.databus.domain.vo.OpenExecuteVo;
import org.dromara.databus.domain.vo.OpenFileVo;
import org.dromara.databus.service.IDatabusFileService.FileContent;
import org.springframework.web.multipart.MultipartFile;

/**
 * 对外开放接口服务：外部应用上传文件、执行链路、查询结果与下载产物。
 * <p>
 * 身份与授权由 {@code DatabusOpenAuthFilter} 完成，本服务只消费调用上下文并做
 * 业务级校验（授权范围、链路白名单、链路已发布）。
 *
 * @author databus
 */
public interface IDatabusOpenApiService {

    /**
     * 外部应用上传运行文件。
     *
     * @param file 上传文件
     * @return 文件信息（含上下文描述符）
     */
    OpenFileVo upload(MultipartFile file);

    /**
     * 执行一条已发布链路。
     *
     * @param bo 执行入参
     * @return 同步结果或异步任务信息
     */
    OpenExecuteVo execute(OpenExecuteBo bo);

    /**
     * 按执行记录 id 查询结果。
     *
     * @param executionId 执行记录 id
     * @return 执行结果
     */
    OpenExecuteVo getExecution(Long executionId);

    /**
     * 按异步任务 id 查询结果。
     *
     * @param taskId 任务 id
     * @return 执行结果
     */
    OpenExecuteVo getTask(String taskId);

    /**
     * 下载执行关联的文件。
     *
     * @param fileId 文件 id
     * @return 文件内容
     */
    FileContent download(Long fileId);

}