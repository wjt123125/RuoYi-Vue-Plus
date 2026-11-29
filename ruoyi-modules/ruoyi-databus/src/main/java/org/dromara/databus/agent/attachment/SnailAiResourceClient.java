package org.dromara.databus.agent.attachment;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.aizuda.snail.ai.common.openapi.dto.OpenApiResourceResponse;
import com.aizuda.snail.ai.common.openapi.dto.OpenApiResourceUploadRequest;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * SnailAI OpenAPI 资源上传客户端（图片专用）。
 * <p>
 * SnailAI 的 {@code snail-ai-openapi-core} 里没有 Resource Client，只有 Agent/Chat/
 * Conversation/Embed/User 五个，所以这里按 {@code OpenApiHttpInvokeHandler} 的同一个契约
 * 自行发 HTTP：JSON + base64 {@code content}，头带 {@code Snail-Ai-App-Id} / {@code Snail-Ai-Token}。
 *
 * @author databus
 */
@Slf4j
@Component
public class SnailAiResourceClient {

    private static final String UPLOAD_PATH = "/openapi/v1/resource/upload";
    private static final String CONTENT_TYPE = "application/json";
    private static final String HEADER_APP_ID = "Snail-Ai-App-Id";
    private static final String HEADER_TOKEN = "Snail-Ai-Token";
    private static final int TIMEOUT_MILLIS = 60_000;
    private static final int STATUS_SUCCESS = 1;

    @Value("${snail-ai.open-api.enabled:false}")
    private boolean enabled;

    @Value("${snail-ai.open-api.https:false}")
    private boolean https;

    @Value("${snail-ai.open-api.server-host:${snail-ai.server.host:127.0.0.1}}")
    private String host;

    @Value("${snail-ai.open-api.web-port:${snail-ai.server.port:8900}}")
    private int port;

    @Value("${snail-ai.open-api.prefix:snail-ai}")
    private String prefix;

    @Value("${snail-ai.app-id:}")
    private String appId;

    @Value("${snail-ai.token:}")
    private String token;

    /**
     * 上传一份字节到 SnailAI 资源库。
     *
     * @param content      文件字节
     * @param openId       资源 owner（必须与随后发起对话的 openId 一致）
     * @param originalName 原始文件名
     * @param bizType      业务类型，建议 {@code ATTACHMENT}，避免默认 {@code CHAT_IMAGE}
     * @return SnailAI 返回的资源信息
     */
    public OpenApiResourceResponse upload(byte[] content, String openId, String originalName, String bizType) {
        if (!enabled) {
            throw new ServiceException("SnailAI OpenAPI 未启用，无法上传图片附件");
        }
        OpenApiResourceUploadRequest request = new OpenApiResourceUploadRequest();
        request.setOpenId(openId);
        request.setOriginalName(originalName);
        request.setFileSize((long) content.length);
        request.setContent(content);
        request.setBizType(bizType);

        HttpResponse response;
        try {
            response = HttpRequest.post(baseUrl() + UPLOAD_PATH)
                .header("Content-Type", CONTENT_TYPE)
                .header(HEADER_APP_ID, appId)
                .header(HEADER_TOKEN, token)
                .body(JsonUtils.toJsonString(request))
                .timeout(TIMEOUT_MILLIS)
                .execute();
        } catch (Exception e) {
            throw new ServiceException("上传图片到 SnailAI 失败：" + e.getMessage());
        }
        if (!response.isOk()) {
            throw new ServiceException("上传图片到 SnailAI 失败，httpStatus=" + response.getStatus());
        }
        JSONObject body = JSONUtil.parseObj(response.body());
        if (body.getInt("status", 0) != STATUS_SUCCESS) {
            throw new ServiceException("上传图片到 SnailAI 失败：" + body.getStr("message", "未知错误"));
        }
        JSONObject data = body.getJSONObject("data");
        if (data == null) {
            throw new ServiceException("上传图片到 SnailAI 失败：响应缺少 data");
        }
        return data.toBean(OpenApiResourceResponse.class);
    }

    private String baseUrl() {
        String scheme = https ? "https://" : "http://";
        String safePrefix = prefix == null ? "" : prefix.trim();
        if (safePrefix.startsWith("/")) {
            safePrefix = safePrefix.substring(1);
        }
        if (safePrefix.endsWith("/")) {
            safePrefix = safePrefix.substring(0, safePrefix.length() - 1);
        }
        return scheme + host + ":" + port + (safePrefix.isEmpty() ? "" : "/" + safePrefix);
    }
}