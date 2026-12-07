package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 开放接口执行结果。
 * <p>
 * 同步执行时 {@code status} 直接为 SUCCESS/FAILED；异步执行先返回 RUNNING 与
 * {@code taskId}，客户端凭任务 id 轮询 {@code GET /databus/open/tasks/{taskId}}。
 * {@code output} 为链路最终数据树，{@code files} 只含文件元数据与下载地址。
 *
 * @author databus
 */
@Data
public class OpenExecuteVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 异步任务 id；同步执行为空。
     */
    private String taskId;

    /**
     * 执行记录 id；异步任务完成前为空。
     */
    private Long executionId;

    /**
     * 链路编码。
     */
    private String chainCode;

    /**
     * 状态：RUNNING / SUCCESS / FAILED。
     */
    private String status;

    /**
     * 是否成功。
     */
    private Boolean success;

    /**
     * 链路最终数据树（已解析的 JSON）。
     */
    private Object output;

    /**
     * 本次执行关联的文件（只含元数据）。
     */
    private List<OpenFileVo> files;

    /**
     * 失败原因。
     */
    private String error;

    /**
     * 执行耗时（毫秒）。
     */
    private Long costTime;

}