package org.dromara.databus.agent.attachment;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.config.properties.DatabusAgentProperties;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 文档解析器：把 PDF / Word / Excel / HTML / 纯文本解析成 Markdown 或纯文本。
 * <p>
 * 两条引擎：
 * <ul>
 *   <li>DOCLING —— 外部 Docling Serve。PDF 一律走它：电子页读原生文本层，图片区域按需 OCR，
 *       坏文本层可逐页整页 OCR；</li>
 *   <li>LOCAL —— 进程内 POI / 纯文本解码，同步、无外部依赖。PDF 不允许降级到本地，
 *       否则图片型 PDF 只会得到图片占位符，形成「假成功」。</li>
 * </ul>
 * 解析结果还要过质量闸门，按 quality-gate 分三档：off 只判空串；empty 再判结构（去掉图片占位符后
 * 是否还有正文）；confidence 再校验置信度（有 OCR 看 ocr_score，纯文本层 PDF 看 parse_score）。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentDocumentParser {

    private static final String ENGINE_DOCLING = "DOCLING";
    private static final String ENGINE_LOCAL = "LOCAL";

    private static final String ASYNC_CONVERT_PATH = "/v1/convert/file/async";
    private static final String STATUS_POLL_PATH = "/v1/status/poll/";
    private static final String RESULT_PATH = "/v1/result/";
    private static final String HEALTH_PATH = "/health";
    private static final String TASK_ID_FIELD = "task_id";
    private static final String TASK_STATUS_FIELD = "task_status";
    private static final String STATUS_SUCCESS = "success";
    private static final String STATUS_FAILURE = "failure";
    private static final String STATUS_TIMEOUT = "timeout";
    private static final String FORMAT_MARKDOWN = "md";

    private static final String QUALITY_GATE_OFF = "off";
    private static final String QUALITY_GATE_CONFIDENCE = "confidence";

    /**
     * 图片/HTML 占位与 Docling 的图片标记：判空时先剥离，避免 "Image 1" 被当成正文。
     */
    private static final Pattern PLACEHOLDER = Pattern.compile(
        "<!--.*?-->|!\\[[^\\]]*]\\([^)]*\\)|<img[^>]*>|\\bImage\\s+\\d+\\b",
        Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /**
     * Markdown 标记与空白：判空时忽略。
     */
    private static final Pattern MARKDOWN_NOISE = Pattern.compile("[#>*_`~\\-\\[\\]()|\\\\\\s]+");

    /**
     * Docling 健康检查结果的缓存时间：避免每次上传都打一次 /health。
     */
    private static final long HEALTH_CACHE_MILLIS = 60_000L;

    private final DatabusAgentProperties properties;
    private final DatabusAttachmentTypeRegistry typeRegistry;

    private volatile boolean doclingAvailable;
    private volatile long doclingCheckedAt;

    /**
     * 解析文档。
     *
     * @param bytes    文件字节
     * @param fileName 原始文件名（取后缀）
     * @param mimeType MIME 类型
     * @return 解析结果
     */
    public ParsedDocument parse(byte[] bytes, String fileName, String mimeType) {
        String ext = extensionOf(fileName, mimeType);
        DatabusAgentProperties.AttachmentType type = typeRegistry.require(ext, mimeType);
        if (typeRegistry.isImage(type)) {
            throw new ServiceException("图片附件无需解析正文");
        }
        // 文本类与文档类的分界由注册表决定：只有文档组才值得启 Docling
        if (!typeRegistry.doclingFirst(type)) {
            String text = toPlainText(bytes, ext);
            checkQuality(text, null, null);
            return new ParsedDocument(text, ENGINE_LOCAL);
        }
        boolean pdf = "pdf".equals(ext);
        if (isDoclingEnabled() && isDoclingAvailable()) {
            try {
                DoclingResult result = convertByDocling(bytes, fileName);
                if (pdf) {
                    checkQuality(result.markdown(), result.ocrScore(), result.parseScore());
                    return new ParsedDocument(result.markdown(), ENGINE_DOCLING);
                }
                if (StrUtil.isNotBlank(result.markdown())) {
                    return new ParsedDocument(result.markdown(), ENGINE_DOCLING);
                }
            } catch (ServiceException e) {
                if (pdf) {
                    throw e;
                }
                log.warn("Docling 解析失败，降级到本地解析：file={}, err={}", fileName, e.getMessage());
            } catch (Exception e) {
                // PDF 没有本地 OCR 能力，降级只会得到图片占位符，直接判失败
                if (pdf) {
                    throw new ServiceException("PDF 解析失败：" + e.getMessage());
                }
                log.warn("Docling 解析失败，降级到本地解析：file={}, err={}", fileName, e.getMessage());
            }
        } else if (pdf) {
            throw new ServiceException("文档解析服务未启动或不可达，无法解析 PDF：" + baseUrl());
        }
        String text = parseLocally(bytes, ext);
        checkQuality(text, null, null);
        return new ParsedDocument(text, ENGINE_LOCAL);
    }

    /**
     * 解析结果。
     *
     * @param markdown 解析出的 Markdown 正文
     * @param engine   实际使用的解析引擎（DOCLING / LOCAL）
     */
    public record ParsedDocument(String markdown, String engine) {
    }

    private record DoclingResult(String markdown, Double ocrScore, Double parseScore) {
    }

    /**
     * 质量闸门，按 quality-gate 分三档：
     * <ul>
     *   <li>off —— 只判空串，其余一律放行；</li>
     *   <li>empty —— 再剥掉图片占位符与 Markdown 标记后判结构是否为空；</li>
     *   <li>confidence —— 再校验置信度。</li>
     * </ul>
     */
    private void checkQuality(String markdown, Double ocrScore, Double parseScore) {
        if (StrUtil.isBlank(markdown)) {
            throw new ServiceException("解析结果为空，未取到任何正文");
        }
        String mode = StrUtil.blankToDefault(properties.getAttachment().getQualityGate(), QUALITY_GATE_CONFIDENCE)
            .trim().toLowerCase(Locale.ROOT);
        if (QUALITY_GATE_OFF.equals(mode)) {
            return;
        }
        if (!hasEffectiveText(markdown)) {
            throw new ServiceException("文档中没有可识别的文字（可能整页为图片）");
        }
        if (!QUALITY_GATE_CONFIDENCE.equals(mode)) {
            return;
        }
        // 有 ocr_score 说明正文来自 OCR；此时 parse_score 描述的是原文本层，被替换过的页仍保留低分，
        // 拿它判失败会误杀，所以只在没跑 OCR 时才看 parse_score
        Double score = ocrScore != null ? ocrScore : parseScore;
        if (score != null && score < properties.getAttachment().getMinConfidence()) {
            throw new ServiceException("解析置信度 " + formatScore(score) + " 低于阈值 "
                + properties.getAttachment().getMinConfidence());
        }
    }

    /**
     * 去掉图片占位符与 Markdown 标记后是否还有实际文字，避免 "Image 1" 被当成正文。
     */
    private static boolean hasEffectiveText(String markdown) {
        String stripped = PLACEHOLDER.matcher(markdown).replaceAll(" ");
        stripped = MARKDOWN_NOISE.matcher(stripped).replaceAll("");
        return !stripped.isEmpty();
    }

    private static Double doubleOrNull(JSONObject object, String key) {
        Object value = object == null ? null : object.get(key);
        if (value == null) {
            return null;
        }
        try {
            return Double.valueOf(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String formatScore(double score) {
        return String.format(Locale.ROOT, "%.2f", score);
    }

    private boolean isDoclingEnabled() {
        return properties.getAttachment().isDoclingEnabled();
    }

    /**
     * 健康检查带 60 秒缓存：Docling 没部署时不至于每次上传都等一次超时。
     */
    private boolean isDoclingAvailable() {
        long now = System.currentTimeMillis();
        if (now - doclingCheckedAt < HEALTH_CACHE_MILLIS) {
            return doclingAvailable;
        }
        synchronized (this) {
            if (now - doclingCheckedAt < HEALTH_CACHE_MILLIS) {
                return doclingAvailable;
            }
            try {
                HttpResponse response = HttpRequest.get(baseUrl() + HEALTH_PATH)
                    .timeout(properties.getAttachment().getDoclingHealthTimeoutMs())
                    .execute();
                doclingAvailable = response.isOk();
            } catch (Exception e) {
                doclingAvailable = false;
                log.warn("Docling 服务不可用：{}", e.getMessage());
            }
            doclingCheckedAt = now;
            return doclingAvailable;
        }
    }

    private DoclingResult convertByDocling(byte[] bytes, String fileName) {
        File temp = null;
        try {
            temp = File.createTempFile("agent-doc-", "-" + safeName(fileName));
            java.nio.file.Files.write(temp.toPath(), bytes);
            int timeoutSeconds = Math.max(1, properties.getAttachment().getDoclingTimeoutSeconds());
            String baseUrl = baseUrl();
            String taskId = submit(baseUrl, temp, timeoutSeconds);
            String status = poll(baseUrl, taskId, timeoutSeconds);
            if (!STATUS_SUCCESS.equals(status)) {
                throw new IllegalStateException("Docling 任务未成功，status=" + status);
            }
            HttpResponse response = HttpRequest.get(baseUrl + RESULT_PATH + taskId)
                .timeout(30_000)
                .execute();
            if (!response.isOk()) {
                throw new IllegalStateException("Docling 结果获取失败，httpStatus=" + response.getStatus());
            }
            JSONObject body = JSONUtil.parseObj(response.body());
            JSONObject document = body.getJSONObject("document");
            String markdown = document == null ? null : document.getStr("md_content");
            JSONObject confidence = body.getJSONObject("confidence");
            if (confidence == null && document != null) {
                confidence = document.getJSONObject("confidence");
            }
            return new DoclingResult(markdown,
                doubleOrNull(confidence, "ocr_score"), doubleOrNull(confidence, "parse_score"));
        } catch (Exception e) {
            throw new IllegalStateException(e.getMessage(), e);
        } finally {
            if (temp != null && temp.exists() && !temp.delete()) {
                log.debug("临时文件删除失败：{}", temp.getAbsolutePath());
            }
        }
    }

    private String submit(String baseUrl, File file, int timeoutSeconds) {
        HttpRequest request = HttpRequest.post(baseUrl + ASYNC_CONVERT_PATH)
            .form("files", file)
            .form("to_formats", FORMAT_MARKDOWN)
            .form("do_ocr", "true")
            .form("do_table_structure", "true");
        String ocrPreset = properties.getAttachment().getDoclingOcrPreset();
        // 坏文本层替换只能随引擎配置传入；docling-serve 明确禁止 ocr_preset 与 ocr_custom_config 同时出现（422），
        // 且自定义配置需服务端开启 DOCLING_SERVE_ALLOW_CUSTOM_OCR_CONFIG，故二者取其一
        if (StrUtil.isNotBlank(ocrPreset)) {
            if (properties.getAttachment().isDoclingReplaceBrokenTextLayer()) {
                request.form("ocr_custom_config", buildOcrCustomConfig(ocrPreset.trim()));
            } else {
                request.form("ocr_preset", ocrPreset.trim());
            }
        }
        HttpResponse response = request
            .timeout(timeoutSeconds * 1000)
            .execute();
        if (!response.isOk()) {
            throw new IllegalStateException("Docling 提交任务失败，httpStatus=" + response.getStatus());
        }
        String taskId = JSONUtil.parseObj(response.body()).getStr(TASK_ID_FIELD);
        if (StrUtil.isBlank(taskId)) {
            throw new IllegalStateException("Docling 提交响应缺少 task_id");
        }
        return taskId;
    }

    private static String buildOcrCustomConfig(String preset) {
        JSONObject config = new JSONObject();
        config.set("kind", preset);
        config.set("replace_broken_text_layer", true);
        return config.toString();
    }

    private String poll(String baseUrl, String taskId, int timeoutSeconds) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        String url = baseUrl + STATUS_POLL_PATH + taskId;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(1000L);
            try {
                HttpResponse response = HttpRequest.get(url).timeout(10_000).execute();
                if (!response.isOk()) {
                    continue;
                }
                String status = JSONUtil.parseObj(response.body()).getStr(TASK_STATUS_FIELD);
                if (STATUS_SUCCESS.equals(status) || STATUS_FAILURE.equals(status)) {
                    return status;
                }
            } catch (Exception e) {
                log.debug("Docling 状态轮询异常：{}", e.getMessage());
            }
        }
        return STATUS_TIMEOUT;
    }

    /**
     * 本地解析：不依赖 Docling，同步完成。
     */
    private String parseLocally(byte[] bytes, String ext) {
        try {
            return switch (ext) {
                case "docx" -> parseDocx(bytes);
                case "xlsx" -> parseXlsx(bytes);
                default -> throw new ServiceException("暂不支持该文件类型：" + ext);
            };
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new ServiceException("文档解析失败：" + e.getMessage());
        }
    }

    private String parseDocx(byte[] bytes) throws Exception {
        StringBuilder text = new StringBuilder();
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            for (XWPFParagraph paragraph : document.getParagraphs()) {
                String line = paragraph.getText();
                if (StrUtil.isNotBlank(line)) {
                    text.append(line).append('\n');
                }
            }
            for (XWPFTable table : document.getTables()) {
                for (XWPFTableRow row : table.getRows()) {
                    List<String> cells = new ArrayList<>();
                    for (XWPFTableCell cell : row.getTableCells()) {
                        cells.add(cell.getText());
                    }
                    text.append(String.join(" | ", cells)).append('\n');
                }
            }
        }
        return text.toString();
    }

    private String parseXlsx(byte[] bytes) throws Exception {
        StringBuilder text = new StringBuilder();
        try (Workbook workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            for (Sheet sheet : workbook) {
                text.append("## ").append(sheet.getSheetName()).append('\n');
                for (Row row : sheet) {
                    List<String> cells = new ArrayList<>();
                    for (Cell cell : row) {
                        cells.add(cell.toString());
                    }
                    text.append(String.join(" | ", cells)).append('\n');
                }
            }
        }
        return text.toString();
    }

    /**
     * 纯文本类：解码 + 去 BOM；HTML 顺手把标签删掉。
     */
    private String toPlainText(byte[] bytes, String ext) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        if ("html".equals(ext) || "htm".equals(ext)) {
            text = text.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ")
                .replaceAll("(?s)<[^>]+>", " ")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{3,}", "\n\n");
        }
        return text;
    }

    /**
     * 从文件名或 MIME 推断后缀。
     */
    private String extensionOf(String fileName, String mimeType) {
        if (StrUtil.isNotBlank(fileName)) {
            int dot = fileName.lastIndexOf('.');
            if (dot >= 0 && dot < fileName.length() - 1) {
                return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
            }
        }
        if (StrUtil.isNotBlank(mimeType)) {
            return switch (mimeType.toLowerCase(Locale.ROOT)) {
                case "application/pdf" -> "pdf";
                case "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx";
                case "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx";
                case "text/html" -> "html";
                case "text/markdown" -> "md";
                default -> "txt";
            };
        }
        return "txt";
    }

    private String baseUrl() {
        return StrUtil.removeSuffix(
            StrUtil.blankToDefault(properties.getAttachment().getDoclingUrl(), "http://127.0.0.1:5100").trim(), "/");
    }

    private String safeName(String fileName) {
        if (StrUtil.isBlank(fileName)) {
            return "upload.bin";
        }
        return fileName.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}