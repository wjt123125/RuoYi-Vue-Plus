package org.dromara.databus.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.databus.domain.DatabusComponent;
import org.dromara.databus.el.bean.ChainInputParam;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 组件元信息视图对象 databus_component
 *
 * @author databus
 */
@Data
@AutoMapper(target = DatabusComponent.class)
public class DatabusComponentVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键id
     */
    private Long id;

    /**
     * 组件编码
     */
    private String componentCode;

    /**
     * 组件名称
     */
    private String componentName;

    /**
     * 物料网格短名
     */
    private String shortName;

    /**
     * 台账五分类
     */
    private String category;

    /**
     * 物料面板七组
     */
    private String groupName;

    /**
     * 业务域（取值见 databus_component_domain 字典行；空＝未指派，由前端按 is_default 行归兜底域）
     */
    private String domain;

    /**
     * 归属目录id（null=未归组；databus_directory 统一资源树）
     */
    private Long directoryId;

    /**
     * 组件图标
     */
    private String icon;

    /**
     * 面板色值
     */
    private String color;

    /**
     * 面板排序
     */
    private Integer sort;

    /**
     * 组件描述
     */
    private String description;

    /**
     * 标签列表
     */
    private List<String> tags;

    /**
     * LiteFlow 节点类型
     */
    private String nodeType;

    /**
     * 配置形态（form/script）
     */
    private String editor;

    /**
     * 参数 schema 体（仅 {"fields":[...]}）
     */
    private String paramSchema;

    /**
     * 配置 JSON 示例
     */
    private String dataExample;

    /**
     * 试运行入参登记表（预览链路预填默认值；真实执行不注入）
     */
    private List<ChainInputParam> inputParams;

    /**
     * 输入 Schema
     */
    private String inputSchema;

    /**
     * 输出 Schema
     */
    private String outputSchema;

    /**
     * 脚本语言（第二步启用）
     */
    private String scriptLang;

    /**
     * 脚本正文（第二步启用）
     */
    private String scriptBody;

    /**
     * 脚本版本
     */
    private Integer version;

    /**
     * 启停状态（0启用 1停用）
     */
    private String status;

    /**
     * 废弃标记（0正常 1废弃）
     */
    private String deprecated;

    /**
     * 废弃提示文案
     */
    private String deprecateNote;

    /**
     * 归属类型（SYSTEM 官方件只读；USER 用户自建）。前端资源树据此把官方件归入系统区。
     */
    private String ownerType;

    /**
     * 文档链接
     */
    private String docUrl;

    /**
     * 备注
     */
    private String remark;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 创建人（BaseEntity create_by 自动映射；资源树按人隔离前端过滤自建件用）
     */
    private Long createBy;

}
