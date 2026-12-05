package org.dromara.databus.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.databus.domain.DatabusMetricAiHourly;
import org.dromara.databus.domain.vo.AiMetricTrendPointVo;
import org.dromara.databus.domain.vo.AiModelMetricRankVo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * AI 调用指标小时聚合表 Mapper 接口。
 * <p>
 * 小时桶以 {@code databus_ai_call.create_time} 定界；表内只存「模型 × 链路」事实行
 * （试运行无链路归入 chain_code=''），模型级排行/趋势/概览由查询时按 model 上卷，
 * 不再预存合计行——避免与无链路行共用 chain_code='' 撞唯一键。
 *
 * @author databus
 */
public interface DatabusMetricAiHourlyMapper extends BaseMapperPlus<DatabusMetricAiHourly, DatabusMetricAiHourly> {

    /**
     * 按 (model, chain_code) 聚合某一小时桶内的 AI 调用指标。
     * 返回行的 bucketHour / id 由 Service 补齐后再落库；无链路（试运行）的 NULL 归入 ''。
     *
     * @param hourStart 小时桶起点（含）
     * @param hourEnd   小时桶终点（不含）
     * @return 模型 × 链路聚合行
     */
    @Select("""
        select model as model,
               coalesce(chain_code, '') as chain_code,
               count(*) as calls,
               sum(case when status = 'SUCCESS' then 1 else 0 end) as success_count,
               sum(case when status = 'INVALID' then 1 else 0 end) as invalid_count,
               sum(case when status = 'ERROR' then 1 else 0 end) as error_count,
               coalesce(sum(prompt_tokens), 0) as prompt_tokens,
               coalesce(sum(completion_tokens), 0) as completion_tokens,
               coalesce(sum(total_tokens), 0) as total_tokens,
               round(avg(latency_ms)) as avg_latency_ms
        from databus_ai_call
        where create_time >= #{hourStart} and create_time < #{hourEnd}
        group by model, coalesce(chain_code, '')
        """)
    List<DatabusMetricAiHourly> aggregateByHour(@Param("hourStart") LocalDateTime hourStart,
                                                @Param("hourEnd") LocalDateTime hourEnd);

    /**
     * 窗口内各模型的调用量排行（按 model 跨链路上卷）。
     *
     * @param begin 窗口起点（含）
     * @param end   窗口终点（不含）
     * @param limit 条数上限
     * @return 模型排行行（按调用次数倒序）
     */
    @Select("""
        select model as model,
               sum(calls) as calls,
               sum(success_count) as success_count,
               sum(invalid_count) as invalid_count,
               sum(error_count) as error_count,
               sum(prompt_tokens) as prompt_tokens,
               sum(completion_tokens) as completion_tokens,
               sum(total_tokens) as total_tokens,
               round(sum(avg_latency_ms * calls) / nullif(sum(calls), 0)) as avg_latency_ms,
               round(sum(success_count) * 100 / nullif(sum(calls), 0), 2) as success_rate
        from databus_metric_ai_hourly
        where bucket_hour >= #{begin} and bucket_hour < #{end}
        group by model
        order by calls desc
        limit #{limit}
        """)
    List<AiModelMetricRankVo> selectModelRank(@Param("begin") LocalDateTime begin,
                                              @Param("end") LocalDateTime end,
                                              @Param("limit") int limit);

    /**
     * 窗口内按小时汇总的 AI 调用趋势（跨模型合计）。
     *
     * @param begin 窗口起点（含）
     * @param end   窗口终点（不含）
     * @return 升序趋势点
     */
    @Select("""
        select bucket_hour as bucket_hour,
               sum(calls) as calls,
               sum(success_count) as success_count,
               sum(invalid_count) as invalid_count,
               sum(error_count) as error_count,
               sum(prompt_tokens) as prompt_tokens,
               sum(completion_tokens) as completion_tokens,
               sum(total_tokens) as total_tokens,
               round(sum(avg_latency_ms * calls) / nullif(sum(calls), 0)) as avg_latency_ms,
               round(sum(success_count) * 100 / nullif(sum(calls), 0), 2) as success_rate
        from databus_metric_ai_hourly
        where bucket_hour >= #{begin} and bucket_hour < #{end}
        group by bucket_hour
        order by bucket_hour asc
        """)
    List<AiMetricTrendPointVo> selectTrend(@Param("begin") LocalDateTime begin,
                                           @Param("end") LocalDateTime end);

    /**
     * 窗口内有调用的模型数。
     *
     * @param begin 窗口起点（含）
     * @param end   窗口终点（不含）
     * @return 模型数
     */
    @Select("""
        select count(distinct model)
        from databus_metric_ai_hourly
        where bucket_hour >= #{begin} and bucket_hour < #{end}
        """)
    Long countDistinctModels(@Param("begin") LocalDateTime begin, @Param("end") LocalDateTime end);

}