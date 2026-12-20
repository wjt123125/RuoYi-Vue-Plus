package org.dromara.databus.expression;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Date;
import java.util.Map;

/**
 * 表达式引擎函数白名单：只挂这些方法进引擎，禁止 new / 反射 / 系统调用。
 * <p>
 * 能力范围：string 常用函数、日期格式化、math 函数；
 * 跨循环累加、拼数组不做，留给脚本组件。
 * 所有函数入参宽松（Object），null 做空值归一，不让表达式因为空值直接崩。
 *
 * @author databus
 */
public final class ExpressionFunctions {

    /** 单例（ExpressRunner 按实例方法注册函数） */
    public static final ExpressionFunctions INSTANCE = new ExpressionFunctions();

    private ExpressionFunctions() {
    }

    // ==================== string 常用 ====================

    public boolean contains(Object text, Object part) {
        return text != null && part != null && String.valueOf(text).contains(String.valueOf(part));
    }

    public boolean startsWith(Object text, Object prefix) {
        return text != null && prefix != null && String.valueOf(text).startsWith(String.valueOf(prefix));
    }

    public boolean endsWith(Object text, Object suffix) {
        return text != null && suffix != null && String.valueOf(text).endsWith(String.valueOf(suffix));
    }

    public int length(Object value) {
        if (value == null) {
            return 0;
        }
        if (value instanceof CharSequence cs) {
            return cs.length();
        }
        if (value instanceof Collection<?> c) {
            return c.size();
        }
        if (value instanceof Map<?, ?> m) {
            return m.size();
        }
        return String.valueOf(value).length();
    }

    public String trim(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    public String lower(Object value) {
        return value == null ? "" : String.valueOf(value).toLowerCase();
    }

    public String upper(Object value) {
        return value == null ? "" : String.valueOf(value).toUpperCase();
    }

    public String substring(Object value, Object start) {
        return substring(value, start, null);
    }

    public String substring(Object value, Object start, Object end) {
        if (value == null) {
            return "";
        }
        String text = String.valueOf(value);
        int from = start == null ? 0 : Integer.parseInt(String.valueOf(start));
        int to = end == null ? text.length() : Integer.parseInt(String.valueOf(end));
        from = Math.max(0, Math.min(from, text.length()));
        to = Math.max(from, Math.min(to, text.length()));
        return text.substring(from, to);
    }

    public String concat(Object a, Object b) {
        return (a == null ? "" : String.valueOf(a)) + (b == null ? "" : String.valueOf(b));
    }

    // ==================== 日期 ====================

    public String formatDate(Object value, Object pattern) {
        if (value == null) {
            return "";
        }
        String fmt = pattern == null ? "yyyy-MM-dd HH:mm:ss" : String.valueOf(pattern);
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(fmt);
        LocalDateTime time = toLocalDateTime(value);
        return time == null ? String.valueOf(value) : time.format(formatter);
    }

    public String now() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    private static LocalDateTime toLocalDateTime(Object value) {
        if (value instanceof LocalDateTime ldt) {
            return ldt;
        }
        if (value instanceof LocalDate ld) {
            return ld.atStartOfDay();
        }
        if (value instanceof Date d) {
            return LocalDateTime.ofInstant(Instant.ofEpochMilli(d.getTime()), ZoneId.systemDefault());
        }
        if (value instanceof Number n) {
            return LocalDateTime.ofInstant(Instant.ofEpochMilli(n.longValue()), ZoneId.systemDefault());
        }
        try {
            return LocalDateTime.parse(String.valueOf(value));
        } catch (Exception ignored) {
            return null;
        }
    }

    // ==================== math ====================

    public Object abs(Object value) {
        BigDecimal v = toDecimal(value);
        return v == null ? null : v.abs();
    }

    public Long round(Object value) {
        BigDecimal v = toDecimal(value);
        return v == null ? null : v.setScale(0, RoundingMode.HALF_UP).longValue();
    }

    public Long floor(Object value) {
        BigDecimal v = toDecimal(value);
        return v == null ? null : v.setScale(0, RoundingMode.FLOOR).longValue();
    }

    public Long ceil(Object value) {
        BigDecimal v = toDecimal(value);
        return v == null ? null : v.setScale(0, RoundingMode.CEILING).longValue();
    }

    public Object max(Object a, Object b) {
        BigDecimal x = toDecimal(a);
        BigDecimal y = toDecimal(b);
        if (x == null) {
            return b;
        }
        if (y == null) {
            return a;
        }
        return x.compareTo(y) >= 0 ? a : b;
    }

    public Object min(Object a, Object b) {
        BigDecimal x = toDecimal(a);
        BigDecimal y = toDecimal(b);
        if (x == null) {
            return b;
        }
        if (y == null) {
            return a;
        }
        return x.compareTo(y) <= 0 ? a : b;
    }

    private static BigDecimal toDecimal(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        if (value instanceof Number n) {
            return new BigDecimal(n.toString());
        }
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
