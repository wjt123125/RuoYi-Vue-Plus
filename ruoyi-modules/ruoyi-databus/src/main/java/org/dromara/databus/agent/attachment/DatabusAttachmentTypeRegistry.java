package org.dromara.databus.agent.attachment;

import cn.hutool.core.util.StrUtil;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.config.properties.DatabusAgentProperties;
import org.dromara.databus.domain.vo.DatabusAttachmentTypeVo;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 附件类型注册表。
 * <p>
 * 类型、扩展名、限额只在 {@code databus.agent.attachment.types} 配置一处，
 * 上传校验、解析引擎选择与前端 accept 都从这里取，避免三处各写一套。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DatabusAttachmentTypeRegistry {

    /**
     * 图片分组：走视觉模型，不解析正文。
     */
    public static final String GROUP_IMAGE = "image";

    /**
     * 文档分组：走 Docling 优先，失败降级本地解析。
     */
    public static final String GROUP_DOCUMENT = "document";

    private final DatabusAgentProperties properties;

    private Map<String, DatabusAgentProperties.AttachmentType> byExt = Map.of();
    private Map<String, DatabusAgentProperties.AttachmentType> byMime = Map.of();
    private List<DatabusAttachmentTypeVo> catalog = List.of();

    /**
     * 展开配置为「扩展名 / MIME → 类型」索引，供上传与解析按常量时间查找。
     */
    @PostConstruct
    public void init() {
        Map<String, DatabusAgentProperties.AttachmentType> extIndex = new LinkedHashMap<>();
        Map<String, DatabusAgentProperties.AttachmentType> mimeIndex = new LinkedHashMap<>();
        List<DatabusAttachmentTypeVo> items = new ArrayList<>();
        for (DatabusAgentProperties.AttachmentType type : properties.getAttachment().getTypes()) {
            List<String> exts = split(type.getExts());
            List<String> mimes = split(type.getMimeTypes());
            for (String ext : exts) {
                extIndex.putIfAbsent(ext, type);
            }
            for (String mime : mimes) {
                mimeIndex.putIfAbsent(mime, type);
            }
            items.add(new DatabusAttachmentTypeVo(type.getGroup(), type.getLabel(),
                maxSizeMb(type), exts, buildAccept(exts, mimes)));
        }
        this.byExt = extIndex;
        this.byMime = mimeIndex;
        this.catalog = List.copyOf(items);
        log.info("附件类型注册表已加载：{} 类 / {} 种扩展名", items.size(), extIndex.size());
    }

    /**
     * 按扩展名匹配，匹配不到再按 MIME。
     *
     * @param ext  扩展名（小写、不含点）
     * @param mime MIME
     * @return 类型；未注册返回 null
     */
    public DatabusAgentProperties.AttachmentType resolve(String ext, String mime) {
        DatabusAgentProperties.AttachmentType type = StrUtil.isBlank(ext) ? null : byExt.get(ext.toLowerCase(Locale.ROOT));
        if (type == null && StrUtil.isNotBlank(mime)) {
            type = byMime.get(mime.toLowerCase(Locale.ROOT));
        }
        return type;
    }

    /**
     * 同 {@link #resolve}，未注册直接拒绝，报错里带上支持的类型。
     *
     * @param ext  扩展名
     * @param mime MIME
     * @return 类型
     */
    public DatabusAgentProperties.AttachmentType require(String ext, String mime) {
        DatabusAgentProperties.AttachmentType type = resolve(ext, mime);
        if (type == null) {
            throw new ServiceException("不支持的文件类型：" + (StrUtil.isBlank(ext) ? "未知" : ext)
                + "，支持 " + String.join(" / ", byExt.keySet()));
        }
        return type;
    }

    /**
     * 前端可用的类型清单（含 accept 与限额）。
     *
     * @return 类型清单
     */
    public List<DatabusAttachmentTypeVo> catalog() {
        return catalog;
    }

    /**
     * 该类型单文件限额（MB）。
     *
     * @param type 类型
     * @return MB
     */
    public int maxSizeMb(DatabusAgentProperties.AttachmentType type) {
        int configured = type.getMaxSizeMb();
        return configured > 0 ? configured : properties.getAttachment().getMaxSizeMb();
    }

    /**
     * 是否图片类型。
     *
     * @param type 类型
     * @return true 表示图片
     */
    public boolean isImage(DatabusAgentProperties.AttachmentType type) {
        return GROUP_IMAGE.equalsIgnoreCase(type.getGroup());
    }

    /**
     * 落到附件表的 type 列：image / document。
     *
     * @param type 类型
     * @return image 或 document
     */
    public String attachmentType(DatabusAgentProperties.AttachmentType type) {
        return isImage(type) ? GROUP_IMAGE : GROUP_DOCUMENT;
    }

    /**
     * 是否优先走 Docling（文档类走，图片与文本类不走）。
     *
     * @param type 类型
     * @return true 表示 Docling 优先
     */
    public boolean doclingFirst(DatabusAgentProperties.AttachmentType type) {
        return GROUP_DOCUMENT.equalsIgnoreCase(type.getGroup());
    }

    private static List<String> split(String value) {
        if (StrUtil.isBlank(value)) {
            return List.of();
        }
        return Arrays.stream(value.split(","))
            .map(String::trim)
            .filter(StrUtil::isNotBlank)
            .map(item -> item.toLowerCase(Locale.ROOT))
            .toList();
    }

    private static String buildAccept(List<String> exts, List<String> mimes) {
        List<String> parts = new ArrayList<>(exts.size() + mimes.size());
        exts.forEach(ext -> parts.add("." + ext));
        parts.addAll(mimes);
        return String.join(",", parts);
    }

}