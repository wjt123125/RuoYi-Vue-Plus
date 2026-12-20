package org.dromara.databus.util;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 标准 JSONPath（RFC 9535）最小子集的语法解析与校验。
 * <p>
 * 只开放三种形态：属性访问（{@code $.a}）、数组下标（{@code [0]}）、括号名字（{@code ['本月 总额']}）。
 * 过滤（{@code ?()}）、通配（{@code *}）、递归下降（{@code ..}）、联合（{@code ,}）、切片（{@code :}）
 * 一律拒绝，返回可读的错误原因。解析结果按路径字符串缓存（上限 {@value #MAX_CACHE_SIZE}）。
 *
 * @author databus
 */
public final class JsonPathSyntax {

    /** 解析缓存上限（防恶意大路径撑爆内存） */
    private static final int MAX_CACHE_SIZE = 4096;

    private static final ConcurrentHashMap<String, List<Segment>> CACHE = new ConcurrentHashMap<>();

    private JsonPathSyntax() {
    }

    /**
     * 路径段：属性（名字）或数组下标。
     */
    public sealed interface Segment permits PropertySegment, IndexSegment {
    }

    /**
     * 属性段：{@code .name} 或 {@code ['name']}。
     */
    public record PropertySegment(String name) implements Segment {
    }

    /**
     * 数组下标段：{@code [0]}。
     */
    public record IndexSegment(int index) implements Segment {
    }

    /**
     * 路径不合法的受检语义异常（运行期不恢复，直接给出原因）。
     */
    public static final class InvalidPathException extends IllegalArgumentException {
        public InvalidPathException(String message) {
            super(message);
        }
    }

    /**
     * 解析路径为段列表（带缓存）。
     *
     * @param path 路径文本
     * @return 段列表（只读）
     * @throws InvalidPathException 路径为空或超出子集范围
     */
    public static List<Segment> parse(String path) {
        if (path == null) {
            throw new InvalidPathException("路径为空");
        }
        List<Segment> cached = CACHE.get(path);
        if (cached != null) {
            return cached;
        }
        List<Segment> parsed = doParse(path);
        if (CACHE.size() < MAX_CACHE_SIZE) {
            CACHE.putIfAbsent(path, parsed);
        }
        return parsed;
    }

    /**
     * 路径是否在开放子集内。
     */
    public static boolean isValid(String path) {
        try {
            parse(path);
            return true;
        } catch (InvalidPathException e) {
            return false;
        }
    }

    /**
     * 校验路径，合法返回 null，不合法返回原因。
     */
    public static String validationError(String path) {
        try {
            parse(path);
            return null;
        } catch (InvalidPathException e) {
            return e.getMessage();
        }
    }

    /**
     * 清空解析缓存（单测使用）。
     */
    public static void clearCache() {
        CACHE.clear();
    }

    private static List<Segment> doParse(String path) {
        String p = path.trim();
        if (p.isEmpty()) {
            throw new InvalidPathException("路径为空");
        }
        if (!p.startsWith("$")) {
            throw new InvalidPathException("路径必须以 $ 开头: " + path);
        }
        List<Segment> segments = new ArrayList<>();
        int i = 1;
        while (i < p.length()) {
            char c = p.charAt(i);
            if (c == '.') {
                if (i + 1 < p.length() && p.charAt(i + 1) == '.') {
                    throw new InvalidPathException("不支持递归下降 .. : " + path);
                }
                int start = ++i;
                while (i < p.length() && isNameChar(p.charAt(i))) {
                    i++;
                }
                if (i == start) {
                    throw new InvalidPathException("属性名为空（或使用了不支持的通配符/过滤写法）: " + path);
                }
                segments.add(new PropertySegment(p.substring(start, i)));
            } else if (c == '[') {
                int close = findBracketClose(p, i);
                if (close < 0) {
                    throw new InvalidPathException("括号未闭合: " + path);
                }
                String inner = p.substring(i + 1, close).trim();
                if (inner.isEmpty()) {
                    throw new InvalidPathException("括号内为空: " + path);
                }
                char first = inner.charAt(0);
                if (first == '\'' || first == '"') {
                    int closeQuote = findQuoteClose(inner, 0);
                    if (closeQuote != inner.length() - 1) {
                        throw new InvalidPathException(
                            "不支持的路径写法 [" + inner + "]（括号名字只允许单个名字，联合写法不开放）: " + path);
                    }
                    String name = inner.substring(1, closeQuote).replace("\\'", "'").replace("\\\"", "\"");
                    if (name.isEmpty()) {
                        throw new InvalidPathException("括号名字为空: " + path);
                    }
                    segments.add(new PropertySegment(name));
                } else if (inner.chars().allMatch(Character::isDigit)) {
                    try {
                        segments.add(new IndexSegment(Integer.parseInt(inner)));
                    } catch (NumberFormatException e) {
                        throw new InvalidPathException("数组下标过大: " + path);
                    }
                } else {
                    throw new InvalidPathException(
                        "不支持的路径写法 [" + inner + "]（只开放属性访问、数组下标、['名字']；过滤/通配/切片/联合不开放）: " + path);
                }
                i = close + 1;
            } else {
                throw new InvalidPathException("不支持的路径语法（位置 " + i + "）: " + path);
            }
        }
        return List.copyOf(segments);
    }

    /**
     * 从开头引号处找配对的结束引号位置（处理反斜杠转义），找不到返回 -1。
     */
    private static int findQuoteClose(String text, int start) {
        char quote = text.charAt(start);
        for (int i = start + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == quote) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 找与 {@code [} 配对的 {@code ]}，跳过引号内的内容。
     */
    private static int findBracketClose(String p, int open) {
        char quote = 0;
        for (int i = open + 1; i < p.length(); i++) {
            char c = p.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == ']') {
                return i;
            }
        }
        return -1;
    }

    /**
     * 点路径属性名允许的字符：字母、数字（含中文）、下划线、短横线。
     */
    private static boolean isNameChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-';
    }
}
