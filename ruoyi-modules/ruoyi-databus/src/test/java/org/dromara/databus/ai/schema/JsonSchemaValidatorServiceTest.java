package org.dromara.databus.ai.schema;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JSON Schema 校验服务单测：字段路径、中文原因与合法输出。
 *
 * @author databus
 */
@Tag("dev")
class JsonSchemaValidatorServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final JsonSchemaValidatorService service = new JsonSchemaValidatorService();

    @Test
    void shouldReportMissingRequiredAndTypeErrorWithPath() {
        SchemaValidationResult result = service.validate(schema(), """
            {"items":[{"confidence":"high"}]}
            """);

        assertFalse(result.valid());
        String errors = String.join("\n", result.errors());
        assertTrue(errors.contains("items[0].sentiment"), errors);
        assertTrue(errors.contains("缺少必填字段"), errors);
        assertTrue(errors.contains("items[0].confidence"), errors);
        assertTrue(errors.contains("应为 number，实际 string"), errors);
    }

    @Test
    void shouldPassValidOutput() {
        SchemaValidationResult result = service.validate(schema(), """
            {"items":[{"sentiment":"positive","confidence":0.92}]}
            """);

        assertTrue(result.valid(), String.join("；", result.errors()));
        assertTrue(result.errors().isEmpty());
    }

    @Test
    void shouldReportInvalidJsonText() {
        SchemaValidationResult result = service.validate(schema(), "not-json");

        assertFalse(result.valid());
        assertTrue(result.errors().get(0).contains("不是合法 JSON"));
    }

    private JsonNode schema() {
        try {
            return MAPPER.readTree("""
                {"type":"object","additionalProperties":false,"properties":{
                  "items":{"type":"array","items":{"type":"object","additionalProperties":false,
                    "required":["sentiment"],"properties":{
                      "sentiment":{"type":"string"},
                      "confidence":{"type":"number"}
                    }}}
                }}
                """);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}