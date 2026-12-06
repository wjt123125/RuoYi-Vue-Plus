package org.dromara.databus.service.support.component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.databus.component.schema.enums.EditorKind;
import org.dromara.databus.domain.DatabusComponent;
import org.dromara.databus.mapper.DatabusComponentMapper;
import org.dromara.databus.script.host.ScriptArtifact;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 脚本契约物化：把编译产物里的 node_type/editor/param_schema/data_example 与连接器依赖行
 * 写成 databus_component 的契约缓存列。
 * <p>
 * 保存脚本、回滚脚本、启动补课、热重载四条路径共用本类，避免「保存时物化、启动时不物化」
 * 造成库里的契约列与运行中的节点不一致——官方件（如 aiChat）改成库存脚本件后，
 * 源码正本在库里、启动时不再有资源文件兜底，这一步尤其不能省。
 * <p>
 * 事务边界由调用方提供：保存/回滚由 {@code DatabusComponentServiceImpl} 的事务覆盖，
 * 启动/重载由 {@code ScriptComponentReloader} 逐件开事务（依赖行先删后插必须原子）。
 *
 * @author databus
 */
@Slf4j
@RequiredArgsConstructor
@Component
public class ScriptContractWriter {

    private final DatabusComponentMapper componentMapper;

    private final ComponentConnectorDepSupport depSupport;

    /**
     * 保存/回滚路径：契约列填到调用方的 update 实体上，并全量重写依赖行。
     *
     * @param update        与工件列合并后一次 updateById 的实体
     * @param componentCode 组件编码（依赖行按此全量重写）
     * @param artifact      编译产物
     */
    public void apply(DatabusComponent update, String componentCode, ScriptArtifact artifact) {
        fill(update, artifact);
        depSupport.writeConnectorDeps(componentCode, artifact.fields());
    }

    /**
     * 启动/热重载路径：库中契约列与编译产物有漂移才写库；依赖行做差量比对。
     *
     * @param row      已加载的组件行（方法内同步契约列，供随后的注册器/日志读取）
     * @param artifact 编译产物
     * @return true 表示本次写入了契约列
     */
    public boolean materializeIfChanged(DatabusComponent row, ScriptArtifact artifact) {
        boolean changed = contractChanged(row, artifact);
        if (changed) {
            DatabusComponent update = new DatabusComponent();
            update.setId(row.getId());
            fill(update, artifact);
            componentMapper.updateById(update);
            row.setNodeType(update.getNodeType());
            row.setEditor(update.getEditor());
            row.setParamSchema(update.getParamSchema());
            if (update.getDataExample() != null) {
                row.setDataExample(update.getDataExample());
            }
            log.info("[databus-script] 契约列已按脚本源码物化 code={}, version={}",
                row.getComponentCode(), row.getVersion());
        }
        depSupport.writeConnectorDepsIfChanged(row.getComponentCode(), artifact.fields());
        return changed;
    }

    private void fill(DatabusComponent update, ScriptArtifact artifact) {
        update.setNodeType(artifact.nodeType().name());
        update.setEditor(EditorKind.FORM.jsonValue());
        update.setParamSchema(artifact.paramSchemaJson());
        if (artifact.dataExample() != null) {
            update.setDataExample(artifact.dataExample());
        }
    }

    private boolean contractChanged(DatabusComponent row, ScriptArtifact artifact) {
        if (!Objects.equals(row.getNodeType(), artifact.nodeType().name())) {
            return true;
        }
        if (!Objects.equals(row.getEditor(), EditorKind.FORM.jsonValue())) {
            return true;
        }
        if (!Objects.equals(row.getParamSchema(), artifact.paramSchemaJson())) {
            return true;
        }
        // data_example 无法用 null 清空：只有产物给出新值且与库中不同才算漂移
        return artifact.dataExample() != null
            && !Objects.equals(row.getDataExample(), artifact.dataExample());
    }
}