package org.dromara.databus.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.databus.agent.run.AgentTitleFollowUpGenerator;
import org.dromara.databus.agent.support.AgentConversationMetaSupport;
import org.dromara.databus.agent.support.AgentIdentityResolver;
import org.dromara.databus.agent.support.ExecutionRecordViewAssembler;
import org.dromara.databus.domain.DatabusAgentConversationMeta;
import org.dromara.databus.domain.DatabusAgentRun;
import org.dromara.databus.domain.vo.AgentConversationTimelineVo;
import org.dromara.databus.domain.vo.AgentRecordConversationVo;
import org.dromara.databus.domain.vo.ExecutionRecordView;
import org.dromara.databus.enums.AgentRunStatusEnum;
import org.dromara.databus.mapper.DatabusAgentRunMapper;
import org.dromara.databus.mapper.DatabusChainMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * 记录会话单测：越权、记录清理兜底、只装问答、200 条截断、打开幂等。
 *
 * @author databus
 */
@Tag("dev")
@ExtendWith(MockitoExtension.class)
class DatabusRecordConversationServiceImplTest {

    private static final String CONVERSATION_ID = "c-1";
    private static final String BIND_TYPE = "EXECUTION_RECORD";
    private static final String BIND_ID = "99";
    private static final LocalDateTime START = LocalDateTime.of(2026, 1, 1, 10, 0);

    @Mock
    private ExecutionRecordViewAssembler recordAssembler;

    @Mock
    private DatabusChainMapper chainMapper;

    @Mock
    private DatabusAgentRunMapper runMapper;

    @Mock
    private AgentConversationMetaSupport conversationSupport;

    @Mock
    private AgentIdentityResolver identityResolver;

    @Mock
    private ObjectProvider<AgentTitleFollowUpGenerator> followUpGenerator;

