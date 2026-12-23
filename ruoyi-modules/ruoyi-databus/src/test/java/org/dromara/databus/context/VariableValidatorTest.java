package org.dromara.databus.context;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.el.bean.ChainVariable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 变量清单校验单测：保存期定义校验 + 执行前 INPUT 必填校验。
 *
 * @author databus
 */
@Tag("dev")
@DisplayName("变量清单：校验")
class VariableValidatorTest {

    private static ChainVariable var(String name, String type, String source) {
        ChainVariable v = new ChainVariable();
        v.setName(name);
        v.setType(type);
        v.setSource(source);
        return v;
    }

    @Test
    void validDefsShouldPass() {
        ChainVariable input = var("订单号", "string", ChainVariable.SOURCE_INPUT);
        input.setRequired(true);
        ChainVariable bind = var("订单金额", "number", ChainVariable.SOURCE_BIND);
        bind.setNodeId("查订单");
        bind.setField("金额");
        ChainVariable computed = var("是否大额", "boolean", ChainVariable.SOURCE_COMPUTED);
        computed.setNodeId("计算变量1");
        computed.setField("result");

        assertDoesNotThrow(() -> InputParamValidator.validateVariableDefs(List.of(input, bind, computed)));
    }

    @Test
    void shouldRejectDuplicateName() {
        List<ChainVariable> variables = List.of(
            var("订单号", "string", ChainVariable.SOURCE_INPUT),
            var("订单号", "string", ChainVariable.SOURCE_INPUT));
        ServiceException error = assertThrows(ServiceException.class,
            () -> InputParamValidator.validateVariableDefs(variables));
        assertTrue(error.getMessage().contains("重复"));
    }

    @Test
    void shouldRejectInvalidTypeAndSource() {
        ServiceException typeError = assertThrows(ServiceException.class,
            () -> InputParamValidator.validateVariableDefs(List.of(var("x", "money", ChainVariable.SOURCE_INPUT))));
        assertTrue(typeError.getMessage().contains("类型非法"));

        ServiceException sourceError = assertThrows(ServiceException.class,
            () -> InputParamValidator.validateVariableDefs(List.of(var("x", "string", "PATH"))));
        assertTrue(sourceError.getMessage().contains("来源非法"));
    }

    @Test
    void shouldRequireSourceNodeForBoundVariables() {
        ChainVariable bind = var("订单金额", "number", ChainVariable.SOURCE_BIND);
        ServiceException error = assertThrows(ServiceException.class,
            () -> InputParamValidator.validateVariableDefs(List.of(bind)));
        assertTrue(error.getMessage().contains("来源节点"));

        ChainVariable computed = var("是否大额", "boolean", ChainVariable.SOURCE_COMPUTED);
        computed.setNodeId("计算变量1");
        ServiceException fieldError = assertThrows(ServiceException.class,
            () -> InputParamValidator.validateVariableDefs(List.of(computed)));
        assertTrue(fieldError.getMessage().contains("产出字段"));
    }

    @Test
    void requiredInputVariableShouldBeCheckedAgainstRequestKeys() {
        ChainVariable input = var("订单号", "string", ChainVariable.SOURCE_INPUT);
        input.setRequired(true);
        ChainVariable bind = var("订单金额", "number", ChainVariable.SOURCE_BIND);
        bind.setNodeId("查订单");
        bind.setField("金额");
        bind.setRequired(true);
        List<ChainVariable> variables = List.of(input, bind);

        assertDoesNotThrow(() -> InputParamValidator.validateRequiredVariables(variables, Map.of("订单号", "A1001")));

        ServiceException missing = assertThrows(ServiceException.class,
            () -> InputParamValidator.validateRequiredVariables(variables, Map.of("其他", "x")));
        assertTrue(missing.getMessage().contains("缺少必填变量"));

        ServiceException blank = assertThrows(ServiceException.class,
            () -> InputParamValidator.validateRequiredVariables(variables, Map.of("订单号", "")));
        assertTrue(blank.getMessage().contains("不能为空"));
    }
}
