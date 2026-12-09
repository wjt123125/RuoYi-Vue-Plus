package org.dromara.databus.agent.support;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 统一脱敏单测：凭据字段与连接串口令必须遮蔽，普通业务文本不受影响。
 *
 * @author databus
 */
@Tag("dev")
class SensitiveMaskerTest {

    @Test
    void masksCredentialFieldsInJson() {
        String json = "{\"host\":\"db\",\"password\":\"p@ss\",\"token\":\"abc\",\"apiKey\":\"k\"}";

        String masked = SensitiveMasker.mask(json);

        assertFalse(masked.contains("p@ss"));
        assertFalse(masked.contains("abc"));
        assertFalse(masked.contains("\"k\""));
        assertTrue(masked.contains("\"password\":\"***\""));
        assertTrue(masked.contains("\"token\":\"***\""));
        assertTrue(masked.contains("\"apiKey\":\"***\""));
        assertTrue(masked.contains("\"host\":\"db\""), "非凭据字段必须保持原样");
    }

    @Test
    void masksConnectionStringPassword() {
        String masked = SensitiveMasker.mask("jdbc:mysql://root:secret@10.0.0.1:3306/db");

        assertEquals("jdbc:mysql://root:***@10.0.0.1:3306/db", masked);
    }

    @Test
    void leavesNormalTextUntouched() {
        assertNull(SensitiveMasker.mask(null));
        assertEquals("", SensitiveMasker.mask(""));
        assertEquals("hello world", SensitiveMasker.mask("hello world"));
    }

    @Test
    void truncatesAfterMasking() {
        String json = "{\"password\":\"p@ss-" + "x".repeat(50) + "\"}";

        String masked = SensitiveMasker.maskAndTruncate(json, 10);

        assertTrue(masked.endsWith("…(已截断)"));
        assertTrue(masked.startsWith("{\"password"));
        assertFalse(masked.contains("p@ss"));
    }
}