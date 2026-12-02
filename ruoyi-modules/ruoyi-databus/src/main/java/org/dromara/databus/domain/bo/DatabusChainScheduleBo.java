package org.dromara.databus.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.dromara.databus.domain.DatabusChainSchedule;

import java.io.Serial;
import java.io.Serializable;

/**
 * 链路定时调度配置业务对象 databus_chain_schedule。
 * <p>
 * 保存与预览共用：chainId 由请求路径提供（不在请求体里），预览只取 cronExpression + timezone。
 * cron 语法、最小间隔与时区合法性在 Service 层统一校验，报错带具体原因。
 *
 * @author databus
 */
@Data
@AutoMapper(target = DatabusChainSchedule.class, reverseConvertGenerate = false)
public class DatabusChainScheduleBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Cron 表达式（Spring 6 段，秒在前；5 段自动补秒）
     */
    @NotBlank(message = "Cron 表达式不能为空")
    @Size(max = 100, message = "Cron 表达式长度不能超过{max}")
    private String cronExpression;

    /**
     * Cron 解释时区（空值按 Asia/Shanghai 处理）
     */
    @Size(max = 64, message = "时区长度不能超过{max}")
    private String timezone;

    /**
     * 启停（1启用 0停用）
     */
    private String enabled;

    /**
     * 调度入参 JSON（按链路最新 inputParams 定义校验必填）
     */
    private String inputParams;

    /**
     * 备注
     */
    @Size(max = 500, message = "备注长度不能超过{max}")
    private String remark;

}