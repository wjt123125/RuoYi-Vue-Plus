package org.dromara.databus.agent.tool;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.databus.agent.support.SensitiveMasker;
import org.dromara.databus.domain.vo.ChainFailureRankVo;
import org.dromara.databus.domain.vo.ChainHealthVo;
import org.dromara.databus.domain.vo.ErrorHotRankVo;
import org.dromara.databus.domain.vo.MonitorErrorStreamVo;
import org.dromara.databus.domain.vo.MonitorOverviewVo;
import org.dromara.databus.domain.vo.MonitorRankingVo;
import org.dromara.databus.domain.vo.MonitorTrendPointVo;
import org.dromara.databus.domain.vo.NodeSlowRankVo;
import org.dromara.databus.service.IDatabusMetricService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.dromara.databus.agent.support.AgentToolText.formatTime;
import static org.dromara.databus.constant.AgentConstants.MAX_ERROR_TEXT;
import static org.dromara.databus.constant.CommonConstants.METRIC_DEFAULT_HOURS;
import static org.dromara.databus.constant.CommonConstants.METRIC_DEFAULT_STREAM_LIMIT;
import static org.dromara.databus.constant.CommonConstants.METRIC_DEFAULT_TOP_N;
import static org.dromara.databus.constant.CommonConstants.METRIC_MAX_HOURS;

