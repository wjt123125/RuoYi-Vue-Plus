package org.dromara.databus.file;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.databus.config.properties.DatabusFileProperties;
import org.dromara.databus.domain.vo.DatabusFileVo;
import org.dromara.databus.enums.FileDirectionEnum;
import org.dromara.databus.enums.FileSourceEnum;
import org.dromara.databus.service.IDatabusFileService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 执行产物文件化：把组件写入上下文的旧版内联文件对象
 * （{@code fileName + base64 fileContent}）在写入边界转成 {@code {"$file":"<id>"}} 描述符，
 * 字节落到私有对象存储并登记为本次执行的 OUTPUT 文件。
 * <p>
 * 这样存量脚本（fileDownload、AI 产物等）无需改造，执行记录与上下文快照里也不会出现大段 base64。
 * 内容超限或登记失败时保留原内联内容，保证执行不中断（与旧行为兼容）。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FileOutputService {

    private static final String FILE_NAME_KEY = "fileName";

    private static final String FILE_CONTENT_KEY = "fileContent";

    private static final String MIME_TYPE_KEY = "mimeType";

    private final IDatabusFileService fileService;

    private final DatabusFileProperties properties;

    /**
     * 递归扫描待写值，把内联文件对象替换为描述符。
     *
     * @param value       待写入的值
     * @param executionId 执行记录 id，可为空（试运行无执行记录）
     * @param path        写入的上下文路径（记录到执行文件关联，便于输出清单）
     * @return 替换后的值；无内联文件时原样返回同一实例
     */
    public Object capture(Object value, Long executionId, String path) {
        return walk(value, executionId, path);
    }

    private Object walk(Object value, Long executionId, String path) {
        if (value instanceof Map<?, ?> map) {
            if (isInlineFile(map)) {
                return publish(map, executionId, path);
            }
            Map<Object, Object> copy = null;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Object next = walk(entry.getValue(), executionId, childPath(path, ".".concat(String.valueOf(entry.getKey()))));
                if (next != entry.getValue()) {
                    if (copy == null) {
                        copy = new LinkedHashMap<>();
                        map.forEach(copy::put);
                    }
                    copy.put(entry.getKey(), next);
                }
            }
            return copy == null ? map : copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = null;
            for (int i = 0; i < list.size(); i++) {
                Object item = list.get(i);
                Object next = walk(item, executionId, childPath(path, "[" + i + "]"));
                if (next != item) {
                    if (copy == null) {
                        copy = new ArrayList<>(list);
                    }
                    copy.set(i, next);
                }
            }
            return copy == null ? list : copy;
        }
        return value;
    }

    private String childPath(String parent, String child) {
        return parent == null ? child : parent + child;
    }

    /**
     * 旧版内联文件对象判定：必须同时有非空 fileName 与 fileContent。
     */
    private boolean isInlineFile(Map<?, ?> map) {
        Object name = map.get(FILE_NAME_KEY);
        Object content = map.get(FILE_CONTENT_KEY);
        return name instanceof String fileName && !fileName.isBlank()
            && content instanceof String encoded && !encoded.isBlank();
    }

    /**
     * 落库并返回描述符；失败时退回原对象。
     */
    private Object publish(Map<?, ?> map, Long executionId, String path) {
        String fileName = ((String) map.get(FILE_NAME_KEY)).trim();
        String encoded = (String) map.get(FILE_CONTENT_KEY);
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException e) {
            log.warn("执行产物不是合法 base64，保留内联内容：file={}, path={}", fileName, path);
            return map;
        }
        long maxBytes = (long) properties.getMaxSizeMb() * 1024 * 1024;
        if (bytes.length > maxBytes) {
            log.warn("执行产物超过 {}MB，保留内联内容：file={}, size={}, path={}",
                properties.getMaxSizeMb(), fileName, bytes.length, path);
            return map;
        }
        try {
            String mimeType = map.get(MIME_TYPE_KEY) == null ? null : String.valueOf(map.get(MIME_TYPE_KEY));
            DatabusFileVo vo = fileService.store(bytes, fileName, mimeType, FileSourceEnum.EXECUTION);
            Long fileId = Long.valueOf(String.valueOf(vo.getId()));
            if (executionId != null) {
                fileService.bindToExecution(executionId, fileId, FileDirectionEnum.OUTPUT, path);
            }
            Map<String, Object> descriptor = new LinkedHashMap<>();
            descriptor.put("$file", String.valueOf(vo.getId()));
            return descriptor;
        } catch (Exception e) {
            log.warn("执行产物登记失败，保留内联内容：file={}, path={}, err={}", fileName, path, e.getMessage());
            return map;
        }
    }
}