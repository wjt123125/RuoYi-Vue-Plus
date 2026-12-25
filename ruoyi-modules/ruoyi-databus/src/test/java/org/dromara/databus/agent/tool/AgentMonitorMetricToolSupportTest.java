package org.dromara.databus.agent.tool;

import org.dromara.databus.domain.vo.ChainFailureRankVo;
import org.dromara.databus.domain.vo.ChainHealthVo;
import org.dromara.databus.domain.vo.ErrorHotRankVo;
import org.dromara.databus.domain.vo.MonitorErrorStreamVo;
import org.dromara.databus.domain.vo.MonitorOverviewVo;
import org.dromara.databus.domain.vo.MonitorRankingVo;
import org.dromara.databus.domain.vo.MonitorTrendPointVo;
import org.dromara.databus.domain.vo.NodeSlowRankVo;
import org.dromara.databus.service.IDatabusMetricService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 监控指标工具单测：section 与窗口校验、条数上限、趋势裁剪、错误文本脱敏、链路健康按编码取行。
 * <p>
 * 断言重点是「输出体积被裁住」和「错误原文（含错误指纹）不出工具」。
 */
@Tag("dev")
@ExtendWith(MockitoExtension.class)
class AgentMonitorMetricToolSupportTest {

    @Mock
    private IDatabusMetricService metricService;

    private AgentMonitorMetricToolSupport support;

    @BeforeEach
    void setUp() {
        support = new AgentMonitorMetricToolSupport(metricService);
    }

