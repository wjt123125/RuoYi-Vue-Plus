package org.dromara.databus.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.databus.domain.vo.AgentAttachmentVo;
import org.dromara.databus.service.IAgentAttachmentService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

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
public class AgentAttachmentController {

    private final IAgentAttachmentService attachmentService;

    /**
     * 上传一个附件。
     *
     * @param file           文件
     * @param kind           image / document，为空时按 MIME 推断
     * @param conversationId 会话 id，可为空
     * @return 附件信息
     */
    @PostMapping("/upload")
    public R<AgentAttachmentVo> upload(@RequestPart("file") MultipartFile file,
                                       @RequestParam(required = false) String kind,
                                       @RequestParam(required = false) String conversationId) {
        return R.ok(attachmentService.upload(file, kind, conversationId));
    }

    /**
     * 查询附件详情。
     *
     * @param id 主键
     * @return 附件信息
     */
    @GetMapping("/{id}")
    public R<AgentAttachmentVo> detail(@PathVariable Long id) {
        return R.ok(attachmentService.get(id));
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