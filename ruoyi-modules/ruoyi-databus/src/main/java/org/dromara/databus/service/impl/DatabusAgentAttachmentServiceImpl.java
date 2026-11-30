package org.dromara.databus.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.crypto.digest.DigestUtil;
import com.aizuda.snail.ai.common.openapi.dto.OpenApiResourceResponse;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.oss.client.OssClient;
import org.dromara.common.oss.factory.OssFactory;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.databus.agent.attachment.DatabusAgentAttachmentParseWorker;
import org.dromara.databus.agent.attachment.DatabusAgentAttachmentResolver;
import org.dromara.databus.agent.attachment.DatabusAttachmentTypeRegistry;
import org.dromara.databus.agent.attachment.SnailAiResourceClient;
import org.dromara.databus.agent.support.AgentIdentityResolver;
import org.dromara.databus.config.properties.DatabusAgentProperties;
import org.dromara.databus.domain.DatabusAgentAttachment;
import org.dromara.databus.domain.DatabusAgentAttachmentRef;
import org.dromara.databus.domain.vo.DatabusAgentAttachmentVo;
import org.dromara.databus.mapper.DatabusAgentAttachmentMapper;
import org.dromara.databus.mapper.DatabusAgentAttachmentRefMapper;
import org.dromara.databus.service.IDatabusAgentAttachmentService;
import org.dromara.system.api.model.LoginUser;
import org.redisson.api.RLock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 会话附件服务实现。
 * <p>
 * 原文件统一进对象存储（S3 兼容，桶配置取自 {@code sys_oss_config}），台账只记对象 key；
 * 图片额外上传一份到 SnailAI 资源库（模型只认它自己的 resourceId）；
 * 文档上传只落存储并记 PARSING，解析交给 {@link DatabusAgentAttachmentParseWorker} 异步完成，
 * 结果回写 {@code parsed_content}，回放时无需再次解析。
 * <p>
 * 上传先算内容 sha256：同用户、同类型、同内容且已 READY 的记录直接复制解析结果与
 * {@code storage_key}，不再落新文件；因此多行可能共用一个对象，删除前必须按引用计数确认无人再用。
 *
 * @author databus
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DatabusAgentAttachmentServiceImpl implements IDatabusAgentAttachmentService {

    private static final String TYPE_IMAGE = "image";
    private static final String TYPE_DOCUMENT = "document";
    private static final String STATUS_PARSING = "PARSING";
    private static final String STATUS_READY = "READY";
    private static final String ENGINE_NONE = "NONE";
    private static final String BIZ_TYPE_ATTACHMENT = "ATTACHMENT";
    /**
     * 对象 key 的业务前缀：与表名 {@code databus_agent_attachment}、桶名 {@code databus} 保持同一套命名。
     */
    private static final String STORAGE_PREFIX = "databus/agent";
    private static final int DELETED_RETAIN_DAYS = 7;
    /**
     * 清理单批条数：分批 + 主键游标推进，避免一次扫全表。
     */
    private static final int CLEANUP_BATCH_SIZE = 200;
    /**
     * 清理任务分布式锁：集群多实例只允许一个跑，避免重复删同一批。
     */
    private static final String CLEANUP_LOCK_KEY = "databus:agent:attachment:cleanup";

    private final DatabusAgentAttachmentMapper attachmentMapper;
    private final DatabusAgentAttachmentRefMapper refMapper;
    private final DatabusAgentProperties properties;
    private final DatabusAgentAttachmentParseWorker parseWorker;
    private final SnailAiResourceClient resourceClient;
    private final AgentIdentityResolver identityResolver;
    private final DatabusAgentAttachmentResolver attachmentResolver;
    private final DatabusAttachmentTypeRegistry typeRegistry;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DatabusAgentAttachmentVo upload(MultipartFile file, String conversationId) {
        if (file == null || file.isEmpty()) {
            throw new ServiceException("上传文件为空");
        }
        DatabusAgentProperties.Attachment cfg = properties.getAttachment();
        String originalName = StringUtils.hasText(file.getOriginalFilename())
            ? file.getOriginalFilename() : "unnamed";
        String mime = file.getContentType();
        DatabusAgentProperties.AttachmentType typeDef = typeRegistry.require(extensionOf(originalName), mime);
        int maxMb = typeRegistry.maxSizeMb(typeDef);
        if (file.getSize() > (long) maxMb * 1024 * 1024) {
            throw new ServiceException("附件不能超过 " + maxMb + "MB");
        }
        String type = typeRegistry.attachmentType(typeDef);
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
        entity.setContentHash(DigestUtil.sha256Hex(bytes));
        entity.setExpireTime(Date.from(Instant.now().plus(cfg.getOrphanHours(), ChronoUnit.HOURS)));
        entity.setCreateBy(LoginHelper.getUserId());

        // 同用户、同类型、同内容已解析完成过：直接复制解析结果，不再存文件、不再调 Docling
        DatabusAgentAttachment source = attachmentMapper.selectReusableByHash(
            entity.getContentHash(), entity.getCreateBy(), type);
        if (source != null && readyForReuse(source, type)) {
            return toVo(reuse(entity, source));
        }
        if (TYPE_IMAGE.equals(type)) {
            entity.setStatus(STATUS_READY);
            fillImage(entity, bytes, originalName);
            attachmentMapper.insert(entity);
            return toVo(entity);
        }
        // 文档：先落存储并记 PARSING，解析交给线程池，接口立即返回附件 id 供前端轮询
        entity.setStatus(STATUS_PARSING);
        entity.setStorageKey(storeObject(bytes, originalName));
        attachmentMapper.insert(entity);
        submitParseAfterCommit(entity.getId());
        return toVo(entity);
    }

    /**
     * 是否具备复用条件：文档要有解析正文与存储 key，图片要有 SnailAI 资源 id。
     *
     * @param source 已解析完成的附件
     * @param type   image / document
     * @return true 表示可复用
     */
    private boolean readyForReuse(DatabusAgentAttachment source, String type) {
        if (TYPE_IMAGE.equals(type)) {
            return StringUtils.hasText(source.getResourceId());
        }
        return StringUtils.hasText(source.getStorageKey()) && StringUtils.hasText(source.getParsedContent());
    }

    /**
     * 复制解析结果与存储引用：共用同一 storage_key / resource_id，不复制文件。
     *
     * @param entity 新附件（文件名、会话、大小取本次上传）
     * @param source 复用来源
     * @return 已落库的新附件
     */
    private DatabusAgentAttachment reuse(DatabusAgentAttachment entity, DatabusAgentAttachment source) {
        entity.setStatus(STATUS_READY);
        entity.setStorageKey(source.getStorageKey());
        entity.setResourceId(source.getResourceId());
        entity.setAccessUrl(source.getAccessUrl());
        entity.setParsedContent(source.getParsedContent());
        entity.setParseEngine(source.getParseEngine());
        entity.setTokenCount(source.getTokenCount());
        attachmentMapper.insert(entity);
        log.info("附件命中内容去重：hash={}, sourceId={}, newId={}",
            entity.getContentHash(), source.getId(), entity.getId());
        return entity;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DatabusAgentAttachmentVo retry(Long id) {
        DatabusAgentAttachment row = requireOwned(id);
        if (!TYPE_DOCUMENT.equals(row.getType())) {
            throw new ServiceException("仅文档附件支持重试解析");
        }
        if (STATUS_READY.equalsIgnoreCase(row.getStatus())) {
            throw new ServiceException("附件已解析完成，无需重试");
        }
        attachmentMapper.update(null, Wrappers.<DatabusAgentAttachment>lambdaUpdate()
            .eq(DatabusAgentAttachment::getId, id)
            .set(DatabusAgentAttachment::getStatus, STATUS_PARSING)
            .set(DatabusAgentAttachment::getFailReason, null));
        row.setStatus(STATUS_PARSING);
        row.setFailReason(null);
        submitParseAfterCommit(id);
        return toVo(row);
    }

    @Override
    public DatabusAgentAttachmentVo get(Long id) {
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
        deleteStoredIfUnused(row.getStorageKey());
    }

    @Override
    public AttachmentContent content(Long id) {
        DatabusAgentAttachment row = requireOwned(id);
        byte[] bytes = readContent(row);
        return new AttachmentContent(row.getOriginalName(), row.getMimeType(), bytes);
    }

    /**
     * 读取原文件字节。
     *
     * @param row 附件
     * @return 文件字节
     */
    private byte[] readContent(DatabusAgentAttachment row) {
        String storageKey = row.getStorageKey();
        if (!StringUtils.hasText(storageKey)) {
            throw new ServiceException("附件缺少存储信息");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            OssFactory.instance().download(storageKey, out);
            return out.toByteArray();
        } catch (RuntimeException e) {
            throw new ServiceException("读取附件失败：" + e.getMessage());
        }
    }

    @Override
    public void bindToRun(String runId, String conversationId, String attachmentsJson) {
        List<Long> ids = attachmentResolver.attachmentIds(attachmentsJson);
        if (CollUtil.isEmpty(ids)) {
            return;
        }
        // 资产行只记首发引用，归属真源在引用表
        attachmentMapper.update(null, Wrappers.<DatabusAgentAttachment>lambdaUpdate()
            .in(DatabusAgentAttachment::getId, ids)
            .isNull(DatabusAgentAttachment::getRunId)
            .set(DatabusAgentAttachment::getRunId, runId)
            .set(DatabusAgentAttachment::getConversationId, conversationId));
        writeRefs(runId, conversationId, ids);
    }

    /**
     * 写本轮引用行：同一 run 重复引用同一附件由唯一键忽略。
     *
     * @param runId          run id
     * @param conversationId 会话 id
     * @param ids            本轮附件 id
     */
    private void writeRefs(String runId, String conversationId, List<Long> ids) {
        Date now = new Date();
        List<DatabusAgentAttachmentRef> rows = new ArrayList<>(ids.size());
        for (Long id : ids) {
            DatabusAgentAttachmentRef row = new DatabusAgentAttachmentRef();
            row.setId(IdWorker.getId());
            row.setAttachmentId(id);
            row.setConversationId(conversationId);
            row.setRunId(runId);
            row.setCreateTime(now);
            rows.add(row);
        }
        refMapper.insertIgnoreBatch(rows);
    }

    @Override
    public int cleanup() {
        RLock lock = RedisUtils.getClient().getLock(CLEANUP_LOCK_KEY);
        boolean locked = false;
        try {
            // 不等待：抢不到说明别的实例正在清理，本轮直接跳过
            locked = lock.tryLock(0, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (!locked) {
            log.info("会话附件清理任务已由其他实例执行，本轮跳过");
            return 0;
        }
        try {
            int count = cleanupOrphans(new Date());
            Date deadline = Date.from(Instant.now().minus(DELETED_RETAIN_DAYS, ChronoUnit.DAYS));
            count += cleanupDeleted(deadline);
            return count;
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * 回收无人引用且已过期的孤儿附件（分批 + 游标）。
     *
     * @param now 当前时间
     * @return 处理条数
     */
    private int cleanupOrphans(Date now) {
        int count = 0;
        long cursor = 0L;
        while (true) {
            List<DatabusAgentAttachment> batch =
                attachmentMapper.selectOrphanBatch(now, cursor, CLEANUP_BATCH_SIZE);
            if (CollUtil.isEmpty(batch)) {
                return count;
            }
            for (DatabusAgentAttachment row : batch) {
                // 先删台账（SQL 内再判一次无引用），删成功才删对象存储
                if (attachmentMapper.deleteOrphanById(row.getId()) > 0) {
                    deleteStoredIfUnused(row.getStorageKey());
                    count++;
                }
                cursor = row.getId();
            }
            if (batch.size() < CLEANUP_BATCH_SIZE) {
                return count;
            }
        }
    }

    /**
     * 物理回收软删超过保留期的附件（分批 + 游标），引用行一并级联删除。
     *
     * @param deadline 回收截止时间
     * @return 处理条数
     */
    private int cleanupDeleted(Date deadline) {
        int count = 0;
        long cursor = 0L;
        while (true) {
            List<DatabusAgentAttachment> batch =
                attachmentMapper.selectDeletedBatch(deadline, cursor, CLEANUP_BATCH_SIZE);
            if (CollUtil.isEmpty(batch)) {
                return count;
            }
            for (DatabusAgentAttachment row : batch) {
                refMapper.deleteByAttachmentId(row.getId());
                if (attachmentMapper.hardDeleteById(row.getId()) > 0) {
                    deleteStoredIfUnused(row.getStorageKey());
                    count++;
                }
                cursor = row.getId();
            }
            if (batch.size() < CLEANUP_BATCH_SIZE) {
                return count;
            }
        }
    }

    /**
     * 图片：先落对象存储（供预览/下载），再上传 SnailAI（供模型读）。
     * <p>
     * SnailAI 侧没有删除接口，所以对象存储这份是唯一能随台账一起清理的副本。
     *
     * @param entity       附件实体
     * @param bytes        文件字节
     * @param originalName 原始文件名
     */
    private void fillImage(DatabusAgentAttachment entity, byte[] bytes, String originalName) {
        LoginUser loginUser = LoginHelper.getLoginUser();
        if (loginUser == null || loginUser.getUserId() == null) {
            throw new ServiceException("当前登录用户为空");
        }
        String storageKey = storeObject(bytes, originalName);
        entity.setStorageKey(storageKey);
        try {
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
        } catch (RuntimeException e) {
            // 模型侧没传成功就别留孤儿对象
            removeStored(storageKey);
            throw e;
        }
        entity.setParseEngine(ENGINE_NONE);
    }

    /**
     * 事务提交后再投递解析任务：异步线程按 id 读行，读不到未提交的数据。
     *
     * @param id 附件主键
     */
    private void submitParseAfterCommit(Long id) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            parseWorker.parse(id);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                parseWorker.parse(id);
            }
        });
    }

    /**
     * 原文件存入对象存储，返回对象 key。
     * <p>
     * key 交给框架 {@code buildPathKey} 生成（{@code databus/agent/yyyy/MM/dd/uuid.ext}），
     * 与平台其他上传保持一致，并自动叠加 {@code sys_oss_config} 里配的默认前缀。
     *
     * @param bytes        文件字节
     * @param originalName 原始文件名
     * @return 对象 key
     */
    private String storeObject(byte[] bytes, String originalName) {
        OssClient client = OssFactory.instance();
        String key = client.buildPathKey(STORAGE_PREFIX, originalName);
        try {
            client.upload(key, bytes);
        } catch (RuntimeException e) {
            throw new ServiceException("附件存储不可用：" + e.getMessage());
        }
        return key;
    }

    /**
     * 删除对象存储里的原文件（尽力而为，失败只记日志）。
     *
     * @param storageKey 存储 key
     */
    private void removeStored(String storageKey) {
        if (!StringUtils.hasText(storageKey)) {
            return;
        }
        try {
            OssFactory.instance().delete(storageKey);
        } catch (RuntimeException e) {
            log.warn("删除附件对象失败 key={} msg={}", storageKey, e.getMessage());
        }
    }

    /**
     * 删除对象存储里的原文件：仍有存活附件共用同一 key（去重复用）时保留。
     *
     * @param storageKey 存储 key
     */
    private void deleteStoredIfUnused(String storageKey) {
        if (!StringUtils.hasText(storageKey)) {
            return;
        }
        if (attachmentMapper.countLiveByStorageKey(storageKey) > 0) {
            return;
        }
        removeStored(storageKey);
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
    private static DatabusAgentAttachmentVo toVo(DatabusAgentAttachment entity) {
        DatabusAgentAttachmentVo vo = new DatabusAgentAttachmentVo();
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
        vo.setFailReason(entity.getFailReason());
        return vo;
    }
}