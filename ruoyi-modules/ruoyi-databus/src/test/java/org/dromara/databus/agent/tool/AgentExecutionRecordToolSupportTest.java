package org.dromara.databus.agent.tool;

import org.dromara.common.core.domain.PageResult;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.databus.agent.support.ExecutionRecordViewAssembler;
import org.dromara.databus.domain.bo.DatabusExecutionBo;
import org.dromara.databus.domain.vo.DatabusExecutionVo;
import org.dromara.databus.domain.vo.ExecutionRecordView;
import org.dromara.databus.service.IDatabusChainService;
import org.dromara.databus.service.IDatabusExecutionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 执行记录检索工具单测：参数校验、链路编码解析、时间窗两端、分页上限、脱敏与「查不到」口径。
 * <p>
 * 断言重点是「工具只回摘要行、错误文本脱敏、chainCode 解析出的 chainId 真的进了执行记录查询」。
 */
@Tag("dev")
@ExtendWith(MockitoExtension.class)
class AgentExecutionRecordToolSupportTest {

    @Mock
    private ExecutionRecordViewAssembler recordAssembler;

    @Mock
    private IDatabusExecutionService executionService;

    @Mock
    private IDatabusChainService chainService;

    private AgentExecutionRecordToolSupport support;

    @BeforeEach
    void setUp() {
        support = new AgentExecutionRecordToolSupport(recordAssembler, executionService, chainService);
    }

    @Test
    void searchRejectsUnknownStatusAndSource() {
        IllegalArgumentException status = assertThrows(IllegalArgumentException.class,
            () -> support.doExecutionRecordSearch(1L, null, "DONE", null, null, null, null));
        assertTrue(status.getMessage().contains("status"));
        assertTrue(status.getMessage().contains("FAILED"));

        IllegalArgumentException source = assertThrows(IllegalArgumentException.class,
            () -> support.doExecutionRecordSearch(1L, null, null, "WEBHOOK", null, null, null));
        assertTrue(source.getMessage().contains("triggerSource"));
        verify(executionService, never()).queryPageList(any(), any());
    }

    @Test
    void searchRejectsHoursOutOfRange() {
        assertThrows(IllegalArgumentException.class,
            () -> support.doExecutionRecordSearch(null, null, null, null, 0, null, null));
        assertThrows(IllegalArgumentException.class,
            () -> support.doExecutionRecordSearch(null, null, null, null, 721, null, null));
        verify(executionService, never()).queryPageList(any(), any());
    }

    @Test
    void searchClampsPageSizeAndDefaultsPageNum() {
        when(executionService.queryPageList(any(), any())).thenReturn(PageResult.build(List.of(), 0L));

        Map<String, Object> payload =
            support.doExecutionRecordSearch(null, null, "FAILED", null, null, null, 500);

        assertEquals(20, payload.get("pageSize"));
        assertEquals(1, payload.get("pageNum"));
        ArgumentCaptor<PageQuery> captor = ArgumentCaptor.forClass(PageQuery.class);
        verify(executionService).queryPageList(any(), captor.capture());
        assertEquals(20, captor.getValue().getPageSize());
        assertEquals(1, captor.getValue().getPageNum());
    }

    @Test
    void searchSetsBothTimeWindowEnds() {
        when(executionService.queryPageList(any(), any())).thenReturn(PageResult.build(List.of(), 0L));

        Map<String, Object> payload =
            support.doExecutionRecordSearch(null, null, null, null, 24, null, null);

        // 现有列表查询的时间条件是「起止都非空才生效」，只给一端等于不过滤
        ArgumentCaptor<DatabusExecutionBo> captor = ArgumentCaptor.forClass(DatabusExecutionBo.class);
        verify(executionService).queryPageList(captor.capture(), any());
        assertNotNull(captor.getValue().getBeginTime());
        assertNotNull(captor.getValue().getEndTime());
        assertEquals(24, payload.get("windowHours"));
    }

    @Test
    void searchResolvesChainCodeToId() {
        when(chainService.findIdByCode("sync")).thenReturn(1L);
        when(executionService.queryPageList(any(), any())).thenReturn(PageResult.build(List.of(), 0L));

        support.doExecutionRecordSearch(null, "sync", null, null, null, null, null);

        ArgumentCaptor<DatabusExecutionBo> captor = ArgumentCaptor.forClass(DatabusExecutionBo.class);
        verify(executionService).queryPageList(captor.capture(), any());
        assertEquals(1L, captor.getValue().getChainId());
    }

    @Test
    void searchRejectsUnknownChainCode() {
        when(chainService.findIdByCode("sync")).thenReturn(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
            () -> support.doExecutionRecordSearch(null, "sync", null, null, null, null, null));

        assertTrue(ex.getMessage().contains("不存在"));
        verify(executionService, never()).queryPageList(any(), any());
    }

    @Test
    void searchMasksErrorTextAndHidesPayloadFields() {
        DatabusExecutionVo vo = new DatabusExecutionVo();
        vo.setId(9L);
        vo.setChainId(1L);
        vo.setChainCode("sync");
        vo.setStatus("FAILED");
        vo.setTriggerSource("API");
        vo.setStartTime(LocalDateTime.of(2026, 12, 20, 10, 0, 0));
        vo.setDuration(1200L);
        vo.setErrorMsg("连接失败 jdbc:mysql://root:mlhg2004@localhost:3306/ry-vue");
        when(executionService.queryPageList(any(), any())).thenReturn(PageResult.build(List.of(vo), 1L));

        Map<String, Object> payload =
            support.doExecutionRecordSearch(1L, null, "FAILED", null, null, null, null);

        Map<String, Object> item = firstItem(payload);
        assertEquals(9L, item.get("executionId"));
        assertEquals(1L, item.get("chainId"));
        assertEquals("2026-12-20 10:00:00", item.get("startTime"));
        assertFalse(item.containsKey("requestData"));
        assertFalse(item.containsKey("responseData"));
        assertFalse(String.valueOf(item.get("errorMsg")).contains("mlhg2004"));
    }

    @Test
    void searchEmptyResultCarriesCaliberHint() {
        when(executionService.queryPageList(any(), any())).thenReturn(PageResult.build(List.of(), 0L));

        Map<String, Object> payload =
            support.doExecutionRecordSearch(null, null, null, null, null, null, null);

        assertEquals(false, payload.get("hasMore"));
        assertTrue(String.valueOf(payload.get("message")).contains("OFF"));
        assertTrue(String.valueOf(payload.get("message")).contains("30 天"));
    }

    @Test
    void summaryCarriesChainId() {
        ExecutionRecordView view = new ExecutionRecordView();
        view.setExecutionId(5L);
        view.setChainId(7L);
        view.setChainCode("sync");
        view.setStatus("FAILED");
        view.setNodes(List.of());
        view.setFiles(List.of());
        when(recordAssembler.load(5L)).thenReturn(view);

        Map<String, Object> payload = support.doExecutionRecordRead(5L, null);

        assertEquals(7L, payload.get("chainId"));
        assertEquals(5L, payload.get("executionId"));
    }

    private static Map<String, Object> firstItem(Map<String, Object> payload) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) payload.get("items");
        assertEquals(1, items.size());
        return items.get(0);
    }
}
