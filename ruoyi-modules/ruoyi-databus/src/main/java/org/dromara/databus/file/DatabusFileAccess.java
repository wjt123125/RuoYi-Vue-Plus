package org.dromara.databus.file;

import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.config.properties.DatabusFileProperties;
import org.dromara.databus.context.DatabusContext;
import org.dromara.databus.domain.DatabusFile;
import org.dromara.databus.domain.vo.DatabusFileVo;
import org.dromara.databus.enums.FileDirectionEnum;
import org.dromara.databus.enums.FileSourceEnum;
import org.dromara.databus.executor.trace.ExecutionTrace;
import org.dromara.databus.service.IDatabusFileService;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 运行文件统一访问层：内置组件、Java 源码组件、Groovy 脚本共用同一套读写实现。
 * <p>
 * 上下文只放 {@code {"$file":"<id>"}} 描述符，本类负责把路径上的描述符规整成
 * {@link FileHandle} 清单；句柄只带台账元数据，内容现取现放。产出文件统一走
 * {@link #publish}，由本类落台账、登记执行产物引用并返回描述符。
 * <p>
 * 校验集中在这里做一次：READY 状态、归属、过期、单次执行文件数上限、单文件读取与文本抽取上限。
 * 不提供旧版内联文件（{@code fileName + base64 fileContent}）的任何兼容。
 *
 * @author databus
 */
@Slf4j
public class DatabusFileAccess {

    /**
     * 文件描述符保留键。
     */
    public static final String FILE_REF_KEY = "$file";

    private final DatabusContext context;

    private final IDatabusFileService fileService;

    private final DatabusFileProperties properties;

    /**
     * 元数据缓存：同一执行内同一 id 只查一次台账；不缓存字节。
     */
    private final Map<Long, FileHandle> handles = new LinkedHashMap<>();

    /**
     * 本次执行已触碰的文件 id（读取 + 产出），用于单次执行文件数限额。
     */
    private final Set<Long> touched = new LinkedHashSet<>();

    public DatabusFileAccess(DatabusContext context, IDatabusFileService fileService,
                             DatabusFileProperties properties) {
        this.context = context;
        this.fileService = fileService;
        this.properties = properties;
    }

    /**
     * 读取上下文路径上的文件引用，返回句柄清单。
     * <p>
     * 支持单文件描述符、描述符数组、空值；返回值只含元数据，不触发存储下载。
     * {@code path} 支持两种写法：JSONPath（{@code $.request.files}）或整串表达式
     * （{@code {{ $.request.files }}}）。
     *
     * @param path 上下文路径
     * @return 文件句柄清单；路径为空或不存在时返回空列表
     */
    public List<FileHandle> at(String path) {
        Object value = readPath(path);
        List<Long> ids = new ArrayList<>();
        collect(value, path, ids);
        if (ids.isEmpty()) {
            return List.of();
        }
        registerTouched(ids);
        List<FileHandle> result = new ArrayList<>(ids.size());
        for (Long id : ids) {
            result.add(handle(id));
        }
        return result;
    }

    /**
     * 产出文件：落台账并登记为本次执行 OUTPUT，返回可写入上下文的描述符。
     *
     * @param bytes    文件字节
     * @param fileName 原始文件名
     * @param mimeType MIME 类型
     * @return {@code {"$file":"<id>"}}
     */
    public Map<String, Object> publish(byte[] bytes, String fileName, String mimeType) {
        return publish(bytes, fileName, mimeType, null);
    }

    /**
     * 产出文件并记录上下文路径。
     *
     * @param bytes    文件字节
     * @param fileName 原始文件名
     * @param mimeType MIME 类型
     * @param path     产物写入的上下文路径，可为空
     * @return {@code {"$file":"<id>"}}
     */
    public Map<String, Object> publish(byte[] bytes, String fileName, String mimeType, String path) {
        if (bytes == null) {
            throw new ServiceException("产出文件内容为空");
        }
        DatabusFileVo vo = fileService.store(bytes, fileName, mimeType, FileSourceEnum.EXECUTION);
        Long fileId = vo.getId();
        registerTouched(List.of(fileId));
        Long executionId = currentExecutionId();
        if (executionId != null) {
            fileService.bindToExecution(executionId, fileId, FileDirectionEnum.OUTPUT, path);
        }
        return descriptor(fileId);
    }

    /**
     * 产出文件：从流读取后委托 {@link #publish(byte[], String, String, String)}。
     */
    public Map<String, Object> publish(InputStream input, String fileName, String mimeType, String path) {
        return publish(readAll(input), fileName, mimeType, path);
    }

    /**
     * 构造文件描述符。
     */
    public static Map<String, Object> descriptor(Long fileId) {
        Map<String, Object> descriptor = new LinkedHashMap<>(2);
        descriptor.put(FILE_REF_KEY, String.valueOf(fileId));
        return descriptor;
    }

    /**
     * 取描述符里的 fileId；不是合法描述符时返回 null。
     *
     * @param value 任意值
     * @return fileId 或 null
     */
    public static Long fileIdOf(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return null;
        }
        Object ref = map.get(FILE_REF_KEY);
        if (ref == null) {
            return null;
        }
        return parseId(ref);
    }

    /**
     * 读取路径上的原始值。
     */
    private Object readPath(String path) {
        String normalized = normalizePath(path);
        if (normalized == null) {
            return null;
        }
        try {
            return context.readOptional(normalized);
        } catch (ServiceException e) {
            throw new ServiceException("读取文件路径失败：" + normalized + "，" + e.getMessage(), e);
        }
    }

    /**
     * 路径规整：接受 JSONPath 或整串 {@code {{ }}} 表达式。
     */
    private static String normalizePath(String path) {
        if (path == null) {
            return null;
        }
        String text = path.trim();
        if (text.isEmpty()) {
            return null;
        }
        if (text.startsWith("{{") && text.endsWith("}}")) {
            text = text.substring(2, text.length() - 2).trim();
        }
        if (!text.startsWith("$")) {
            throw new ServiceException("文件路径必须是 JSONPath：" + path);
        }
        return text;
    }

    /**
     * 递归收集描述符 id。
     */
    private void collect(Object value, String path, List<Long> out) {
        if (value == null) {
            return;
        }
        if (value instanceof Map<?, ?> map) {
            if (map.containsKey(FILE_REF_KEY)) {
                Long fileId = fileIdOf(map);
                if (fileId == null) {
                    throw new ServiceException("文件描述符非法：" + path + " -> " + value);
                }
                out.add(fileId);
                return;
            }
            for (Object item : map.values()) {
                collect(item, path, out);
            }
            return;
        }
        if (value instanceof Collection<?> collection) {
            int index = 0;
            for (Object item : collection) {
                collect(item, path + "[" + index + "]", out);
                index++;
            }
            return;
        }
        if (value instanceof String text) {
            Long fileId = parseId(text);
            if (fileId == null && !text.isBlank()) {
                throw new ServiceException("路径不是文件引用：" + path);
            }
            if (fileId != null) {
                out.add(fileId);
            }
        }
    }

    /**
     * 取（并缓存）文件句柄；首次访问时校验存在、可用、归属与过期。
     */
    private FileHandle handle(Long fileId) {
        FileHandle cached = handles.get(fileId);
        if (cached != null) {
            return cached;
        }
        DatabusFile meta = fileService.requireBindable(fileId);
        FileHandle handle = new FileHandle(meta, fileService, properties);
        handle.ensureUsable();
        handles.put(fileId, handle);
        return handle;
    }

    /**
     * 登记本次执行触碰的文件并校验单次执行文件数上限。
     */
    private void registerTouched(Collection<Long> ids) {
        touched.addAll(ids);
        if (touched.size() > properties.getMaxFilesPerRun()) {
            throw new ServiceException("单次执行最多引用 " + properties.getMaxFilesPerRun() + " 个文件");
        }
    }

    /**
     * 当前执行记录 id；试运行等无持久化执行场景返回 null。
     */
    private Long currentExecutionId() {
        ExecutionTrace trace = context.getExecutionTrace();
        return trace == null ? null : trace.getRecordId();
    }

    /**
     * 解析 id：字符串或数字。
     */
    private static Long parseId(Object ref) {
        String text = String.valueOf(ref).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 读取流全部字节（受单文件大小上限约束）。
     */
    private byte[] readAll(InputStream input) {
        if (input == null) {
            throw new ServiceException("产出文件内容为空");
        }
        long maxBytes = (long) properties.getMaxSizeMb() * 1024 * 1024;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        try {
            int len;
            while ((len = input.read(buffer)) != -1) {
                total += len;
                if (total > maxBytes) {
                    throw new ServiceException("产出文件超过 " + properties.getMaxSizeMb() + "MB");
                }
                out.write(buffer, 0, len);
            }
        } catch (IOException e) {
            throw new ServiceException("读取产出文件流失败：" + e.getMessage(), e);
        }
        return out.toByteArray();
    }

}