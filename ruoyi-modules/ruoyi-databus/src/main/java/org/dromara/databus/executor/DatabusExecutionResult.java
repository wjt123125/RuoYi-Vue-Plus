package org.dromara.databus.executor;

import lombok.Data;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 数据总线链路执行结果。
 * <p>
 * 对 LiteFlow {@code LiteflowResponse} 的二次封装，补充数据总线自身的 executionId、
 * 上下文快照与节点级执行步骤，供执行记录持久化与前端瀑布图展示使用。
 *
 * @author databus
 */
@Data
public class DatabusExecutionResult {

    /** 执行记录业务 id（DatabusExecutor 生成）。 */
    private String executionId;

    /**
     * 执行记录总账主键（databus_execution.id，雪花 id）。
     * <p>
     * 来自追踪牌 {@code ExecutionTrace.recordId}：正式执行（BASIC/FULL 档）afterFlow
     * 钩子同步落库后必有值，前端据此直接打开新记录详情；OFF 档与试运行不挂牌、不写历史记录，
     * 此两种路径为 null。
     */
    private Long recordId;

    /** 链路编码。 */
    private String chainId;

    /** 执行是否成功。 */
    private boolean success;

    /** 失败时的错误信息。 */
    private String message;

    /** 节点执行步骤列表（按执行顺序）。 */
    private List<NodeStep> steps = new ArrayList<>();

    /** 执行结束后上下文的 JSON 快照。 */
    private String contextJson;

    /** 执行开始时间。 */
    private Date startTime;

    /** 执行结束时间。 */
    private Date endTime;

    /** 总耗时（毫秒）。 */
    private long costTime;

    /**
     * 单个节点的执行步骤信息。
     */
    @Data
    public static class NodeStep {

        /** 链路内节点标识。 */
        private String nodeId;

        /** 节点名称（如配置了 tag 则附带）。 */
        private String nodeName;

        /** 节点 tag。 */
        private String tag;

        /**
         * 节点标题（用户在画布上填写的业务名，未填为 null；
         * null 时前端按组件类型与 cfg 推断默认标题，后端不计算默认值）。
         */
        private String title;

        /** 执行是否成功。 */
        private boolean success;

        /** 失败时的错误信息。 */
        private String errorMessage;

        /**
         * 人话执行结果（组件自报，如「新建 BO 2 个」；未报为 null，前端兜底「完成」）。
         */
        private String summary;

        /**
         * 该步数据空间 {@code $.nodes.<tag>} 子树的当场 JSON 快照（点击行在抽屉中展示全量明细）。
         */
        private String detailJson;

        /**
         * 嵌套深度：主链步骤＝0，子链步骤按层级递增（前端执行明细表的缩进依据）。
         * 未采集到时为 null，前端按 0 处理。
         */
        private Integer depth;

        /**
         * 该步所属链的 chainId（子链步骤标明归属；主链步骤即执行链本身）。
         */
        private String ownerChain;

        /** 节点耗时（毫秒）。 */
        private Long timeSpent;

        /** 节点开始时间。 */
        private Date startTime;

        /** 节点结束时间。 */
        private Date endTime;
    }
}
