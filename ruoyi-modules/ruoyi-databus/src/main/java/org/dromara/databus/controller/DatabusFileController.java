package org.dromara.databus.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.databus.config.properties.DatabusFileProperties;
import org.dromara.databus.domain.vo.DatabusFileVo;
import org.dromara.databus.enums.FileSourceEnum;
import org.dromara.databus.service.IDatabusFileService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

/**
 * 链路运行文件控制器：上传、详情、内容读取与撤回。
 * <p>
 * 试运行 / 手动执行弹窗先上传拿 fileId，再把 {@code {"$file":"<id>"}} 写进入参 JSON；
 * 执行期由服务端解析描述符并在组件边界物化，前端与模型上下文都不接触 base64。
 *
 * @author databus
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/databus/file")
public class DatabusFileController {

    private final IDatabusFileService fileService;

    private final DatabusFileProperties fileProperties;

    /**
     * 上传限额：前端选文件后先按此预检，超限文件不发请求，
     * 避免传输层中断连接、业务校验没机会返回具体原因。
     *
     * @return 单文件大小上限（MB）
     */
    @GetMapping("/upload-limit")
    public R<Integer> uploadLimit() {
        return R.ok(fileProperties.getMaxSizeMb());
    }

    /**
     * 上传一个运行文件。
     *
     * @param file 文件
     * @return 文件信息（含可直填上下文的 descriptor）
     */
    @PostMapping("/upload")
    public R<DatabusFileVo> upload(@RequestPart("file") MultipartFile file) {
        return R.ok(fileService.upload(file, FileSourceEnum.UPLOAD));
    }

    /**
     * 查询文件详情。
     *
     * @param id 文件 id
     * @return 文件信息
     */
    @GetMapping("/{id}")
    public R<DatabusFileVo> detail(@PathVariable Long id) {
        return R.ok(fileService.get(id));
    }

    /**
     * 读取文件内容（对象存储私有，统一由后端校验归属后转发字节）。
     *
     * @param id 文件 id
     * @return 文件字节
     */
    @GetMapping("/{id}/content")
    public ResponseEntity<byte[]> content(@PathVariable Long id) {
        IDatabusFileService.FileContent content = fileService.content(id);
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
     * 撤回文件。
     *
     * @param id 文件 id
     * @return 操作结果
     */
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        fileService.delete(id);
        return R.ok();
    }

    /**
     * 手动触发过期清理（定时任务之外的兜底入口）。
     *
     * @return 处理条数
     */
    @SaCheckPermission("databus:execution:remove")
    @PostMapping("/cleanup")
    public R<Integer> cleanup() {
        return R.ok(fileService.cleanup());
    }

}