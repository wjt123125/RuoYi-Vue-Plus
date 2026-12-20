package org.dromara.databus.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.databus.context.InputParamValidator;
import org.dromara.databus.util.JsonCodec;
import org.dromara.databus.validation.ReferenceValidator;
import org.dromara.databus.domain.bo.PreviewRunBo;
import org.dromara.databus.domain.vo.PreviewRunVo;
import org.dromara.databus.el.bean.CmpProperty;
import org.dromara.databus.el.bean.ELInfo;
import org.dromara.databus.el.parser.generator.ExpressGenerator;
import org.dromara.databus.executor.DatabusExecutionResult;
import org.dromara.databus.executor.DatabusExecutor;
import org.dromara.databus.service.IDatabusComponentService;
import org.dromara.databus.service.IDatabusPreviewRunService;
import org.springframework.stereotype.Service;

/**
 * 试运行服务唯一实现：六步与抽取前 Controller 行为逐字一致（§3.12）。
 * <p>
 * 试跑是临时现场，结果只回前端、不落库；需要复盘时由用户把结果卡片贴进对话，
 * 数据随消息快照保存在会话附件里，不额外建表。
 *
 * @author databus
 */
@Slf4j
@RequiredArgsConstructor
@Service
public class DatabusPreviewRunServiceImpl implements IDatabusPreviewRunService {

    private final ExpressGenerator expressGenerator;

    private final DatabusExecutor databusExecutor;

    private final IDatabusComponentService componentService;

    @Override
    public PreviewRunVo run(PreviewRunBo bo) {
        CmpProperty jsonEl = bo.getJsonEl();
        String elStr = null;
        // 草稿组件没注册 FlowBus：执行前临时上岗，finally 摘除（失败分支是 return 不是抛，必须兜住）
        String draftNodeId = null;
        try {
            if (bo.getDraftComponentId() != null) {
                draftNodeId = componentService.registerDraftForPreview(bo.getDraftComponentId());
            }
            // 脚本节点（script/booleanScript）没有 @LiteflowComponent，EL 引用的 nodeId 必须先在
            // FlowBus 中注册才能通过 LiteFlowChainELBuilder.validate / setEL 编译；故在 generateEL
            // 之前先把画布上的脚本节点预注册（其他业务组件已由 Spring 扫描自动注册）。
            databusExecutor.registerScriptNodes(jsonEl);

            ELInfo elInfo = expressGenerator.generateEL(jsonEl);
            elStr = elInfo == null ? null : elInfo.getElStr();
            String elError = expressGenerator.validateEL(jsonEl);
            if (elError != null) {
                log.error("[databus-preview-run] EL 校验未通过：{}", elError);
                return PreviewRunVo.fail(elStr, "EL 表达式校验失败：" + elError);
            }

            // 试运行前静态引用校验（允许编辑期 $.input 糖）：根区/可达性/字段存在/变量存在/表达式语法
            ReferenceValidator.Result refResult = ReferenceValidator.validateForPreview(jsonEl, bo.getVariables());
            if (refResult.hasErrors()) {
                String message = "引用校验未通过：" + String.join("；", refResult.errors());
                log.warn("[databus-preview-run] {}", message);
                return PreviewRunVo.fail(elStr, message);
            }

            Object requestData = JsonCodec.parse(bo.getRequestJson());
            // 必填校验：默认值不注入试运行请求（前端已按默认值预填，这里只校验最终入参）；
            // 有变量清单时按 INPUT 变量口径校验，否则沿用旧入参登记表路径口径
            if (bo.getVariables() != null && !bo.getVariables().isEmpty()) {
                InputParamValidator.validateRequiredVariables(bo.getVariables(), requestData);
            } else {
                InputParamValidator.validateRequired(bo.getInputParams(), requestData);
            }
            DatabusExecutionResult executionResult = databusExecutor.executeByEl(elStr, requestData, jsonEl, null,
                bo.getVariables());
            return PreviewRunVo.executed(elStr, executionResult);
        } catch (Exception e) {
            log.warn("preview-run 生成/执行失败: {}", e.getMessage());
            return PreviewRunVo.fail(elStr, "试运行失败：" + e.getMessage());
        } finally {
            componentService.unregisterDraftForPreview(draftNodeId);
        }
    }
}
