package org.dromara.databus.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.aizuda.snail.ai.common.openapi.dto.OpenApiResourceResponse;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.databus.agent.attachment.AgentAttachmentResolver;
import org.dromara.databus.agent.attachment.AgentDocumentParser;
import org.dromara.databus.agent.attachment.AgentTokenEstimator;
import org.dromara.databus.agent.attachment.SnailAiResourceClient;
import org.dromara.databus.agent.support.AgentIdentityResolver;
import org.dromara.databus.config.properties.DatabusAgentProperties;
import org.dromara.databus.domain.DatabusAgentAttachment;
import org.dromara.databus.domain.vo.AgentAttachmentVo;
import org.dromara.databus.mapper.DatabusAgentAttachmentMapper;
import org.dromara.databus.service.IAgentAttachmentService;
import org.dromara.system.api.model.LoginUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 会话附件服务实现。
 * <p>
 * 图片走 SnailAI 资源上传（OpenAPI 无删除接口，撤回只软删台账）；文档落本地目录并在上传时
 * 同步解析成 Markdown，解析结果进 {@code parsed_content}，回放时无需再次解析。
 *
 * @author databus
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentAttachmentServiceImpl implements IAgentAttachmentService {

    private static final String TYPE_IMAGE = "image";
    private static final String TYPE_DOCUMENT = "document";
    private static final String STATUS_READY = "READY";
    private static final String ENGINE_NONE = "NONE";
    private static final String BIZ_TYPE_ATTACHMENT = "ATTACHMENT";
    private static final Set<String> IMAGE_MIME = Set.of("image/jpeg", "image/png", "image/webp");
    private static final Set<String> IMAGE_EXT = Set.of("jpg", "jpeg", "png", "webp");
    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final int DELETED_RETAIN_DAYS = 7;

    private final DatabusAgentAttachmentMapper attachmentMapper;
    private final DatabusAgentProperties properties;
    private final AgentDocumentParser documentParser;
    private final SnailAiResourceClient resourceClient;
    private final AgentIdentityResolver identityResolver;
    private final AgentAttachmentResolver attachmentResolver;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AgentAttachmentVo upload(MultipartFile file, String kind, String conversationId) {
        if (file == null || file.isEmpty()) {
            throw new ServiceException("上传文件为空");
        }
        DatabusAgentProperties.Attachment cfg = properties.getAttachment();
        long maxBytes = (long) cfg.getMaxSizeMb() * 1024 * 1024;
        if (file.getSize() > maxBytes) {
            throw new ServiceException("附件不能超过 " + cfg.getMaxSizeMb() + "MB");
        }
        String originalName = StringUtils.hasText(file.getOriginalFilename())
            ? file.getOriginalFilename() : "unnamed";
        String mime = file.getContentType();
        String type = resolveType(kind, mime, originalName);
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new ServiceException("读取附件失败：" + e.getMessage());
        }

        DatabusAgentAttachment entity = new DatabusAgentAttachment();
        entity.setType(type);
        entity.setConversationId(conversationId);
        entity.setOriginalName(originalName);
        entity.setMimeType(mime);
        entity.setFileSize((long) bytes.length);
        entity.setStatus(STATUS_READY);
        entity.setExpireTime(Date.from(Instant.now().plus(cfg.getOrphanHours(), ChronoUnit.HOURS)));
        entity.setCreateBy(LoginHelper.getUserId());
        if (TYPE_IMAGE.equals(type)) {
            fillImage(entity, bytes, mime, originalName);
        } else {
            fillDocument(entity, bytes, mime, originalName);
        }
        attachmentMapper.insert(entity);
        return toVo(entity);
    }

    @Override
    public AgentAttachmentVo get(Long id) {
        DatabusAgentAttachment row = requireOwned(id);
        return toVo(row);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        DatabusAgentAttachment row = attachmentMapper.selectById(id);
        if (row == null) {
            return;
        }
        checkOwner(row);
        attachmentMapper.deleteById(id);
        deleteLocalFile(row.getStorageKey());
    }

    @Override
    public void bindToRun(String runId, String conversationId, String attachmentsJson) {
        List<Long> ids = attachmentResolver.attachmentIds(attachmentsJson);
        if (CollUtil.isEmpty(ids)) {
            return;
        }
        attachmentMapper.update(null, Wrappers.<DatabusAgentAttachment>lambdaUpdate()
            .in(DatabusAgentAttachment::getId, ids)
            .isNull(DatabusAgentAttachment::getRunId)
            .set(DatabusAgentAttachment::getRunId, runId)
            .set(DatabusAgentAttachment::getConversationId, conversationId));
    }

    @Override
    public int cleanup() {
        Date now = new Date();
        int count = 0;
        // 从未发出的孤儿：立即物理回收，不占本地磁盘
        for (DatabusAgentAttachment orphan : attachmentMapper.selectOrphans(now)) {
            deleteLocalFile(orphan.getStorageKey());
            count += attachmentMapper.hardDeleteById(orphan.getId());
        }
        // 已撤回：先尽力删文件，再按 7 天保留期物理回收台账
        Date deadline = Date.from(Instant.now().minus(DELETED_RETAIN_DAYS, ChronoUnit.DAYS));
        for (DatabusAgentAttachment deleted : attachmentMapper.selectDeletedBefore(deadline)) {
            deleteLocalFile(deleted.getStorageKey());
        }
        count += attachmentMapper.purgeDeleted(deadline);
        return count;
    }

    /**
     * 图片：上传到 SnailAI 资源库，记下资源 id 与访问地址。
     *
     * @param entity       附件实体
     * @param bytes        文件字节
     * @param mime         MIME
     * @param originalName 原始文件名
     */
    private void fillImage(DatabusAgentAttachment entity, byte[] bytes, String mime, String originalName) {
        if (mime != null && !IMAGE_MIME.contains(mime.toLowerCase(Locale.ROOT))) {
            throw new ServiceException("图片仅支持 JPG / PNG / WEBP");
        }
        LoginUser loginUser = LoginHelper.getLoginUser();
        if (loginUser == null || loginUser.getUserId() == null) {
            throw new ServiceException("当前登录用户为空");
        }
        String openId = identityResolver.resolveOpenId(loginUser.getUserId(), loginUser.getNickname());
        OpenApiResourceResponse response = resourceClient
            .upload(bytes, openId, originalName, BIZ_TYPE_ATTACHMENT);
        entity.setResourceId(response.getId() == null ? null : String.valueOf(response.getId()));
        entity.setAccessUrl(response.getAccessUrl());
        if (StringUtils.hasText(response.getMimeType())) {
            entity.setMimeType(response.getMimeType());
        }
        if (response.getFileSize() != null) {
            entity.setFileSize(response.getFileSize());
        }
        entity.setParseEngine(ENGINE_NONE);
    }

    /**
     * 文档：落本地目录并同步解析；解析失败删除已落盘文件，避免留下无主文件。
     *
     * @param entity       附件实体
     * @param bytes        文件字节
     * @param mime         MIME
     * @param originalName 原始文件名
     */
    private void fillDocument(DatabusAgentAttachment entity, byte[] bytes, String mime, String originalName) {
        String storageKey = storeFile(bytes, originalName);
        entity.setStorageKey(storageKey);
        try {
            AgentDocumentParser.ParsedDocument parsed = documentParser.parse(bytes, originalName, mime);
            entity.setParsedContent(parsed.markdown());
            entity.setParseEngine(parsed.engine());
            entity.setTokenCount(AgentTokenEstimator.estimate(parsed.markdown()));
        } catch (RuntimeException e) {
            deleteLocalFile(storageKey);
            throw e;
        }
    }

    /**
     * 落盘，返回相对 storageDir 的存储 key。
     *
     * @param bytes        文件字节
     * @param originalName 原始文件名
     * @return 存储 key
     */
    private String storeFile(byte[] bytes, String originalName) {
        String ext = extensionOf(originalName);
        String key = LocalDate.now().format(DAY_FORMAT) + "/"
            + UUID.randomUUID().toString().replace("-", "") + (ext.isEmpty() ? "" : "." + ext);
        Path base = storageBase();
        Path target = base.resolve(key).normalize();
        if (!target.startsWith(base)) {
            throw new ServiceException("非法的附件存储路径");
        }
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
        } catch (IOException e) {
            throw new ServiceException("保存附件失败：" + e.getMessage());
        }
        return key;
    }

    /**
     * 删除本地文件（尽力而为，失败只记日志）。
     *
     * @param storageKey 存储 key
     */
    private void deleteLocalFile(String storageKey) {
        if (!StringUtils.hasText(storageKey)) {
            return;
        }
        try {
            Path base = storageBase();
            Path target = base.resolve(storageKey).normalize();
            if (target.startsWith(base)) {
                Files.deleteIfExists(target);
            }
        } catch (IOException e) {
            log.warn("删除附件原文件失败 key={} msg={}", storageKey, e.getMessage());
        }
    }

    /**
     * 附件存储根目录（绝对、规范化）。
     *
     * @return 根目录
     */
    private Path storageBase() {
        return Paths.get(properties.getAttachment().getStorageDir()).toAbsolutePath().normalize();
    }

    /**
     * 判断附件类型：显式 kind 优先，其次按 MIME / 扩展名推断。
     *
     * @param kind         前端指定类型
     * @param mime         MIME
     * @param originalName 原始文件名
     * @return image / document
     */
    private static String resolveType(String kind, String mime, String originalName) {
        if (StringUtils.hasText(kind)) {
            String normalized = kind.trim().toLowerCase(Locale.ROOT);
            if (TYPE_IMAGE.equals(normalized) || TYPE_DOCUMENT.equals(normalized)) {
                return normalized;
            }
        }
        if (mime != null && mime.toLowerCase(Locale.ROOT).startsWith("image/")) {
            return TYPE_IMAGE;
        }
        return IMAGE_EXT.contains(extensionOf(originalName)) ? TYPE_IMAGE : TYPE_DOCUMENT;
    }

    /**
     * 取扩展名（小写，不含点）。
     *
     * @param name 文件名
     * @return 扩展名
     */
    private static String extensionOf(String name) {
        if (!StringUtils.hasText(name)) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * 读取附件并校验归属。
     *
     * @param id 主键
     * @return 附件
     */
    private DatabusAgentAttachment requireOwned(Long id) {
        DatabusAgentAttachment row = id == null ? null : attachmentMapper.selectById(id);
        if (row == null) {
            throw new ServiceException("附件不存在");
        }
        checkOwner(row);
        return row;
    }

    /**
     * 校验附件归属当前登录用户（定时任务等无登录态场景放行）。
     *
     * @param row 附件
     */
    private void checkOwner(DatabusAgentAttachment row) {
        Long userId = LoginHelper.getUserId();
        if (userId != null && row.getCreateBy() != null && !userId.equals(row.getCreateBy())) {
            throw new ServiceException("无权访问该附件");
        }
    }

    /**
     * 实体转 VO。
     *
     * @param entity 实体
     * @return VO
     */
    private static AgentAttachmentVo toVo(DatabusAgentAttachment entity) {
        AgentAttachmentVo vo = new AgentAttachmentVo();
        vo.setId(entity.getId());
        vo.setType(entity.getType());
        vo.setResourceId(entity.getResourceId());
        vo.setAccessUrl(entity.getAccessUrl());
        vo.setOriginalName(entity.getOriginalName());
        vo.setMimeType(entity.getMimeType());
        vo.setFileSize(entity.getFileSize());
        vo.setTokenCount(entity.getTokenCount());
        vo.setParseEngine(entity.getParseEngine());
        vo.setStatus(entity.getStatus());
        return vo;
    }
}