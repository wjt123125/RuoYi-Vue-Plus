package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.time.LocalDateTime;

/**
 * 开放应用密钥。
 * <p>
 * 只存 secret 的 SHA-256，明文仅在创建时返回一次；密钥 id 即主键，
 * 对外令牌形态 {@code dbk_<id>_<secret>}。
 *
 * @author databus
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("databus_open_key")
public class DatabusOpenKey extends BaseEntity {

    @TableId(value = "id")
    private Long id;

    /**
     * 所属应用 id。
     */
    private Long appId;

    /**
     * 展示用前缀 {@code dbk_<id>}。
     */
    private String keyPrefix;

    /**
     * secret 的 SHA-256（十六进制）。
     */
    private String secretHash;

    /**
     * 状态：0 启用，1 停用。
     */
    private String status;

    /**
     * 过期时间，空表示长期。
     */
    private LocalDateTime expiresAt;

    /**
     * 轮换来源密钥 id。
     */
    private Long rotatedFrom;

    /**
     * 最近使用时间。
     */
    private LocalDateTime lastUsedAt;

    /**
     * 备注。
     */
    private String remark;

    @TableLogic
    private String delFlag;

}