/**
 * 读取监控指标工具的业务实现（只读）。
 * <p>
 * 五个 section 全部复用监控大盘同一套聚合服务 {@link IDatabusMetricService}，不新增查询、不改 SQL；
 * 这里只做三件事：按 section 分发、把输出裁到模型够用的体积（条数与趋势点数上限比服务上限更紧，
 * 目的是控上下文）、把错误文本脱敏（服务返回的是原始 error_msg / 错误指纹，指纹取的是错误首行，
 * 同样可能带敏感串）。
 * <p>
 * 权限由工具执行壳按 {@code databus:monitor:query} 校验。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class AgentMonitorMetricToolSupport {

    /**
     * 排行 / 链路健康的条数上限：比服务上限（{@code METRIC_MAX_TOP_N}）更紧，控上下文体积。
     */
    private static final int MAX_TOP_N = 20;

    /**
     * 错误流条数上限：同样比服务上限（{@code METRIC_MAX_STREAM_LIMIT}）更紧。
     */
    private static final int MAX_STREAM_LIMIT = 20;

    /**
     * 趋势最多回传的小时点数：窗口可以开到 720 小时，但逐点回传会把上下文吃满，只给最近 48 点。
     */
    private static final int MAX_TREND_POINTS = 48;

    private static final List<String> SECTIONS = List.of("overview", "trend", "ranking", "errorStream", "chainHealth");

    /**
     * 指标口径说明：随每次结果回给模型，避免它把「窗口内没数据」当成「没执行」。
     */
    private static final String CALIBER = "指标宽表按整点聚合，最近一个未结束的小时还没入库；"
        + "窗口内查不到数据不代表没有执行，可用 errorStream（读实时总账）或 databus_execution_record_search 交叉确认。";

    /**
     * 慢节点归属说明：节点指标按「被执行的链路 + 节点 tag + 组件类型」聚合，子链步骤会算到主链编码下。
     */
    private static final String SLOW_NODE_CALIBER = "节点指标按「被执行的链路编码 + 节点 tag + 组件类型」聚合，"
        + "子链里的步骤会算到主链编码下；要确认某个慢节点属于哪条子链，用 databus_execution_record_read "
        + "看该节点的 ownerChain 与 depth。节点级指标只有日志档 FULL 的链路才有。";

    private final IDatabusMetricService metricService;

    /**
     * 按 section 读取监控指标。
     *
     * @param section   指标段：overview / trend / ranking / errorStream / chainHealth
     * @param hours     窗口小时数，默认 24、最大 720
     * @param topN      排行与链路健康的条数，默认 10、工具层上限 20
     * @param chainCode 链路编码，仅 chainHealth 用（在全量健康行里精确取该链路一行）
     * @return 工具结果
     */
    public Map<String, Object> doMonitorMetricRead(String section, Integer hours, Integer topN, String chainCode) {
        String target = section == null ? "" : section.trim();
        int windowHours = hours == null ? METRIC_DEFAULT_HOURS : hours;
        if (windowHours < 1 || windowHours > METRIC_MAX_HOURS) {
            throw new IllegalArgumentException("hours 只能在 1-" + METRIC_MAX_HOURS + " 之间");
        }
        int limit = topN == null ? METRIC_DEFAULT_TOP_N : Math.max(1, Math.min(topN, MAX_TOP_N));

        return switch (target) {
            case "overview" -> overview(windowHours);
            case "trend" -> trend(windowHours);
            case "ranking" -> ranking(windowHours, limit);
            case "errorStream" -> errorStream(topN);
            case "chainHealth" -> chainHealth(windowHours, limit, chainCode);
            // 空值与非法值都在这一处拒：section 是唯一的分发开关，不再另做一遍白名单校验
            default -> throw new IllegalArgumentException("section 只能是 " + String.join(" / ", SECTIONS)
                + "，收到：" + (target.isEmpty() ? "(空)" : target));
        };
    }

    /**
     * 大盘概览：当前窗口与上一等长窗口的核心指标，环比由模型自己算。
     */
    private Map<String, Object> overview(int windowHours) {
        MonitorOverviewVo vo = metricService.overview(windowHours);
        Map<String, Object> current = new LinkedHashMap<>();
        current.put("totalCount", vo.getTotalCount());
        current.put("successCount", vo.getSuccessCount());
        current.put("failedCount", vo.getFailedCount());
        current.put("successRate", vo.getSuccessRate());
        current.put("avgDuration", vo.getAvgDuration());
        current.put("p95Duration", vo.getP95Duration());
        current.put("p99Duration", vo.getP99Duration());
        current.put("activeChainCount", vo.getActiveChainCount());
        current.put("firingAlertCount", vo.getFiringAlertCount());

        Map<String, Object> previous = new LinkedHashMap<>();
        previous.put("totalCount", vo.getPrevTotalCount());
        previous.put("successCount", vo.getPrevSuccessCount());
        previous.put("failedCount", vo.getPrevFailedCount());
        previous.put("successRate", vo.getPrevSuccessRate());
        previous.put("avgDuration", vo.getPrevAvgDuration());
        previous.put("p95Duration", vo.getPrevP95Duration());
        previous.put("p99Duration", vo.getPrevP99Duration());
        previous.put("activeChainCount", vo.getPrevActiveChainCount());

        Map<String, Object> payload = base("overview", windowHours);
        payload.put("begin", formatTime(vo.getBegin()));
        payload.put("end", formatTime(vo.getEnd()));
        payload.put("current", current);
        payload.put("previous", previous);
        return payload;
    }

    /**
     * 小时趋势：只回最近 {@value #MAX_TREND_POINTS} 个点，被裁时标注 truncated。
     */
    private Map<String, Object> trend(int windowHours) {
        List<MonitorTrendPointVo> points = metricService.trend(windowHours);
        boolean truncated = points.size() > MAX_TREND_POINTS;
        List<MonitorTrendPointVo> shown =
            truncated ? points.subList(points.size() - MAX_TREND_POINTS, points.size()) : points;

        List<Map<String, Object>> items = new ArrayList<>();
        for (MonitorTrendPointVo point : shown) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("statHour", formatTime(point.getStatHour()));
            item.put("totalCount", point.getTotalCount());
            item.put("successCount", point.getSuccessCount());
            item.put("failedCount", point.getFailedCount());
            item.put("avgDuration", point.getAvgDuration());
            item.put("p95Duration", point.getP95Duration());
            item.put("maxDuration", point.getMaxDuration());
            item.put("chainCount", point.getChainCount());
            items.add(item);
        }

        Map<String, Object> payload = base("trend", windowHours);
        payload.put("pointTotal", points.size());
        payload.put("shownPoints", items.size());
        payload.put("truncated", truncated);
        payload.put("items", items);
        return payload;
    }

    /**
     * 三张排行榜：链路失败 / 节点耗时 / 错误热点。错误文本（含错误指纹）一律脱敏后回传。
     */
    private Map<String, Object> ranking(int windowHours, int limit) {
        MonitorRankingVo vo = metricService.ranking(windowHours, limit);

        List<Map<String, Object>> chainFailures = new ArrayList<>();
        for (ChainFailureRankVo row : vo.getChainFailures()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("chainCode", row.getChainCode());
            item.put("totalCount", row.getTotalCount());
            item.put("successCount", row.getSuccessCount());
            item.put("failedCount", row.getFailedCount());
            item.put("successRate", row.getSuccessRate());
            item.put("avgDuration", row.getAvgDuration());
            chainFailures.add(item);
        }

        List<Map<String, Object>> slowNodes = new ArrayList<>();
        for (NodeSlowRankVo row : vo.getSlowNodes()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("chainCode", row.getChainCode());
            item.put("tag", row.getTag());
            item.put("nodeType", row.getNodeType());
            item.put("totalCount", row.getTotalCount());
            item.put("failedCount", row.getFailedCount());
            item.put("avgDuration", row.getAvgDuration());
            item.put("maxDuration", row.getMaxDuration());
            slowNodes.add(item);
        }

        List<Map<String, Object>> hotErrors = new ArrayList<>();
        for (ErrorHotRankVo row : vo.getHotErrors()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("chainCode", row.getChainCode());
            item.put("errorFingerprint", mask(row.getErrorFingerprint()));
            item.put("errorSample", mask(row.getErrorSample()));
            item.put("happenCount", row.getHappenCount());
            hotErrors.add(item);
        }

        Map<String, Object> payload = base("ranking", windowHours);
        payload.put("topN", limit);
        payload.put("chainFailures", chainFailures);
        payload.put("slowNodes", slowNodes);
        payload.put("hotErrors", hotErrors);
        payload.put("slowNodeCaliber", SLOW_NODE_CALIBER);
        return payload;
    }

    /**
     * 实时错误流：读原始总账（不等整点聚合），错误文本脱敏后回传。
     *
     * @param topN 模型传入的条数，为空按服务默认
     */
    private Map<String, Object> errorStream(Integer topN) {
        int limit = topN == null ? METRIC_DEFAULT_STREAM_LIMIT : Math.max(1, Math.min(topN, MAX_STREAM_LIMIT));
        List<MonitorErrorStreamVo> rows = metricService.errorStream(limit);

        List<Map<String, Object>> items = new ArrayList<>();
        for (MonitorErrorStreamVo row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("executionId", row.getId());
            item.put("chainCode", row.getChainCode());
            item.put("status", row.getStatus());
            item.put("startTime", formatTime(row.getStartTime()));
            item.put("duration", row.getDuration());
            item.put("errorMsg", mask(row.getErrorMsg()));
            items.add(item);
        }

        Map<String, Object> payload = base("errorStream", null);
        payload.put("limit", limit);
        payload.put("total", items.size());
        payload.put("items", items);
        payload.put("message", "错误流读实时总账，不受整点聚合延迟影响；每行 executionId 可直接喂给 "
            + "databus_execution_record_read 看节点级明细。");
        return payload;
    }

    /**
     * 链路健康：窗口内每个有执行的链路一行；传 chainCode 时只取该链路一行。
     */
    private Map<String, Object> chainHealth(int windowHours, int limit, String chainCode) {
        List<ChainHealthVo> rows = metricService.chainHealth(windowHours);
        String code = StringUtils.isBlank(chainCode) ? null : chainCode.trim();

        List<ChainHealthVo> picked;
        if (code == null) {
            picked = rows.size() > limit ? rows.subList(0, limit) : rows;
        } else {
            picked = rows.stream().filter(row -> code.equals(row.getChainCode())).toList();
        }

        List<Map<String, Object>> items = new ArrayList<>();
        for (ChainHealthVo row : picked) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("chainCode", row.getChainCode());
            item.put("totalCount", row.getTotalCount());
            item.put("successCount", row.getSuccessCount());
            item.put("failedCount", row.getFailedCount());
            item.put("successRate", row.getSuccessRate());
            item.put("avgDuration", row.getAvgDuration());
            item.put("p95Duration", row.getP95Duration());
            items.add(item);
        }

        Map<String, Object> payload = base("chainHealth", windowHours);
        payload.put("chainCode", code);
        payload.put("chainTotal", rows.size());
        // 传了 chainCode 就是精确取一行，topN 在这条路径上不起作用，不回给模型免得它以为被裁过
        if (code == null) {
            payload.put("topN", limit);
        }
        payload.put("items", items);
        if (items.isEmpty()) {
            payload.put("message", code == null
                ? "窗口内没有链路执行记录。"
                : "窗口内链路 " + code + " 没有执行记录（也可能编码写错）；放宽 hours 再试，或先用 "
                    + "databus_execution_record_search 按 chainCode 查记录。");
        }
        return payload;
    }

    /**
     * 每段结果共用的抬头：section、窗口与口径说明。
     */
    private static Map<String, Object> base(String section, Integer windowHours) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("section", section);
        payload.put("hours", windowHours);
        payload.put("caliber", CALIBER);
        return payload;
    }

    /**
     * 错误文本脱敏 + 截断：服务返回的是原始 error_msg 与错误指纹（取错误首行），都可能带敏感串。
     */
    private static String mask(String text) {
        return SensitiveMasker.maskAndTruncate(text, MAX_ERROR_TEXT);
    }
}
