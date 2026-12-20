package org.dromara.databus.domain.bo;

import lombok.Data;
import org.dromara.databus.el.bean.ChainInputParam;
import org.dromara.databus.el.bean.ChainVariable;
import org.dromara.databus.el.bean.CmpProperty;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 试运行请求：当前画布组件树 + 执行入参 JSON。
 *
 * @author databus
 */
@Data
public class PreviewRunBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 画布组件树（由后端生成 EL）。
     */
    private CmpProperty jsonEl;

    /**
     * 执行入参 JSON 字符串，解析后作为上下文文档根（{@code $}）；为空时上下文为空文档。
     */
    private String requestJson;

    /**
     * 链路入参登记表（执行前据此做必填校验；默认值不参与，前端只传登记结构）。
     */
    private List<ChainInputParam> inputParams;

    /**
     * 变量清单（试运行同样按清单做声明式绑定与 INPUT 变量必填校验）。
     */
    private List<ChainVariable> variables;

    /**
     * 草稿组件主键：画布上是草稿组件（未注册 FlowBus）时传，执行前临时注册、跑完摘除。
     * 为空即普通试运行，行为与以前完全一致。
     */
    private Long draftComponentId;
}
