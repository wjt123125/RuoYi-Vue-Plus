package org.dromara.databus.agent.tool;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.agent.run.AgentRunContext;
import org.dromara.databus.domain.DatabusAgentAttachment;
import org.dromara.databus.domain.DatabusFile;
import org.dromara.databus.domain.vo.DatabusFileVo;
import org.dromara.databus.enums.FileSourceEnum;
import org.dromara.databus.file.DatabusFileAccess;
import org.dromara.databus.mapper.DatabusAgentAttachmentMapper;
import org.dromara.databus.service.IDatabusFileService;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * chain_run 的文件入参组装：把会话附件或已有运行文件写成上下文描述符。
 * <p>
 * 模型只给「路径 + 来源」，字节始终留在对象存储与文件台账，不进模型上下文；
 * 附件按 storageKey 登记为运行文件（不复制字节），目标路径是数组时自动追加。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class AgentChainRunFileSupport {

    /**
     * 工具结果最多回传的输出文件数，避免长链路产物撑爆 16KB 裁剪预算。
     */
    private static final int MAX_OUTPUT_FILES = 20;

    private static final String STATUS_READY = "READY";

    private final DatabusAgentAttachmentMapper attachmentMapper;

    private final IDatabusFileService fileService;

    private final ObjectMapper objectMapper = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /**
     * 解析文件入参并把描述符写入 payload。
     *
     * @param context     当前 run 上下文
     * @param payloadJson 原始试跑入参
     * @param inputs      文件入参清单
     * @return 组装后的入参、文件摘要与本次引用的文件 id
     */
    public PreparedRequest prepare(AgentRunContext context, String payloadJson, List<FileInput> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            return new PreparedRequest(payloadJson, List.of(), Set.of());
        }
        Map<String, Object> root = StringUtils.hasText(payloadJson) ? readMap(payloadJson) : null;
        if (root == null) {
            root = new LinkedHashMap<>();
        }
        List<ResolvedFile> resolved = new ArrayList<>();
        Set<Long> inputIds = new LinkedHashSet<>();
        for (FileInput input : inputs) {
            if (input == null) {
                continue;
            }
            String path = input.path();
            if (!StringUtils.hasText(path)) {
                throw new ServiceException("files[].path 不能为空");
            }
            if ((input.attachmentId() == null) == (input.fileId() == null)) {
                throw new ServiceException("files[] 必须且只能给 attachmentId 或 fileId 之一（path=" + path + "）");
            }
            DatabusFileVo file = input.attachmentId() != null
                ? registerAttachment(context, input.attachmentId())
                : existingFile(context, input.fileId());
            inject(root, path, DatabusFileAccess.descriptor(file.getId()));
            resolved.add(new ResolvedFile(path, file.getFileName(), file.getFileSize()));
            inputIds.add(file.getId());
        }
        try {
            return new PreparedRequest(objectMapper.writeValueAsString(root), resolved, inputIds);
        } catch (Exception e) {
            throw new ServiceException("payloadJson 序列化失败：" + e.getMessage());
        }
    }

    /**
     * 从执行上下文里收集本次新产出的文件描述符。
     * <p>
     * 只回 {@code {fileId, fileName, mimeType, size, downloadUrl}}，排除本次入参引用的文件。
     *
     * @param contextJson 执行结果上下文
     * @param inputIds    本次入参文件 id
     * @return 输出文件清单
     */
    public List<Map<String, Object>> outputFiles(String contextJson, Set<Long> inputIds, Long ownerUserId) {
        if (!StringUtils.hasText(contextJson)) {
            return List.of();
        }
        Map<?, ?> root;
        try {
            root = objectMapper.readValue(contextJson, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
        Set<Long> ids = new LinkedHashSet<>();
        collect(root, ids);
        List<Map<String, Object>> files = new ArrayList<>();
        for (Long id : ids) {
            if ((inputIds != null && inputIds.contains(id)) || files.size() >= MAX_OUTPUT_FILES) {
                continue;
            }
            DatabusFile row;
            try {
                row = fileService.meta(id);
            } catch (RuntimeException e) {
                continue;
            }
            // 执行线程没有登录态，产物创建人落成系统占位；归到发起人后才能被其下载/复用
            fileService.claimOwner(row.getId(), ownerUserId);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("fileId", String.valueOf(row.getId()));
            item.put("fileName", row.getFileName());
            item.put("mimeType", row.getMimeType());
            item.put("size", row.getFileSize());
            item.put("downloadUrl", "/databus/file/" + row.getId() + "/content");
            files.add(item);
        }
        return files;
    }

    /**
     * 会话附件转运行文件：只登记 storageKey，不复制字节。
     */
    private DatabusFileVo registerAttachment(AgentRunContext context, Long attachmentId) {
        DatabusAgentAttachment row = attachmentMapper.selectById(attachmentId);
        if (row == null) {
            throw new ServiceException("附件不存在：" + attachmentId);
        }
        if (StringUtils.hasText(row.getConversationId())
            && !row.getConversationId().equals(context.conversationId())) {
            throw new ServiceException("无权引用该附件");
        }
        if (context.userId() != null && row.getCreateBy() != null && !context.userId().equals(row.getCreateBy())) {
            throw new ServiceException("无权引用该附件");
        }
        DatabusFileVo vo = fileService.register(row.getStorageKey(), row.getOriginalName(), row.getMimeType(),
            row.getFileSize() == null ? 0L : row.getFileSize(), row.getContentHash(), FileSourceEnum.AGENT);
        fileService.claimOwner(vo.getId(), context.userId());
        return vo;
    }

    /**
     * 已有运行文件：直接引用，并校验归属、可用与时效。
     */
    private DatabusFileVo existingFile(AgentRunContext context, Long fileId) {
        DatabusFile row = fileService.meta(fileId);
        if (!STATUS_READY.equalsIgnoreCase(row.getStatus())) {
            throw new ServiceException("文件不可用：" + row.getFileName());
        }
        if (row.getExpireTime() != null && row.getExpireTime().isBefore(LocalDateTime.now())) {
            throw new ServiceException("文件已过期：" + row.getFileName());
        }
        if (context.userId() != null && row.getCreateBy() != null && !context.userId().equals(row.getCreateBy())) {
            throw new ServiceException("无权引用该文件");
        }
        DatabusFileVo vo = new DatabusFileVo();
        vo.setId(row.getId());
        vo.setFileName(row.getFileName());
        vo.setMimeType(row.getMimeType());
        vo.setFileSize(row.getFileSize());
        vo.setSha256(row.getSha256());
        vo.setSource(row.getSource());
        vo.setStatus(row.getStatus());
        vo.setExpireTime(row.getExpireTime());
        return vo;
    }

    /**
     * 解析 payload 为对象；非对象或非法 JSON 直接拒绝。
     */
    private Map<String, Object> readMap(String json) {
        try {
            Map<String, Object> map = objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
            });
            if (map == null) {
                throw new ServiceException("payloadJson 必须是 JSON 对象");
            }
            return map;
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceException("payloadJson 不是合法 JSON：" + e.getMessage());
        }
    }

    /**
     * 把描述符写入 payload 的指定路径；目标为数组时追加。
     *
     * @param root       上下文根
     * @param rawPath    路径，如 $.request.files、$.request.file、$.files[]
     * @param descriptor 文件描述符
     */
    private static void inject(Map<String, Object> root, String rawPath, Map<String, Object> descriptor) {
        String path = rawPath.trim();
        String rest = path.startsWith("$") ? path.substring(1) : path;
        if (rest.startsWith(".")) {
            rest = rest.substring(1);
        }
        if (rest.isEmpty()) {
            throw new ServiceException("files[].path 必须指向具体字段：" + rawPath);
        }
        String[] segments = rest.split("\\.");
        Object current = root;
        for (int i = 0; i < segments.length; i++) {
            String segment = segments[i];
            boolean append = segment.endsWith("[]");
            if (append) {
                segment = segment.substring(0, segment.length() - 2);
            }
            if (!StringUtils.hasText(segment)) {
                throw new ServiceException("files[].path 不合法：" + rawPath);
            }
            boolean last = i == segments.length - 1;
            if (!(current instanceof Map<?, ?>)) {
                throw new ServiceException("files[].path 不支持数组下标：" + rawPath);
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) current;
            if (last) {
                Object existing = map.get(segment);
                if (append || existing instanceof List<?>) {
                    List<Object> list = existing instanceof List<?> existingList
                        ? castList(existingList) : new ArrayList<>();
                    list.add(descriptor);
                    map.put(segment, list);
                } else {
                    map.put(segment, descriptor);
                }
                return;
            }
            Object next = map.get(segment);
            if (!(next instanceof Map<?, ?>) && !(next instanceof List<?>)) {
                next = segments[i + 1].endsWith("[]") ? new ArrayList<>() : new LinkedHashMap<String, Object>();
                map.put(segment, next);
            }
            current = next;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Object> castList(List<?> list) {
        return (List<Object>) list;
    }

    /**
     * 递归收集上下文中的文件描述符。
     */
    private static void collect(Object value, Set<Long> out) {
        if (value instanceof Map<?, ?> map) {
            Long fileId = DatabusFileAccess.fileIdOf(value);
            if (fileId != null) {
                out.add(fileId);
                return;
            }
            map.values().forEach(item -> collect(item, out));
            return;
        }
        if (value instanceof Collection<?> collection) {
            collection.forEach(item -> collect(item, out));
        }
    }

    /**
     * chain_run 的文件入参：路径 + 来源（会话附件或已有文件）。
     *
     * @param path         上下文路径
     * @param attachmentId 会话附件 id
     * @param fileId       已有运行文件 id
     */
    public record FileInput(String path, Long attachmentId, Long fileId) {
    }

    /**
     * 组装结果。
     *
     * @param payloadJson   写入描述符后的入参 JSON
     * @param files         文件摘要（审批卡展示用）
     * @param inputFileIds  本次入参引用的文件 id
     */
    public record PreparedRequest(String payloadJson, List<ResolvedFile> files, Set<Long> inputFileIds) {
    }

    /**
     * 文件摘要，只含展示信息。
     *
     * @param path     写入路径
     * @param fileName 文件名
     * @param fileSize 字节数
     */
    public record ResolvedFile(String path, String fileName, Long fileSize) {
    }

}