package org.dromara.databus.agent.support;

import org.dromara.databus.agent.run.AgentRunContext;
import com.aizuda.snail.ai.agent.common.context.AgentChatContextHolder;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.databus.agent.AgentGuardRejectedException.GuardReason;
import org.dromara.databus.config.properties.DatabusAgentProperties;
import org.dromara.databus.domain.DatabusAgentMessage;
import org.dromara.databus.domain.DatabusAgentRun;
import org.dromara.databus.domain.bo.AgentCardReplyBo;
import org.dromara.databus.enums.AgentRunStatusEnum;
import org.dromara.databus.mapper.DatabusAgentMessageMapper;
import org.dromara.databus.mapper.DatabusAgentRunMapper;
import org.dromara.databus.agent.AgentGuardRejectedException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.dromara.databus.constant.AgentConstants.ACTION_CONFIRM;
import static org.dromara.databus.constant.AgentConstants.EVENT_CARD_REPLY;

/**
 * 工具身份守卫（方案 §十五 守卫 ②–⑤）。
 * <p>
 * 身份不靠模型自报：只取 SnailAI 透传的 conversationId，反查 databus_agent_run
 * 拿到 userId / permissions 快照。任何一处对不上都拒绝，绝不退化成放行。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentGuard {

    /**
     * 同一会话同时只允许一条 RUNNING：多于一条就无法确定调用身份
     */
    private static final int SINGLE_RUNNING = 1;

    private final DatabusAgentRunMapper runMapper;
    private final DatabusAgentMessageMapper messageMapper;
    private final DatabusAgentProperties agentProperties;

    /**
     * 本次 run 最近一次卡片回执是否为「确认」。
     * <p>
     * 确认卡由后端规则预填，用户点选后回执随下一条用户消息落库（{@code event_code=card_reply}）。
     * 只认最近一次回执：先点取消再点确认才算数，先确认后取消按取消处理。
     * 模型自报的 {@code userConfirmed=true} 必须能在这里对上，否则按未确认处理。
     *
     * @param runId run 句柄
     * @return true = 最近一次回执 action=confirm
     */
    public boolean hasCardConfirm(String runId) {
        if (!StringUtils.hasText(runId)) {
            return false;
        }
        List<DatabusAgentMessage> replies = messageMapper.selectList(Wrappers.<DatabusAgentMessage>lambdaQuery()
            .eq(DatabusAgentMessage::getRunId, runId)
            .eq(DatabusAgentMessage::getEventCode, EVENT_CARD_REPLY)
            .orderByDesc(DatabusAgentMessage::getSeq));
        for (DatabusAgentMessage reply : replies) {
            try {
                AgentCardReplyBo cardReply = JsonUtils.parseObject(reply.getContent(), AgentCardReplyBo.class);
                if (cardReply != null) {
                    // 新回执只写 actions；旧数据只有 action，两种都认
                    if (cardReply.getActions() != null && cardReply.getActions().contains(ACTION_CONFIRM)) {
                        return true;
                    }
                    return ACTION_CONFIRM.equals(cardReply.getAction());
                }
            } catch (Exception e) {
                log.warn("卡片回执解析失败 runId={}", runId, e);
            }
        }
        return false;
    }

    /**
     * 执行守卫校验并返回身份快照。
     *
     * @param permission 所需权限点，空表示不校验权限
     * @return 身份快照
     * @throws AgentGuardRejectedException 任一守卫不通过
     */
    public AgentRunContext check(String permission) {
        // ② 上下文存在：取 SnailAI 透传的 conversationId
        String conversationId = AgentChatContextHolder.getContext().getConversationId();
        if (!StringUtils.hasText(conversationId)) {
            throw new AgentGuardRejectedException(null, GuardReason.TASK_CONTEXT_UNAVAILABLE, "缺少会话上下文（conversationId 为空），已拒绝执行");
        }

        // ② 反查 run：必须且只能有一条进行中任务
        List<DatabusAgentRun> running = runMapper.selectList(Wrappers.<DatabusAgentRun>lambdaQuery()
            .eq(DatabusAgentRun::getConversationId, conversationId)
            .eq(DatabusAgentRun::getStatus, AgentRunStatusEnum.RUNNING.getCode())
            .orderByDesc(DatabusAgentRun::getCreateTime));
        if (running.isEmpty()) {
            throw new AgentGuardRejectedException(null, GuardReason.TASK_CONTEXT_UNAVAILABLE, "会话 " + conversationId + " 没有进行中的任务，已拒绝执行");
        }
        if (running.size() > SINGLE_RUNNING) {
            throw new AgentGuardRejectedException(null, GuardReason.TASK_CONTEXT_UNAVAILABLE, "会话 " + conversationId + " 存在多个进行中的任务，无法确定调用身份，已拒绝执行");
        }

        DatabusAgentRun run = running.get(0);

        // ⑤ 归属时效：过期任务就地置 EXPIRED
        if (run.getExpireTime() != null && run.getExpireTime().isBefore(LocalDateTime.now())) {
            stopExpired(run.getRunId());
            throw new AgentGuardRejectedException(run.getRunId(), GuardReason.TASK_EXPIRED, "任务已过期，已拒绝执行");
        }
        if (run.getUserId() == null) {
            throw new AgentGuardRejectedException(run.getRunId(), GuardReason.TASK_CONTEXT_UNAVAILABLE, "任务缺少发起人快照，已拒绝执行");
        }

        // ③ 权限点校验：用发起时的快照，不看当前登录态
        List<String> permissions;
        try {
            permissions = JsonUtils.parseArray(run.getPermissions(), String.class);
        } catch (Exception e) {
            throw new AgentGuardRejectedException(run.getRunId(), GuardReason.TASK_CONTEXT_UNAVAILABLE, "任务权限快照损坏，已拒绝执行");
        }
        AgentRunContext context = new AgentRunContext(
            run.getRunId(),
            conversationId,
            run.getUserId(),
            permissions,
            run.getRound() == null ? 0 : run.getRound());
        if (!context.hasPermission(permission)) {
            throw new AgentGuardRejectedException(run.getRunId(), GuardReason.MISSING_PERMISSION_POINT, "当前用户缺少权限点 " + permission + "，已拒绝执行");
        }
        return context;
    }

    /**
     * 进入下一轮：round 原子自增并回读。
     * <p>
     * round 落在 run 上而不是链路上：链路草稿是用户资产，不该被 AI 的运行状态污染。
     * 自增后超过 {@code databus.agent.max-rounds} 即抛业务异常，由工具统一执行壳转成错误 JSON，
     * 本次写操作不落库；此时 round 停在 max-rounds + 1，不存在回退。
     *
     * @param runId run 句柄
     * @return 自增后的轮次（1 起）
     * @throws ServiceException 本轮超过配置的轮数上限
     */
    public int nextRound(String runId) {
        runMapper.update(null, Wrappers.<DatabusAgentRun>lambdaUpdate()
            .eq(DatabusAgentRun::getRunId, runId)
            .setSql("round = round + 1"));
        DatabusAgentRun run = runMapper.selectOne(Wrappers.<DatabusAgentRun>lambdaQuery()
            .eq(DatabusAgentRun::getRunId, runId)
            .select(DatabusAgentRun::getRound));
        int round = run == null || run.getRound() == null ? 1 : run.getRound();
        int maxRounds = agentProperties.getMaxRounds();
        if (round > maxRounds) {
            throw new ServiceException("本次对话已用完 " + maxRounds + " 轮纠错，请先确认现有结果或新开会话");
        }
        return round;
    }

    /**
     * 同步 run.before_payload（最新一份动手前快照；多轮历史见 databus_agent_snapshot）。
     *
     * @param runId   run 句柄
     * @param payload 链路快照 JSON
     */
    public void updateBeforePayload(String runId, String payload) {
        runMapper.update(null, Wrappers.<DatabusAgentRun>lambdaUpdate()
            .eq(DatabusAgentRun::getRunId, runId)
            .set(DatabusAgentRun::getBeforePayload, payload));
    }

    /**
     * 惰性过期：仅当仍为 RUNNING 时改为 EXPIRED，避免覆盖并发收尾状态。
     *
     * @param runId run 句柄
     */
    private void stopExpired(String runId) {
        int rows = runMapper.update(null, Wrappers.<DatabusAgentRun>lambdaUpdate()
            .eq(DatabusAgentRun::getRunId, runId)
            .eq(DatabusAgentRun::getStatus, AgentRunStatusEnum.RUNNING.getCode())
            .set(DatabusAgentRun::getStatus, AgentRunStatusEnum.EXPIRED.getCode()));
        log.info("[databus-agent] 工具调用发现任务过期 runId={} affected={}", runId, rows);
    }

}
