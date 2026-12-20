package org.dromara.databus.component.schema;

import tools.jackson.databind.ObjectMapper;
import org.dromara.databus.component.schema.annotation.DatabusCmp;
import org.dromara.databus.component.schema.annotation.DatabusOut;
import org.dromara.databus.component.schema.introspect.CfgIntrospector;
import org.dromara.databus.component.schema.model.ComponentSchemaBody;
import org.dromara.databus.component.schema.model.OutSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 组件产出声明机制单测：注解读取、类型校验、重名校验、schema 体序列化往返，
 * 以及脚本节点配置级产出声明（ScriptConfig.outputs）可被反射进配置表单。
 *
 * @author databus
 */
@Tag("dev")
class OutputDeclarationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @DatabusCmp(name = "样例", icon = "ph:x", description = "样例", outputs = {
        @DatabusOut(name = "金额", type = "number", description = "订单金额（元）"),
        @DatabusOut(name = "状态", type = "string")
    })
    static class ValidSample {
    }

    @DatabusCmp(name = "重复样例", icon = "ph:x", description = "样例", outputs = {
        @DatabusOut(name = "重复", type = "string"),
        @DatabusOut(name = "重复", type = "number")
    })
    static class DuplicateSample {
    }

    @DatabusCmp(name = "非法类型样例", icon = "ph:x", description = "样例", outputs = {
        @DatabusOut(name = "金额", type = "money")
    })
    static class InvalidTypeSample {
    }

    @Test
    void shouldReadDeclaredOutputs() {
        DatabusOut[] declared = ValidSample.class.getAnnotation(DatabusCmp.class).outputs();
        List<OutSchema> outputs = CfgIntrospector.introspectOutputs(declared, "ValidSample");

        assertEquals(2, outputs.size());
        assertEquals(new OutSchema("金额", "number", "订单金额（元）"), outputs.get(0));
        assertEquals(new OutSchema("状态", "string", null), outputs.get(1));
    }

    @Test
    void shouldRejectDuplicateOutputNames() {
        DatabusOut[] declared = DuplicateSample.class.getAnnotation(DatabusCmp.class).outputs();
        IllegalStateException error = assertThrows(IllegalStateException.class,
            () -> CfgIntrospector.introspectOutputs(declared, "DuplicateSample"));
        assertTrue(error.getMessage().contains("重名"));
    }

    @Test
    void shouldRejectUnknownOutputType() {
        DatabusOut[] declared = InvalidTypeSample.class.getAnnotation(DatabusCmp.class).outputs();
        IllegalStateException error = assertThrows(IllegalStateException.class,
            () -> CfgIntrospector.introspectOutputs(declared, "InvalidTypeSample"));
        assertTrue(error.getMessage().contains("type 非法"));
    }

    @Test
    void shouldRoundTripSchemaBodyWithOutputs() {
        ComponentSchemaBody body = new ComponentSchemaBody(List.of(),
            List.of(new OutSchema("金额", "number", "订单金额")));

        ComponentSchemaBody parsed = MAPPER.readValue(
            MAPPER.writeValueAsString(body), ComponentSchemaBody.class);

        assertNotNull(parsed);
        assertEquals(1, parsed.outputs().size());
        assertEquals("金额", parsed.outputs().get(0).name());
        assertEquals("number", parsed.outputs().get(0).type());
    }

    @Test
    void shouldReadLegacySchemaBodyWithoutOutputs() {
        ComponentSchemaBody legacy = MAPPER.readValue("{\"fields\":[]}", ComponentSchemaBody.class);
        assertNotNull(legacy);
        assertTrue(legacy.outputs().isEmpty());
    }

    @Test
    void shouldExposeScriptConfigOutputsAsDeclaredField() {
        List<String> fieldNames = CfgIntrospector.introspect(
                org.dromara.databus.component.config.ScriptConfig.class)
            .stream().map(p -> p.name()).toList();

        assertTrue(fieldNames.contains("outputs"), "脚本节点应可在配置里自报产出清单");
    }
}
