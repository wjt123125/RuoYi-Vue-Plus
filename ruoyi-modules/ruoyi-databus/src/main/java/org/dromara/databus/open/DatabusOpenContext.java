package org.dromara.databus.open;

import java.util.Set;

/**
 * 开放接口调用上下文：鉴权通过后由过滤器写入，供控制器与审计使用。
 *
 * @param requestId   请求 id
 * @param appId       应用 id
 * @param appCode     应用编码
 * @param keyId       密钥 id
 * @param scopes      授权范围
 * @param allowedChains 允许执行的链路编码；空集合表示不限制
 * @param authType    鉴权方式
 * @param tenantId    应用所属租户
 * @param secret      明文 secret，仅 HMAC 签名校验使用，不进日志
 * @author databus
 */
public record DatabusOpenContext(String requestId, Long appId, String appCode, Long keyId,
                                 Set<String> scopes, Set<String> allowedChains, String authType,
                                 Long tenantId, String secret) {

    /**
     * 是否具备某项授权范围；范围为空表示全部开放。
     */
    public boolean hasScope(String scope) {
        return scopes == null || scopes.isEmpty() || scopes.contains(scope);
    }

    /**
     * 是否允许执行指定链路；白名单为空或含 * 表示全部允许。
     */
    public boolean allowsChain(String chainCode) {
        return allowedChains == null || allowedChains.isEmpty()
            || allowedChains.contains("*") || allowedChains.contains(chainCode);
    }

}