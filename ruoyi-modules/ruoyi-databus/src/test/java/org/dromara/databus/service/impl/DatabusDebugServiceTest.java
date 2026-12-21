package org.dromara.databus.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.databus.domain.DatabusChain;
import org.dromara.databus.domain.DatabusExecution;
import org.dromara.databus.domain.DatabusExecutionNode;
import org.dromara.databus.domain.bo.DebugRunBo;
import org.dromara.databus.domain.vo.DebugInputVo;
import org.dromara.databus.domain.vo.DebugRecordsVo;
import org.dromara.databus.domain.vo.PreviewRunVo;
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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 局部调试服务单测：FULL 历史记录挑选、输入快照读取、连续段校验与默认外部调用拦截。
 *
 * @author databus
 */
@Tag("dev")
@ExtendWith(MockitoExtension.class)
class DatabusDebugServiceTest {

    @Mock
    private DatabusChainMapper chainMapper;

    @Mock
    private DatabusExecutionMapper executionMapper;

    @Mock
    private DatabusExecutionNodeMapper nodeMapper;

    @Mock
    private DatabusExecutor databusExecutor;

    @Mock
    private ExpressGenerator expressGenerator;

    private DatabusDebugServiceImpl debugService;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DatabusChain.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DatabusExecution.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DatabusExecutionNode.class);
    }

    @BeforeEach
    void setUp() {
        debugService = new DatabusDebugServiceImpl(chainMapper, executionMapper, nodeMapper,
            databusExecutor, expressGenerator);
    }

    private DatabusChain chain(String status, String logLevel) {
        DatabusChain chain = new DatabusChain();
        chain.setId(10L);
        chain.setChainCode("chainA");
        chain.setStatus(status);
        chain.setLogLevel(logLevel);
        chain.setVariables(List.of());
        return chain;
    }

    private DatabusExecution execution() {
        DatabusExecution execution = new DatabusExecution();
        execution.setId(100L);
        execution.setChainCode("chainA");
        execution.setStatus("SUCCESS");
        execution.setStartTime(LocalDateTime.of(2026, 12, 21, 10, 0));
        execution.setDuration(120L);
        return execution;
    }

    private DatabusExecutionNode nodeRow(String tag, String inputJson) {
        DatabusExecutionNode row = new DatabusExecutionNode();
        row.setId(1000L);
        row.setExecutionId(100L);
        row.setTag(tag);
        row.setOwnerChain("chainA");
        row.setDepth(0);
        row.setInputJson(inputJson);
        return row;
    }

    private CmpProperty leaf(String componentCode, String tag) {
        CmpProperty leaf = new CmpProperty();
        leaf.setId(componentCode);
        leaf.setType("NodeComponent");
        ELProperties props = new ELProperties();
        props.setTag(tag);
        props.setTitle(tag);
        props.setData("{}");
        leaf.setProperties(props);
        return leaf;
    }

    private CmpProperty tree(CmpProperty... leaves) {
        CmpProperty root = new CmpProperty();
        root.setType("THEN");
        root.setChildren(List.of(leaves));
        return root;
    }

    private DebugRunBo bo(CmpProperty tree, List<String> tags, boolean allowRealCall) {
        DebugRunBo bo = new DebugRunBo();
        bo.setChainId(10L);
        bo.setExecutionRecordId(100L);
        bo.setSelectedTags(tags);
        bo.setJsonEl(tree);
        bo.setAllowRealCall(allowRealCall);
        return bo;
    }

    @Test
    void listRecords_requiresFullAndEnabledChain() {
        when(chainMapper.selectById(10L)).thenReturn(chain(ChainStatusEnum.ENABLED.getCode(), LogLevelEnum.BASIC.getCode()));
        DebugRecordsVo basic = debugService.listRecords(10L);
        assertFalse(basic.getAvailable());
        assertTrue(basic.getReason().contains("FULL"));

        when(chainMapper.selectById(10L)).thenReturn(chain(ChainStatusEnum.DRAFT.getCode(), LogLevelEnum.FULL.getCode()));
        DebugRecordsVo draft = debugService.listRecords(10L);
        assertFalse(draft.getAvailable());
        assertTrue(draft.getReason().contains("已发布"));
    }

    @Test
    void listRecords_returnsOnlyRecordsHavingNodeRows() {
        when(chainMapper.selectById(10L)).thenReturn(chain(ChainStatusEnum.ENABLED.getCode(), LogLevelEnum.FULL.getCode()));
        DatabusExecution exec = execution();
        when(executionMapper.selectList(any())).thenReturn(List.of(exec));
        when(nodeMapper.selectList(any())).thenReturn(List.of(nodeRow("A", "{}")));

        DebugRecordsVo vo = debugService.listRecords(10L);
        assertTrue(vo.getAvailable());
        assertEquals(1, vo.getRecords().size());
        assertEquals(100L, vo.getRecords().get(0).getId());
        assertEquals(1, vo.getRecords().get(0).getNodeCount());
    }

    @Test
    void loadInput_returnsSnapshotOfSelectedNode() {
        when(chainMapper.selectById(10L)).thenReturn(chain(ChainStatusEnum.ENABLED.getCode(), LogLevelEnum.FULL.getCode()));
        when(executionMapper.selectById(100L)).thenReturn(execution());
        when(nodeMapper.selectCount(any())).thenReturn(1L);
        when(nodeMapper.selectList(any())).thenReturn(List.of(nodeRow("A", "{\"nodes\":{},\"vars\":{}}")));

        DebugInputVo vo = debugService.loadInput(10L, 100L, "A");
        assertTrue(vo.getAvailable());
        assertEquals("{\"nodes\":{},\"vars\":{}}", vo.getInputJson());
        assertEquals(100L, vo.getRecordId());
    }

    @Test
    void run_blocksExternalCallByDefault() {
        when(chainMapper.selectById(10L)).thenReturn(chain(ChainStatusEnum.ENABLED.getCode(), LogLevelEnum.FULL.getCode()));
        when(executionMapper.selectById(100L)).thenReturn(execution());
        when(nodeMapper.selectCount(any())).thenReturn(1L);
        when(nodeMapper.selectList(any())).thenReturn(List.of(nodeRow("C", "{\"nodes\":{},\"vars\":{}}")));
        CmpProperty tree = tree(leaf("httpRequest", "C"));

        PreviewRunVo vo = debugService.run(bo(tree, List.of("C"), false));
        assertFalse(vo.getValid());
        assertTrue(vo.getMessage().contains("禁止真实外部调用"));
        verifyNoInteractions(databusExecutor);
    }

    @Test
    void run_rejectsNonContiguousSegment() {
        when(chainMapper.selectById(10L)).thenReturn(chain(ChainStatusEnum.ENABLED.getCode(), LogLevelEnum.FULL.getCode()));
        CmpProperty tree = tree(leaf("setValue", "A"), leaf("dataPatch", "B"), leaf("setValue", "C"));

        PreviewRunVo vo = debugService.run(bo(tree, List.of("A", "C"), false));
        assertFalse(vo.getValid());
        assertTrue(vo.getMessage().contains("连续"));
        verifyNoInteractions(databusExecutor);
    }

    @Test
    void run_singleNodeWithInternalComponent_executesSyntheticEl() {
        when(chainMapper.selectById(10L)).thenReturn(chain(ChainStatusEnum.ENABLED.getCode(), LogLevelEnum.FULL.getCode()));
        when(executionMapper.selectById(100L)).thenReturn(execution());
        when(nodeMapper.selectCount(any())).thenReturn(1L);
        when(nodeMapper.selectList(any())).thenReturn(List.of(nodeRow("A", "{\"nodes\":{},\"vars\":{}}")));
        CmpProperty tree = tree(leaf("setValue", "A"));
        ELInfo elInfo = new ELInfo();
        elInfo.setElStr("THEN(setValue.tag(\"A\").data(\"{}\"));");
        when(expressGenerator.generateEL(any())).thenReturn(elInfo);
        when(expressGenerator.validateEL(any())).thenReturn(null);
        DatabusExecutionResult execResult = mock(DatabusExecutionResult.class);
        when(execResult.getExecutionId()).thenReturn("exec-1");
        when(execResult.getSteps()).thenReturn(List.of());
        when(execResult.isSuccess()).thenReturn(true);
        when(databusExecutor.executeByElWithContext(anyString(), any(), any(), anyList()))
            .thenReturn(execResult);

        PreviewRunVo vo = debugService.run(bo(tree, List.of("A"), false));
        assertTrue(vo.getValid());
        assertTrue(vo.getExecuted());
        assertTrue(vo.getDebugMode());
        assertEquals(100L, vo.getDebugSourceRecordId());
        verify(databusExecutor).registerScriptNodes(tree);
        verify(databusExecutor).executeByElWithContext(anyString(), any(), any(), anyList());
    }

    @Test
    void run_rejectsUnknownRecordBelongingToOtherChain() {
        when(chainMapper.selectById(10L)).thenReturn(chain(ChainStatusEnum.ENABLED.getCode(), LogLevelEnum.FULL.getCode()));
        DatabusExecution other = execution();
        other.setChainCode("otherChain");
        when(executionMapper.selectById(100L)).thenReturn(other);
        CmpProperty tree = tree(leaf("setValue", "A"));

        PreviewRunVo vo = debugService.run(bo(tree, List.of("A"), false));
        assertFalse(vo.getValid());
        assertTrue(vo.getMessage().contains("不属于当前链路"));
        verify(databusExecutor, never()).executeByElWithContext(anyString(), any(), any(), anyList());
    }

}
