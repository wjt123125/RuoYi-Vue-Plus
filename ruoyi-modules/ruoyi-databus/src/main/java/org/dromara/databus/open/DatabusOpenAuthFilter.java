package org.dromara.databus.open;

import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.domain.R;
import org.dromara.common.web.filter.RepeatedlyRequestWrapper;
import org.dromara.databus.domain.DatabusOpenAudit;
import org.dromara.databus.mapper.DatabusOpenAuditMapper;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

/**
 * 开放接口鉴权过滤器：仅拦截 {@code /databus/open/**}。
 * <p>
 * 负责令牌鉴权、请求体指纹、审计落库与 {@code X-Request-Id} 响应头；
 * 管理接口 {@code /databus/open-admin/**} 走平台登录态与权限注解，不经过本过滤器。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DatabusOpenAuthFilter extends OncePerRequestFilter {

    private static final String OPEN_PREFIX = "/databus/open/";

    /**
     * 控制器层异常处理后回填的错误信息请求属性：过滤器在 finally 中读取，
     * 避免这些失败在审计表里只留状态码、错误信息为空。
     */
    static final String ERROR_MSG_ATTR = DatabusOpenAuthFilter.class.getName() + ".errorMsg";

    private final DatabusOpenAuthService authService;

    private final DatabusOpenAuditMapper auditMapper;

    private final ObjectMapper objectMapper = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(OPEN_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            chain.doFilter(request, response);
            return;
        }
        String requestId = UUID.randomUUID().toString().replace("-", "");
        response.setHeader("X-Request-Id", requestId);
        long start = System.currentTimeMillis();
        String bodySha256 = null;
        String errorMsg = null;
        DatabusOpenContext context = null;
        HttpServletRequest effectiveRequest = request;
        try {
            if (isJson(request)) {
                if (!(request instanceof RepeatedlyRequestWrapper)) {
                    effectiveRequest = new RepeatedlyRequestWrapper(request, response);
                }
                byte[] body = effectiveRequest.getInputStream().readAllBytes();
                bodySha256 = sha256Hex(body);
            }
            context = authService.authenticate(
                request.getHeader("Authorization"),
                request.getMethod(),
                request.getRequestURI(),
                bodySha256 == null ? "" : bodySha256,
                request.getHeader("X-Timestamp"),
                request.getHeader("X-Nonce"),
                request.getHeader("X-Signature"),
                clientIp(request)
            );
            DatabusOpenContextHolder.set(context);
            chain.doFilter(effectiveRequest, response);
        } catch (OpenApiException e) {
            errorMsg = e.getMessage();
            writeError(response, e.getStatus(), e.getMessage());
        } catch (Exception e) {
            errorMsg = e.getMessage();
            log.error("[databus-open] 请求处理异常 path={} requestId={}", request.getRequestURI(), requestId, e);
            if (!response.isCommitted()) {
                writeError(response, 500, "服务内部错误");
            }
        } finally {
            DatabusOpenContextHolder.clear();
            if (errorMsg == null) {
                Object handled = request.getAttribute(ERROR_MSG_ATTR);
                if (handled != null) {
                    errorMsg = handled.toString();
                }
            }
            audit(requestId, context, request, response, bodySha256, errorMsg, System.currentTimeMillis() - start);
        }
    }

    private void writeError(HttpServletResponse response, int status, String message) {
        if (response.isCommitted()) {
            return;
        }
        try {
            response.setStatus(status);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(objectMapper.writeValueAsString(R.fail(status, message)));
        } catch (IOException e) {
            log.warn("[databus-open] 写响应失败 status={} msg={}", status, e.getMessage());
        }
    }

    private void audit(String requestId, DatabusOpenContext context, HttpServletRequest request,
                       HttpServletResponse response, String bodySha256, String errorMsg, long latency) {
        try {
            DatabusOpenAudit audit = new DatabusOpenAudit();
            audit.setRequestId(requestId);
            if (context != null) {
                audit.setAppId(context.appId());
                audit.setKeyId(context.keyId());
            }
            audit.setMethod(request.getMethod());
            audit.setPath(StrUtil.maxLength(request.getRequestURI(), 255));
            audit.setStatus(response.getStatus());
            audit.setLatency(latency);
            audit.setIp(StrUtil.maxLength(clientIp(request), 64));
            audit.setBodySha256(bodySha256);
            audit.setErrorMsg(StrUtil.maxLength(errorMsg, 500));
            auditMapper.insert(audit);
        } catch (RuntimeException e) {
            log.warn("[databus-open] 审计落库失败 requestId={} msg={}", requestId, e.getMessage());
        }
    }

    private static boolean isJson(HttpServletRequest request) {
        String contentType = request.getContentType();
        return contentType != null && contentType.toLowerCase().contains(MediaType.APPLICATION_JSON_VALUE);
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StrUtil.isNotBlank(forwarded) && !"unknown".equalsIgnoreCase(forwarded)) {
            return forwarded.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (StrUtil.isNotBlank(realIp) && !"unknown".equalsIgnoreCase(realIp)) {
            return realIp.trim();
        }
        return request.getRemoteAddr();
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

}