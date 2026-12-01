package org.dromara.databus.agent.run;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.databus.agent.attachment.DatabusAgentAttachmentResolver;
import org.dromara.databus.domain.DatabusAgentMessage;
import org.dromara.databus.domain.DatabusAgentRun;
import org.dromara.databus.domain.DatabusChain;
import org.dromara.databus.mapper.DatabusAgentMessageMapper;
import org.dromara.databus.mapper.DatabusAgentRunMapper;
import org.dromara.databus.mapper.DatabusChainMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.dromara.databus.constant.AgentConstants.CONVERSATION_HISTORY_LIMIT;
import static org.dromara.databus.constant.AgentConstants.EVENT_CHAIN_CANVAS_UPDATED;
import static org.dromara.databus.constant.AgentConstants.EVENT_CHAIN_DRAFT_SAVED;
import static org.dromara.databus.constant.AgentConstants.EVENT_COMPONENT_DRAFT_SAVED;

/**
 * 会话级索引拼装：把「本轮之前这个会话出现过什么」压成两段常驻 content 的索引。
 * <p>
 * 只读、无状态，输入当前 run，输出三样东西：前序附件 id（供正文去重）、
 * 附件清单块、产物索引块。真正的正文和卡片明细不在这里，由模型按需调工具取回。
 * <p>
 * 为什么要索引：短期记忆是固定条数窗口，附件正文与卡片明细既贵又会被滑出窗口；
 * 只留 id / 名称 / 最近动作，既让模型「认得出」，又不挤占窗口。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class AgentSessionIndexAssembler {

    /**
     * 单个索引块的条数上限，防止索引本身反过来挤占上下文。
     */
    private static final int ATTACHMENT_LIMIT = 20;
    private static final int ARTIFACT_LIMIT = 10;

    /**
     * 产物索引的整体字数上限；单行超长时仍保留第一条，不静默清空。
     */
    private static final int ARTIFACT_CHARS_LIMIT = 800;

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private final DatabusAgentRunMapper runMapper;
    private final DatabusAgentMessageMapper messageMapper;
    private final DatabusChainMapper chainMapper;
    private final DatabusAgentAttachmentResolver attachmentResolver;

    /**
     * 拼装当前会话的索引信息。
     *
     * @param run 当前 run
     * @return 索引；会话为空或没有前序轮次时返回空索引
     */
    public SessionIndex assemble(DatabusAgentRun run) {
        List<DatabusAgentRun> previous = previousRuns(run);
        if (previous.isEmpty()) {
            return SessionIndex.EMPTY;
        }
        return new SessionIndex(
            collectAttachmentIds(previous),
            buildAttachmentBlock(run, previous),
            buildArtifactBlock(previous));
    }

    /**
     * 本会话前序轮次（按时间倒序）。
     * <p>
     * 回看范围沿用历史回放窗口 {@code CONVERSATION_HISTORY_LIMIT}：两者是同一业务含义
     * （本会话最近多少个 run），更早的轮次本来也不在短期记忆里，索引再宽也取不回。
     *
     * @param run 当前 run
     * @return 前序 run 列表
     */
    private List<DatabusAgentRun> previousRuns(DatabusAgentRun run) {
        if (!StringUtils.hasText(run.getConversationId())) {
            return List.of();
        }
        // 必须同时 select 主键：只选 attachments 时，历史 run 的该列为 NULL 会构成「全 NULL 行」，
        // MyBatis 默认 returnInstanceForEmptyRow=false，会把它映射成 null 元素而不是空对象。
        return runMapper.selectList(Wrappers.<DatabusAgentRun>lambdaQuery()
            .select(DatabusAgentRun::getId, DatabusAgentRun::getRunId,
                DatabusAgentRun::getAttachments, DatabusAgentRun::getCreateTime)
            .eq(DatabusAgentRun::getUserId, run.getUserId())
            .eq(DatabusAgentRun::getConversationId, run.getConversationId())
            .ne(DatabusAgentRun::getRunId, run.getRunId())
            .orderByDesc(DatabusAgentRun::getCreateTime)
            .last("limit " + CONVERSATION_HISTORY_LIMIT));
    }

    /**
     * 前序轮次出现过的全部附件 id。
     * <p>
     * 用于避免同一份文档在多轮里被反复注入正文——开启短期记忆后，重复正文会被当作
     * 用户原话回放，几轮就挤爆窗口。
     *
     * @param previous 前序 run
     * @return 附件 id 集合
     */
    private Set<Long> collectAttachmentIds(List<DatabusAgentRun> previous) {
        Set<Long> ids = new LinkedHashSet<>();
        for (DatabusAgentRun item : previous) {
            if (item == null) {
                continue;
            }
            ids.addAll(attachmentResolver.attachmentIds(item.getAttachments()));
        }
        return ids;
    }

    /**
     * 附件清单块：前序轮次引用过的文件 id + 名称，排除本轮已附着件。
     * <p>
     * 历史窗口滑出后，附件正文和 attachmentId 会一起消失；清单常驻 content 后，
     * 模型仍能通过 {@code databus_attachment_read} 重新取回。
     *
     * @param run      当前 run
     * @param previous 前序 run
     * @return 清单块；没有前序附件时返回 null
     */
    private String buildAttachmentBlock(DatabusAgentRun run, List<DatabusAgentRun> previous) {
        Set<Long> current = new LinkedHashSet<>(attachmentResolver.attachmentIds(run.getAttachments()));
        Map<Long, String> names = new LinkedHashMap<>();
        for (DatabusAgentRun item : previous) {
            if (item == null) {
                continue;
            }
            for (Map.Entry<Long, String> entry : attachmentResolver.attachmentNames(item.getAttachments()).entrySet()) {
                if (!current.contains(entry.getKey())) {
                    names.putIfAbsent(entry.getKey(), entry.getValue());
                }
            }
            if (names.size() >= ATTACHMENT_LIMIT) {
                break;
            }
        }
        if (names.isEmpty()) {
            return null;
        }
        StringBuilder text = new StringBuilder("【本会话附件清单】前序轮次引用过的文件（正文不在此重复）：");
        int count = 0;
        for (Map.Entry<Long, String> entry : names.entrySet()) {
            if (count++ >= ATTACHMENT_LIMIT) {
                text.append("\n- （其余 ").append(names.size() - ATTACHMENT_LIMIT).append(" 个已省略）");
                break;
            }
            text.append("\n- attachmentId=").append(entry.getKey()).append(" ").append(entry.getValue());
        }
        text.append("\n需要正文时调用 databus_attachment_read(attachmentId, query)，不要凭印象编造内容。");
        return text.toString();
    }

    /**
     * 产物索引块：本会话改动过的链路画布与组件草稿，只留 id / 名称 / 最近动作。
     * <p>
     * 卡片明细存在消息表与快照表里，从不进 prompt；没有索引时模型只记得「大概改过什么」。
     * 索引常驻后，追问「刚才那张图」有落点，细节再让模型用工具重新读取。
     *
     * @param previous 前序 run
     * @return 索引块；没有产物时返回 null
     */
    private String buildArtifactBlock(List<DatabusAgentRun> previous) {
        List<String> runIds = previous.stream()
            .filter(Objects::nonNull)
            .map(DatabusAgentRun::getRunId)
            .filter(StringUtils::hasText)
            .toList();
        if (runIds.isEmpty()) {
            return null;
        }
        List<DatabusAgentMessage> messages = messageMapper.selectList(Wrappers.<DatabusAgentMessage>lambdaQuery()
            .in(DatabusAgentMessage::getRunId, runIds)
            .in(DatabusAgentMessage::getEventCode, EVENT_CHAIN_CANVAS_UPDATED,
                EVENT_CHAIN_DRAFT_SAVED, EVENT_COMPONENT_DRAFT_SAVED)
            .orderByDesc(DatabusAgentMessage::getCreateTime)
            .orderByDesc(DatabusAgentMessage::getId)
            .last("limit 200"));
        if (messages.isEmpty()) {
            return null;
        }
        // 同一目标只保留最近一次：链路按 chainId、组件草稿按编码
        Map<String, Artifact> latest = new LinkedHashMap<>();
        for (DatabusAgentMessage message : messages) {
            if (EVENT_COMPONENT_DRAFT_SAVED.equals(message.getEventCode())) {
                if (!StringUtils.hasText(message.getContent())) {
                    continue;
                }
                String code = truncate(message.getContent().trim(), 60);
                latest.putIfAbsent("component:" + code,
                    new Artifact(null, code, "已保存", message.getCreateTime()));
                continue;
            }
            if (message.getChainId() == null) {
                continue;
            }
            String action = EVENT_CHAIN_CANVAS_UPDATED.equals(message.getEventCode()) ? "画布已更新" : "已保存草稿";
            latest.putIfAbsent("chain:" + message.getChainId(),
                new Artifact(message.getChainId(), null, action, message.getCreateTime()));
        }
        if (latest.isEmpty()) {
            return null;
        }
        Map<Long, DatabusChain> chains = resolveChains(latest.values());
        StringBuilder text = new StringBuilder("【本会话产物索引】本会话产出或改动过的卡片（只列索引，不含明细）：");
        int count = 0;
        for (Artifact artifact : latest.values()) {
            if (count >= ARTIFACT_LIMIT) {
                text.append("\n- （其余 ").append(latest.size() - count).append(" 项已省略）");
                break;
            }
            // 组件草稿没有 chainId；不能拿 null 去查 Map.of()，不可变集合会因 null key 抛 NPE
            DatabusChain chain = artifact.chainId() == null ? null : chains.get(artifact.chainId());
            StringBuilder line = new StringBuilder("\n- ").append(describe(artifact, chain));
            if (artifact.time() != null) {
                line.append("（").append(TIME_FORMATTER.format(artifact.time())).append("）");
            }
            if (count > 0 && text.length() + line.length() > ARTIFACT_CHARS_LIMIT) {
                break;
            }
            text.append(line);
            count++;
        }
        if (count == 0) {
            return null;
        }
        text.append("\n需要节点或参数细节时用 databus_chain_get(chainId) / databus_component_get(code) 重新读取，")
            .append("不要凭记忆复述。");
        return text.toString();
    }

    /**
     * 单条产物索引的文案（链路带名称与编码，组件草稿带编码）。
     *
     * @param artifact 产物
     * @param chain    链路（组件草稿或已删链路为 null）
     * @return 一行索引
     */
    private static String describe(Artifact artifact, DatabusChain chain) {
        if (artifact.chainId() == null) {
            return "组件草稿「" + artifact.code() + "」：" + artifact.action();
        }
        StringBuilder line = new StringBuilder("链路");
        if (chain != null && StringUtils.hasText(chain.getChainName())) {
            line.append("「").append(truncate(chain.getChainName(), 30)).append("」");
        }
        line.append(" id=").append(artifact.chainId());
        if (chain != null && StringUtils.hasText(chain.getChainCode())) {
            line.append(" code=").append(chain.getChainCode());
        }
        return line.append("：").append(artifact.action()).toString();
    }

    /**
     * 批量取链路名称（索引里要显示给人看的名字）。
     *
     * @param artifacts 产物
     * @return 链路 id → 链路
     */
    private Map<Long, DatabusChain> resolveChains(Iterable<Artifact> artifacts) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Artifact artifact : artifacts) {
            if (artifact.chainId() != null) {
                ids.add(artifact.chainId());
            }
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<DatabusChain> rows = chainMapper.selectBatchIds(ids);
        Map<Long, DatabusChain> chains = new HashMap<>(rows.size());
        for (DatabusChain row : rows) {
            chains.put(row.getId(), row);
        }
        return chains;
    }

    /**
     * 字符串截断（加省略号，不静默丢内容）。
     *
     * @param value 原值
     * @param limit 最大保留长度
     * @return 截断结果
     */
    private static String truncate(String value, int limit) {
        if (value == null) {
            return "";
        }
        return value.length() > limit ? value.substring(0, limit) + "…" : value;
    }

    /**
     * 会话索引：给 {@link AgentRunReplayAssembler#buildChatContent} 的三样输入。
     *
     * @param previousAttachmentIds 前序轮次出现过的附件 id（用于正文去重）
     * @param attachmentBlock       附件清单块，无内容时为 null
     * @param artifactBlock         产物索引块，无内容时为 null
     */
    public record SessionIndex(Set<Long> previousAttachmentIds,
                               String attachmentBlock,
                               String artifactBlock) {

        public static final SessionIndex EMPTY = new SessionIndex(Set.of(), null, null);

        public SessionIndex {
            previousAttachmentIds = previousAttachmentIds == null ? Set.of() : Set.copyOf(previousAttachmentIds);
        }
    }

    /**
     * 索引里的一条产物。
     *
     * @param chainId 链路 id（组件草稿为 null）
     * @param code    组件草稿编码（链路为 null）
     * @param action  最近动作
     * @param time    动作时间
     */
    private record Artifact(Long chainId, String code, String action, LocalDateTime time) {
    }
}