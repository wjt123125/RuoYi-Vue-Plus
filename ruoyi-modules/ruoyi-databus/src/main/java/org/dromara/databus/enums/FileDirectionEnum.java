package org.dromara.databus.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 执行文件方向（databus_execution_file.direction）。
 *
 * @author databus
 */
@Getter
@AllArgsConstructor
public enum FileDirectionEnum {

    /**
     * 执行入参：上下文描述符引用的文件。
     */
    INPUT("INPUT", "执行入参"),

    /**
     * 执行产物：节点写出的文件。
     */
    OUTPUT("OUTPUT", "执行产物");

    /**
     * 方向编码。
     */
    private final String code;

    /**
     * 方向说明。
     */
    private final String info;

}