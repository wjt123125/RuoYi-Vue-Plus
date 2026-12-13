package org.dromara.databus.service;

import org.dromara.common.core.domain.PageResult;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.databus.domain.bo.OpenAppBo;
import org.dromara.databus.domain.vo.OpenAppVo;
import org.dromara.databus.domain.vo.OpenAuditVo;
import org.dromara.databus.domain.vo.OpenKeyVo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 开放应用管理：应用 CRUD 与密钥签发/吊销。
 *
 * @author databus
 */
public interface IDatabusOpenAppService {

    /**
     * 分页查询应用。
     *
     * @param bo        查询条件
     * @param pageQuery 分页
     * @return 分页结果
     */
    PageResult<OpenAppVo> queryPageList(OpenAppBo bo, PageQuery pageQuery);

    /**
     * 查询应用详情。
     *
     * @param id 应用 id
     * @return 应用信息
     */
    OpenAppVo queryById(Long id);

    /**
     * 新增应用。
     *
     * @param bo 入参
     */
    void insert(OpenAppBo bo);

    /**
     * 修改应用。
     *
     * @param bo 入参
     */
    void update(OpenAppBo bo);

    /**
     * 删除应用（逻辑删除）。
     *
     * @param id 应用 id
     */
    void delete(Long id);

    /**
     * 查询应用的密钥列表（不含明文）。
     *
     * @param appId 应用 id
     * @return 密钥列表
     */
    List<OpenKeyVo> listKeys(Long appId);

    /**
     * 签发新密钥，明文令牌只在返回值中出现一次。
     *
     * @param appId     应用 id
     * @param remark    备注
     * @param expiresAt 过期时间，可空表示长期
     * @return 密钥信息（含明文令牌）
     */
    OpenKeyVo createKey(Long appId, String remark, LocalDateTime expiresAt);

    /**
     * 吊销密钥。
     *
     * @param keyId 密钥 id
     */
    void revokeKey(Long keyId);

    /**
     * 重新激活已吊销的密钥（已过期的密钥不允许激活）。
     *
     * @param keyId 密钥 id
     */
    void activateKey(Long keyId);

    /**
     * 删除密钥（逻辑删除，删除后不再出现在列表中）。
     *
     * @param keyId 密钥 id
     */
    void deleteKey(Long keyId);

    /**
     * 分页查询调用审计（只读）。
     *
     * @param appId     应用 id，可空表示全部
     * @param method    HTTP 方法，可空
     * @param status    HTTP 状态码，可空
     * @param pageQuery 分页
     * @return 审计分页结果
     */
    PageResult<OpenAuditVo> queryAuditPage(Long appId, String method, Integer status, PageQuery pageQuery);

}
