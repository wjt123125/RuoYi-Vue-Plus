package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

/**
 * 数据总线开放应用：外部系统调用的身份与授权边界。
 * <p>
 * 授权按应用收口：允许执行的链路、可调用的接口范围、每分钟限流、IP 白名单。
 * 链路白名单为空或 {@code *} 表示不限制；授权范围为空表示全部开放。
 *
 * @author databus
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("databus_open_app")
public class DatabusOpenApp extends BaseEntity {

    @TableId(value = "id")
    private Long id;

    /**
     * 应用编码（对外唯一）。
     */
    private String appCode;

    /**
     * 应用名称。
     */
    private String appName;

    /**
     * 所属租户；接口调用不依赖登录态，靠该字段归属数据。
     */
    private Long tenantId;

    /**
     * 允许执行的链路编码，逗号分隔；空或 * 不限制。
     */
    private String allowedChains;

    /**
     * 授权范围：upload,run,query,download；空表示全部。
     */
    private String scopes;

    /**
     * 每密钥每分钟请求上限。
     */
    private Integer rateLimit;

    /**
     * IP 白名单，逗号分隔；空表示不限制。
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

    /**
     * 备注。
     */
    private String remark;

    @TableLogic
    private String delFlag;

}