package org.dromara.databus.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.web.core.BaseController;
import org.dromara.databus.domain.vo.AgentConversationTimelineVo;
import org.dromara.databus.domain.vo.AgentRecordConversationVo;
import org.dromara.databus.service.IDatabusRecordConversationService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 执行记录会话接口：把一条执行记录打开成一段可对话的会话。
 * <p>
 * 与 AI 对话控制器分开注册：打开会话、读取问答时间线不依赖 AI 对话开关；
 * 对话本身仍走 {@code /databus/agent/chat}。
 *
 * @author databus
 */
@Validated
@RequiredArgsConstructor
@RestController
@RequestMapping("/databus/execution/conversation")
public class DatabusRecordConversationController extends BaseController {

    private final IDatabusRecordConversationService recordConversationService;

    /**
     * 打开执行记录会话（幂等，重复打开聚焦同一段会话）。
     *
     * @param executionId 执行记录 id
     * @return 会话 id 与绑定信息
     */
    @SaCheckPermission("databus:execution:query")
    @PostMapping("/{executionId}")
    public R<AgentRecordConversationVo> open(@PathVariable Long executionId) {
        return R.ok(recordConversationService.open(executionId));
    }

    /**
     * 获取记录会话时间线（用户提问 + AI 回答）。
     *
     * @param conversationId 会话 id
     * @return 统一时间线
     */
    @SaCheckPermission("databus:execution:query")
    @GetMapping("/{conversationId}/timeline")
    public R<AgentConversationTimelineVo> timeline(@PathVariable String conversationId) {
        return R.ok(recordConversationService.timeline(conversationId));
    }

    /**
     * 按执行结果生成开场建议问题（AI 未配置或生成失败时返回空列表）。
     *
     * @param conversationId 会话 id
     * @return 建议问题列表
     */
    @SaCheckPermission("databus:execution:query")
    @GetMapping("/{conversationId}/suggestions")
    public R<List<String>> suggestions(@PathVariable String conversationId) {
        return R.ok(recordConversationService.suggestions(conversationId));
    }

}