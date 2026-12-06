package org.dromara.databus.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 运行文件状态（databus_file.status）。
 * <p>
 * 只有 READY 能被绑定执行；QUARANTINED 预留给文件扫描失败（本期不接入扫描引擎）。
 *
 * @author databus
 */
@Getter
@AllArgsConstructor
public enum FileStatusEnum {

    /**
     * 可用：已落存储，可被绑定与读取。
     */
    READY("READY", "可用"),

    /**
     * 隔离：安全扫描未通过或人工标记，不可绑定、不可下载。
     */
    QUARANTINED("QUARANTINED", "隔离"),

    /**
     * 已删除：业务撤回，等待物理回收。
     */
    DELETED("DELETED", "已删除");

    /**
     * 状态编码。
     */
    private final String code;

    /**
     * 状态说明。
     */
    private final String info;

}