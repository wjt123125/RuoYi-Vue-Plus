package org.dromara.databus.executor;

import org.dromara.databus.util.JsonCodec;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 执行记录 JSON 截断单测：小串原样、大串转可解析摘要。
 *
 * @author databus
 */
@Tag("dev")
class TraceJsonTruncatorTest {

    @Test
    void shouldKeepSmallJsonUnchanged() {
        String json = "{\"a\":1}";
        assertSame(json, TraceJsonTruncator.truncate(json));
    }

    @Test
    void shouldReturnParseableSummaryForLargeJson() {
        String json = "{\"data\":\"" + "x".repeat(70000) + "\"}";
        String truncated = TraceJsonTruncator.truncate(json);

        Object parsed = JsonCodec.parseStrict(truncated);
        assertTrue(parsed instanceof Map, "截断结果必须是可解析的 JSON 对象");
        Map<?, ?> summary = (Map<?, ?>) parsed;

        assertEquals(Boolean.TRUE, summary.get("_truncated"));
        assertEquals(json.length(), ((Number) summary.get("originalChars")).intValue());
        assertTrue(((String) summary.get("preview")).length() <= 60000);
        assertTrue(((String) summary.get("sha256")).matches("[0-9a-f]{64}"));
    }
}