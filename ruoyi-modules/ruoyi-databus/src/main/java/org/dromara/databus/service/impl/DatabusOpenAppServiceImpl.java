package org.dromara.databus.service.impl;

import cn.hutool.core.util.RandomUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.domain.PageResult;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.databus.domain.DatabusOpenApp;
import org.dromara.databus.domain.DatabusOpenAudit;
import org.dromara.databus.domain.DatabusOpenKey;
import org.dromara.databus.domain.bo.OpenAppBo;
import org.dromara.databus.domain.vo.OpenAppVo;
import org.dromara.databus.domain.vo.OpenAuditVo;
import org.dromara.databus.domain.vo.OpenKeyVo;
import org.dromara.databus.mapper.DatabusOpenAppMapper;
import org.dromara.databus.mapper.DatabusOpenAuditMapper;
import org.dromara.databus.mapper.DatabusOpenKeyMapper;
import org.dromara.databus.service.IDatabusOpenAppService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 开放应用管理实现。
 *
 * @author databus
 */
@Service
@RequiredArgsConstructor
public class DatabusOpenAppServiceImpl implements IDatabusOpenAppService {

    private final DatabusOpenAppMapper appMapper;

    private final DatabusOpenKeyMapper keyMapper;

    private final DatabusOpenAuditMapper auditMapper;

    @Override
    public PageResult<OpenAppVo> queryPageList(OpenAppBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<DatabusOpenApp> wrapper = Wrappers.<DatabusOpenApp>lambdaQuery()
            .like(StrUtil.isNotBlank(bo.getAppCode()), DatabusOpenApp::getAppCode, bo.getAppCode())
            .like(StrUtil.isNotBlank(bo.getAppName()), DatabusOpenApp::getAppName, bo.getAppName())
            .eq(StrUtil.isNotBlank(bo.getStatus()), DatabusOpenApp::getStatus, bo.getStatus())
            .orderByDesc(DatabusOpenApp::getCreateTime);
        Page<DatabusOpenApp> page = appMapper.selectPage(pageQuery.build(), wrapper);
        return PageResult.build(page.getRecords().stream().map(this::toVo).toList(), page.getTotal());
    }

    @Override
    public OpenAppVo queryById(Long id) {
        DatabusOpenApp app = requireApp(id);
        return toVo(app);
    }

    @Override
    public void insert(OpenAppBo bo) {
        ensureCodeUnique(bo.getAppCode(), null);
        DatabusOpenApp app = new DatabusOpenApp();
        copy(bo, app);
        if (StrUtil.isBlank(app.getAuthType())) {
            app.setAuthType("API_KEY");
        }
        if (StrUtil.isBlank(app.getStatus())) {
            app.setStatus("0");
        }
        if (app.getRateLimit() == null) {
            app.setRateLimit(60);
        }
        appMapper.insert(app);
    }

    @Override
    public void update(OpenAppBo bo) {
        if (bo.getId() == null) {
            throw new ServiceException("应用 id 不能为空");
        }
        DatabusOpenApp app = requireApp(bo.getId());
        ensureCodeUnique(bo.getAppCode(), bo.getId());
        copy(bo, app);
        appMapper.updateById(app);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        requireApp(id);
        appMapper.deleteById(id);
        keyMapper.update(null, Wrappers.<DatabusOpenKey>lambdaUpdate()
            .eq(DatabusOpenKey::getAppId, id)
            .set(DatabusOpenKey::getStatus, "1"));
    }

    @Override
    public List<OpenKeyVo> listKeys(Long appId) {
        requireApp(appId);
        return keyMapper.selectList(Wrappers.<DatabusOpenKey>lambdaQuery()
                .eq(DatabusOpenKey::getAppId, appId)
                .orderByDesc(DatabusOpenKey::getCreateTime))
            .stream().map(this::toKeyVo).toList();
    }

    @Override
    public OpenKeyVo createKey(Long appId, String remark, LocalDateTime expiresAt) {
        if (StrUtil.isBlank(remark)) {
            throw new ServiceException("请填写密钥用途");
        }
        requireApp(appId);
        long keyId = IdUtil.getSnowflakeNextId();
        String secret = RandomUtil.randomString(40);
        DatabusOpenKey key = new DatabusOpenKey();
        key.setId(keyId);
        key.setAppId(appId);
        key.setKeyPrefix("dbk_" + keyId);
        key.setSecretHash(DigestUtil.sha256Hex(secret));
        key.setStatus("0");
        key.setExpiresAt(expiresAt);
        key.setRemark(remark.trim());
        keyMapper.insert(key);
        OpenKeyVo vo = toKeyVo(key);
        vo.setToken("dbk_" + keyId + "_" + secret);
        return vo;
    }

