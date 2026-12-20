package org.dromara.databus.component;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import lombok.extern.slf4j.Slf4j;

/**
 * 执行引擎骨架测试：向自己的产出区写固定值，供下游节点读取。
 * <p>
 * 验证 {@link DatabusNodeComponent#output(String, Object)} 固定写入 {@code $.nodes.<节点标识>.<字段>}。
 *
 * @author databus
 */
@Slf4j
@LiteflowComponent("ctxWrite")
public class CtxWriteComponent extends DatabusNodeComponent {

    @Override
    public void process() {
        output("greeting", "hello-databus");
        output("count", 42);
        log.info("ctxWrite: 已写入 $.nodes.ctxWrite.greeting 与 $.nodes.ctxWrite.count");
    }
}
