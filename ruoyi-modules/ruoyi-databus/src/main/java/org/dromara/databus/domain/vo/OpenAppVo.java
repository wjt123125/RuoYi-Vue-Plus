package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 开放应用展示对象。
 *
 * @author databus
 */
@Data
public class OpenAppVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    private String appCode;

    private String appName;

    private String allowedChains;

    private String scopes;

    private Integer rateLimit;

    private String ipAllowlist;

    private String authType;

    private String status;

    private String remark;

}