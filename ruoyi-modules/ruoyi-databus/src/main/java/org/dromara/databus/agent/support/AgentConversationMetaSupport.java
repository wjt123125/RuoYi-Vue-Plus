package org.dromara.databus.agent.support;

import org.dromara.databus.agent.AgentApprovalService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.databus.domain.DatabusAgentConversationMeta;
import org.dromara.databus.domain.DatabusAgentRun;
import org.dromara.databus.domain.vo.AgentApprovalModeVo;
import org.dromara.databus.mapper.DatabusAgentConversationMetaMapper;
import org.dromara.databus.mapper.DatabusAgentRunMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.UUID;

/**
 * 会话元数据：databus_agent_conversation_meta 的读写、会话归属校验与软删判定。
 * <p>
 * 只管会话级覆盖项（标题 / 置顶 / 软删 / 审批模式），不碰 run 状态机与 SSE。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class AgentConversationMetaSupport {

    private final DatabusAgentConversationMetaMapper metaMapper;
    private final DatabusAgentRunMapper runMapper;
    private final AgentApprovalService approvalService;

    /**
     * 重命名会话：写 / 覆盖 meta 的自定义标题。
     *
     * @param conversationId 会话 id
     * @param title          新标题
     */
    public void renameConversation(String conversationId, String title) {
        Long userId = requireOwnedConversation(conversationId);
        DatabusAgentConversationMeta meta = loadOrInitMeta(conversationId, userId);
        meta.setTitle(title.trim());
        saveMeta(meta);
    }

    /**
     * 置顶 / 取消置顶会话。
     *
     * @param conversationId 会话 id
     * @param pinned         true 置顶，false 取消
     */
    public void pinConversation(String conversationId, boolean pinned) {
        Long userId = requireOwnedConversation(conversationId);
        DatabusAgentConversationMeta meta = loadOrInitMeta(conversationId, userId);
        meta.setPinned(pinned ? "1" : "0");
        saveMeta(meta);
    }

    /**
     * 删除会话：只软删 meta 行，run / step / message 历史保留。
     *
     * @param conversationId 会话 id
     */
    public void deleteConversation(String conversationId) {
        Long userId = requireOwnedConversation(conversationId);
        DatabusAgentConversationMeta meta = loadOrInitMeta(conversationId, userId);
        meta.setDelFlag("1");
        saveMeta(meta);
    }

    /**
     * 撤销删除会话：把 meta 行的 del_flag 复位，历史原样回来。
     *
     * @param conversationId 会话 id
     */
    public void restoreConversation(String conversationId) {
        Long userId = requireOwnedConversation(conversationId);
        // 撤销删除只复位软删标记：run / step / message 一直没动，复位后列表自然回来
        DatabusAgentConversationMeta meta = loadOrInitMeta(conversationId, userId);
        meta.setDelFlag("0");
        saveMeta(meta);
    }

    /**
     * 读取会话级操作审批模式（无记录按 MANUAL，FULL 在部署未开放时归一为 MANUAL）。
     *
     * @param conversationId 会话 id
     * @return 生效模式与部署开关
     */
    public AgentApprovalModeVo getApprovalMode(String conversationId) {
        AgentApprovalModeVo vo = new AgentApprovalModeVo();
        vo.setMode(approvalService.getMode(conversationId, LoginHelper.getUserId()).getCode());
        vo.setAllowFullAccess(approvalService.isAllowFullAccess());
        return vo;
    }

    /**
     * 保存会话级操作审批模式。
     *
     * @param conversationId 会话 id
     * @param mode           模式编码 MANUAL/AUTO/FULL/CUSTOM
     */
    public void saveApprovalMode(String conversationId, String mode) {
        approvalService.saveMode(conversationId, LoginHelper.getUserId(), mode);
    }

    /**
     * 确保存在一段属于该用户、绑定某业务对象的会话（执行记录会话化入口）。
     * <p>
     * 幂等：已有绑定行直接复用；软删过的行复位软删标记并保留历史问答，不新建。
     * 并发下靠 uk_conv_meta_bind 唯一键兜底，撞键后重新读取已落库的一行。
     *
     * @param userId   归属用户
     * @param bindType 绑定类型（见 ConversationBindTypeEnum）
     * @param bindId   绑定对象 id
     * @param title    默认标题，仅在已有标题为空时补写
     * @return 会话覆盖信息行
     */
    public DatabusAgentConversationMeta ensureRecordConversation(Long userId, String bindType, String bindId,
                                                                 String title) {
        if (userId == null) {
            throw new ServiceException("当前登录用户为空");
        }
        if (!StringUtils.hasText(bindType) || !StringUtils.hasText(bindId)) {
            throw new ServiceException("会话绑定信息为空");
        }
        DatabusAgentConversationMeta meta = selectByBind(userId, bindType, bindId);
        if (meta != null) {
            // 软删后重开：恢复原会话，历史问答照常回放
            if ("1".equals(meta.getDelFlag())) {
                meta.setDelFlag("0");
            }
            // 已有标题（用户改过或首次生成过）不覆盖
            if (!StringUtils.hasText(meta.getTitle()) && StringUtils.hasText(title)) {
                meta.setTitle(title);
            }
            saveMeta(meta);
            return meta;
        }
        meta = new DatabusAgentConversationMeta();
        meta.setConversationId(UUID.randomUUID().toString());
        meta.setUserId(userId);
        meta.setBindType(bindType);
        meta.setBindId(bindId);
        meta.setTitle(title);
        meta.setPinned("0");
        meta.setDelFlag("0");
        try {
            metaMapper.insert(meta);
            return meta;
        } catch (DuplicateKeyException e) {
            // 并发首次打开：另一请求已插入，重新读取即可
            DatabusAgentConversationMeta existing = selectByBind(userId, bindType, bindId);
            if (existing == null) {
                throw e;
            }
            return existing;
        }
    }

    /**
     * 按会话 id 读取 meta 行（不过滤软删）。
     *
     * @param conversationId 会话 id
     * @return meta 行，不存在返回 null
     */
    public DatabusAgentConversationMeta findMetaByConversationId(String conversationId) {
        if (!StringUtils.hasText(conversationId)) {
            return null;
        }
        return metaMapper.selectOne(Wrappers.<DatabusAgentConversationMeta>lambdaQuery()
            .eq(DatabusAgentConversationMeta::getConversationId, conversationId));
    }

    /**
     * 校验会话归属当前用户并返回会话 meta（记录会话无 run 也能通过）。
     *
     * @param conversationId 会话 id
     * @return meta 行
     */
    public DatabusAgentConversationMeta requireOwnedMeta(String conversationId) {
        Long userId = requireOwnedConversation(conversationId);
        DatabusAgentConversationMeta meta = findMetaByConversationId(conversationId);
        if (meta == null) {
            throw new ServiceException("会话不存在");
        }
        if (!userId.equals(meta.getUserId())) {
            throw new ServiceException("无权访问该会话");
        }
        return meta;
    }

    /**
     * 按用户 + 绑定定位会话 meta（不过滤软删，供恢复用）。
     */
    private DatabusAgentConversationMeta selectByBind(Long userId, String bindType, String bindId) {
        return metaMapper.selectOne(Wrappers.<DatabusAgentConversationMeta>lambdaQuery()
            .eq(DatabusAgentConversationMeta::getUserId, userId)
            .eq(DatabusAgentConversationMeta::getBindType, bindType)
            .eq(DatabusAgentConversationMeta::getBindId, bindId)
            .last("limit 1"));
    }

    /**
     * 取会话的覆盖信息行，没有就构造一行待插入的（pinned / del_flag 给默认值）。
     * <p>
     * 不过滤 del_flag：软删过的会话再被操作时要找回同一行改写，否则会撞 conversation_id 唯一键。
     *
     * @param conversationId 会话 id
     * @param userId         归属用户
     * @return 已存在或待插入的 meta 行
     */
    private DatabusAgentConversationMeta loadOrInitMeta(String conversationId, Long userId) {
        DatabusAgentConversationMeta meta = metaMapper.selectOne(
            Wrappers.<DatabusAgentConversationMeta>lambdaQuery()
                .eq(DatabusAgentConversationMeta::getConversationId, conversationId));
        if (meta != null) {
            return meta;
        }
        meta = new DatabusAgentConversationMeta();
        meta.setConversationId(conversationId);
        meta.setUserId(userId);
        meta.setPinned("0");
        meta.setDelFlag("0");
        return meta;
    }

    /**
     * 落 meta：无主键插入，有主键按非空字段更新（null 字段不覆盖）。
     *
     * @param meta meta 行
     */
    private void saveMeta(DatabusAgentConversationMeta meta) {
        if (meta.getId() == null) {
            metaMapper.insert(meta);
        } else {
            metaMapper.updateById(meta);
        }
    }

    /**
     * 会话是否已被软删：meta 行不存在视为未删（从未改过标题/置顶/删除的会话没有 meta 行）。
     *
     * @param conversationId 会话 id
     * @return true 表示已软删，所有读接口都不该再返回它
     */
    public boolean isConversationDeleted(String conversationId) {
        if (!StringUtils.hasText(conversationId)) {
            return false;
        }
        Long count = metaMapper.selectCount(Wrappers.<DatabusAgentConversationMeta>lambdaQuery()
            .eq(DatabusAgentConversationMeta::getConversationId, conversationId)
            .eq(DatabusAgentConversationMeta::getDelFlag, "1"));
        return count != null && count > 0;
    }

    /**
     * 校验会话归属当前用户，返回当前用户 id。
     * <p>
     * 普通 AI 会话由 run 聚合而成，有 run 才算存在；记录会话可能还没有任何 run，
     * 此时以「本人 + 绑定非空」的 meta 行作为归属依据。
     *
     * @param conversationId 会话 id
     * @return 当前用户 id
     */
    private Long requireOwnedConversation(String conversationId) {
        if (!StringUtils.hasText(conversationId)) {
            throw new ServiceException("会话不存在");
        }
        Long userId = LoginHelper.getUserId();
        if (userId == null) {
            throw new ServiceException("当前登录用户为空");
        }
        Long count = runMapper.selectCount(Wrappers.<DatabusAgentRun>lambdaQuery()
            .eq(DatabusAgentRun::getUserId, userId)
            .eq(DatabusAgentRun::getConversationId, conversationId));
        if (count != null && count > 0) {
            return userId;
        }
        Long boundCount = metaMapper.selectCount(Wrappers.<DatabusAgentConversationMeta>lambdaQuery()
            .eq(DatabusAgentConversationMeta::getUserId, userId)
            .eq(DatabusAgentConversationMeta::getConversationId, conversationId)
            .isNotNull(DatabusAgentConversationMeta::getBindType));
        if (boundCount == null || boundCount == 0) {
            throw new ServiceException("无权访问该会话");
        }
        return userId;
    }
}
