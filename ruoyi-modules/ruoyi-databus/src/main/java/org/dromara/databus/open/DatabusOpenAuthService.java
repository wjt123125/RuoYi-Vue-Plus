package org.dromara.databus.open;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.databus.domain.DatabusOpenApp;
import org.dromara.databus.domain.DatabusOpenKey;
import org.dromara.databus.mapper.DatabusOpenAppMapper;
import org.dromara.databus.mapper.DatabusOpenKeyMapper;
import org.redisson.api.RateType;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 开放接口鉴权：解析令牌、校验应用/密钥状态、IP 白名单、限流与 HMAC 签名。
 * <p>
 * 令牌形态 {@code dbk_<keyId>_<secret>}，数据库只存 secret 的 SHA-256；
 * 每次调用按密钥维度做每分钟限流，HMAC 模式额外校验时间窗与 nonce 防重放。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DatabusOpenAuthService {

    /**
     * HMAC 时间窗（毫秒）。
     */
    private static final long HMAC_WINDOW_MILLIS = 5 * 60 * 1000L;

    /**
     * nonce 防重放缓存时长（秒）。
     */
    private static final long NONCE_TTL_SECONDS = 5 * 60L;

    /**
     * 默认每分钟限流。
     */
    private static final int DEFAULT_RATE_LIMIT = 60;

    private final DatabusOpenKeyMapper keyMapper;

    private final DatabusOpenAppMapper appMapper;

    /**
     * 校验一次开放接口调用。
     *
     * @param authorization 授权头，形如 Bearer dbk_1_secret
     * @param method        HTTP 方法
     * @param path          请求路径（不含查询串）
     * @param bodySha256    请求体 SHA-256（无请求体传空串）
     * @param timestamp     HMAC 时间戳头
     * @param nonce         HMAC 随机串头
     * @param signature     HMAC 签名头
     * @param clientIp      客户端 IP
     * @return 调用上下文
     */
    public DatabusOpenContext authenticate(String authorization, String method, String path, String bodySha256,
                                           String timestamp, String nonce, String signature, String clientIp) {
        String token = resolveToken(authorization);
        KeyParts parts = parseToken(token);
        DatabusOpenKey key = keyMapper.selectById(parts.keyId());
        if (key == null || !"0".equals(key.getStatus())) {
            throw new OpenApiException(401, "密钥不存在或已停用");
        }
        if (key.getExpiresAt() != null && key.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new OpenApiException(401, "密钥已过期");
        }
        if (!constantEquals(sha256Hex(parts.secret()), key.getSecretHash())) {
            throw new OpenApiException(401, "密钥校验失败");
        }
        DatabusOpenApp app = appMapper.selectById(key.getAppId());
        if (app == null || !"0".equals(app.getStatus())) {
            throw new OpenApiException(401, "应用不存在或已停用");
        }
        checkIp(app, clientIp);
        checkRateLimit(key.getId(), app.getRateLimit());
        if ("HMAC".equalsIgnoreCase(app.getAuthType())) {
            verifyHmac(key.getSecretHash(), parts.secret(), method, path, bodySha256, timestamp, nonce, signature);
        }
        touchKey(key.getId());
        return new DatabusOpenContext(
            null,
            app.getId(),
            app.getAppCode(),
            key.getId(),
            parseSet(app.getScopes()),
            parseSet(app.getAllowedChains()),
            app.getAuthType(),
            app.getTenantId(),
            parts.secret()
        );
    }

    /**
     * 判断是否属于 HMAC 鉴权（供过滤器决定需要哪些头）。
     *
     * @param context 调用上下文
     * @return 是否 HMAC
     */
    public boolean isHmac(DatabusOpenContext context) {
        return context != null && "HMAC".equalsIgnoreCase(context.authType());
    }

    private String resolveToken(String authorization) {
        if (StrUtil.isBlank(authorization) || !authorization.startsWith("Bearer ")) {
            throw new OpenApiException(401, "缺少 Authorization: Bearer 令牌");
        }
        return authorization.substring("Bearer ".length()).trim();
    }

    private KeyParts parseToken(String token) {
        if (!token.startsWith("dbk_")) {
            throw new OpenApiException(401, "令牌格式不合法");
        }
        String[] segments = token.split("_", 3);
        if (segments.length != 3 || segments[1].isEmpty() || segments[2].isEmpty()) {
            throw new OpenApiException(401, "令牌格式不合法");
        }
        long keyId;
        try {
            keyId = Long.parseLong(segments[1]);
        } catch (NumberFormatException e) {
            throw new OpenApiException(401, "令牌格式不合法");
        }
        return new KeyParts(keyId, segments[2]);
    }

    private void checkIp(DatabusOpenApp app, String clientIp) {
        String allowlist = app.getIpAllowlist();
        if (StrUtil.isBlank(allowlist)) {
            return;
        }
        boolean allowed = StrUtil.split(allowlist, ',', true, true).stream()
            .anyMatch(entry -> "*".equals(entry) || entry.equals(clientIp)
                || (entry.endsWith("*") && clientIp != null && clientIp.startsWith(entry.substring(0, entry.length() - 1))));
        if (!allowed) {
            throw new OpenApiException(403, "来源 IP 不在白名单内");
        }
    }

    private void checkRateLimit(Long keyId, Integer rateLimit) {
        int limit = rateLimit == null || rateLimit <= 0 ? DEFAULT_RATE_LIMIT : rateLimit;
        long remaining = RedisUtils.rateLimiter("databus:open:rate:" + keyId, RateType.OVERALL, limit, 60);
        if (remaining < 0) {
            throw new OpenApiException(429, "请求过于频繁，请稍后再试");
        }
    }

    private void verifyHmac(String secretHash, String secret, String method, String path, String bodySha256,
                            String timestamp, String nonce, String signature) {
        if (StrUtil.isBlank(timestamp) || StrUtil.isBlank(nonce) || StrUtil.isBlank(signature)) {
            throw new OpenApiException(401, "缺少 HMAC 签名头");
        }
        long ts = parseTimestamp(timestamp);
        if (Math.abs(System.currentTimeMillis() - ts) > HMAC_WINDOW_MILLIS) {
            throw new OpenApiException(401, "签名时间戳已过期");
        }
        String payload = timestamp + "\n" + nonce + "\n" + method + "\n" + path + "\n"
            + (bodySha256 == null ? "" : bodySha256);
        String expected = hmacSha256Hex(resolveHmacKey(secretHash, secret), payload);
        if (!constantEquals(expected, signature.toLowerCase())) {
            throw new OpenApiException(401, "签名校验失败");
        }
        // nonce 防重放：同一密钥同一 nonce 在时间窗内只能使用一次
        String nonceKey = "databus:open:nonce:" + secretHash + ":" + nonce;
        boolean firstUse = RedisUtils.getClient().<String>getBucket(nonceKey)
            .setIfAbsent("1", java.time.Duration.ofSeconds(NONCE_TTL_SECONDS));
        if (!firstUse) {
            throw new OpenApiException(401, "请求重放已拒绝");
        }
    }

    /**
     * HMAC 签名密钥：数据库只有 SHA-256，无法还原明文，故使用「secretHash 作为密钥」的约定，
     * 调用方按同一规则（对本端下发的 token 中 secret 求 SHA-256）计算。
     */
    private String resolveHmacKey(String secretHash, String secret) {
        return StrUtil.isBlank(secret) ? secretHash : sha256Hex(secret);
    }

    private long parseTimestamp(String timestamp) {
        try {
            long value = Long.parseLong(timestamp.trim());
            return value < 10_000_000_000L ? value * 1000 : value;
        } catch (NumberFormatException e) {
            throw new OpenApiException(401, "签名时间戳格式不合法");
        }
    }

    private void touchKey(Long keyId) {
        try {
            keyMapper.update(null, Wrappers.<DatabusOpenKey>lambdaUpdate()
                .eq(DatabusOpenKey::getId, keyId)
                .set(DatabusOpenKey::getLastUsedAt, LocalDateTime.now()));
        } catch (RuntimeException e) {
            log.warn("[databus-open] 更新密钥使用时间失败 keyId={} msg={}", keyId, e.getMessage());
        }
    }

    private static Set<String> parseSet(String value) {
        if (StrUtil.isBlank(value)) {
            return Collections.emptySet();
        }
        Set<String> result = new LinkedHashSet<>();
        Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).forEach(result::add);
        return result;
    }

    private static boolean constantEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String hmacSha256Hex(String key, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] bytes = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 不可用", e);
        }
    }

    /**
     * 解析后的令牌片段。
     */
    private record KeyParts(long keyId, String secret) {
    }

}