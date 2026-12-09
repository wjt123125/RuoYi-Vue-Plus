package org.dromara.databus.service;

import org.dromara.databus.domain.vo.AgentConversationTimelineVo;
import org.dromara.databus.domain.vo.AgentRecordConversationVo;

import java.util.List;

/**
 * 记录会话服务：把一条执行记录包装成一段可对话的会话。
 * <p>
 * 记录会话以 databus_agent_conversation_meta 的绑定行为准，不要求已有 AI 运行记录；
 * 执行事实在记录详情界面呈现，会话时间线只装人 / AI 问答。
 *
 * @author databus
 */
public interface IDatabusRecordConversationService {

    /**
     * 打开一条执行记录的会话（幂等：同一用户同一记录只产生一段会话，软删后重开恢复原会话）。
     *
     * @param executionId 执行记录 id
     * @return 会话 id 与绑定信息
     */
    AgentRecordConversationVo open(Long executionId);

    /**
     * 获取会话时间线：用户提问 + AI 回答，单次最多 200 条。
     *
     * @param conversationId 会话 id
     * @return 会话时间线
     */
    AgentConversationTimelineVo timeline(String conversationId);

    /**
     * 按执行结果生成开场建议问题（首次调用生成并缓存；AI 未配置或生成失败返回空列表）。
     *
     * @param conversationId 会话 id
     * @return 建议问题列表
     */
    List<String> suggestions(String conversationId);

}