    @Override
    public void revokeKey(Long keyId) {
        DatabusOpenKey key = keyMapper.selectById(keyId);
        if (key == null) {
            throw new ServiceException("密钥不存在");
        }
        keyMapper.update(null, Wrappers.<DatabusOpenKey>lambdaUpdate()
            .eq(DatabusOpenKey::getId, keyId)
            .set(DatabusOpenKey::getStatus, "1"));
    }

    @Override
    public void activateKey(Long keyId) {
        DatabusOpenKey key = keyMapper.selectById(keyId);
        if (key == null) {
            throw new ServiceException("密钥不存在");
        }
        if (key.getExpiresAt() != null && key.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new ServiceException("密钥已过期，请重新签发");
        }
        keyMapper.update(null, Wrappers.<DatabusOpenKey>lambdaUpdate()
            .eq(DatabusOpenKey::getId, keyId)
            .set(DatabusOpenKey::getStatus, "0"));
    }

    @Override
    public void deleteKey(Long keyId) {
        DatabusOpenKey key = keyMapper.selectById(keyId);
        if (key == null) {
            throw new ServiceException("密钥不存在");
        }
        keyMapper.deleteById(keyId);
    }

    @Override
    public PageResult<OpenAuditVo> queryAuditPage(Long appId, String method, Integer status, PageQuery pageQuery) {
        LambdaQueryWrapper<DatabusOpenAudit> wrapper = Wrappers.<DatabusOpenAudit>lambdaQuery()
            .eq(appId != null, DatabusOpenAudit::getAppId, appId)
            .eq(StrUtil.isNotBlank(method), DatabusOpenAudit::getMethod, method)
            .eq(status != null, DatabusOpenAudit::getStatus, status)
            .orderByDesc(DatabusOpenAudit::getCreateTime);
        Page<DatabusOpenAudit> page = auditMapper.selectPage(pageQuery.build(), wrapper);
        return PageResult.build(page.getRecords().stream().map(this::toAuditVo).toList(), page.getTotal());
    }

    private DatabusOpenApp requireApp(Long id) {
        DatabusOpenApp app = id == null ? null : appMapper.selectById(id);
        if (app == null) {
            throw new ServiceException("应用不存在");
        }
        return app;
    }

    private void ensureCodeUnique(String appCode, Long excludeId) {
        boolean exists = appMapper.exists(Wrappers.<DatabusOpenApp>lambdaQuery()
            .eq(DatabusOpenApp::getAppCode, appCode)
            .ne(excludeId != null, DatabusOpenApp::getId, excludeId));
        if (exists) {
            throw new ServiceException("应用编码已存在");
        }
    }

    private void copy(OpenAppBo bo, DatabusOpenApp app) {
        app.setAppCode(bo.getAppCode());
        app.setAppName(bo.getAppName());
        app.setAllowedChains(bo.getAllowedChains());
        app.setScopes(bo.getScopes());
        app.setRateLimit(bo.getRateLimit());
        app.setIpAllowlist(bo.getIpAllowlist());
        app.setAuthType(StrUtil.blankToDefault(bo.getAuthType(), app.getAuthType()));
        app.setStatus(StrUtil.blankToDefault(bo.getStatus(), app.getStatus()));
        app.setRemark(bo.getRemark());
    }

    private OpenAppVo toVo(DatabusOpenApp app) {
        OpenAppVo vo = new OpenAppVo();
        vo.setId(app.getId());
        vo.setAppCode(app.getAppCode());
        vo.setAppName(app.getAppName());
        vo.setAllowedChains(app.getAllowedChains());
        vo.setScopes(app.getScopes());
        vo.setRateLimit(app.getRateLimit());
        vo.setIpAllowlist(app.getIpAllowlist());
        vo.setAuthType(app.getAuthType());
        vo.setStatus(app.getStatus());
        vo.setRemark(app.getRemark());
        return vo;
    }

    private OpenAuditVo toAuditVo(DatabusOpenAudit audit) {
        OpenAuditVo vo = new OpenAuditVo();
        vo.setId(audit.getId());
        vo.setRequestId(audit.getRequestId());
        vo.setAppId(audit.getAppId());
        vo.setKeyId(audit.getKeyId());
        vo.setMethod(audit.getMethod());
        vo.setPath(audit.getPath());
        vo.setStatus(audit.getStatus());
        vo.setLatency(audit.getLatency());
        vo.setIp(audit.getIp());
        vo.setErrorMsg(audit.getErrorMsg());
        vo.setCreateTime(audit.getCreateTime());
        return vo;
    }

    private OpenKeyVo toKeyVo(DatabusOpenKey key) {
        OpenKeyVo vo = new OpenKeyVo();
        vo.setId(key.getId());
        vo.setAppId(key.getAppId());
        vo.setKeyPrefix(key.getKeyPrefix());
        vo.setStatus(key.getStatus());
        vo.setExpiresAt(key.getExpiresAt());
        vo.setLastUsedAt(key.getLastUsedAt());
        vo.setCreateTime(key.getCreateTime());
        vo.setRemark(key.getRemark());
        return vo;
    }

}