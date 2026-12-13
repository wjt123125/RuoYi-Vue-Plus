package org.dromara.databus.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.hutool.core.util.StrUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.PageResult;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.databus.domain.bo.OpenAppBo;
import org.dromara.databus.domain.vo.OpenAppVo;
import org.dromara.databus.domain.vo.OpenAuditVo;
import org.dromara.databus.domain.vo.OpenKeyVo;
import org.dromara.databus.service.IDatabusOpenAppService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 开放应用管理接口（平台登录态 + 权限控制）。
 * <p>
 * 与 {@code /databus/open/**} 的令牌鉴权完全隔离：这里只负责应用授权与密钥签发。
 *
 * @author databus
 */
@Validated
@RestController
@RequestMapping("/databus/open-admin/apps")
@RequiredArgsConstructor
public class DatabusOpenAppController {

    private final IDatabusOpenAppService openAppService;

    /**
     * 分页查询应用。
     */
    @SaCheckPermission("databus:open:list")
    @GetMapping("/list")
    public R<PageResult<OpenAppVo>> list(OpenAppBo bo, PageQuery pageQuery) {
        return R.ok(openAppService.queryPageList(bo, pageQuery));
    }

    /**
     * 查询应用详情。
     */
    @SaCheckPermission("databus:open:list")
    @GetMapping("/{id}")
    public R<OpenAppVo> getInfo(@PathVariable Long id) {
        return R.ok(openAppService.queryById(id));
    }

    /**
     * 新增应用。
     */
    @SaCheckPermission("databus:open:add")
    @PostMapping
    public R<Void> add(@Valid @RequestBody OpenAppBo bo) {
        openAppService.insert(bo);
        return R.ok();
    }

    /**
     * 修改应用。
     */
    @SaCheckPermission("databus:open:edit")
    @PutMapping
    public R<Void> edit(@Valid @RequestBody OpenAppBo bo) {
        openAppService.update(bo);
        return R.ok();
    }

    /**
     * 删除应用。
     */
    @SaCheckPermission("databus:open:edit")
    @DeleteMapping("/{id}")
    public R<Void> remove(@PathVariable Long id) {
        openAppService.delete(id);
        return R.ok();
    }

    /**
     * 查询应用的密钥列表。
     */
    @SaCheckPermission("databus:open:list")
    @GetMapping("/{appId}/keys")
    public R<List<OpenKeyVo>> keys(@PathVariable Long appId) {
        return R.ok(openAppService.listKeys(appId));
    }

    /**
     * 签发新密钥；明文令牌只在本次响应返回。
     *
     * @param appId     应用 id
     * @param remark    用途备注，必填
     * @param expiresAt 过期时间（yyyy-MM-dd 或 yyyy-MM-ddTHH:mm:ss），可空
     */
    @SaCheckPermission("databus:open:key")
    @PostMapping("/{appId}/keys")
    public R<OpenKeyVo> createKey(@PathVariable Long appId,
                                  @RequestParam String remark,
                                  @RequestParam(required = false) String expiresAt) {
        return R.ok(openAppService.createKey(appId, remark, parseExpiresAt(expiresAt)));
    }

    /**
     * 吊销密钥。
     */
    @SaCheckPermission("databus:open:key")
    @PostMapping("/keys/{keyId}/revoke")
    public R<Void> revokeKey(@PathVariable Long keyId) {
        openAppService.revokeKey(keyId);
        return R.ok();
    }

    /**
     * 重新激活已吊销的密钥。
     */
    @SaCheckPermission("databus:open:key")
    @PostMapping("/keys/{keyId}/activate")
    public R<Void> activateKey(@PathVariable Long keyId) {
        openAppService.activateKey(keyId);
        return R.ok();
    }

    /**
     * 删除密钥（逻辑删除）。
     */
    @SaCheckPermission("databus:open:key")
    @DeleteMapping("/keys/{keyId}")
    public R<Void> deleteKey(@PathVariable Long keyId) {
        openAppService.deleteKey(keyId);
        return R.ok();
    }

    /**
     * 分页查询调用审计（只读）。
     */
    @SaCheckPermission("databus:open:list")
    @GetMapping("/audits")
    public R<PageResult<OpenAuditVo>> audits(@RequestParam(required = false) Long appId,
                                             @RequestParam(required = false) String method,
                                             @RequestParam(required = false) Integer status,
                                             PageQuery pageQuery) {
        return R.ok(openAppService.queryAuditPage(appId, method, status, pageQuery));
    }

    private LocalDateTime parseExpiresAt(String value) {
        if (StrUtil.isBlank(value)) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > 10
            ? LocalDateTime.parse(trimmed.replace(' ', 'T'))
            : LocalDate.parse(trimmed).atStartOfDay();
    }

}