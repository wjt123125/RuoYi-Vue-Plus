package org.dromara.databus.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 标准 JSONPath 最小子集解析单测：只开放属性访问、数组下标、括号名字；
 * 过滤、通配、递归下降、切片、联合一律拒绝；解析结果带缓存。
 *
 * @author databus
 */
@Tag("dev")
@DisplayName("JsonPathSyntax 最小子集解析")
class JsonPathSyntaxTest {

    @Test
    void shouldParseAllowedForms() {
        List<JsonPathSyntax.Segment> segs =
            JsonPathSyntax.parse("$.nodes.查订单.金额");
        assertEquals(3, segs.size());
        assertEquals("nodes", ((JsonPathSyntax.PropertySegment) segs.get(0)).name());
        assertEquals("查订单", ((JsonPathSyntax.PropertySegment) segs.get(1)).name());
        assertEquals("金额", ((JsonPathSyntax.PropertySegment) segs.get(2)).name());

        List<JsonPathSyntax.Segment> withIndex = JsonPathSyntax.parse("$.nodes.list.records[0].id");
        assertEquals(5, withIndex.size());
        assertEquals(0, ((JsonPathSyntax.IndexSegment) withIndex.get(3)).index());

        List<JsonPathSyntax.Segment> bracket = JsonPathSyntax.parse("$.vars['本月 总额']");
        assertEquals(2, bracket.size());
        assertEquals("本月 总额", ((JsonPathSyntax.PropertySegment) bracket.get(1)).name());
    }

    @Test
    void shouldRejectUnsupportedForms() {
        assertFalse(JsonPathSyntax.isValid("$.nodes.list[?(@.amount > 1)]"), "过滤应被拒绝");
        assertFalse(JsonPathSyntax.isValid("$.nodes.list[*]"), "通配应被拒绝");
        assertFalse(JsonPathSyntax.isValid("$.nodes..金额"), "递归下降应被拒绝");
        assertFalse(JsonPathSyntax.isValid("$.nodes.list[0:2]"), "切片应被拒绝");
        assertFalse(JsonPathSyntax.isValid("$.nodes['a','b']"), "联合应被拒绝");
        assertFalse(JsonPathSyntax.isValid("nodes.金额"), "缺少 $ 根应被拒绝");
        assertFalse(JsonPathSyntax.isValid("$.nodes.订单.金额 > 1000"), "比较表达式不是路径");
    }

    @Test
    void shouldGiveReadableError() {
        String filterError = JsonPathSyntax.validationError("$.nodes.list[?(@ > 1)]");
        assertNotNull(filterError);
        assertTrue(filterError.contains("不开放"), filterError);

        String rootError = JsonPathSyntax.validationError("user.name");
        assertTrue(rootError.contains("$"), rootError);

        assertThrows(JsonPathSyntax.InvalidPathException.class, () -> JsonPathSyntax.parse("$..."));
    }

    @Test
    void shouldCacheParsedResult() {
        JsonPathSyntax.clearCache();
        List<JsonPathSyntax.Segment> first = JsonPathSyntax.parse("$.nodes.cache.金额");
        List<JsonPathSyntax.Segment> second = JsonPathSyntax.parse("$.nodes.cache.金额");
        assertSame(first, second, "同一路径应命中缓存返回同一实例");
    }
}