    private DatabusRecordConversationServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        // 纯 Mockito 环境下 lambda wrapper 解析列名依赖实体 TableInfo 缓存
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
            DatabusAgentRun.class);
    }

    @BeforeEach
    void setUp() {
        service = new DatabusRecordConversationServiceImpl(
            recordAssembler, chainMapper, runMapper, conversationSupport, identityResolver, followUpGenerator);
        lenient().when(runMapper.selectList(any())).thenReturn(new ArrayList<>());
    }

    @Test
    void timeline_rejectsForeignConversation() {
        when(conversationSupport.findMetaByConversationId(CONVERSATION_ID)).thenReturn(meta(2L, BIND_TYPE));

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(1L);

            ServiceException ex = assertThrows(ServiceException.class, () -> service.timeline(CONVERSATION_ID));
            assertTrue(ex.getMessage().contains("无权访问"));
        }
    }

    @Test
    void timeline_rejectsNonRecordConversation() {
        when(conversationSupport.findMetaByConversationId(CONVERSATION_ID)).thenReturn(meta(1L, null));

        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(1L);

            ServiceException ex = assertThrows(ServiceException.class, () -> service.timeline(CONVERSATION_ID));
            assertTrue(ex.getMessage().contains("不是记录会话"));
        }
    }

    @Test
    void timeline_marksRecordMissing_butKeepsHistory() {
        when(conversationSupport.findMetaByConversationId(CONVERSATION_ID)).thenReturn(meta(1L, BIND_TYPE));
        // 记录已被保留期清理：装配器返回 null
        when(runMapper.selectList(any())).thenReturn(List.of(
            run("r-1", "历史提问", "历史回答", START.plusHours(1))));

        AgentConversationTimelineVo vo = timelineAs(1L);

        assertTrue(vo.getRecordMissing(), "记录缺失要给出标记");
        assertEquals(2, vo.getMessages().size(), "历史问答仍需保留");
        assertEquals("HUMAN", vo.getMessages().get(0).getRole());
        assertEquals("AI", vo.getMessages().get(1).getRole());
        assertFalse(vo.getRunning());
    }

    @Test
    void timeline_onlyContainsChatMessages() {
        when(conversationSupport.findMetaByConversationId(CONVERSATION_ID)).thenReturn(meta(1L, BIND_TYPE));
        when(recordAssembler.loadMeta(99L)).thenReturn(record());
        when(runMapper.selectList(any())).thenReturn(List.of(
            run("r-1", "这次为什么慢", "第二个节点耗时最长", START.plusHours(1))));

        AgentConversationTimelineVo vo = timelineAs(1L);

        assertFalse(vo.getRecordMissing());
        assertEquals(2, vo.getMessages().size(), "执行事实由记录详情承载，时间线只装问答");
        assertEquals("run:r-1", vo.getMessages().get(0).getId());
        assertEquals("run:r-1:ai", vo.getMessages().get(1).getId());
        assertEquals("RUN", vo.getMessages().get(0).getSourceType());
    }

    @Test
    void timeline_truncatesAt200() {
        when(conversationSupport.findMetaByConversationId(CONVERSATION_ID)).thenReturn(meta(1L, BIND_TYPE));
        when(recordAssembler.loadMeta(99L)).thenReturn(record());
        List<DatabusAgentRun> runs = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            runs.add(run("r-" + i, "提问" + i, "回答" + i, START.plusHours(1).plusSeconds(i * 2L)));
        }
        when(runMapper.selectList(any())).thenReturn(runs);

        AgentConversationTimelineVo vo = timelineAs(1L);

        assertTrue(vo.getTruncated());
        assertEquals(200, vo.getMessages().size());
    }

    @Test
    void open_rejectsBlankExecutionId() {
        ServiceException ex = assertThrows(ServiceException.class, () -> service.open(null));
        assertTrue(ex.getMessage().contains("不能为空"));
    }

    @Test
    void open_rejectsMissingExecution() {
        when(recordAssembler.loadMeta(5L)).thenReturn(null);

        ServiceException ex = assertThrows(ServiceException.class, () -> service.open(5L));
        assertTrue(ex.getMessage().contains("不存在"));
    }

    @Test
    void open_reusesStoredConversationTitle() {
        when(recordAssembler.loadMeta(99L)).thenReturn(record());
        DatabusAgentConversationMeta meta = meta(1L, BIND_TYPE);
        meta.setTitle("自定义标题");
        when(conversationSupport.ensureRecordConversation(eq(1L), eq(BIND_TYPE), eq(BIND_ID), anyString()))
            .thenReturn(meta);

        AgentRecordConversationVo vo;
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(1L);
            vo = service.open(99L);
        }

        assertEquals(CONVERSATION_ID, vo.getConversationId());
        assertEquals("自定义标题", vo.getTitle());
        assertEquals(BIND_TYPE, vo.getBindType());
        assertEquals(BIND_ID, vo.getBindId());
        assertEquals(99L, vo.getExecutionId());
    }

    private AgentConversationTimelineVo timelineAs(Long userId) {
        try (MockedStatic<LoginHelper> login = mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(userId);
            return service.timeline(CONVERSATION_ID);
        }
    }

    private static DatabusAgentConversationMeta meta(Long userId, String bindType) {
        DatabusAgentConversationMeta meta = new DatabusAgentConversationMeta();
        meta.setId(10L);
        meta.setConversationId(CONVERSATION_ID);
        meta.setUserId(userId);
        meta.setBindType(bindType);
        meta.setBindId(BIND_ID);
        meta.setTitle("链路执行 · 2026-01-01 10:00");
        return meta;
    }

    private static ExecutionRecordView record() {
        ExecutionRecordView view = new ExecutionRecordView();
        view.setExecutionId(99L);
        view.setChainCode("chainA");
        view.setStatus("SUCCESS");
        view.setInput("{\"host\":\"db\"}");
        view.setOutput("{\"ok\":true}");
        view.setStartTime(START);
        view.setEndTime(START.plusMinutes(1));
        view.setCreateTime(START.minusMinutes(1));
        return view;
    }

    private static DatabusAgentRun run(String runId, String intent, String report, LocalDateTime createTime) {
        DatabusAgentRun run = new DatabusAgentRun();
        run.setRunId(runId);
        run.setUserId(1L);
        run.setConversationId(CONVERSATION_ID);
        run.setStatus(AgentRunStatusEnum.FINISHED.getCode());
        run.setIntent(intent);
        run.setReport(report);
        run.setCreateTime(createTime);
        run.setUpdateTime(createTime.plusSeconds(1));
        return run;
    }
}