package org.dromara.databus.config.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * AI 助手配置（databus.agent.*）。
 * <p>
 * agent-id 是 SnailAI「应用管理」里建的智能体 id，OpenAPI 对话必填；
 * 未配置时对话端点直接报错，不影响 databus 其余功能（§17.1 故障隔离）。
 *
 * @author databus
 */
@Data
@Component
@ConfigurationProperties(prefix = "databus.agent")
public class DatabusAgentProperties {

    /**
     * SnailAI 智能体 id（OpenAPI chat 必填）。
     */
    private Long agentId;

    /**
     * 内部工具智能体 id（9002）：run 结束后生成会话标题与追问建议。
     * <p>
     * 它不带工具、不带记忆、只吃最近一轮问答，成本远低于复用主智能体；
     * 未配置时标题保持首问截断、追问建议不展示，主对话完全不受影响。
     */
    private Long utilityAgentId;

    /**
     * 是否生成追问建议。关闭后不影响自动标题（标题由 utility-agent-id 控制）。
     */
    private boolean followUpsEnabled = true;

    /**
     * 标题与建议生成的超时毫秒：超时即放弃，不回写、不报错。
     */
    private long utilityTimeoutMs = 5000;

    /**
     * run 的存活分钟数，超时守卫惰性置 EXPIRED。
     */
    private int runTtlMinutes = 30;

    /**
     * SSE 连接的空闲超时（毫秒），超时即收尾并把未完成的 run 置 STOPPED。
     */
    private long streamTimeoutMs = 300000;

    /**
     * 单次 run 的写链路纠错轮数上限：round 自增后超过该值的写操作被拒绝，不写库、不落快照。
     */
    private int maxRounds = 20;

    /**
     * 是否开放「完全访问」审批档：false 时前端下拉置灰，历史已存 FULL 的运行期按 MANUAL 处理。
     */
    private boolean allowFullAccess = false;

    /**
     * chain_run 单次回传的输出总量上限（字节），超出按路径顺序截断。
     */
    private int maxOutputBytes = 16384;

    /**
     * 会话附件配置：上传、解析、上下文预算与清理。
     */
    private Attachment attachment = new Attachment();

    /**
     * 会话附件配置项。
     */
    @Data
    public static class Attachment {

        /**
         * 单个附件大小上限（MB），作为类型未单独配置限额时的兜底值。
         */
        private int maxSizeMb = 10;

        /**
         * 允许上传的附件类型与限额：前后端共用同一份注册表，前端 accept 也由此生成。
         */
        private List<AttachmentType> types = defaultTypes();

        /**
         * 单条消息图片数量上限，与 SnailAI 的 3 张保持一致。
         */
        private int maxImagesPerMessage = 3;

        /**
         * 模型上下文窗口（token）。SnailAI 只配了 maxTokens（输出上限），
         * 没有窗口字段，这个分母必须由我们给出。
         */
        private int contextWindow = 128000;

        /**
         * 输出预留 token。
         */
        private int outputReserve = 4096;

        /**
         * 系统提示 / 工具定义 / 历史对话的固定开销（token），经验值。
         */
        private int fixedOverhead = 8000;

        /**
         * 文档全文注入的预算比例（相对可用窗口）。
         */
        private double inlineRatio = 0.4;

        /**
         * 长文本粘贴折叠阈值（字符）。
         */
        private int pasteThresholdChars = 2000;

        /**
         * 长文本粘贴折叠阈值（行）。
         */
        private int pasteThresholdLines = 50;

        /**
         * 未发出消息的孤儿附件保留小时数。
         */
        private int orphanHours = 24;

        /**
         * 是否启用 Docling 解析 PDF / Office。PDF 没有本地 OCR 能力，Docling 不可用时直接失败；
         * Office 解析失败仍可降级到本地 POI。
         */
        private boolean doclingEnabled = true;

        /**
         * Docling 服务地址。
         */
        private String doclingUrl = "http://127.0.0.1:5100";

        /**
         * Docling 单文件解析超时（秒）。OCR 比纯文本慢，默认给足时间。
         */
        private int doclingTimeoutSeconds = 300;

        /**
         * Docling 健康检查超时（毫秒）。
         */
        private int doclingHealthTimeoutMs = 1500;

        /**
         * Docling OCR 引擎预设（对应 ocr_preset，如 rapidocr / easyocr / tesseract）。
         * <p>
         * 空值则不显式指定，沿用服务端 auto。
         */
        private String doclingOcrPreset;

        /**
         * 是否让 Docling 逐页检测坏文本层并整页 OCR（2.144.0+，服务端默认关闭）。
         * <p>
         * 开启时以 ocr_custom_config 形式下发，需服务端设置
         * DOCLING_SERVE_ALLOW_CUSTOM_OCR_CONFIG=true（tools/docling/start-docling.bat 已带上）。
         */
        private boolean doclingReplaceBrokenTextLayer = true;

        /**
         * 解析质量闸门：off（只判空）/ empty（结构判空）/ confidence（结构判空 + 置信度）。
         */
        private String qualityGate = "confidence";

        /**
         * 置信度下限：OCR 文档看 ocr_score，纯文本层 PDF 看 parse_score。
         * <p>
         * 0.5 取自 Docling 的 poor 分界，不是业务自定阈值，可按需调整。
         */
        private double minConfidence = 0.5;

        /**
         * 默认类型注册表：图片 / 文档 / 文本。
         *
         * @return 默认类型
         */
        private static List<AttachmentType> defaultTypes() {
            return List.of(
                type("image", "图片", "jpg,jpeg,png,webp", "image/jpeg,image/png,image/webp", 10),
                type("document", "文档", "pdf,docx,xlsx", "", 50),
                type("text", "文本",
                    "txt,md,markdown,csv,tsv,json,log,sql,xml,yaml,yml,properties,html,htm", "", 5));
        }

        private static AttachmentType type(String group, String label, String exts, String mimeTypes, int maxSizeMb) {
            AttachmentType type = new AttachmentType();
            type.setGroup(group);
            type.setLabel(label);
            type.setExts(exts);
            type.setMimeTypes(mimeTypes);
            type.setMaxSizeMb(maxSizeMb);
            return type;
        }
    }

    /**
     * 允许的附件类型。
     */
    @Data
    public static class AttachmentType {

        /**
         * 分组：image / document / text。image 走视觉模型，其余按文档解析。
         */
        private String group;

        /**
         * 前端展示名称。
         */
        private String label;

        /**
         * 允许的扩展名，逗号分隔。
         */
        private String exts;

        /**
         * 允许的 MIME，逗号分隔；可空，用于按 MIME 兜底识别。
         */
        private String mimeTypes;

        /**
         * 该类型单个文件大小上限（MB）；&lt;=0 时用 attachment.max-size-mb 兜底。
         */
        private int maxSizeMb;
    }

}