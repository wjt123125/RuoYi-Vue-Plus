package org.dromara.databus.domain.bo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.linpeilie.annotations.AutoMapper;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.dromara.common.core.validate.AddGroup;
import org.dromara.common.core.validate.EditGroup;
import org.dromara.databus.domain.DatabusChain;
import org.dromara.databus.el.bean.ChainInputParam;
import org.dromara.databus.el.bean.ChainVariable;
import org.dromara.databus.el.bean.CmpProperty;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 链路定义业务对象 databus_chain。
 * <p>
 * 保存时由前端提交画布 JSON（{@link #canvasData}，VueFlow nodes/edges 序列化串）
 * 与逻辑组件树（{@link #cmpProperty}）；EL 表达式由后端调用 ExpressGenerator
 * 从组件树权威生成，不接受前端传入的 EL，避免画布与 EL 不一致。
 *
 * @author databus
 */
@Data
@AutoMapper(target = DatabusChain.class, reverseConvertGenerate = false)
public class DatabusChainBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键id（新增为空，编辑必填）
     */
    @NotNull(message = "主键不能为空", groups = {EditGroup.class})
    private Long id;

    /**
     * 链路编码
     */
    @NotBlank(message = "链路编码不能为空", groups = {AddGroup.class, EditGroup.class})
    @Size(max = 100, message = "链路编码长度不能超过{max}个字符", groups = {AddGroup.class, EditGroup.class})
    private String chainCode;

    /**
     * 链路名称
     */
    @NotBlank(message = "链路名称不能为空", groups = {AddGroup.class, EditGroup.class})
    @Size(max = 100, message = "链路名称长度不能超过{max}个字符", groups = {AddGroup.class, EditGroup.class})
    private String chainName;

    /**
     * 画布 JSON（VueFlow nodes/edges 序列化串，编辑器还原用）
     */
    private String canvasData;

    /**
     * 画布逻辑组件树（后端据此生成 EL 表达式）
     */
    private CmpProperty cmpProperty;

    /**
     * 执行记录档位（OFF/BASIC/FULL，默认 BASIC）
     * <p>
     * 草稿阶段可配置；发布后下线再重新发布时仍可调整。
     */
    private String logLevel;

    /**
     * 链路入参登记表（路径/类型/默认值/必填）；保存时校验路径格式与重复，
     * 试运行据此预填，执行前据此做必填校验。
     */
    private List<ChainInputParam> inputParams;

    /**
     * 变量清单（名字/类型/来源 INPUT|BIND|COMPUTED/绑定源/必填/默认值）；
     * 保存时校验名字唯一、类型与来源合法，执行时按此做绑定解析与入参必填校验。
     */
    private List<ChainVariable> variables;

    /**
     * 备注
     */
    private String remark;

    /**
     * 所属目录id（可空：新建链路时可指定归属目录——工作台树右键新建直挂；
     * null 落库即未归组；归属变更走目录 move-chain 端点，普通编辑传 null 不更新）
     */
    private Long directoryId;

    /**
     * 状态（仅列表查询过滤用：DRAFT 草稿 / ENABLED 已发布 / DISABLED 已下线）。
     * <p>
     * 保存时不接收此字段——insertByBo 显式置 DRAFT、updateByBo 显式置 null（不更新），
     * 状态流转走 publish/offline 独立端点。
     */
    private String status;

    /**
     * 是否精选模板（仅列表查询过滤用：0普通链路 1精选模板；链路页双 tab 必传其一）。
     * <p>
     * 保存时不接收此字段——insertByBo 显式置 '0'、updateByBo 显式置 null（不更新），
     * 标记/取消走模板专用端点（markAsTemplate/unmarkTemplate）。
     */
    private String isTemplate;

    /**
     * 只看自己创建的链路（仅列表查询过滤用：资源树按人隔离时传 true，
     * 服务端叠加 create_by = 当前用户；超级管理员豁免，市场模板等内部调用不传）。
     */
    private Boolean onlyMine;

    /**
     * 创建人（仅服务端内部调用可写，HTTP 入参一律忽略）。
     * <p>
     * AI 工具线程没有登录态，自动填充会落 -1；工具在调用 insertByBo 前显式带上
     * run.userId，Mapstruct 直接映射到实体，保证草稿作者是发起人而不是 -1。
     */
    @JsonIgnore
    private Long createBy;

    /**
     * 更新人（仅服务端内部调用可写，HTTP 入参一律忽略）。
     * <p>
     * 无登录态时自动填充会把 update_by 冲成 -1，工具在 updateByBo 之后用此值补写。
     */
    @JsonIgnore
    private Long updateBy;

}
