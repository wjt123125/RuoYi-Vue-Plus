package org.dromara.databus.domain.bo;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Map;

/**
 * 开放执行入参。
 *
 * @author databus
 */
@Data
public class OpenExecuteBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 已发布链路编码。
     */
    @NotBlank(message = "chainCode 不能为空")
    private String chainCode;

    /**
     * 执行入参，解析后作为上下文根；文件用 {"$file":"<id>"} 描述符。
     */
    private Map<String, Object> input;

    /**
     * true 同步返回结果；false 异步执行并返回任务 id 供轮询。
     */
    private Boolean sync;

    /**
     * 幂等键，同应用同键 24 小时内只执行一次；为空则不做幂等。
     */
    private String idempotencyKey;

}