    @Test
    void rejectsBlankAndUnknownSection() {
        IllegalArgumentException blank = assertThrows(IllegalArgumentException.class,
            () -> support.doMonitorMetricRead(" ", null, null, null));
        assertTrue(blank.getMessage().contains("section"));

        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
            () -> support.doMonitorMetricRead("dashboard", null, null, null));
        assertTrue(unknown.getMessage().contains("chainHealth"));
    }

    @Test
    void rejectsHoursOutOfRange() {
        assertThrows(IllegalArgumentException.class,
            () -> support.doMonitorMetricRead("overview", 0, null, null));
        assertThrows(IllegalArgumentException.class,
            () -> support.doMonitorMetricRead("overview", 721, null, null));
    }

    @Test
    void overviewReturnsCurrentAndPreviousWindow() {
        MonitorOverviewVo vo = new MonitorOverviewVo();
        vo.setBegin(LocalDateTime.of(2026, 12, 24, 0, 0, 0));
        vo.setEnd(LocalDateTime.of(2026, 12, 25, 0, 0, 0));
        vo.setTotalCount(10);
        vo.setFailedCount(2);
        vo.setPrevTotalCount(8);
        when(metricService.overview(24)).thenReturn(vo);

        Map<String, Object> payload = support.doMonitorMetricRead("overview", null, null, null);

        assertEquals("overview", payload.get("section"));
        assertEquals(24, payload.get("hours"));
        assertEquals("2026-12-24 00:00:00", payload.get("begin"));
        assertEquals(10, map(payload, "current").get("totalCount"));
        assertEquals(8, map(payload, "previous").get("totalCount"));
        assertTrue(String.valueOf(payload.get("caliber")).contains("整点聚合"));
    }

    @Test
    void trendKeepsOnlyLatestPoints() {
        List<MonitorTrendPointVo> points = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            MonitorTrendPointVo point = new MonitorTrendPointVo();
            point.setStatHour(LocalDateTime.of(2026, 12, 20, 0, 0, 0).plusHours(i));
            point.setTotalCount(i);
            points.add(point);
        }
        when(metricService.trend(72)).thenReturn(points);

        Map<String, Object> payload = support.doMonitorMetricRead("trend", 72, null, null);

        assertEquals(60, payload.get("pointTotal"));
        assertEquals(48, payload.get("shownPoints"));
        assertEquals(true, payload.get("truncated"));
        List<Map<String, Object>> items = items(payload);
        assertEquals("2026-12-20 12:00:00", items.get(0).get("statHour"));
        assertEquals(12, items.get(0).get("totalCount"));
    }

    @Test
    void rankingClampsTopNAndMasksErrorText() {
        ErrorHotRankVo hot = new ErrorHotRankVo();
        hot.setChainCode("sync");
        hot.setErrorFingerprint("读取失败 {\"password\":\"mlhg2004\"}");
        hot.setErrorSample("jdbc:mysql://root:mlhg2004@localhost:3306/ry-vue 连接被拒");
        hot.setHappenCount(3);
        NodeSlowRankVo slow = new NodeSlowRankVo();
        slow.setChainCode("sync");
        slow.setTag("db_query");
        slow.setNodeType("DB_QUERY");
        slow.setAvgDuration(4200L);
        ChainFailureRankVo failure = new ChainFailureRankVo();
        failure.setChainCode("sync");
        failure.setFailedCount(3);
        MonitorRankingVo vo = new MonitorRankingVo();
        vo.setChainFailures(List.of(failure));
        vo.setSlowNodes(List.of(slow));
        vo.setHotErrors(List.of(hot));
        when(metricService.ranking(24, 20)).thenReturn(vo);

        Map<String, Object> payload = support.doMonitorMetricRead("ranking", null, 999, null);

        assertEquals(20, payload.get("topN"));
        verify(metricService).ranking(24, 20);
        List<Map<String, Object>> hotErrors = listOf(payload, "hotErrors");
        assertFalse(String.valueOf(hotErrors.get(0).get("errorSample")).contains("mlhg2004"));
        assertFalse(String.valueOf(hotErrors.get(0).get("errorFingerprint")).contains("mlhg2004"));
        assertEquals("db_query", listOf(payload, "slowNodes").get(0).get("tag"));
        assertTrue(String.valueOf(payload.get("slowNodeCaliber")).contains("ownerChain"));
    }

    @Test
    void errorStreamDefaultsToServiceLimitAndMasks() {
        MonitorErrorStreamVo row = new MonitorErrorStreamVo();
        row.setId(31L);
        row.setChainCode("sync");
        row.setStatus("FAILED");
        row.setStartTime(LocalDateTime.of(2026, 12, 25, 9, 30, 0));
        row.setDuration(800L);
        row.setErrorMsg("{\"token\":\"abc123\"} 调用失败");
        when(metricService.errorStream(20)).thenReturn(List.of(row));

        Map<String, Object> payload = support.doMonitorMetricRead("errorStream", null, null, null);

        verify(metricService).errorStream(20);
        List<Map<String, Object>> items = items(payload);
        assertEquals(31L, items.get(0).get("executionId"));
        assertEquals("2026-12-25 09:30:00", items.get(0).get("startTime"));
        assertFalse(String.valueOf(items.get(0).get("errorMsg")).contains("abc123"));
    }

    @Test
    void chainHealthPicksSingleChainByCode() {
        when(metricService.chainHealth(24)).thenReturn(List.of(health("sync"), health("etl")));

        Map<String, Object> payload = support.doMonitorMetricRead("chainHealth", null, null, "etl");

        assertEquals(2, payload.get("chainTotal"));
        // 精确取一行时不回 topN，免得模型以为结果被裁过
        assertFalse(payload.containsKey("topN"));
        List<Map<String, Object>> items = items(payload);
        assertEquals(1, items.size());
        assertEquals("etl", items.get(0).get("chainCode"));
    }

    @Test
    void chainHealthExplainsMissingChain() {
        when(metricService.chainHealth(24)).thenReturn(List.of(health("sync")));

        Map<String, Object> payload = support.doMonitorMetricRead("chainHealth", null, null, "unknown");

        assertTrue(items(payload).isEmpty());
        assertTrue(String.valueOf(payload.get("message")).contains("unknown"));
        assertTrue(String.valueOf(payload.get("message")).contains("databus_execution_record_search"));
    }

    private static ChainHealthVo health(String chainCode) {
        ChainHealthVo vo = new ChainHealthVo();
        vo.setChainCode(chainCode);
        vo.setTotalCount(5);
        vo.setFailedCount(1);
        return vo;
    }

    private static List<Map<String, Object>> items(Map<String, Object> payload) {
        return listOf(payload, "items");
    }

    private static List<Map<String, Object>> listOf(Map<String, Object> payload, String key) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) payload.get(key);
        return list;
    }

    private static Map<String, Object> map(Map<String, Object> payload, String key) {
        @SuppressWarnings("unchecked")
        Map<String, Object> value = (Map<String, Object>) payload.get(key);
        return value;
    }
}
