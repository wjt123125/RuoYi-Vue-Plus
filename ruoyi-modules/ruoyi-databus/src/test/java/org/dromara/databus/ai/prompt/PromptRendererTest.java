package org.dromara.databus.ai.prompt;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.context.DatabusContext;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prompt 渲染器单测：内置变量、路径求值、对象序列化与缺失路径报错。
 *
 * @author databus
 */
@Tag("dev")
class PromptRendererTest {

    private final PromptRenderer renderer = new PromptRenderer();

    private DatabusContext context() {
        return DatabusContext.fromJson("""
            {"a":{"b":"hello"},"obj":{"x":1},"num":7,"flag":true,"empty":""}
            """);
    }

    @Test
    void shouldReplaceBuiltinsAndPathExpressions() {
        Map<String, String> builtins = Map.of(
            "_executionId", "exec-1",
            "_nodeId", "node-1",
            "_chainCode", "demo-chain");

        RenderedPrompt rendered = renderer.render(
            "执行 {{ _executionId }}，节点 {{_nodeId}}，链 {{ _chainCode }}",
            "值={{ $.a.b }}；对象={{ $.obj }}；数字={{ $.num }}；布尔={{ $.flag }}",
            context(), builtins);

        assertTrue(rendered.system().contains("执行 exec-1"));
        assertTrue(rendered.system().contains("节点 node-1"));
        assertTrue(rendered.system().contains("链 demo-chain"));
        assertFalse(rendered.system().contains("{{"));

        assertTrue(rendered.user().contains("值=hello"));
        assertTrue(rendered.user().contains("对象={\"x\":1}"));
        assertTrue(rendered.user().contains("数字=7"));
        assertTrue(rendered.user().contains("布尔=true"));

        List<String> paths = rendered.variables().stream().map(PromptVariable::path).toList();
        assertEquals(List.of("$.a.b", "$.obj", "$.num", "$.flag"), paths);
        assertEquals(5, charsOf(rendered, "$.a.b"));
        assertEquals("{\"x\":1}".length(), charsOf(rendered, "$.obj"));
        assertEquals(rendered.system().length() + rendered.user().length(), rendered.totalChars());
    }

    @Test
    void shouldFillNowAutomaticallyWhenMissing() {
        RenderedPrompt rendered = renderer.render("时间={{ _now }}", null, context(), Map.of());

        assertFalse(rendered.system().contains("{{"));
        assertTrue(rendered.system().length() > "时间=".length());
    }

    @Test
    void shouldThrowWithPathWhenPathMissing() {
        ServiceException error = assertThrows(ServiceException.class,
            () -> renderer.render(null, "{{ $.missing.x }}", context(), Map.of()));

        assertTrue(error.getMessage().contains("$.missing.x"));
    }

    @Test
    void shouldThrowWhenValueIsEmpty() {
        ServiceException error = assertThrows(ServiceException.class,
            () -> renderer.render(null, "空值={{ $.empty }}", context(), Map.of()));

        assertTrue(error.getMessage().contains("$.empty"));
        assertTrue(error.getMessage().contains("取值为空"));
    }

    @Test
    void shouldAccumulateCharsForRepeatedPathButKeepOneVariable() {
        RenderedPrompt rendered = renderer.render(null, "{{ $.a.b }}|{{ $.a.b }}", context(), Map.of());

        assertEquals("hello|hello", rendered.user());
        assertEquals(1, rendered.variables().size());
        assertEquals(10, rendered.variables().get(0).chars());
    }

    private int charsOf(RenderedPrompt rendered, String path) {
        return rendered.variables().stream()
            .filter(variable -> variable.path().equals(path))
            .findFirst()
            .orElseThrow()
            .chars();
    }
}