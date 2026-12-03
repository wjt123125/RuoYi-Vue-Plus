package org.dromara.databus.ai.schema;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Schema 平台限制单测：根类型、层级、additionalProperties 与 $ref。
 *
 * @author databus
 */
@Tag("dev")
class JsonSchemaGuardTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void shouldRejectNonObjectRoot() {
        ServiceException error = assertThrows(ServiceException.class,
            () -> JsonSchemaGuard.check(schema("""
                {"type":"string"}
                """)));

        assertTrue(error.getMessage().contains("type 必须是 object"));
    }

    @Test
    void shouldRejectThirdLevelNesting() {
        ServiceException error = assertThrows(ServiceException.class,
            () -> JsonSchemaGuard.check(schema("""
                {"type":"object","additionalProperties":false,"properties":{
                  "a":{"type":"object","additionalProperties":false,"properties":{
                    "b":{"type":"object","additionalProperties":false,"properties":{
                      "c":{"type":"string"}
                    }}
                  }}
                }}
                """)));

        assertTrue(error.getMessage().contains("最多支持两层"));
    }

    @Test
    void shouldRejectObjectWithoutAdditionalProperties() {
        ServiceException error = assertThrows(ServiceException.class,
            () -> JsonSchemaGuard.check(schema("""
                {"type":"object","properties":{"a":{"type":"string"}}}
                """)));

        assertTrue(error.getMessage().contains("additionalProperties"));
    }

    @Test
    void shouldAcceptTwoLevelSchema() {
        String json = """
            {"type":"object","additionalProperties":false,"properties":{
              "summary":{"type":"string"},
              "score":{"type":"number"},
              "tags":{"type":"array","items":{"type":"string"}},
              "items":{"type":"array","items":{"type":"object","additionalProperties":false,"properties":{
                "sentiment":{"type":"string"},
                "confidence":{"type":"number"}
              }}},
              "meta":{"type":"object","additionalProperties":false,"properties":{
                "source":{"type":"string"},
                "codes":{"type":"array","items":{"type":"integer"}}
              }}
            }}
            """;

        assertDoesNotThrow(() -> JsonSchemaGuard.check(schema(json)));
    }

    @Test
    void shouldRejectRef() {
        ServiceException error = assertThrows(ServiceException.class,
            () -> JsonSchemaGuard.check(schema("""
                {"type":"object","additionalProperties":false,"properties":{
                  "a":{"$ref":"#/$defs/a"}
                }}
                """)));

        assertTrue(error.getMessage().contains("$ref"));
    }

    private JsonNode schema(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}