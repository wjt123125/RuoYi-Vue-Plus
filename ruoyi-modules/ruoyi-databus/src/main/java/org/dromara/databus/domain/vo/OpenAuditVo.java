package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 开放接口调用审计展示对象（工作台「开放应用」tab 的审计页，只读）。
 * <p>
 * 鉴权失败时 appId/keyId 为空，前端据此显示为「未通过鉴权」。
 *
 * @author databus
 */
@Data
public class OpenAuditVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    /**
     * 请求 id，与响应头 X-Request-Id 同值。
     */
    private String requestId;

    private Long appId;

    private Long keyId;

    private String method;

    private String path;

    /**
     * HTTP 状态码。
     */
    private Integer status;

    /**
     * 耗时毫秒。
     */
    private Long latency;

    private String ip;

    private String errorMsg;

    private LocalDateTime createTime;

}
