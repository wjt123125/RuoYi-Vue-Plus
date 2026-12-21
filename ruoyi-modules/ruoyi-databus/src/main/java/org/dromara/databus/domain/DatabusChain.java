package org.dromara.databus.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.common.mybatis.core.domain.BaseEntity;
import org.dromara.databus.el.bean.ChainInputParam;
import org.dromara.databus.el.bean.ChainVariable;
import org.dromara.databus.el.bean.CmpProperty;

import java.util.List;

/**
 * 链路定义对象 databus_chain
 *
 * @author databus
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "databus_chain", autoResultMap = true)
public class DatabusChain extends BaseEntity {

    /**
     * 主键id
     */
    @TableId(value = "id")
    private Long id;

    /**
     * 链路编码
     */
    private String chainCode;

    /**
     * 链路名称
     */
    private String chainName;

    /**
     * 版本号（每次发布递增，草稿阶段恒为 1）
     */
    private Integer version;

    /**
     * 状态（DRAFT 草稿 / ENABLED 已发布 / DISABLED 已下线）
     */
    private String status;

    /**
     * LiteFlow EL 表达式（执行引擎用，由后端从 CmpProperty 权威生成）
     */
    private String elExpression;

    /**
     * 画布 JSON（VueFlow nodes/edges 序列化，编辑器还原用）
     */
    private String canvasData;

    /**
     * 画布逻辑组件树（EL 权威源的输入；与 Bo/Vo 同名同类型）
     * <p>
     * 通过 JacksonTypeHandler 与 cmp_property 列的 JSON 文本自动互转；
     * {@code @TableName} 上必须配 autoResultMap = true，查询结果才会走 typeHandler 反序列化。
     * 发布时据此提取脚本节点（script/booleanScript）推送到 Rule-DB 的 lf_script 表。
     */
    @TableField(value = "cmp_property", typeHandler = JacksonTypeHandler.class)
    private CmpProperty cmpProperty;

    /**
     * 执行记录档位（OFF/BASIC/FULL，默认 BASIC）
     * <p>
     * 只控制历史执行记录留存：OFF 不写历史；BASIC 仅执行级信息（入参/出参/状态/耗时/错误）；
     * FULL 执行级 + 按节点 IO（循环同节点多轮存最后一轮），局部调试读取 FULL 历史记录。
     * 挂字典 databus_log_level。
     */
    private String logLevel;

    /**
     * 链路入参登记表（ChainInputParam 列表：路径/类型/默认值/必填）
     * <p>
     * 通过 JacksonTypeHandler 与 input_params 列的 JSON 文本自动互转；
     * 供试运行预填默认值；执行前必填校验以变量清单 INPUT 来源为准。
     */
    @TableField(value = "input_params", typeHandler = JacksonTypeHandler.class)
    private List<ChainInputParam> inputParams;

    /**
     * 变量清单（ChainVariable 列表：名字/类型/来源 INPUT|BIND|COMPUTED/绑定源/必填/默认值）
     * <p>
     * 声明式映射：BIND/COMPUTED 变量在读 {@code $.vars.<名>} 时解析到来源节点产出；
     * 通过 JacksonTypeHandler 与 variables 列的 JSON 文本自动互转。
     */
    @TableField(value = "variables", typeHandler = JacksonTypeHandler.class)
    private List<ChainVariable> variables;

    /**
     * 所属目录id（null=未归组，工作区统一资源树兜底为未归组虚拟节点；databus_directory 自引用多级树）
     */
    private Long directoryId;

    /**
     * 市场安装 fork 品溯源：源链 id（NULL=原生链）。
     * <p>
     * 链路安装全 fork（decisions §十四-1/2）：主链与级联子链副本均记源链 id；
     * 撞名时按「code 命中且 sourceChainId 同源」判定显式复用（幂等重装不重复复制），
     * 存量 fork 品无此值，撞名判同源失败走后缀唯一化兜底（行为安全）。
     */
    private Long sourceChainId;

    /**
     * 是否精选模板（0否 1是）
     * <p>
     * 模板恒为草稿（status='DRAFT'）：不可发布、不推 Rule-DB、不进手动执行入口；
     * 标记/取消走模板专用端点，不经通用保存通路写入。
     */
    private String isTemplate;

    /**
     * 模板说明（适用场景/前置条件，模板库卡片展示）；标记模板时必填，取消模板时清空。
     */
    private String templateDesc;

    /**
     * 模板排序（升序，值小在前，默认 0；同值按 update_time desc）。
     */
    private Integer templateSort;

    /**
     * 归属类型（SYSTEM 系统资源 / USER 用户资源；上架权限判据，2026-11-05 增）。
     * 平台内置模板为 SYSTEM，用户创建的链路为 USER。
     */
    private String ownerType;

    /**
     * 删除标志（0存在 1删除）
     */
    @TableLogic
    private String delFlag;

    /**
     * 备注（BaseEntity 不含 remark，表列自持）
     */
    private String remark;

}
