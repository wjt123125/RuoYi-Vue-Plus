package org.dromara.databus.el.bean;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 链路入参登记表条目。
 * <p>
 * 每条登记声明一个「执行时需从外部传入的值」：路径为完整 JsonPath（{@code $.} 开头），
 * 类型仅作标记（文本/数字/布尔/对象/数组，本次不做类型校验），默认值只服务人工试运行预填；
 * 执行前必填校验以变量清单 INPUT 来源为准。
 *
 * @author databus
 */
@Data
public class ChainInputParam implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 入参路径（完整 JsonPath，如 $.vars.password；UI 上 $. 为固定前缀）
     */
    private String path;

    /**
     * 类型标记：text/number/boolean/object/array/file/files（仅存储，不做类型强校验；
     * file/files 由前端渲染文件上传控件，执行前由 FileBindingService 校验描述符）
     */
    private String type;

    /**
     * 默认值（试运行打开时预填；无默认留空。真实执行不注入）
     */
    private Object defaultValue;

    /**
     * 是否必填（入参登记提示；执行前必填校验以变量清单 INPUT 来源为准）
     */
    private Boolean required;

}
