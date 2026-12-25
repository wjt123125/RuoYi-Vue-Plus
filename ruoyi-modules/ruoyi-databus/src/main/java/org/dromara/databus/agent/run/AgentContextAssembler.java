package org.dromara.databus.agent.run;

import cn.hutool.core.collection.CollUtil;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.databus.domain.bo.AgentContextItemBo;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 把前端结构化附件装配成给模型看的文本块。
 * <p>
 * SnailAI 只接收一段 content，所以「附件」只能在服务端渲染成文字。渲染出来的内容是
 * <b>引用材料</b>：每条以「【上下文 N｜类型】」开头，与用户原话（另行以「用户问题：」标出）
 * 明确分开，模型才不会把选中的日志当成用户自己的陈述。
 * <p>
 * 单条卡片的排版顺序固定为「标题 → 来源 → 资源标识 → 我的评论 → 正文」，来源行必须紧跟标题，
 * 模型才知道这段文字是谁说的。长度受两道预算：单条 {@link #ITEM_LIMIT}、整块 {@link #BLOCK_LIMIT}；
 * 上游注入的文档正文已经按预算裁过，两道都不再作用于它，否则等于把内容白丢一次。
 *
 * @author databus
 */
public final class AgentContextAssembler {

    /**
     * 选区前后各保留的行数：日志动辄上千行，全量塞进去只会挤掉用户真正的问题。
     */
    private static final int KEEP_LINES = 30;

    /**
     * 单条附件的渲染上限（含标题与评论），超出截断，避免一条长日志吃掉整个上下文。
     */
    private static final int ITEM_LIMIT = 6000;

    /**
     * 整个附件块的上限；超出后剩余附件整体省略并给出条数。
     */
    private static final int BLOCK_LIMIT = 20000;

    /**
     * 附件形态：资源引用（只给标识，不复制正文）。
     */
    private static final String KIND_RESOURCE = "resource";

    private static final String TYPE_IMAGE = "image";

    private static final String TYPE_DOCUMENT = "document";

    private static final String TYPE_CHAIN = "chain";

    private static final String TYPE_COMPONENT = "component";

    private static final String TYPE_EXECUTION_RECORD = "execution-record";

    private static final Map<String, String> TYPE_NAMES = Map.ofEntries(
        Map.entry("terminal-run", "运行日志"),
        Map.entry("preview-run", "试跑结果"),
        Map.entry("preview-result", "试跑结果明细"),
        Map.entry("compile-error", "编译报错"),
        Map.entry(TYPE_CHAIN, "链路"),
        Map.entry(TYPE_COMPONENT, "组件"),
        Map.entry("connector", "连接器"),
        Map.entry(TYPE_EXECUTION_RECORD, "执行记录"),
        Map.entry("chat", "会话消息"),
        Map.entry(TYPE_IMAGE, "图片"),
        Map.entry(TYPE_DOCUMENT, "文档"),
        Map.entry("pasted-text", "粘贴文本")
    );

    private AgentContextAssembler() {
    }

    /**
     * 装配上下文文本块，并跳过「正文已在本会话前序轮次注入过」的附件正文。
     * <p>
     * 这类附件只留标题与读取入口：开启短期记忆后，重复的正文会作为用户原文被反复回放，
     * 几轮就把窗口占满。文档正文的挑选与预算控制在上游
     * （{@code DatabusAgentAttachmentResolver} + {@code AgentContextBudget}）完成，这里只负责排版。
     *
     * @param attachmentsJson databus_agent_run.attachments 里的 JSON 数组，可为空
     * @param documentBodies  附件 id → 已按预算处理过的文档正文，可为空
     * @param omittedBodyIds  不再重复注入正文的附件主键，可为空
     * @return 给模型看的文本块；没有有效附件或 JSON 不合法时返回 null
     */
    public static String assemble(String attachmentsJson, Map<String, String> documentBodies,
                                  Set<Long> omittedBodyIds) {
        List<AgentContextItemBo> items = parseItems(attachmentsJson);
        if (items.isEmpty()) {
            return null;
        }
        StringBuilder block = new StringBuilder();
        // rendered 只数真正排进块的卡片：序号按它走，被跳过的空附件不占号
        int rendered = 0;
        for (int i = 0; i < items.size(); i++) {
            AgentContextItemBo item = items.get(i);
            if (item == null) {
                continue;
            }
            String injectedBody = injectedBody(item, documentBodies);
            String card = renderItem(rendered + 1, item, injectedBody, bodyOmitted(item, omittedBodyIds));
            if (!StringUtils.hasText(card)) {
                continue;
            }
            if (!isBudgetFree(injectedBody) && !fits(block, card)) {
                // 半条附件比没有更糟：模型会把截断处的半句话当事实，所以整条停在这里
                return block.append("\n\n（其余 ").append(items.size() - i).append(" 条上下文已省略）").toString();
            }
            if (!block.isEmpty()) {
                block.append("\n\n");
            }
            block.append(card);
            rendered++;
        }
        return block.isEmpty() ? null : block.toString();
    }

    /**
     * 解析附件 JSON。
     * <p>
     * 解析失败当成「没有附件」而不是抛出去：附件坏了不该让整个会话发不出去，用户的问题照样送到模型。
     *
     * @param attachmentsJson 附件 JSON
     * @return 附件列表，无内容或 JSON 不合法时为空列表
     */
    private static List<AgentContextItemBo> parseItems(String attachmentsJson) {
        List<AgentContextItemBo> items;
        try {
            items = JsonUtils.parseArray(attachmentsJson, AgentContextItemBo.class);
        } catch (Exception e) {
            return List.of();
        }
        return CollUtil.isEmpty(items) ? List.of() : items;
    }

    /**
     * 这条附件的正文是否已在前序轮次注入过。
     *
     * @param item           附件
     * @param omittedBodyIds 不再重复注入正文的附件主键
     * @return 已注入过返回 true
     */
    private static boolean bodyOmitted(AgentContextItemBo item, Set<Long> omittedBodyIds) {
        if (item.getMedia() == null || item.getMedia().getAttachmentId() == null || omittedBodyIds == null) {
            return false;
        }
        return omittedBodyIds.contains(item.getMedia().getAttachmentId());
    }

    /**
     * 取得一条附件的注入正文。
     *
     * @param item           附件
     * @param documentBodies 附件 id → 文档正文
     * @return 文档正文；非文档或没有正文时返回 null
     */
    private static String injectedBody(AgentContextItemBo item, Map<String, String> documentBodies) {
        if (!TYPE_DOCUMENT.equalsIgnoreCase(item.getType())) {
            return null;
        }
        return documentBodies == null ? null : documentBodies.get(item.getId());
    }

    /**
     * 注入正文的卡片不参与预算：正文长度由上游按预算裁过，这里再拦一次只会白丢内容。
     *
     * @param injectedBody 上游注入的正文
     * @return 不受预算约束返回 true
     */
    private static boolean isBudgetFree(String injectedBody) {
        return StringUtils.hasText(injectedBody);
    }

    /**
     * 整块预算还装得下这条卡片吗（分隔符的两个字符也算进去）。
     *
     * @param block 已装配的内容
     * @param card  待装配的卡片
     * @return 装得下返回 true；块还是空的时候也返回 true，保证第一条一定进得来
     */
    private static boolean fits(StringBuilder block, String card) {
        return block.isEmpty() || block.length() + card.length() + 2 <= BLOCK_LIMIT;
    }

    /**
     * 渲染一张卡片。
     *
     * @param index        展示序号（从 1 开始）
     * @param item         附件
     * @param injectedBody 上游注入的正文（文档类），可为 null
     * @param bodyOmitted  正文已在前序轮次注入过，本次只留读取入口
     * @return 渲染结果
     */
    private static String renderItem(int index, AgentContextItemBo item, String injectedBody, boolean bodyOmitted) {
        String typeName = typeName(item.getType());
        StringBuilder card = new StringBuilder("【上下文 ").append(index).append("｜").append(typeName).append("】")
            .append(firstText(item.getTitle(), item.getPreview(), typeName));

        CardKind kind = cardKind(item);
        appendLine(card, sourceMark(item.getSource()));
        if (kind == CardKind.RESOURCE) {
            appendLine(card, resourceMark(item.getPayload()));
            appendLine(card, resourceReadHint(item.getType(), item.getPayload()));
        }
        if (StringUtils.hasText(item.getNote())) {
            card.append("\n我的评论：").append(item.getNote().trim());
        }
        appendBody(card, item, kind, injectedBody, bodyOmitted);

        String text = card.toString();
        if (!isBudgetFree(injectedBody) && text.length() > ITEM_LIMIT) {
            return text.substring(0, ITEM_LIMIT) + "\n（已截断）";
        }
        return text;
    }

    /**
     * 追加一行内容；没有内容就什么都不加（各 mark 方法用 null 表示「这行不出现」）。
     *
     * @param card 卡片
     * @param line 行内容，可为 null
     */
    private static void appendLine(StringBuilder card, String line) {
        if (line != null) {
            card.append('\n').append(line);
        }
    }

    /**
     * 渲染正文：按卡片形态分派，资源卡不出正文。
     *
     * @param card         卡片
     * @param item         附件
     * @param kind         卡片形态
     * @param injectedBody 上游注入的正文（文档类），可为 null
     * @param bodyOmitted  正文已在前序轮次注入过
     */
    private static void appendBody(StringBuilder card, AgentContextItemBo item, CardKind kind,
                                   String injectedBody, boolean bodyOmitted) {
        switch (kind) {
            case IMAGE -> card.append("\n（该图片已随消息作为附件发送，可直接查看）");
            case DOCUMENT -> appendDocumentBody(card, item, injectedBody, bodyOmitted);
            // 资源卡只给标识与读取入口：正文要模型自己用工具查现状，卡片里抄一份旧内容只会被当成事实
            case RESOURCE -> {
            }
            case EXCERPT -> {
                Excerpt excerpt = renderExcerpt(item.getPayload());
                if (excerpt != null) {
                    card.append('\n').append(excerpt.header()).append('\n').append(excerpt.body());
                }
            }
        }
    }

    /**
     * 渲染文档正文：已注入过只留读取入口，有正文出正文，两者都没有就直说不可用。
     *
     * @param card         卡片
     * @param item         附件
     * @param injectedBody 上游注入的正文，可为 null
     * @param bodyOmitted  正文已在前序轮次注入过
     */
    private static void appendDocumentBody(StringBuilder card, AgentContextItemBo item,
                                           String injectedBody, boolean bodyOmitted) {
        if (bodyOmitted) {
            Long attachmentId = item.getMedia() == null ? null : item.getMedia().getAttachmentId();
            card.append("\n（正文已在本会话前序轮次提供，不再重复注入；需要重看请调用 ")
                .append("databus_attachment_read，attachmentId=").append(attachmentId).append("）");
            return;
        }
        if (StringUtils.hasText(injectedBody)) {
            card.append("\n正文：\n").append(injectedBody);
            return;
        }
        card.append("\n（文档正文暂不可用，可能尚未解析完成）");
    }

    /**
     * 判定卡片形态：图片与文档按 type 认（它们即使标了 resource 也走各自的正文渲染），
     * 其余按 kind 认，认不出就是选区摘录。
     *
     * @param item 附件
     * @return 卡片形态
     */
    private static CardKind cardKind(AgentContextItemBo item) {
        if (TYPE_IMAGE.equalsIgnoreCase(item.getType())) {
            return CardKind.IMAGE;
        }
        if (TYPE_DOCUMENT.equalsIgnoreCase(item.getType())) {
            return CardKind.DOCUMENT;
        }
        if (KIND_RESOURCE.equalsIgnoreCase(item.getKind())) {
            return CardKind.RESOURCE;
        }
        return CardKind.EXCERPT;
    }

    /**
     * 渲染 excerpt 正文：有全文和选区偏移就按行裁出选区附近的片段，否则直接用前端给的 text。
     *
     * @param payload 附件正文
     * @return 原文头与正文；没有正文返回 null
     */
    private static Excerpt renderExcerpt(Map<String, Object> payload) {
        Fields fields = Fields.of(payload);
        String text = fields.text("text");
        String fullText = fields.text("fullText");
        int offset = fields.number("offset", -1);
        if (StringUtils.hasText(fullText) && offset >= 0 && offset <= fullText.length()) {
            return sliceByLine(fullText, offset, fields.number("length", 0), text);
        }
        return StringUtils.hasText(text) ? new Excerpt("原文：", text) : null;
    }

    /**
     * 按行切出覆盖选区的片段，前后各留 {@link #KEEP_LINES} 行，省掉的方向在对应位置标行数。
     *
     * @param fullText 容器全文
     * @param offset   选区起点
     * @param length   选区长度
     * @param fallback 选区定位失败时的兜底文本（前端已截好的那段）
     * @return 原文头与正文
     */
    private static Excerpt sliceByLine(String fullText, int offset, int length, String fallback) {
        String[] lines = fullText.split("\n", -1);
        int fromLine = Math.max(0, lineIndexAt(lines, offset) - KEEP_LINES);
        // 用 long 算选区终点：offset / length 来自前端，直接相加可能溢出成负数
        long end = (long) offset + Math.max(length, 0);
        int lastPos = (int) Math.min(fullText.length(), Math.max(offset, end - 1));
        int toLine = Math.min(lines.length - 1, lineIndexAt(lines, lastPos) + KEEP_LINES);

        String body = joinLines(lines, fromLine, toLine);
        if (body.isEmpty()) {
            return StringUtils.hasText(fallback) ? new Excerpt("原文：", fallback) : null;
        }
        int omittedBefore = fromLine;
        int omittedAfter = lines.length - 1 - toLine;
        String header = omittedBefore > 0 ? "原文（已省略前 " + omittedBefore + " 行）：" : "原文：";
        if (omittedAfter > 0) {
            body = body + "\n（已省略后 " + omittedAfter + " 行）";
        }
        return new Excerpt(header, body);
    }

    /**
     * 把闭区间内的行拼回文本。
     *
     * @param lines    全文按行拆分的结果
     * @param fromLine 起始行（含）
     * @param toLine   结束行（含）
     * @return 行文本
     */
    private static String joinLines(String[] lines, int fromLine, int toLine) {
        StringBuilder body = new StringBuilder();
        for (int i = fromLine; i <= toLine; i++) {
            if (i > fromLine) {
                body.append('\n');
            }
            body.append(lines[i]);
        }
        return body.toString();
    }

    /**
     * 定位字符偏移落在第几行（0 起）：逐行累加长度，不预先建整张偏移表。
     *
     * @param lines 全文按行拆分的结果
     * @param pos   字符偏移
     * @return 行号；偏移超出全文时落在最后一行
     */
    private static int lineIndexAt(String[] lines, int pos) {
        int cursor = 0;
        for (int i = 0; i < lines.length; i++) {
            cursor += lines[i].length() + 1;
            if (pos < cursor) {
                return i;
            }
        }
        return lines.length - 1;
    }

    /**
     * 渲染来源锚点：链路/组件标识、节点名、记录号。
     * <p>
     * 只带来源说明，不复制正文：模型需要现状时会用工具按标识去查。
     *
     * @param source 来源锚点
     * @return 来源行；没有可用锚点时返回 null
     */
    private static String sourceMark(Map<String, Object> source) {
        Fields fields = Fields.of(source);
        String assetName = fields.text("assetName");
        String assetId = fields.text("assetId");
        List<String> parts = new ArrayList<>(3);
        if (StringUtils.hasText(assetName) || StringUtils.hasText(assetId)) {
            StringBuilder part = new StringBuilder(assetLabel(fields.text("assetType")));
            if (StringUtils.hasText(assetName)) {
                part.append("「").append(assetName.trim()).append("」");
            }
            if (StringUtils.hasText(assetId)) {
                part.append(" id=").append(assetId);
            }
            parts.add(part.toString());
        }
        String nodeName = fields.text("nodeName");
        if (StringUtils.hasText(nodeName)) {
            parts.add("节点 " + nodeName.trim());
        }
        String recordId = fields.text("recordId");
        if (StringUtils.hasText(recordId)) {
            parts.add("记录 " + recordId);
        }
        return parts.isEmpty() ? null : "来源：" + String.join("，", parts);
    }

    /**
     * 来源资产类型转中文；不认识的类型统一叫「来源」。
     *
     * @param assetType 资产类型
     * @return 展示名
     */
    private static String assetLabel(String assetType) {
        return switch (assetType == null ? "" : assetType) {
            case TYPE_CHAIN -> "链路";
            case TYPE_COMPONENT -> "组件";
            case TYPE_EXECUTION_RECORD -> "执行记录";
            default -> "来源";
        };
    }

    /**
     * 渲染资源引用标识：只给 id / code，不复制正文。
     *
     * @param payload 附件正文
     * @return 标识行；id 与 code 都没有时返回 null
     */
    private static String resourceMark(Map<String, Object> payload) {
        Fields fields = Fields.of(payload);
        List<String> parts = new ArrayList<>(2);
        String id = fields.text("id");
        if (StringUtils.hasText(id)) {
            parts.add("id=" + id);
        }
        String code = fields.text("code");
        if (StringUtils.hasText(code)) {
            parts.add("code=" + code);
        }
        return parts.isEmpty() ? null : "标识：" + String.join(", ", parts);
    }

    /**
     * 资源卡的读取入口提示：告诉模型这张卡该用哪个工具读明细。
     * <p>
     * 只加在资源卡上。单步「加入会话」是 excerpt 卡（kind 不是 resource），来源行里已经带了链路 id、
     * 节点名与记录 id，模型可以直接调读取工具，再补一行只会白占上下文。
     *
     * @param type    资源类型
     * @param payload 资源标识
     * @return 提示文本；该类型没有对应工具时返回 null
     */
    private static String resourceReadHint(String type, Map<String, Object> payload) {
        String id = Fields.of(payload).text("id");
        if (!StringUtils.hasText(id)) {
            return null;
        }
        if (TYPE_EXECUTION_RECORD.equals(type)) {
            return "（读明细：databus_execution_record_read，executionId=" + id
                + "；先不带 nodeId 取摘要，再按失败节点 id 取入参出参片段）";
        }
        if (TYPE_CHAIN.equals(type)) {
            return "（查这条链路的执行记录：databus_execution_record_search，chainId=" + id
                + "；查结构与节点配置：databus_chain_get；查健康度与慢节点：databus_monitor_metric_read）";
        }
        return null;
    }

    /**
     * provider 键转中文名；不认识的类型保留原值，便于新增 provider 时先跑通再补文案。
     *
     * @param type provider 键
     * @return 类型展示名
     */
    private static String typeName(String type) {
        if (!StringUtils.hasText(type)) {
            return "附件";
        }
        return TYPE_NAMES.getOrDefault(type, type);
    }

    /**
     * 取第一个非空文本。
     *
     * @param values 候选值
     * @return 文本
     */
    private static String firstText(String... values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return "";
    }

    /**
     * 卡片形态：决定正文怎么渲染，以及要不要出资源标识。
     */
    private enum CardKind {

        /**
         * 图片：正文随消息另发，卡片里只说明这一点。
         */
        IMAGE,

        /**
         * 文档：正文由上游注入，或指向读取工具。
         */
        DOCUMENT,

        /**
         * 资源引用：只给标识与读取入口。
         */
        RESOURCE,

        /**
         * 选区摘录：直接出前端选中的那段文字。
         */
        EXCERPT
    }

    /**
     * payload / source 的只读视图。
     * <p>
     * 这两个 Map 由 JSON 反序列化而来，数字可能是 Integer、Long 或 String，取值口径统一在这里，
     * 各处不必再写一遍「先判 null 再 String.valueOf」。
     *
     * @param raw 原始 Map，永不为 null
     */
    private record Fields(Map<String, Object> raw) {

        static Fields of(Map<String, Object> raw) {
            return new Fields(raw == null ? Map.of() : raw);
        }

        /**
         * 取文本值。
         *
         * @param key 键
         * @return 字符串；键不存在或值为 null 时返回 null
         */
        String text(String key) {
            Object value = raw.get(key);
            return value == null ? null : String.valueOf(value);
        }

        /**
         * 取整数值。
         *
         * @param key      键
         * @param fallback 取不到或不是数字时的默认值
         * @return 整数
         */
        int number(String key, int fallback) {
            Object value = raw.get(key);
            if (value instanceof Number number) {
                return number.intValue();
            }
            if (value instanceof String text) {
                try {
                    return Integer.parseInt(text.trim());
                } catch (NumberFormatException e) {
                    return fallback;
                }
            }
            return fallback;
        }
    }

    /**
     * 渲染好的原文：头部说明 + 正文。
     *
     * @param header 头部说明（含省略行数）
     * @param body   正文
     */
    private record Excerpt(String header, String body) {
    }

}
