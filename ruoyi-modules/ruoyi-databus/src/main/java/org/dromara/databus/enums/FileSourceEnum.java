package org.dromara.databus.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 运行文件来源（databus_file.source）。
 * <p>
 * 只用于审计与排查：同一份字节可按来源分别记账，不影响读取与清理规则。
 *
 * @author databus
 */
@Getter
@AllArgsConstructor
public enum FileSourceEnum {

    /**
     * 页面/接口上传的试运行、手动执行入参。
     */
    UPLOAD("UPLOAD", "用户上传"),

    /**
     * AI 助手投喂（attachmentId 或已有 fileId 转存）。
     */
    AGENT("AGENT", "AI 助手"),

    /**
     * 链路执行产物（fileDownload 等节点输出）。
     */
    EXECUTION("EXECUTION", "执行产物"),

    /**
     * 对外开放 API 上传。
     */
    EXTERNAL("EXTERNAL", "对外接口");

    /**
     * 来源编码。
     */
    private final String code;

    /**
     * 来源说明。
     */
    private final String info;

}