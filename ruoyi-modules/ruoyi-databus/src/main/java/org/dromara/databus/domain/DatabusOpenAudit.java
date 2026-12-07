package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

/**
 * 开放接口审计：每次外部调用一行，失败也记录。
 *
 * @author databus
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("databus_open_audit")
public class DatabusOpenAudit extends BaseEntity {

    @TableId(value = "id")
    private Long id;

    /**
     * 请求 id（响应头 X-Request-Id 同值），便于串联排障。
     */
    private String requestId;

    /**
     * 应用 id；鉴权失败时为空。
     */
    private Long appId;

    /**
     * 密钥 id；鉴权失败时为空。
     */
    private Long keyId;

    /**
     * HTTP 方法。
     */
    private String method;

    /**
     * 请求路径。
     */
    private String path;

    /**
     * HTTP 状态码。
     */
    private Integer status;

    /**
     * 耗时毫秒。
     */
    private Long latency;

    /**
     * 客户端 IP。
     */
    private String ip;

    /**
     * 请求体 SHA-256（仅 JSON 请求记录）。
     */
    private String bodySha256;

    /**
     * 错误信息。
     */
    private String errorMsg;

}