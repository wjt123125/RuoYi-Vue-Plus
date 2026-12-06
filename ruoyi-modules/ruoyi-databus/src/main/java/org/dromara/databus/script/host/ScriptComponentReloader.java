package org.dromara.databus.script.host;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.databus.domain.DatabusComponent;
import org.dromara.databus.domain.vo.ScriptRuntimeVo;
import org.dromara.databus.enums.ComponentStatusEnum;
import org.dromara.databus.mapper.DatabusComponentMapper;
import org.dromara.databus.service.support.component.ScriptContractWriter;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * 脚本件「热重载通道」：启动补课与 {@code /script/reload} 共用同一条
 * 「编译 → 物化契约 → 注册 FlowBus」流水线。
 *
 * <p>启动时全量捞启用中的脚本件逐件重放；运行期由治理端点在改完库里的
 * {@code script_body}（例如官方件走 SQL 迁移）后按 code 触发单件重载，
 * 不必重启应用。
 *
 * <p>每件单独开事务：契约列更新与依赖行「先删后插」必须原子，一件失败不影响
 * 其余件（失败只记运行时健康台账，同启动补课口径）。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScriptComponentReloader {

    private final DatabusComponentMapper componentMapper;

    private final JavaSourceCompiler scriptCompiler;

    private final ScriptComponentRegistrar scriptRegistrar;

    private final ScriptContractWriter contractWriter;

    private final TransactionTemplate transactionTemplate;

    /**
     * 重载脚本组件。
     *
     * @param code 组件编码；留空表示重载全部启用中的脚本件
     * @return 逐件运行时健康结果（成功与失败都在列表里）
     */
    public List<ScriptRuntimeVo> reload(String code) {
        List<DatabusComponent> rows = selectRows(code);
        List<ScriptRuntimeVo> results = new ArrayList<>(rows.size());
        for (DatabusComponent row : rows) {
            results.add(reloadOne(row));
        }
        return results;
    }

    private List<DatabusComponent> selectRows(String code) {
        if (StringUtils.isNotBlank(code)) {
            DatabusComponent row = componentMapper.selectOne(Wrappers.<DatabusComponent>lambdaQuery()
                .eq(DatabusComponent::getComponentCode, code.trim()));
            if (row == null) {
                throw new ServiceException("组件不存在：" + code);
            }
            if (!ComponentStatusEnum.ENABLED.getCode().equals(row.getStatus())) {
                throw new ServiceException("组件未启用，不能重载：" + code);
            }
            if (StringUtils.isBlank(row.getScriptBody())) {
                throw new ServiceException("组件没有脚本正文，不能重载：" + code);
            }
            return List.of(row);
        }
        return componentMapper.selectList(Wrappers.<DatabusComponent>lambdaQuery()
            .eq(DatabusComponent::getStatus, ComponentStatusEnum.ENABLED.getCode())
            .isNotNull(DatabusComponent::getScriptBody)
            .ne(DatabusComponent::getScriptBody, "")
            .orderByAsc(DatabusComponent::getId));
    }

    private ScriptRuntimeVo reloadOne(DatabusComponent row) {
        try {
            ScriptArtifact artifact = scriptCompiler.compile(row.getScriptBody());
            return transactionTemplate.execute(status -> {
                contractWriter.materializeIfChanged(row, artifact);
                return scriptRegistrar.register(row, artifact);
            });
        } catch (Exception e) {
            String message = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            log.error("[databus-script] 脚本件重载失败 code={}, version={}：{}",
                row.getComponentCode(), row.getVersion(), message, e);
            return scriptRegistrar.markFailed(row.getId(), row.getComponentCode(), row.getVersion(), message);
        }
    }
}