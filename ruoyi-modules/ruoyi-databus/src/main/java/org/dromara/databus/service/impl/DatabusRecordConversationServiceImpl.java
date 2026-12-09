package org.dromara.databus.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.databus.agent.run.AgentTitleFollowUpGenerator;
import org.dromara.databus.agent.support.AgentConversationMetaSupport;
import org.dromara.databus.agent.support.AgentIdentityResolver;
import org.dromara.databus.agent.support.ExecutionRecordViewAssembler;
import org.dromara.databus.agent.support.SensitiveMasker;
import org.dromara.databus.domain.DatabusAgentConversationMeta;
import org.dromara.databus.domain.DatabusAgentRun;
import org.dromara.databus.domain.DatabusChain;
import org.dromara.databus.domain.bo.AgentContextItemBo;
import org.dromara.databus.domain.bo.DatabusAgentAttachmentMediaBo;
import org.dromara.databus.domain.vo.AgentConversationTimelineVo;
import org.dromara.databus.domain.vo.AgentFileDescriptorVo;
import org.dromara.databus.domain.vo.AgentRecordConversationVo;
import org.dromara.databus.domain.vo.AgentTimelineMessageVo;
import org.dromara.databus.domain.vo.ExecutionRecordView;
import org.dromara.databus.enums.AgentRunStatusEnum;
import org.dromara.databus.enums.ConversationBindTypeEnum;
import org.dromara.databus.mapper.DatabusAgentRunMapper;
import org.dromara.databus.mapper.DatabusChainMapper;
import org.dromara.databus.service.IDatabusRecordConversationService;
import org.dromara.system.api.model.LoginUser;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 记录会话服务实现。
 *
 * @author databus
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DatabusRecordConversationServiceImpl implements IDatabusRecordConversationService {

    /**
     * 时间线单次返回上限，超出给出截断提示
     */
    private static final int MAX_TIMELINE_MESSAGES = 200;

    /**
     * 建议问题的上下文上限：再长也只会被生成器截断，这里先收住，别整份数据树塞进提示词
     */
    private static final int MAX_SUGGESTION_CONTEXT_CHARS = 800;

    /**
     * 标题时间格式（同一条链路多次执行靠时间区分）
     */
    private static final DateTimeFormatter TITLE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ExecutionRecordViewAssembler recordAssembler;
    private final DatabusChainMapper chainMapper;
    private final DatabusAgentRunMapper runMapper;
    private final AgentConversationMetaSupport conversationSupport;
    private final AgentIdentityResolver identityResolver;
    private final ObjectProvider<AgentTitleFollowUpGenerator> followUpGenerator;

    /**
     * 开场建议缓存：一次执行记录的结果不会变，进程内缓存即可，避免每次打开都调一遍模型
     */
    private final Map<String, List<String>> suggestionCache = new ConcurrentHashMap<>();

    @Override
    public AgentRecordConversationVo open(Long executionId) {
        if (executionId == null) {
            throw new ServiceException("执行记录 id 不能为空");
        }
        // 会话标题只用到执行级字段，不查节点与文件
        ExecutionRecordView record = recordAssembler.loadMeta(executionId);
        if (record == null) {
            throw new ServiceException("执行记录不存在或已被清理");
        }
        Long userId = LoginHelper.getUserId();
        String title = buildTitle(record);
        DatabusAgentConversationMeta meta = conversationSupport.ensureRecordConversation(
            userId, ConversationBindTypeEnum.EXECUTION_RECORD.getCode(), String.valueOf(executionId), title);
        // 旧版本的自动标题是「编码 · 时间」：仅刷新这类自动值，用户改过的名字不动
        if (isLegacyAutoTitle(meta.getTitle(), record) && !title.equals(meta.getTitle())) {
            conversationSupport.renameConversation(meta.getConversationId(), title);
            meta.setTitle(title);
        }

        AgentRecordConversationVo vo = new AgentRecordConversationVo();
        vo.setConversationId(meta.getConversationId());
        vo.setTitle(StringUtils.hasText(meta.getTitle()) ? meta.getTitle() : title);
        vo.setBindType(meta.getBindType());
        vo.setBindId(meta.getBindId());
        vo.setExecutionId(executionId);
        return vo;
    }

    @Override
    public AgentConversationTimelineVo timeline(String conversationId) {
        DatabusAgentConversationMeta meta = requireRecordMeta(conversationId);
        Long userId = meta.getUserId();

        AgentConversationTimelineVo vo = new AgentConversationTimelineVo();
        vo.setConversationId(conversationId);
        vo.setConversationType("RECORD");
        vo.setBindType(meta.getBindType());
        vo.setBindId(meta.getBindId());
        vo.setTitle(meta.getTitle());
        vo.setTruncated(false);
        Long executionId = parseLong(meta.getBindId());
        // 记录已被保留期清理时只置标记，历史问答仍由 run 补齐
        vo.setRecordMissing(executionId == null || recordAssembler.loadMeta(executionId) == null);

        List<AgentTimelineMessageVo> messages = new ArrayList<>();
        boolean running = appendRunMessages(conversationId, userId, messages);
        vo.setRunning(running);

        // 按时间排序：提问与回答来自不同 run，各自记录写入时间
        messages.sort(Comparator.comparing(AgentTimelineMessageVo::getCreateTime,
            Comparator.nullsLast(Comparator.naturalOrder())));
        if (messages.size() > MAX_TIMELINE_MESSAGES) {
            vo.setTruncated(true);
            messages = new ArrayList<>(messages.subList(0, MAX_TIMELINE_MESSAGES));
        }
        vo.setMessages(messages);
        return vo;
    }

    @Override
    public List<String> suggestions(String conversationId) {
        DatabusAgentConversationMeta meta = requireRecordMeta(conversationId);
        List<String> cached = suggestionCache.get(conversationId);
        if (cached != null) {
            return cached;
        }
        Long executionId = parseLong(meta.getBindId());
        ExecutionRecordView record = executionId == null ? null : recordAssembler.loadMeta(executionId);
        if (record == null) {
            // 记录已清理：没有可分析的上下文，缓存空结果
            suggestionCache.put(conversationId, List.of());
            return List.of();
        }
        AgentTitleFollowUpGenerator generator = followUpGenerator.getIfAvailable();
        LoginUser loginUser = LoginHelper.getLoginUser();
        String openId = loginUser == null ? null
            : identityResolver.resolveOpenId(loginUser.getUserId(), loginUser.getNickname());
        if (generator == null || !StringUtils.hasText(openId)) {
            // AI 未配置：不缓存，配置补齐后下次打开还能生成
            return List.of();
        }
        List<String> result;
        try {
            result = generator.suggestFollowUps(
                suggestionQuestion(record), suggestionReport(record), openId);
        } catch (Exception e) {
            log.warn("记录会话建议问题生成失败, conversationId={}", conversationId, e);
            return List.of();
        }
        if (result == null || result.isEmpty()) {
            return List.of();
        }
        List<String> immutable = List.copyOf(result);
        suggestionCache.put(conversationId, immutable);
        return immutable;
    }

    /**
     * 校验会话归属与绑定类型，返回 meta（时间线与建议共用）。
     */
    private DatabusAgentConversationMeta requireRecordMeta(String conversationId) {
        Long userId = LoginHelper.getUserId();
        if (userId == null) {
            throw new ServiceException("当前登录用户为空");
        }
        DatabusAgentConversationMeta meta = conversationSupport.findMetaByConversationId(conversationId);
        if (meta == null) {
            throw new ServiceException("会话不存在");
        }
        if (!userId.equals(meta.getUserId())) {
            throw new ServiceException("无权访问该会话");
        }
        if (!ConversationBindTypeEnum.EXECUTION_RECORD.getCode().equals(meta.getBindType())) {
            throw new ServiceException("该会话不是记录会话");
        }
        return meta;
    }

    /**
     * 建议问题的「用户问题」：一句话说清哪条链路、什么状态。
     */
    private String suggestionQuestion(ExecutionRecordView record) {
        StringBuilder sb = new StringBuilder("执行记录：").append(buildTitle(record));
        if (StringUtils.hasText(record.getStatus())) {
            sb.append("，状态：").append(record.getStatus());
        }
        LocalDateTime start = firstNonNull(record.getStartTime(), record.getCreateTime());
        if (start != null) {
            sb.append("，开始时间：").append(start);
        }
        return sb.toString();
    }

    /**
     * 建议问题的「助手回答」：入参 / 出参 / 错误摘要，脱敏后限长。
     */
    private String suggestionReport(ExecutionRecordView record) {
        StringBuilder sb = new StringBuilder();
        if (StringUtils.hasText(record.getInput())) {
            sb.append("【入参】").append(record.getInput()).append('\n');
        }
        if (StringUtils.hasText(record.getOutput())) {
            sb.append("【出参】").append(record.getOutput()).append('\n');
        }
        if (StringUtils.hasText(record.getErrorMsg())) {
            sb.append("【错误】").append(record.getErrorMsg());
        }
        return SensitiveMasker.maskAndTruncate(sb.toString(), MAX_SUGGESTION_CONTEXT_CHARS);
    }

    /**
     * 装配用户提问与 AI 回答；返回是否有运行中的 run。
     */
    private boolean appendRunMessages(String conversationId, Long userId, List<AgentTimelineMessageVo> messages) {
        List<DatabusAgentRun> runs = runMapper.selectList(Wrappers.<DatabusAgentRun>lambdaQuery()
            .eq(DatabusAgentRun::getUserId, userId)
            .eq(DatabusAgentRun::getConversationId, conversationId)
            .ne(DatabusAgentRun::getStatus, AgentRunStatusEnum.SUPERSEDED.getCode())
            .orderByAsc(DatabusAgentRun::getCreateTime));
        boolean running = false;
        for (DatabusAgentRun run : runs) {
            if (AgentRunStatusEnum.RUNNING.getCode().equals(run.getStatus())) {
                running = true;
            }
            AgentTimelineMessageVo human = new AgentTimelineMessageVo();
            human.setId("run:" + run.getRunId());
            human.setRole("HUMAN");
            human.setSourceType("RUN");
            human.setSourceId(run.getRunId());
            human.setTitle("我");
            human.setContent(SensitiveMasker.mask(run.getIntent()));
            human.setFiles(attachmentFiles(run.getAttachments()));
            human.setCollapsed(false);
            human.setStatus(run.getStatus());
            human.setRunId(run.getRunId());
            human.setCreateTime(run.getCreateTime());
            messages.add(human);

            if (StringUtils.hasText(run.getReport())) {
                AgentTimelineMessageVo ai = new AgentTimelineMessageVo();
                ai.setId("run:" + run.getRunId() + ":ai");
                ai.setRole("AI");
                ai.setSourceType("RUN");
                ai.setSourceId(run.getRunId());
                ai.setTitle("AI");
                ai.setContent(SensitiveMasker.mask(run.getReport()));
                ai.setCollapsed(false);
                ai.setStatus(run.getStatus());
                ai.setRunId(run.getRunId());
                ai.setCreateTime(firstNonNull(run.getUpdateTime(), run.getCreateTime()));
                messages.add(ai);
            }
        }
        return running;
    }

    /**
     * 从 run.attachments JSON 里提取会话附件（只取带 attachmentId 的文件类附件）。
     */
    private List<AgentFileDescriptorVo> attachmentFiles(String attachmentsJson) {
        if (!StringUtils.hasText(attachmentsJson)) {
            return null;
        }
        List<AgentContextItemBo> items;
        try {
            items = JsonUtils.parseArray(attachmentsJson, AgentContextItemBo.class);
        } catch (Exception e) {
            log.warn("[databus-agent] 解析会话附件失败，忽略: {}", e.getMessage());
            return null;
        }
        if (items == null || items.isEmpty()) {
            return null;
        }
        List<AgentFileDescriptorVo> files = new ArrayList<>();
        for (AgentContextItemBo item : items) {
            DatabusAgentAttachmentMediaBo media = item.getMedia();
            if (media == null || media.getAttachmentId() == null) {
                continue;
            }
            AgentFileDescriptorVo file = new AgentFileDescriptorVo();
            file.setFileKey("att:" + media.getAttachmentId());
            file.setAttachmentId(media.getAttachmentId());
            file.setFileName(StringUtils.hasText(item.getTitle()) ? item.getTitle() : "附件 " + media.getAttachmentId());
            file.setMimeType(media.getMimeType());
            file.setFileSize(media.getSize());
            files.add(file);
        }
        return files.isEmpty() ? null : files;
    }

    /**
     * 会话标题用「链路名称 · 执行时间」：用户认的是链路，同一条链路多次执行靠时间区分。
     */
    private String buildTitle(ExecutionRecordView record) {
        String chain = null;
        if (record.getChainId() != null) {
            DatabusChain chainRow = chainMapper.selectById(record.getChainId());
            if (chainRow != null && StringUtils.hasText(chainRow.getChainName())) {
                chain = chainRow.getChainName().trim();
            }
        }
        if (!StringUtils.hasText(chain)) {
            chain = StringUtils.hasText(record.getChainCode())
                ? record.getChainCode() : "执行记录 #" + record.getExecutionId();
        }
        LocalDateTime time = firstNonNull(record.getStartTime(), record.getCreateTime());
        return time == null ? chain : chain + " · " + TITLE_TIME_FORMAT.format(time);
    }

    /**
     * 旧版自动标题形如「编码 · 2026-01-01 12:00」，只在能确认是自动生成时改名，用户改过的标题不动。
     */
    private boolean isLegacyAutoTitle(String title, ExecutionRecordView record) {
        if (!StringUtils.hasText(title)) {
            return false;
        }
        if (StringUtils.hasText(record.getChainCode())) {
            return title.startsWith(record.getChainCode() + " · ");
        }
        return title.startsWith("执行记录 #" + record.getExecutionId());
    }

    private static Long parseLong(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDateTime firstNonNull(LocalDateTime first, LocalDateTime second) {
        return first != null ? first : second;
    }

}