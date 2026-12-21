package org.dromara.databus.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.dromara.databus.context.DatabusContext;
import org.dromara.databus.domain.DatabusChain;
import org.dromara.databus.domain.DatabusExecution;
import org.dromara.databus.domain.DatabusExecutionNode;
import org.dromara.databus.domain.bo.DebugRunBo;
import org.dromara.databus.domain.vo.DebugInputVo;
import org.dromara.databus.domain.vo.DebugRecordVo;
import org.dromara.databus.domain.vo.DebugRecordsVo;
import org.dromara.databus.domain.vo.PreviewRunVo;
import org.dromara.databus.el.bean.ChainVariable;
import org.dromara.databus.el.bean.CmpProperty;
import org.dromara.databus.el.bean.ELInfo;
import org.dromara.databus.el.bean.ELProperties;
import org.dromara.databus.el.parser.generator.ExpressGenerator;
import org.dromara.databus.enums.ChainStatusEnum;
import org.dromara.databus.enums.LogLevelEnum;
import org.dromara.databus.executor.DatabusExecutionResult;
import org.dromara.databus.executor.DatabusExecutor;
import org.dromara.databus.mapper.DatabusChainMapper;
import org.dromara.databus.mapper.DatabusExecutionMapper;
import org.dromara.databus.mapper.DatabusExecutionNodeMapper;
import org.dromara.databus.service.IDatabusDebugService;
import org.dromara.databus.util.JsonCodec;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 局部调试实现。
 * <p>
 * 上游输入只读 FULL 档历史执行记录（{@code databus_execution_node.input_json}），
 * 不额外落库；默认拦截真实外部资源调用（可显式勾选放行）。
 *
 * @author databus
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DatabusDebugServiceImpl implements IDatabusDebugService {

    /**
     * 可确定不访问外部资源的纯计算组件（白名单）；其余组件（HTTP/BPM/DB/AI/文件/未知脚本等）
     * 默认按外部调用拦截，需用户勾选「允许真实调用」。
     */
    private static final Set<String> INTERNAL_COMPONENT_CODES = Set.of(
        "response", "setValue", "fieldMap", "dataPatch", "reviewEcho", "randomFail", "computedVariable"
    );

    /**
     * 普通执行路径的算子类型（非叶子）。
     */
    private static final Set<String> OPERATOR_TYPES = Set.of(
        "THEN", "WHEN", "IF", "WHILE", "FOR", "ITERATOR", "SWITCH", "CATCH", "AND", "OR", "NOT"
    );

    private static final int MAX_RECORDS = 20;

    private final DatabusChainMapper chainMapper;

    private final DatabusExecutionMapper executionMapper;

    private final DatabusExecutionNodeMapper nodeMapper;

    private final DatabusExecutor databusExecutor;

    private final ExpressGenerator expressGenerator;

    @Override
    public DebugRecordsVo listRecords(Long chainId) {
        DatabusChain chain = chainMapper.selectById(chainId);
        String logLevel = chain == null ? null : chain.getLogLevel();
        if (chain == null) {
            return DebugRecordsVo.unavailable(null, "链路不存在或已删除，无法局部调试");
        }
        if (!ChainStatusEnum.ENABLED.getCode().equals(chain.getStatus())) {
            return DebugRecordsVo.unavailable(logLevel, "仅已发布链路支持局部调试，草稿/下线链路暂不支持，请先发布并整链运行一次");
        }
        if (!LogLevelEnum.FULL.getCode().equalsIgnoreCase(logLevel)) {
            return DebugRecordsVo.unavailable(logLevel, "局部调试需将执行记录档位切换为 FULL 并整链运行一次");
        }
        List<RecordCandidate> candidates = findUsableRecords(chain);
        List<DebugRecordVo> records = new ArrayList<>();
        for (RecordCandidate candidate : candidates) {
            DatabusExecution execution = candidate.execution();
            DebugRecordVo vo = new DebugRecordVo();
            vo.setId(execution.getId());
            vo.setStatus(execution.getStatus());
            vo.setTriggerSource(execution.getTriggerSource());
            vo.setStartTime(execution.getStartTime());
            vo.setDuration(execution.getDuration());
            vo.setNodeCount(candidate.nodeCount());
            records.add(vo);
        }
        return DebugRecordsVo.available(logLevel, records);
    }

    @Override
    public DebugInputVo loadInput(Long chainId, Long executionRecordId, String tag) {
        try {
            DatabusChain chain = requireDebugChain(chainId);
            if (StringUtils.isBlank(tag)) {
                return DebugInputVo.unavailable("未选择节点，无法读取调试输入");
            }
            DatabusExecution record = requireRecord(chain, executionRecordId);
            DatabusExecutionNode nodeRow = findNodeRow(record.getId(), tag, chain.getChainCode());
            if (nodeRow == null) {
                return DebugInputVo.unavailable("所选执行记录中未执行到节点「" + tag + "」（可能被分支跳过），请更换记录或重新整链运行");
            }
            if (StringUtils.isBlank(nodeRow.getInputJson())) {
                return DebugInputVo.unavailable("该节点在所选执行记录中没有输入快照（记录可能已清理或快照截断），请重新整链运行");
            }
            return DebugInputVo.available(record.getId(), record.getStartTime(), nodeRow.getInputJson());
        } catch (DebugException e) {
            return DebugInputVo.unavailable(e.getMessage());
        } catch (Exception e) {
            log.warn("[databus-debug] 读取调试输入失败 chainId={}, recordId={}, tag={}",
                chainId, executionRecordId, tag, e);
            return DebugInputVo.unavailable("读取调试输入失败：" + e.getMessage());
        }
    }

    @Override
    public PreviewRunVo run(DebugRunBo bo) {
        String elStr = null;
        try {
            if (bo == null || bo.getChainId() == null) {
                throw new DebugException("缺少链路 id，无法局部调试");
            }
            DatabusChain chain = requireDebugChain(bo.getChainId());
            if (bo.getJsonEl() == null) {
                throw new DebugException("画布数据为空，无法局部调试");
            }
            Selection selection = resolveSelection(bo.getJsonEl(), bo.getSelectedTags());
            if (selection.error != null) {
                throw new DebugException(selection.error);
            }

            DatabusExecution record = requireRecord(chain, bo.getExecutionRecordId());
            String firstTag = selection.leaves.get(0).getProperties().getTag();
            DatabusExecutionNode firstRow = findNodeRow(record.getId(), firstTag, chain.getChainCode());
            if (firstRow == null) {
                throw new DebugException("所选执行记录中未执行到节点「" + displayName(selection.leaves.get(0))
                    + "」（可能被分支跳过），请更换记录或重新整链运行");
            }
            String inputJson = StringUtils.isNotBlank(bo.getInputJson())
                ? bo.getInputJson() : firstRow.getInputJson();
            if (StringUtils.isBlank(inputJson)) {
                throw new DebugException("所选节点缺少输入快照（记录可能已清理或快照截断），请重新整链运行");
            }
            validateContextJson(inputJson);

            // 默认禁止真实外部调用：未知/外部组件直接拦截，需显式勾选允许
            boolean allowRealCall = Boolean.TRUE.equals(bo.getAllowRealCall());
            if (!allowRealCall) {
                List<String> blocked = selection.leaves.stream()
                    .filter(leaf -> !INTERNAL_COMPONENT_CODES.contains(StringUtils.defaultString(leaf.getId())))
                    .map(leaf -> displayName(leaf) + "（" + StringUtils.defaultIfBlank(leaf.getId(), "未知组件") + "）")
                    .toList();
                if (!blocked.isEmpty()) {
                    throw new DebugException("调试默认禁止真实外部调用：选中节点包含 " + String.join("、", blocked)
                        + "。如确认要调用真实外部资源，请勾选「允许真实调用」后再试");
                }
            }

            CmpProperty synthetic = buildSyntheticTree(selection.leaves);
            // 脚本节点按当前画布配置临时注册（当前画布可能有未发布的脚本改动）
            databusExecutor.registerScriptNodes(bo.getJsonEl());
            ELInfo elInfo = expressGenerator.generateEL(synthetic);
            elStr = elInfo == null ? null : elInfo.getElStr();
            String elError = expressGenerator.validateEL(synthetic);
            if (elError != null) {
                return PreviewRunVo.fail(elStr, "EL 表达式校验失败：" + elError);
            }

            List<ChainVariable> variables = bo.getVariables() != null ? bo.getVariables() : chain.getVariables();
            DatabusContext context = DatabusContext.fromJson(inputJson);
            DatabusExecutionResult executionResult = databusExecutor.executeByElWithContext(
                elStr, context, synthetic, variables);
            PreviewRunVo vo = PreviewRunVo.executed(elStr, executionResult);
            vo.setDebugMode(Boolean.TRUE);
            vo.setDebugSourceRecordId(record.getId());
            vo.setDebugSourceStartTime(record.getStartTime());
            return vo;
        } catch (DebugException e) {
            return PreviewRunVo.fail(elStr, e.getMessage());
        } catch (Exception e) {
            log.warn("[databus-debug] 局部调试执行失败 chainId={}", bo == null ? null : bo.getChainId(), e);
            return PreviewRunVo.fail(elStr, "局部调试失败：" + e.getMessage());
        }
    }

    /**
     * 链路局部调试前置校验：存在、已发布、当前档位 FULL。
     */
    private DatabusChain requireDebugChain(Long chainId) {
        if (chainId == null) {
            throw new DebugException("缺少链路 id，无法局部调试");
        }
        DatabusChain chain = chainMapper.selectById(chainId);
        if (chain == null) {
            throw new DebugException("链路不存在或已删除，无法局部调试");
        }
        if (!ChainStatusEnum.ENABLED.getCode().equals(chain.getStatus())) {
            throw new DebugException("仅已发布链路支持局部调试，草稿/下线链路暂不支持，请先发布并整链运行一次");
        }
        if (!LogLevelEnum.FULL.getCode().equalsIgnoreCase(chain.getLogLevel())) {
            throw new DebugException("局部调试需将执行记录档位切换为 FULL 并整链运行一次");
        }
        return chain;
    }

    /**
     * 解析并校验所选历史执行记录：指定 id 必须属于当前链路；未指定时取最近一条含节点数据的记录。
     */
    private DatabusExecution requireRecord(DatabusChain chain, Long executionRecordId) {
        if (executionRecordId != null) {
            DatabusExecution record = executionMapper.selectById(executionRecordId);
            if (record == null) {
                throw new DebugException("所选执行记录不存在或已被清理，请重新选择");
            }
            if (!chain.getChainCode().equals(record.getChainCode())) {
                throw new DebugException("所选执行记录不属于当前链路，请重新选择");
            }
            if (nodeMapper.selectCount(Wrappers.<DatabusExecutionNode>lambdaQuery()
                .eq(DatabusExecutionNode::getExecutionId, record.getId())) <= 0) {
                throw new DebugException("所选执行记录没有节点级输入输出（BASIC/OFF 档记录不可用于局部调试），请选择 FULL 档记录");
            }
            return record;
        }
        List<RecordCandidate> candidates = findUsableRecords(chain);
        if (candidates.isEmpty()) {
            throw new DebugException("没有可用的 FULL 档历史执行记录，请先将档位设为 FULL 并整链运行一次");
        }
        return candidates.get(0).execution();
    }

    /**
     * 查询链路最近含节点明细的执行记录（仅 FULL 档才可能有节点行）。
     */
    private List<RecordCandidate> findUsableRecords(DatabusChain chain) {
        List<DatabusExecution> executions = executionMapper.selectList(
            Wrappers.<DatabusExecution>lambdaQuery()
                .select(DatabusExecution::getId, DatabusExecution::getStatus,
                    DatabusExecution::getTriggerSource, DatabusExecution::getStartTime,
                    DatabusExecution::getDuration)
                .eq(DatabusExecution::getChainCode, chain.getChainCode())
                .orderByDesc(DatabusExecution::getStartTime)
                .orderByDesc(DatabusExecution::getId)
                .last("limit 50"));
        if (executions.isEmpty()) {
            return List.of();
        }
        List<Long> ids = executions.stream().map(DatabusExecution::getId).toList();
        List<DatabusExecutionNode> rows = nodeMapper.selectList(
            Wrappers.<DatabusExecutionNode>lambdaQuery()
                .select(DatabusExecutionNode::getExecutionId)
                .in(DatabusExecutionNode::getExecutionId, ids));
        Map<Long, Integer> countByExecution = rows.stream()
            .collect(Collectors.groupingBy(DatabusExecutionNode::getExecutionId,
                Collectors.summingInt(row -> 1)));
        List<RecordCandidate> result = new ArrayList<>();
        for (DatabusExecution execution : executions) {
            Integer count = countByExecution.get(execution.getId());
            if (count == null || count <= 0) {
                continue;
            }
            result.add(new RecordCandidate(execution, count));
            if (result.size() >= MAX_RECORDS) {
                break;
            }
        }
        return result;
    }

    /**
     * 取历史记录中对应节点的行：优先主链（ownerChain 为链路编码或空、depth 0）的行。
     */
    private DatabusExecutionNode findNodeRow(Long executionId, String tag, String chainCode) {
        List<DatabusExecutionNode> rows = nodeMapper.selectList(
            Wrappers.<DatabusExecutionNode>lambdaQuery()
                .eq(DatabusExecutionNode::getExecutionId, executionId)
                .eq(DatabusExecutionNode::getTag, tag)
                .orderByAsc(DatabusExecutionNode::getDepth)
                .orderByAsc(DatabusExecutionNode::getStartTime)
                .orderByAsc(DatabusExecutionNode::getId));
        if (rows.isEmpty()) {
            return null;
        }
        return rows.stream()
            .filter(row -> StringUtils.isBlank(row.getOwnerChain()) || chainCode.equals(row.getOwnerChain()))
            .findFirst()
            .orElse(null);
    }

    /**
     * 选中节点解析：单节点需为普通组件；多节点必须是同一 THEN 中首尾连续、直连的普通节点。
     */
    private Selection resolveSelection(CmpProperty root, List<String> selectedTags) {
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        if (selectedTags != null) {
            for (String tag : selectedTags) {
                if (StringUtils.isNotBlank(tag)) {
                    tags.add(tag.trim());
                }
            }
        }
        if (tags.isEmpty()) {
            return Selection.error("未选择需要调试的节点");
        }
        List<CmpProperty> allLeaves = new ArrayList<>();
        collectLeaves(root, allLeaves);
        List<CmpProperty> selected = new ArrayList<>();
        for (String tag : tags) {
            List<CmpProperty> matched = allLeaves.stream()
                .filter(leaf -> leaf.getProperties() != null && tag.equals(leaf.getProperties().getTag()))
                .toList();
            if (matched.isEmpty()) {
                return Selection.error("画布中未找到选中节点：" + tag + "（可能已被删除），请重新选择");
            }
            if (matched.size() > 1) {
                return Selection.error("选中节点的数据空间名不唯一：" + tag + "，请检查画布");
            }
            CmpProperty leaf = matched.get(0);
            if (!"NodeComponent".equals(leaf.getType())) {
                return Selection.error("只能调试普通节点，不能选择网关、循环容器、条件组件或子链引用节点："
                    + displayName(leaf));
            }
            selected.add(leaf);
        }
        if (selected.size() == 1) {
            return Selection.ok(selected);
        }
        List<CmpProperty> ordered = findContiguousInThen(root, tags);
        if (ordered == null) {
            return Selection.error("选中多个节点时，必须是同一路径上首尾连续、直连的普通节点；不能跨分支、跨循环边界或中间夹有其他节点");
        }
        return Selection.ok(ordered);
    }

    /**
     * 在 THEN 子节点列表中查找能完整覆盖全部选中节点的连续区间（区间内不得夹入未选节点）。
     */
    private List<CmpProperty> findContiguousInThen(CmpProperty node, Set<String> selectedTags) {
        if (node == null) {
            return null;
        }
        if ("THEN".equals(node.getType()) && node.getChildren() != null && !node.getChildren().isEmpty()) {
            List<CmpProperty> children = node.getChildren();
            int first = -1;
            int last = -1;
            int count = 0;
            for (int i = 0; i < children.size(); i++) {
                CmpProperty child = children.get(i);
                if (child != null && child.getProperties() != null
                    && selectedTags.contains(child.getProperties().getTag())) {
                    if (first < 0) {
                        first = i;
                    }
                    last = i;
                    count++;
                }
            }
            if (count == selectedTags.size()) {
                if (last - first + 1 == count) {
                    List<CmpProperty> ordered = new ArrayList<>();
                    for (int i = first; i <= last; i++) {
                        ordered.add(children.get(i));
                    }
                    return ordered;
                }
                // 同一 THEN 中但不连续：不在此层继续找
                return null;
            }
        }
        if (node.getCondition() != null) {
            List<CmpProperty> found = findContiguousInThen(node.getCondition(), selectedTags);
            if (found != null) {
                return found;
            }
        }
        if (node.getChildren() != null) {
            for (CmpProperty child : node.getChildren()) {
                List<CmpProperty> found = findContiguousInThen(child, selectedTags);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void collectLeaves(CmpProperty node, List<CmpProperty> out) {
        if (node == null) {
            return;
        }
        if (node.getType() == null || !OPERATOR_TYPES.contains(node.getType())) {
            if (node.getProperties() != null && StringUtils.isNotBlank(node.getProperties().getTag())) {
                out.add(node);
            }
            return;
        }
        if (node.getCondition() != null) {
            collectLeaves(node.getCondition(), out);
        }
        if (node.getChildren() != null) {
            for (CmpProperty child : node.getChildren()) {
                collectLeaves(child, out);
            }
        }
    }

    private CmpProperty buildSyntheticTree(List<CmpProperty> leaves) {
        if (leaves.size() == 1) {
            return copyLeaf(leaves.get(0));
        }
        CmpProperty root = new CmpProperty();
        root.setType("THEN");
        List<CmpProperty> children = new ArrayList<>();
        for (CmpProperty leaf : leaves) {
            children.add(copyLeaf(leaf));
        }
        root.setChildren(children);
        return root;
    }

    private CmpProperty copyLeaf(CmpProperty src) {
        CmpProperty copy = new CmpProperty();
        copy.setId(src.getId());
        copy.setType(src.getType());
        if (src.getProperties() != null) {
            ELProperties props = new ELProperties();
            props.setId(src.getProperties().getId());
            props.setTag(src.getProperties().getTag());
            props.setData(src.getProperties().getData());
            props.setTitle(src.getProperties().getTitle());
            copy.setProperties(props);
        }
        return copy;
    }

    private void validateContextJson(String inputJson) {
        Object parsed;
        try {
            parsed = JsonCodec.parse(inputJson);
        } catch (Exception e) {
            throw new DebugException("调试输入不是合法 JSON（可能快照已被截断或手工修改有误）：" + e.getMessage());
        }
        if (!(parsed instanceof Map<?, ?> map) || !map.containsKey("nodes") || !map.containsKey("vars")) {
            throw new DebugException("调试输入必须是包含 nodes 与 vars 两个根区的上下文 JSON（可能快照已被截断或手工修改有误）");
        }
    }

    private String displayName(CmpProperty leaf) {
        if (leaf.getProperties() != null) {
            if (StringUtils.isNotBlank(leaf.getProperties().getTitle())) {
                return leaf.getProperties().getTitle();
            }
            if (StringUtils.isNotBlank(leaf.getProperties().getTag())) {
                return leaf.getProperties().getTag();
            }
        }
        return StringUtils.defaultIfBlank(leaf.getId(), "未命名节点");
    }

    private record RecordCandidate(DatabusExecution execution, int nodeCount) {
    }

    private static final class Selection {
        private final List<CmpProperty> leaves;
        private final String error;

        private Selection(List<CmpProperty> leaves, String error) {
            this.leaves = leaves;
            this.error = error;
        }

        private static Selection ok(List<CmpProperty> leaves) {
            return new Selection(leaves, null);
        }

        private static Selection error(String message) {
            return new Selection(List.of(), message);
        }
    }

    private static final class DebugException extends RuntimeException {
        private DebugException(String message) {
            super(message);
        }
    }

}
