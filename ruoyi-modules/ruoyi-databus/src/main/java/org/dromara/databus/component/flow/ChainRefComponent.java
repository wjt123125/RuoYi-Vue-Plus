package org.dromara.databus.component.flow;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.FlowExecutor;
import com.yomahub.liteflow.flow.LiteflowResponse;
import com.yomahub.liteflow.flow.entity.CmpStep;
import com.yomahub.liteflow.slot.Slot;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.databus.component.DatabusNodeComponent;
import org.dromara.databus.component.config.ChainRefConfig;
import org.dromara.databus.component.schema.annotation.DatabusCmp;
import org.dromara.databus.context.DatabusContext;
import org.dromara.databus.context.InputParamValidator;
import org.dromara.databus.domain.DatabusChain;
import org.dromara.databus.el.bean.ChainVariable;
import org.dromara.databus.enums.ChainStatusEnum;
import org.dromara.databus.executor.trace.ExecutionTrace;
import org.dromara.databus.mapper.DatabusChainMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static org.dromara.databus.constant.CommonConstants.TEMPLATE_FLAG_YES;

/**
 * 子链引用组件（注册名 {@code chainRef}）：EL 里 CHAIN 节点的唯一运行时载体。
 * <p>
 * 画布 CHAIN 节点（type=CHAIN, id=子链编码, properties.data={inputs,outputs}）生成 EL 时
 * 统一渲染为 {@code chainRef.tag("节点标识").data("{chainId,inputs,outputs}")}。
 * 执行流程：
 * <ol>
 *     <li>按 inputs 逐项 resolve 父链取值，按子链变量清单校验入参（INPUT 变量存在、必填非空）；</li>
 *     <li>建独立子上下文：入参写入 {@code $.vars.<名>}，挂子链变量绑定，复制连接表，
 *     共用父执行追踪牌；</li>
 *     <li>同步执行子链（{@code execute2Resp}），失败原样上抛并带上子链名；</li>
 *     <li>只把子链 {@code output=true} 的变量回写到父链 {@code $.nodes.<节点标识>.<变量名>}；</li>
 *     <li>把子链步骤队列追加到父 slot，试运行明细不丢子链步骤。</li>
 * </ol>
 * 不作为用户物料投放：物料选项接口与前端物料面板均过滤本编码。
 *
 * @author databus
 */
@LiteflowComponent("chainRef")
@DatabusCmp(
    code = "chainRef", name = "子链引用组件", icon = "ph:link", color = "#909399",
    description = "CHAIN 节点的运行时载体：按显式入参映射执行子链并回传子链声明的出参",
    cfg = ChainRefConfig.class, sort = 999
)
public class ChainRefComponent extends DatabusNodeComponent {

    @Override
    public void process() {
        ChainRefConfig cfg = this.getCmpData(ChainRefConfig.class);
        if (cfg == null || cfg.getChainId() == null || cfg.getChainId().isBlank()) {
            throw new ServiceException("子链引用节点缺少 chainId 配置（tag=" + this.getTag() + "）");
        }
        String chainId = cfg.getChainId().trim();
        String nodeTag = this.getTag();
        if (nodeTag == null || nodeTag.isBlank()) {
            throw new ServiceException("子链引用节点缺少节点标识（tag），无法回传子链出参（子链=" + chainId + "）");
        }

        DatabusContext parentContext = getDatabusContext();
        DatabusChain subChain = loadPublishedSubChain(chainId);
        List<ChainVariable> variables = subChain.getVariables();

        Map<String, Object> inputValues = resolveInputs(cfg, variables, parentContext);
        InputParamValidator.validateRequiredVariables(variables, inputValues);

        DatabusContext childContext = DatabusContext.empty();
        childContext.seedInputVariables(inputValues);
        childContext.bindVariables(variables);
        childContext.copyConnectionsFrom(parentContext);
        ExecutionTrace trace = parentContext.getExecutionTrace();
        childContext.attachTrace(trace);

        FlowExecutor flowExecutor = SpringUtils.getBean(FlowExecutor.class);
        if (trace != null) {
            trace.enterNested();
        }
        LiteflowResponse response;
        try {
            response = flowExecutor.execute2Resp(chainId, null, childContext);
        } finally {
            if (trace != null) {
                trace.exitNested();
            }
        }
        if (response == null || !response.isSuccess()) {
            String message = resolveErrorMessage(response);
            throw new ServiceException("子链'" + chainId + "'执行失败：" + message);
        }
        // 子链步骤追加到父 slot：试运行明细/步骤级观测保留子链节点
        appendChildSteps(response);

        writeOutputs(variables, childContext, parentContext, nodeTag, chainId);
    }

