package org.dromara.databus.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.databus.agent.attachment.DatabusAttachmentTypeRegistry;
import org.dromara.databus.domain.vo.DatabusAgentAttachmentVo;
import org.dromara.databus.domain.vo.DatabusAttachmentTypeVo;
import org.dromara.databus.service.IDatabusAgentAttachmentService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 会话附件控制器：图片 / 文档上传、查询与撤回。
 * <p>
 * 上传与对话分离：先拿附件 id，发消息时把 {@code media.attachmentId} 放进上下文卡片，
 * 后端回放时按 id 取解析结果。这样切换会话、刷新页面都不会重复上传或重新解析。
 *
 * @author databus
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/databus/agent/attachment")
public class DatabusAgentAttachmentController {

    private final IDatabusAgentAttachmentService attachmentService;
    private final DatabusAttachmentTypeRegistry typeRegistry;

    /**
     * 允许上传的类型与限额；前端 accept 与单文件校验都取这份配置。
     *
     * @return 类型清单
     */
    @GetMapping("/types")
    public R<List<DatabusAttachmentTypeVo>> types() {
        return R.ok(typeRegistry.catalog());
    }

    /**
     * 上传一个附件。
     *
     * @param file           文件
     * @param conversationId 会话 id，可为空
     * @return 附件信息
     */
    @PostMapping("/upload")
    public R<DatabusAgentAttachmentVo> upload(@RequestPart("file") MultipartFile file,
                                       @RequestParam(required = false) String conversationId) {
        return R.ok(attachmentService.upload(file, conversationId));
    }

    /**
     * 查询附件详情。
     *
     * @param id 主键
     * @return 附件信息
     */
    @GetMapping("/{id}")
    public R<DatabusAgentAttachmentVo> detail(@PathVariable Long id) {
        return R.ok(attachmentService.get(id));
    }

    /**
     * 重新解析文档附件（解析失败或卡在 PARSING 时）。
     *
     * @param id 主键
     * @return 重新进入 PARSING 的附件信息
     */
    @PostMapping("/{id}/retry")
    public R<DatabusAgentAttachmentVo> retry(@PathVariable Long id) {
        return R.ok(attachmentService.retry(id));
    }

    /**
     * 读取附件原文件（缩略图 / 大图预览用）。
     * <p>
     * 对象存储是私有的，不对外暴露签名地址，统一由后端校验归属后转发字节；
     * 图片用 {@code inline} 让浏览器直接显示，不触发下载。
     *
     * @param id 主键
     * @return 文件字节
     */
    @GetMapping("/{id}/content")
    public ResponseEntity<byte[]> content(@PathVariable Long id) {
        IDatabusAgentAttachmentService.AttachmentContent content = attachmentService.content(id);
        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(content.mimeType());
        } catch (RuntimeException e) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        ContentDisposition disposition = ContentDisposition.inline()
            .filename(content.fileName(), StandardCharsets.UTF_8)
            .build();
        return ResponseEntity.ok()
            .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .contentType(mediaType)
            .contentLength(content.bytes().length)
            .body(content.bytes());
    }

    /**
     * 撤回附件。
     *
     * @param id 主键
     * @return 操作结果
     */
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        attachmentService.delete(id);
        return R.ok();
    }

    /**
     * 手动触发过期清理（定时任务之外的兜底入口）。
     *
     * @return 处理条数
     */
    @PostMapping("/cleanup")
    public R<Integer> cleanup() {
        return R.ok(attachmentService.cleanup());
    }
}