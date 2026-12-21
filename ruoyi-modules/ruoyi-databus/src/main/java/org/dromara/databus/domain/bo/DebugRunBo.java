package org.dromara.databus.domain.bo;

import lombok.Data;
import org.dromara.databus.el.bean.ChainVariable;
import org.dromara.databus.el.bean.CmpProperty;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 局部调试请求：用当前画布配置执行选中节点/连续段，上游输入取自可挑选的 FULL 档历史执行记录。
 *
 * @author databus
 */
@Data
public class DebugRunBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 已发布链路 id
     */
    private Long chainId;

    /**
     * 选用的 FULL 档历史执行记录 id；为空时后端取最近一条含节点数据的 FULL 记录
     */
    private Long executionRecordId;

    /**
     * 画布选中节点的数据空间名（tag），单节点 1 个、连续段多个
     */
    private List<String> selectedTags;

    /**
     * 当前画布组件树（用于取选中节点的最新配置并生成调试 EL）
     */
    private CmpProperty jsonEl;

    /**
     * 当前画布变量清单（用于声明式绑定；为空时回退链路库内变量）
     */
    private List<ChainVariable> variables;

    /**
     * 手工修改后的调试输入（执行前上游上下文 JSON）；为空时取历史节点行 inputJson
     */
    private String inputJson;

    /**
     * 是否允许真实外部调用（默认 false：选中节点含外部调用能力时直接拦截）
     */
    private Boolean allowRealCall;

}
