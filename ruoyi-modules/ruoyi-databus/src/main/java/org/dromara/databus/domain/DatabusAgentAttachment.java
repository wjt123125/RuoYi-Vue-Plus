package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;

import java.util.Date;

/**
 * 会话附件（图片 / 文档）。
 * <p>
 * 只落「文件类」附件；链路、组件、运行记录等上下文卡片仍存在
 * {@code databus_agent_run.attachments} 的 JSON 里，不重复建表。
 * <p>
 * 图片的字节存在 SnailAI（OpenAPI 没有删除接口），文档的字节存在我们自己的
 * {@code storage_key}，因此本表同时充当「谁引用了哪些外部资源」的对账台账。
 *
 * @author databus
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("databus_agent_attachment")
public class DatabusAgentAttachment extends BaseEntity {

    /**
     * 主键。
     */
    @TableId(value = "id")
    private Long id;

    /**
     * 会话 id；未绑定会话时为空。
     */
    private String conversationId;

    /**
     * 首次引用的 run；归属与孤儿判定以引用表为准。
     */
    private String runId;

    /**
     * 附件类型：image / document / pasted-text。
     */
    private String type;

    /**
     * SnailAI 资源 id（仅图片）。
     */
    private String resourceId;

    /**
     * SnailAI 返回的访问地址（仅图片，用于缩略图）。
     */
    private String accessUrl;

    /**
     * 我们自己的存储 key（仅文档原文件）。
     */
    private String storageKey;

    /**
     * 原始文件名。
     */
    private String originalName;

    /**
     * MIME 类型。
     */
    private String mimeType;

    /**
     * 字节数。
     */
    private Long fileSize;

    /**
     * 内容 sha256；同用户、同类型、同内容可直接复用解析结果与存储 key。
     */
    private String contentHash;

    /**
     * 解析引擎：DOCLING / LOCAL / NONE。
     */
    private String parseEngine;

    /**
     * 解析出的 Markdown 全文；列表查询不要 select 这一列。
     */
    private String parsedContent;

    /**
     * 估算 token 数（CJK 感知启发式，非分词）。
     */
    private Integer tokenCount;

    /**
     * 状态：PARSING / READY / FAILED。
     */
    private String status;

    /**
     * 解析失败原因；仅 status=FAILED 时有值。
     */
    private String failReason;

    /**
     * 清理判定时间：孤儿附件或软删会话的残留按此字段回收。
     */
    private Date expireTime;

    /**
     * 逻辑删除标记。
     */
    @TableLogic
    private String delFlag;

}