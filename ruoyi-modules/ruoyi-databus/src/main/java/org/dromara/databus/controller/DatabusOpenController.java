package org.dromara.databus.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.databus.domain.bo.OpenExecuteBo;
import org.dromara.databus.domain.vo.OpenExecuteVo;
import org.dromara.databus.domain.vo.OpenFileVo;
import org.dromara.databus.service.IDatabusFileService.FileContent;
import org.dromara.databus.service.IDatabusOpenApiService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 对外开放接口：外部应用上传文件、执行链路、查询结果、下载产物。
 * <p>
 * 鉴权由 {@code DatabusOpenAuthFilter} 统一完成，不依赖平台登录态；
 * 请求与响应均不出现文件字节，文件只以 id 与下载地址流转。
 *
 * @author databus
 */
@Validated
@RestController
@RequestMapping("/databus/open")
@RequiredArgsConstructor
public class DatabusOpenController {

    private final IDatabusOpenApiService openApiService;

    /**
     * 上传运行文件。
     *
     * @param file 文件
     * @return 文件信息（含 {"$file":"<id>"} 描述符）
     */
    @PostMapping(value = "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<OpenFileVo> upload(@RequestParam("file") MultipartFile file) {
        return R.ok(openApiService.upload(file));
    }

    /**
     * 执行已发布链路。
     *
     * @param bo 执行入参
     * @return 同步结果或异步任务信息
     */
    @PostMapping("/executions")
    public R<OpenExecuteVo> execute(@Valid @RequestBody OpenExecuteBo bo) {
        return R.ok(openApiService.execute(bo));
    }

    /**
     * 按执行记录 id 查询结果。
     *
     * @param id 执行记录 id
     * @return 执行结果
     */
    @GetMapping("/executions/{id}")
    public R<OpenExecuteVo> getExecution(@PathVariable Long id) {
        return R.ok(openApiService.getExecution(id));
    }

    /**
     * 按异步任务 id 查询结果。
     *
     * @param taskId 任务 id
     * @return 执行结果
     */
    @GetMapping("/tasks/{taskId}")
    public R<OpenExecuteVo> getTask(@PathVariable String taskId) {
        return R.ok(openApiService.getTask(taskId));
    }

    /**
     * 下载执行关联的文件。
     *
     * @param id 文件 id
     * @return 文件字节
     */
    @GetMapping("/files/{id}/content")
    public ResponseEntity<byte[]> download(@PathVariable Long id) {
        FileContent content = openApiService.download(id);
        String fileName = content.fileName() == null ? ("file-" + id) : content.fileName();
        String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
        MediaType mediaType = MediaType.APPLICATION_OCTET_STREAM;
        if (content.mimeType() != null) {
            try {
                mediaType = MediaType.parseMediaType(content.mimeType());
            } catch (RuntimeException ignored) {
                // 非法 MIME 回落到二进制流
            }
        }
        return ResponseEntity.ok()
            .contentType(mediaType)
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
            .body(content.bytes());
    }

}