package org.dromara.databus.file;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.domain.DatabusFile;
import org.dromara.databus.enums.FileStatusEnum;
import org.dromara.databus.service.IDatabusFileService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 运行文件解析器：在组件/表达式边界按需把文件描述符物化为真实内容。
 * <p>
 * 上下文里文件只以 {@code {"$file":"<fileId>"}} 描述符存在。组件要 base64（BPM 文件接口契约）
 * 或要字节（AI 多模态、文本抽取）时，统一走本类，避免把大段 base64 灌进执行记录与模型上下文。
 * <p>
 * 旧链路内联的 {@code {fileName, fileContent, fileSize}} 不需要经过本类，保持原样可用。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class DatabusFileResolver {

    /**
     * 文件描述符保留键。
     */
    public static final String FILE_REF_KEY = "$file";

    private final IDatabusFileService fileService;

    /**
     * 取描述符里的 fileId。
     *
     * @param value 任意值
     * @return fileId；不是合法描述符时返回 null
     */
    public Long fileId(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return null;
        }
        Object ref = map.get(FILE_REF_KEY);
        if (ref == null) {
            return null;
        }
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
     * 读取文件元数据。
     *
     * @param fileId 文件 id
     * @return 台账行
     */
    public DatabusFile meta(Long fileId) {
        DatabusFile file = fileService.meta(fileId);
        if (!FileStatusEnum.READY.getCode().equals(file.getStatus())) {
            throw new ServiceException("文件不可用：" + fileId);
        }
        return file;
    }

    /**
     * 读取文件字节。
     *
     * @param fileId 文件 id
     * @return 字节
     */
    public byte[] read(Long fileId) {
        return fileService.content(fileId).bytes();
    }

    /**
     * 把描述符物化为旧版内联文件对象，供按旧契约取值的组件使用：
     * {@code {fileName, fileContent(base64), fileSize, mimeType}}。
     * <p>
     * 递归处理 Map/List：含 {@code $file} 的对象整体替换为内联对象，其余结构深拷贝并逐层物化。
     *
     * @param value 可能含描述符的任意结构
     * @return 物化后的结构
     */
    public Object materialize(Object value) {
        if (value instanceof Map<?, ?> map) {
            Long fileId = fileId(map);
            if (fileId != null) {
                return legacyMap(fileId);
            }
            Map<String, Object> copy = new LinkedHashMap<>(map.size());
            map.forEach((key, item) -> copy.put(String.valueOf(key), materialize(item)));
            return copy;
        }
        if (value instanceof Collection<?> collection) {
            List<Object> copy = new ArrayList<>(collection.size());
            for (Object item : collection) {
                copy.add(materialize(item));
            }
            return copy;
        }
        return value;
    }

    /**
     * 构造旧契约文件对象。
     *
     * @param fileId 文件 id
     * @return 内联文件对象
     */
    public Map<String, Object> legacyMap(Long fileId) {
        DatabusFile file = meta(fileId);
        byte[] bytes = read(fileId);
        Map<String, Object> out = new LinkedHashMap<>(8);
        out.put("fileName", file.getFileName());
        out.put("fileContent", Base64.getEncoder().encodeToString(bytes));
        out.put("fileSize", bytes.length);
        out.put("mimeType", file.getMimeType());
        // 兼容 fileUpload 的摘要校验开关：上传人可开启 validateChecksum，按 sha256 现场复核
        if (file.getSha256() != null && !file.getSha256().isBlank()) {
            out.put("checkMethod", "sha256");
            out.put("checksum", file.getSha256());
        }
        return out;
    }

}