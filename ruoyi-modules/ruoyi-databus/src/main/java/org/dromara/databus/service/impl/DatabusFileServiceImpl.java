package org.dromara.databus.service.impl;

import cn.hutool.crypto.digest.DigestUtil;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.oss.client.OssClient;
import org.dromara.common.oss.factory.OssFactory;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.databus.config.properties.DatabusFileProperties;
import org.dromara.databus.domain.DatabusExecutionFile;
import org.dromara.databus.domain.DatabusFile;
import org.dromara.databus.domain.vo.DatabusFileVo;
import org.dromara.databus.enums.FileDirectionEnum;
import org.dromara.databus.enums.FileSourceEnum;
import org.dromara.databus.enums.FileStatusEnum;
import org.dromara.databus.mapper.DatabusExecutionFileMapper;
import org.dromara.databus.mapper.DatabusFileMapper;
import org.dromara.databus.service.IDatabusFileService;
import org.redisson.api.RLock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 链路运行文件服务实现。
 *
 * @author databus
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DatabusFileServiceImpl implements IDatabusFileService {

    /**
     * 对象 key 业务前缀，与表名、存储桶命名保持一致。
     */
    private static final String STORAGE_PREFIX = "databus/file";

    /**
     * 清理任务分布式锁：集群内只允许一个实例执行。
     */
    private static final String CLEANUP_LOCK_KEY = "databus:file:cleanup";

    /**
     * 无登录态时 MyBatis 自动填充的创建人占位值（与 InjectionMetaObjectHandler 一致）。
     */
    private static final Long SYSTEM_USER_ID = -1L;

    private final DatabusFileMapper fileMapper;

    private final DatabusExecutionFileMapper refMapper;

    private final DatabusFileProperties properties;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DatabusFileVo upload(MultipartFile file, FileSourceEnum source) {
        if (file == null || file.isEmpty()) {
            throw new ServiceException("上传文件为空");
        }
        long maxBytes = (long) properties.getMaxSizeMb() * 1024 * 1024;
        if (file.getSize() > maxBytes) {
            throw new ServiceException("文件不能超过 " + properties.getMaxSizeMb() + "MB");
        }
        String fileName = StringUtils.hasText(file.getOriginalFilename())
            ? file.getOriginalFilename() : "unnamed";
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new ServiceException("读取文件失败：" + e.getMessage());
        }
        return persist(bytes, fileName, file.getContentType(), source);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DatabusFileVo store(byte[] bytes, String fileName, String mimeType, FileSourceEnum source) {
        if (bytes == null || bytes.length == 0) {
            throw new ServiceException("文件内容为空");
        }
        long maxBytes = (long) properties.getMaxSizeMb() * 1024 * 1024;
        if (bytes.length > maxBytes) {
            throw new ServiceException("文件不能超过 " + properties.getMaxSizeMb() + "MB");
        }
        return persist(bytes, StringUtils.hasText(fileName) ? fileName : "unnamed", mimeType, source);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DatabusFileVo register(String storageKey, String fileName, String mimeType, long fileSize, String sha256,
                                  FileSourceEnum source) {
        if (!StringUtils.hasText(storageKey)) {
            throw new ServiceException("附件缺少存储信息");
        }
        if (!StringUtils.hasText(sha256)) {
            throw new ServiceException("附件缺少内容指纹");
        }
        long maxBytes = (long) properties.getMaxSizeMb() * 1024 * 1024;
        if (fileSize <= 0 || fileSize > maxBytes) {
            throw new ServiceException("文件不能超过 " + properties.getMaxSizeMb() + "MB");
        }
        String name = StringUtils.hasText(fileName) ? fileName : "unnamed";
        Long userId = LoginHelper.getUserId();
        LocalDateTime unboundExpire = LocalDateTime.now().plusHours(properties.getUnboundTtlHours());

        DatabusFile existing = fileMapper.selectOwnedByHash(sha256, fileSize, userId);
        if (existing != null) {
            if (!FileStatusEnum.READY.getCode().equals(existing.getStatus())) {
                throw new ServiceException("文件处于隔离状态，不能复用");
            }
            extendExpire(existing, unboundExpire);
            return toVo(existing);
        }

        DatabusFile entity = new DatabusFile();
        entity.setId(IdWorker.getId());
        entity.setFileName(name);
        entity.setMimeType(mimeType);
        entity.setFileSize(fileSize);
        entity.setSha256(sha256);
        entity.setStorageKey(storageKey);
        entity.setSource(source == null ? FileSourceEnum.AGENT.getCode() : source.getCode());
        entity.setStatus(FileStatusEnum.READY.getCode());
        entity.setExpireTime(unboundExpire);
        fileMapper.insert(entity);
        return toVo(entity);
    }

    /**
     * 落台账与对象存储：同用户同内容命中则复用并顺延回收时间，否则新落一份。
     */
    private DatabusFileVo persist(byte[] bytes, String fileName, String mimeType, FileSourceEnum source) {
        String sha256 = DigestUtil.sha256Hex(bytes);
        Long userId = LoginHelper.getUserId();
        LocalDateTime unboundExpire = LocalDateTime.now().plusHours(properties.getUnboundTtlHours());

        // 同用户、同内容复用同一行：不重复落存储，仅顺延回收时间
        DatabusFile existing = fileMapper.selectOwnedByHash(sha256, (long) bytes.length, userId);
        if (existing != null) {
            if (!FileStatusEnum.READY.getCode().equals(existing.getStatus())) {
                throw new ServiceException("文件处于隔离状态，不能复用");
            }
            extendExpire(existing, unboundExpire);
            return toVo(existing);
        }

        DatabusFile entity = new DatabusFile();
        entity.setId(IdWorker.getId());
        entity.setFileName(fileName);
        entity.setMimeType(mimeType);
        entity.setFileSize((long) bytes.length);
        entity.setSha256(sha256);
        entity.setStorageKey(storeObject(bytes, fileName));
        entity.setSource(source == null ? FileSourceEnum.UPLOAD.getCode() : source.getCode());
        entity.setStatus(FileStatusEnum.READY.getCode());
        entity.setExpireTime(unboundExpire);
        fileMapper.insert(entity);
        return toVo(entity);
    }

    @Override
    public DatabusFileVo get(Long id) {
        return toVo(requireReadable(id));
    }

    @Override
    public DatabusFile meta(Long id) {
        DatabusFile row = id == null ? null : fileMapper.selectById(id);
        if (row == null) {
            throw new ServiceException("文件不存在");
        }
        return row;
    }

    @Override
    public DatabusFile requireBindable(Long id) {
        DatabusFile row = meta(id);
        checkOwner(row);
        if (!FileStatusEnum.READY.getCode().equals(row.getStatus())) {
            throw new ServiceException("文件不可用：" + id);
        }
        return row;
    }

    @Override
    public void claimOwner(Long id, Long userId) {
        if (id == null || userId == null) {
            return;
        }
        fileMapper.update(null, Wrappers.<DatabusFile>lambdaUpdate()
            .eq(DatabusFile::getId, id)
            .and(wrapper -> wrapper.isNull(DatabusFile::getCreateBy)
                .or().eq(DatabusFile::getCreateBy, SYSTEM_USER_ID))
            .set(DatabusFile::getCreateBy, userId));
    }

    @Override
    public FileContent content(Long id) {
        DatabusFile row = requireReadable(id);
        return new FileContent(row.getFileName(), row.getMimeType(), readBytes(row));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        DatabusFile row = fileMapper.selectById(id);
        if (row == null) {
            return;
        }
        checkOwner(row);
        fileMapper.update(null, Wrappers.<DatabusFile>lambdaUpdate()
            .eq(DatabusFile::getId, id)
            .set(DatabusFile::getStatus, FileStatusEnum.DELETED.getCode())
            .set(DatabusFile::getUpdateTime, LocalDateTime.now()));
        fileMapper.deleteById(id);
        deleteStoredIfUnused(row.getStorageKey());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void bindToExecution(Long executionId, Long fileId, FileDirectionEnum direction, String path) {
        if (executionId == null || fileId == null || direction == null) {
            return;
        }
        DatabusFile row = requireBindable(fileId);
        DatabusExecutionFile ref = new DatabusExecutionFile();
        ref.setId(IdWorker.getId());
        ref.setExecutionId(executionId);
        ref.setFileId(fileId);
        ref.setDirection(direction.getCode());
        ref.setPath(path);
        ref.setCreateTime(LocalDateTime.now());
        refMapper.insertIgnoreBatch(List.of(ref));
        extendExpire(row, LocalDateTime.now().plusDays(properties.getRetentionDays()));
    }

    @Override
    public int cleanup() {
        RLock lock = RedisUtils.getClient().getLock(CLEANUP_LOCK_KEY);
        boolean locked = false;
        try {
            locked = lock.tryLock(0, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (!locked) {
            log.info("运行文件清理任务已由其他实例执行，本轮跳过");
            return 0;
        }
        try {
            int count = reclaimExpired(LocalDateTime.now());
            LocalDateTime deadline = LocalDateTime.now().minusDays(properties.getDeletedRetainDays());
            count += purgeDeleted(deadline);
            int dangling = refMapper.deleteDangling();
            if (dangling > 0) {
                log.info("运行文件清理：回收无主执行引用 {} 条", dangling);
            }
            return count;
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * 回收已过期且无存活执行引用的文件（分批 + 主键游标）。
     *
     * @param now 当前时间
     * @return 物理删除条数
     */
    private int reclaimExpired(LocalDateTime now) {
        long cursor = 0L;
        int deleted = 0;
        int batchSize = properties.getCleanupBatchSize();
        while (true) {
            List<DatabusFile> batch = fileMapper.selectReclaimableBatch(now, cursor, batchSize);
            if (batch.isEmpty()) {
                break;
            }
            for (DatabusFile row : batch) {
                cursor = Math.max(cursor, row.getId());
                // SQL 内二次确认无引用，避免与并发绑定抢占
                if (fileMapper.deleteReclaimableById(row.getId()) > 0) {
                    deleteStoredIfUnused(row.getStorageKey());
                    deleted++;
                }
            }
            if (batch.size() < batchSize) {
                break;
            }
        }
        return deleted;
    }

    /**
     * 物理回收软删超过保留期的文件（分批 + 主键游标）。
     *
     * @param deadline 软删截止时间
     * @return 物理删除条数
     */
    private int purgeDeleted(LocalDateTime deadline) {
        long cursor = 0L;
        int deleted = 0;
        int batchSize = properties.getCleanupBatchSize();
        while (true) {
            List<DatabusFile> batch = fileMapper.selectDeletedBatch(deadline, cursor, batchSize);
            if (batch.isEmpty()) {
                break;
            }
            for (DatabusFile row : batch) {
                cursor = Math.max(cursor, row.getId());
                fileMapper.hardDeleteById(row.getId());
                deleteStoredIfUnused(row.getStorageKey());
                deleted++;
            }
            if (batch.size() < batchSize) {
                break;
            }
        }
        return deleted;
    }

    /**
     * 查询并校验文件：存在、未删除、可用、归属当前用户。
     *
     * @param id 文件 id
     * @return 台账行
     */
    private DatabusFile requireReadable(Long id) {
        DatabusFile row = meta(id);
        checkOwner(row);
        if (FileStatusEnum.QUARANTINED.getCode().equals(row.getStatus())) {
            throw new ServiceException("文件已被隔离，不能读取");
        }
        if (!FileStatusEnum.READY.getCode().equals(row.getStatus())) {
            throw new ServiceException("文件不可用");
        }
        return row;
    }

    /**
     * 校验归属（定时任务、对外接口等无登录态场景放行，由调用侧自行鉴权）。
     *
     * @param row 文件
     */
    private void checkOwner(DatabusFile row) {
        Long userId = LoginHelper.getUserId();
        if (userId != null && row.getCreateBy() != null && !userId.equals(row.getCreateBy())) {
            throw new ServiceException("无权访问该文件");
        }
    }

    /**
     * 顺延回收时间：只延后不提前，避免重复上传缩短已绑定执行的文件寿命。
     *
     * @param row    文件
     * @param target 目标回收时间
     */
    private void extendExpire(DatabusFile row, LocalDateTime target) {
        if (row.getExpireTime() != null && !row.getExpireTime().isBefore(target)) {
            return;
        }
        fileMapper.update(null, Wrappers.<DatabusFile>lambdaUpdate()
            .eq(DatabusFile::getId, row.getId())
            .set(DatabusFile::getExpireTime, target));
        row.setExpireTime(target);
    }

    /**
     * 读取对象存储字节。
     *
     * @param row 文件
     * @return 字节
     */
    private byte[] readBytes(DatabusFile row) {
        if (!StringUtils.hasText(row.getStorageKey())) {
            throw new ServiceException("文件缺少存储信息");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            OssFactory.instance().download(row.getStorageKey(), out);
            return out.toByteArray();
        } catch (RuntimeException e) {
            throw new ServiceException("读取文件失败：" + e.getMessage());
        }
    }

    /**
     * 原文件存入对象存储，返回对象 key。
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
            throw new ServiceException("文件存储不可用：" + e.getMessage());
        }
        return key;
    }

    /**
     * 删除对象：仍有存活文件共用同一 key 时保留。
     *
     * @param storageKey 对象 key
     */
    private void deleteStoredIfUnused(String storageKey) {
        if (!StringUtils.hasText(storageKey)) {
            return;
        }
        if (fileMapper.countLiveByStorageKey(storageKey) > 0) {
            return;
        }
        try {
            OssFactory.instance().delete(storageKey);
        } catch (RuntimeException e) {
            log.warn("删除运行文件对象失败 key={} msg={}", storageKey, e.getMessage());
        }
    }

    /**
     * 实体转 VO。
     *
     * @param entity 台账行
     * @return VO
     */
    private static DatabusFileVo toVo(DatabusFile entity) {
        DatabusFileVo vo = new DatabusFileVo();
        vo.setId(entity.getId());
        vo.setFileName(entity.getFileName());
        vo.setMimeType(entity.getMimeType());
        vo.setFileSize(entity.getFileSize());
        vo.setSha256(entity.getSha256());
        vo.setSource(entity.getSource());
        vo.setStatus(entity.getStatus());
        vo.setExpireTime(entity.getExpireTime());
        return vo;
    }

}