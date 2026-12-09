package org.dromara.databus.agent.support;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.databus.domain.DatabusExecution;
import org.dromara.databus.domain.DatabusExecutionNode;
import org.dromara.databus.domain.vo.ExecutionRecordView;
import org.dromara.databus.mapper.DatabusExecutionFileMapper;
import org.dromara.databus.mapper.DatabusExecutionMapper;
import org.dromara.databus.mapper.DatabusExecutionNodeMapper;
import org.springframework.stereotype.Component;

/**
 * 执行记录统一投影装配器。
 * <p>
 * 只在这里读取 {@code databus_execution} / {@code databus_execution_node} / {@code databus_execution_file}；
 * 记录会话（标题 / 建议）与 AI 的 execution_record_read 工具都从这里取数，
 * 避免两套映射各自演进导致「界面有、模型没有」。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class ExecutionRecordViewAssembler {

    private final DatabusExecutionMapper executionMapper;
    private final DatabusExecutionNodeMapper nodeMapper;
    private final DatabusExecutionFileMapper executionFileMapper;

    /**
     * 按执行记录 id 装配完整投影（含节点与文件）。
     *
     * @param executionId 执行记录 id
     * @return 投影；记录不存在或已被清理时返回 null
     */
    public ExecutionRecordView load(Long executionId) {
        DatabusExecution execution = selectExecution(executionId);
        if (execution == null) {
            return null;
        }
        ExecutionRecordView view = toView(execution);
        view.setNodes(nodeMapper.selectList(Wrappers.<DatabusExecutionNode>lambdaQuery()
            .eq(DatabusExecutionNode::getExecutionId, executionId)
            .orderByAsc(DatabusExecutionNode::getStartTime)
            .orderByAsc(DatabusExecutionNode::getId)));
        view.setFiles(executionFileMapper.selectFilesByExecutionId(executionId));
        return view;
    }

    /**
     * 只取执行级元信息与入参 / 出参，不查节点与文件。
     * <p>
     * 会话标题、开场建议只用到执行级字段，用这个避免多查两张表。
     *
     * @param executionId 执行记录 id
     * @return 投影（nodes / files 为空列表）；记录不存在时返回 null
     */
    public ExecutionRecordView loadMeta(Long executionId) {
        DatabusExecution execution = selectExecution(executionId);
        return execution == null ? null : toView(execution);
    }

    private DatabusExecution selectExecution(Long executionId) {
        return executionId == null ? null : executionMapper.selectById(executionId);
    }

    private ExecutionRecordView toView(DatabusExecution execution) {
        ExecutionRecordView view = new ExecutionRecordView();
        view.setExecutionId(execution.getId());
        view.setChainId(execution.getChainId());
        view.setChainCode(execution.getChainCode());
        view.setStatus(execution.getStatus());
        view.setTriggerSource(execution.getTriggerSource());
        view.setStartTime(execution.getStartTime());
        view.setEndTime(execution.getEndTime());
        view.setCreateTime(execution.getCreateTime());
        view.setDuration(execution.getDuration());
        view.setErrorMsg(execution.getErrorMsg());
        view.setInput(execution.getRequestData());
        view.setOutput(execution.getResponseData());
        return view;
    }

}