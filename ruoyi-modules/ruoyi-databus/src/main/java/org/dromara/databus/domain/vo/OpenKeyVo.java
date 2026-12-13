package org.dromara.databus.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 开放密钥展示对象。
 * <p>
 * {@code token} 只在创建时返回一次，之后仅能看到前缀。
 *
 * @author databus
 */
@Data
public class OpenKeyVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long appId;

    private String keyPrefix;

    /**
     * 明文令牌，仅创建响应携带。
     */
    private String token;

    private String status;

    private LocalDateTime expiresAt;

    private LocalDateTime lastUsedAt;

    private LocalDateTime createTime;

    /**
     * 用途备注（签发时必填，列表用它区分是谁在用）。
     */
    private String remark;

}