package org.dromara.databus.domain.vo;

import java.util.List;

/**
 * 前端可用的附件类型。
 *
 * @param group     分组：image / document / text
 * @param label     展示名称
 * @param maxSizeMb 单文件限额（MB）
 * @param exts      允许的扩展名
 * @param accept    可直接用于 input[accept] 的字符串
 * @author databus
 */
public record DatabusAttachmentTypeVo(String group, String label, int maxSizeMb,
                                     List<String> exts, String accept) {
}