package org.dromara.databus.domain.bo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 开放应用维护入参。
 *
 * @author databus
 */
@Data
public class OpenAppBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    @NotBlank(message = "应用编码不能为空")
    @Size(max = 64, message = "应用编码长度不能超过{max}个字符")
    private String appCode;

    @NotBlank(message = "应用名称不能为空")
    @Size(max = 128, message = "应用名称长度不能超过{max}个字符")
    private String appName;

    /**
     * 允许执行的链路编码，逗号分隔；空或 * 不限制。
     */
    private String allowedChains;

    /**
     * 授权范围 upload,run,query,download；空表示全部。
     */
    private String scopes;

    /**
     * 每密钥每分钟请求上限；空默认 60。
     */
    private Integer rateLimit;

    /**
     * IP 白名单，逗号分隔。
     */
    private String ipAllowlist;

    /**
     * 鉴权方式：API_KEY / HMAC。
     */
    private String authType;

    /**
     * 状态：0 启用，1 停用。
     */
    private String status;

    private String remark;

}