    /**
     * 查已发布子链定义：不存在/模板/未发布直接抛业务异常（与发布校验文案同口径）。
     */
    private DatabusChain loadPublishedSubChain(String chainId) {
        DatabusChainMapper chainMapper = SpringUtils.getBean(DatabusChainMapper.class);
        DatabusChain sub = chainMapper.selectOne(Wrappers.<DatabusChain>lambdaQuery()
            .eq(DatabusChain::getChainCode, chainId));
        if (sub == null) {
            throw new ServiceException("引用的子流程'" + chainId + "'已不存在，请检查引用或移除该节点");
        }
        if (TEMPLATE_FLAG_YES.equals(sub.getIsTemplate())) {
            throw new ServiceException("子流程'" + chainId + "'是精选模板，运行时不可被引用");
        }
        if (!ChainStatusEnum.ENABLED.getCode().equals(sub.getStatus())) {
            throw new ServiceException("子流程'" + chainId + "'尚未发布，请先发布它再执行本链路");
        }
        return sub;
    }

    /**
     * 按父链显式映射逐项求值，并核对每个映射名都是子链声明的 INPUT 变量。
     */
    private Map<String, Object> resolveInputs(ChainRefConfig cfg, List<ChainVariable> variables,
                                              DatabusContext parentContext) {
        List<ChainRefConfig.InputItem> inputs = cfg.getInputs();
        if (inputs == null || inputs.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> inputNames = new LinkedHashMap<>();
        if (variables != null) {
            for (ChainVariable variable : variables) {
                if (variable != null && ChainVariable.SOURCE_INPUT.equals(variable.getSource())
                    && variable.getName() != null && !variable.getName().isBlank()) {
                    inputNames.put(variable.getName().trim(), Boolean.TRUE);
                }
            }
        }
        Map<String, Object> values = new LinkedHashMap<>();
        for (ChainRefConfig.InputItem item : inputs) {
            if (item == null || item.getName() == null || item.getName().isBlank()) {
                continue;
            }
            String name = item.getName().trim();
            if (!inputNames.containsKey(name)) {
                throw new ServiceException("子链'" + cfg.getChainId() + "'未声明入参'" + name + "'，请检查子链引用配置");
            }
            values.put(name, parentContext.resolve(item.getValue()));
        }
        return values;
    }

    /**
     * 只回传子链 output=true 的变量；取不到值直接报错（子链契约被破坏）。
     */
    private void writeOutputs(List<ChainVariable> variables, DatabusContext childContext,
                              DatabusContext parentContext, String nodeTag, String chainId) {
        if (variables == null || variables.isEmpty()) {
            return;
        }
        List<String> outputNames = new ArrayList<>();
        for (ChainVariable variable : variables) {
            if (variable == null || !Boolean.TRUE.equals(variable.getOutput())) {
                continue;
            }
            String name = variable.getName();
            if (name == null || name.isBlank()) {
                throw new ServiceException("子链'" + chainId + "'声明了出参但变量名为空");
            }
            String trimmed = name.trim();
            if (!childContext.hasVariable(trimmed)) {
                throw new ServiceException("子链'" + chainId + "'出参'" + trimmed + "'取不到值，无法回传父链");
            }
            parentContext.output(nodeTag, trimmed, childContext.readVariable(trimmed));
            outputNames.add(trimmed);
        }
        if (!outputNames.isEmpty()) {
            resultSummary("回传 " + outputNames.size() + " 个出参：" + String.join("、", outputNames));
        }
    }

    /**
     * 把子链执行的步骤队列追加到父 slot 的步骤队列末尾。
     */
    private void appendChildSteps(LiteflowResponse response) {
        Queue<CmpStep> childSteps = response.getExecuteStepQueue();
        if (childSteps == null || childSteps.isEmpty()) {
            return;
        }
        Slot parentSlot = this.getSlot();
        if (parentSlot == null) {
            return;
        }
        parentSlot.getExecuteSteps().addAll(childSteps);
    }

    private String resolveErrorMessage(LiteflowResponse response) {
        if (response == null) {
            return "无响应";
        }
        String message = response.getMessage();
        if ((message == null || message.isBlank()) && response.getCause() != null) {
            message = response.getCause().getMessage();
        }
        if (message == null || message.isBlank()) {
            return "未知错误";
        }
        return message;
    }
}
