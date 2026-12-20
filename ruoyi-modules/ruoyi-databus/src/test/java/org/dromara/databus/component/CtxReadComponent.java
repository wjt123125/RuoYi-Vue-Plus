package org.dromara.databus.component;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import lombok.extern.slf4j.Slf4j;

/**
 * 执行引擎骨架测试：从上下文读取上游节点的产出，再写入自己的产出区，验证节点间数据流转。
 * <p>
 * 验证 {@link DatabusNodeComponent#get(String)} / {@link #getOrDefault(String, Object)} 与 {@code {{ }} 表达式解析。
 *
 * @author databus
 */
@Slf4j
@LiteflowComponent("ctxRead")
public class CtxReadComponent extends DatabusNodeComponent {

    @Override
    public void process() {
        String greeting = get("$.nodes.ctxWrite.greeting");
        Integer count = getOrDefault("$.nodes.ctxWrite.count", 0);
        // 嵌入表达式：把上游节点产出拼进模板
        String echo = resolveParam("greeting={{ $.nodes.ctxWrite.greeting }},count={{ $.nodes.ctxWrite.count }}").toString();
        output("echo", echo);
        output("count", count);
        log.info("ctxRead: greeting={}, count={}, echo={}", greeting, count, echo);
    }
}
