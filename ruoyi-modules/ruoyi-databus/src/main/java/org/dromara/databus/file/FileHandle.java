package org.dromara.databus.file;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.config.properties.DatabusFileProperties;
import org.dromara.databus.domain.DatabusFile;
import org.dromara.databus.service.IDatabusFileService;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;

/**
 * 运行文件句柄：只持有文件 id 与台账元数据，不含字节。
 * <p>
 * 由 {@link DatabusFileAccess#at(String)} 返回；需要内容时必须显式调用
 * {@link #bytes()} / {@link #text()} / {@link #base64()} / {@link #stream()}，
 * 每次现取现放，不在访问对象里缓存字节。
 *
 * @author databus
 */
public final class FileHandle {

    /**
     * 可当文本处理的 MIME 类型（非 text/* 的常见文本格式）。
     */
    private static final Set<String> TEXT_MIME_TYPES = Set.of(
        "application/json", "application/xml", "application/yaml", "application/x-yaml",
        "application/sql", "application/csv", "application/javascript", "application/x-ndjson"
    );

    /**
     * 可当文本处理的扩展名。
     */
    private static final Set<String> TEXT_EXTENSIONS = Set.of(
        "txt", "log", "json", "xml", "csv", "md", "markdown", "yaml", "yml",
        "sql", "html", "htm", "js", "ts", "css", "properties", "ini"
    );

    private final DatabusFile meta;

    private final IDatabusFileService fileService;

    private final DatabusFileProperties properties;

    FileHandle(DatabusFile meta, IDatabusFileService fileService, DatabusFileProperties properties) {
        this.meta = meta;
        this.fileService = fileService;
        this.properties = properties;
    }

    /**
     * 文件 id（字符串，避免雪花 id 交给前端被截断）。
     */
    public String id() {
        return String.valueOf(meta.getId());
    }

    /**
     * 文件 id 原始值。
     */
    public Long rawId() {
        return meta.getId();
    }

    /**
     * 原始文件名。
     */
    public String fileName() {
        return meta.getFileName();
    }

    /**
     * MIME 类型。
     */
    public String mimeType() {
        return meta.getMimeType();
    }

    /**
     * 文件大小（字节）。
     */
    public long size() {
        return meta.getFileSize() == null ? 0L : meta.getFileSize();
    }

    /**
     * 内容 sha256。
     */
    public String sha256() {
        return meta.getSha256();
    }

    /**
     * 是否可按文本读取（text/* 或常见文本扩展名）。
     */
    public boolean isText() {
        String mime = meta.getMimeType() == null ? "" : meta.getMimeType().toLowerCase(Locale.ROOT);
        if (mime.startsWith("text/") || TEXT_MIME_TYPES.contains(mime)) {
            return true;
        }
        String name = meta.getFileName() == null ? "" : meta.getFileName();
        int dot = name.lastIndexOf('.');
        return dot >= 0 && TEXT_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    /**
     * 读取全部字节（受 {@code databus.file.max-size-mb} 约束）。
     */
    public byte[] bytes() {
        ensureUsable();
        byte[] bytes = fileService.content(meta.getId()).bytes();
        long maxBytes = (long) properties.getMaxSizeMb() * 1024 * 1024;
        if (bytes.length > maxBytes) {
            throw new ServiceException("文件超过 " + properties.getMaxSizeMb() + "MB，不能整体读取：" + fileName());
        }
        return bytes;
    }

    /**
     * 读取文本内容（UTF-8，受 {@code databus.file.max-text-mb} 约束）。
     */
    public String text() {
        if (!isText()) {
            throw new ServiceException("文件不是文本类型，不能按文本读取：" + fileName()
                + "（" + mimeType() + "）");
        }
        byte[] bytes = bytes();
        long maxBytes = (long) properties.getMaxTextMb() * 1024 * 1024;
        if (bytes.length > maxBytes) {
            throw new ServiceException("文本超过 " + properties.getMaxTextMb() + "MB，不能按文本读取：" + fileName());
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /**
     * 读取 base64 内容（对外能力：BPM 文件接口、第三方集成等显式索取时使用）。
     */
    public String base64() {
        return java.util.Base64.getEncoder().encodeToString(bytes());
    }

    /**
     * 以流方式读取（当前实现为内存字节流，调用方用完即关）。
     */
    public InputStream stream() {
        return new ByteArrayInputStream(bytes());
    }

    /**
     * 每次取内容前复核过期时间；状态与归属由文件服务读取时校验。
     */
    void ensureUsable() {
        LocalDateTime expire = meta.getExpireTime();
        if (expire != null && expire.isBefore(LocalDateTime.now())) {
            throw new ServiceException("文件已过期：" + fileName());
        }
    }

}