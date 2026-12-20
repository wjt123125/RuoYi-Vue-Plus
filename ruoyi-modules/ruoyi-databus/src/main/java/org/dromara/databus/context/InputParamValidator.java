package org.dromara.databus.context;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.component.schema.model.OutSchema;
import org.dromara.databus.el.bean.ChainInputParam;
import org.dromara.databus.el.bean.ChainVariable;
import org.dromara.databus.util.JsonCodec;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 链路入参登记表校验工具（2026-09-27 拍板，见 databus-context-design.md §3.4）。
 * <p>
 * 两类校验：保存时校验登记表本身（路径以 {@code $.} 开头、不可重复）；
 * 执行前校验必填（必填路径在最终入参上取不到、或为空字符串即拦截）。
 * 默认值不参与真实执行，故本类不处理默认值注入。
 *
 * @author databus
 */
@Slf4j
public final class InputParamValidator {

    private InputParamValidator() {
    }

    /**
     * 保存时校验变量清单定义：
     * 名字非空且不重复、类型限五种、来源合法、BIND/COMPUTED 必须指定来源节点与产出字段。
     *
     * @param variables 变量清单（可空）
     */
    public static void validateVariableDefs(List<ChainVariable> variables) {
        if (variables == null || variables.isEmpty()) {
            return;
        }
        Set<String> seen = new HashSet<>();
        for (ChainVariable variable : variables) {
            if (variable == null) {
                throw new ServiceException("变量清单存在空条目");
            }
            String name = variable.getName() == null ? "" : variable.getName().trim();
            if (name.isEmpty()) {
                throw new ServiceException("变量名不能为空");
            }
            if (!seen.add(name)) {
                throw new ServiceException("变量名重复：" + name);
            }
            String type = variable.getType() == null ? "" : variable.getType().trim();
            if (!OutSchema.ALLOWED_TYPES.contains(type)) {
                throw new ServiceException("变量类型非法：" + variable.getType() + "（变量 " + name
                    + "），只允许 " + OutSchema.ALLOWED_TYPES);
            }
            String source = variable.getSource() == null ? "" : variable.getSource().trim();
            boolean sourceValid = ChainVariable.SOURCE_INPUT.equals(source)
                || ChainVariable.SOURCE_BIND.equals(source)
                || ChainVariable.SOURCE_COMPUTED.equals(source);
            if (!sourceValid) {
                throw new ServiceException("变量来源非法：" + variable.getSource() + "（变量 " + name
                    + "），只允许 INPUT / BIND / COMPUTED");
            }
            if (!ChainVariable.SOURCE_INPUT.equals(source)
                && (variable.getNodeId() == null || variable.getNodeId().isBlank()
                || variable.getField() == null || variable.getField().isBlank())) {
                throw new ServiceException("变量 " + name + " 是绑定/计算来源，必须指定来源节点与产出字段");
            }
        }
    }

    /**
     * 执行前必填校验（变量清单口径）：INPUT 来源的必填变量按名字取入参 JSON 顶层键，
     * 取不到 / null / 空字符串 / 空集合即拦截。
     *
     * @param variables   变量清单
     * @param requestData 执行入参（JSON 对象）
     */
    public static void validateRequiredVariables(List<ChainVariable> variables, Object requestData) {
        if (variables == null || variables.isEmpty()) {
            return;
        }
        Map<?, ?> data = requestData instanceof Map<?, ?> map ? map : Map.of();
        for (ChainVariable variable : variables) {
            if (variable == null || !ChainVariable.SOURCE_INPUT.equals(variable.getSource())
                || !Boolean.TRUE.equals(variable.getRequired())) {
                continue;
            }
            String name = variable.getName();
            if (name == null || name.isBlank()) {
                continue;
            }
            if (!data.containsKey(name)) {
                throw new ServiceException("缺少必填变量：" + name);
            }
            Object value = data.get(name);
            if (value == null || value instanceof CharSequence cs && cs.isEmpty()) {
                throw new ServiceException("必填变量不能为空：" + name);
            }
            if (value instanceof Collection<?> collection && collection.isEmpty()) {
                throw new ServiceException("必填变量不能为空：" + name);
            }
        }
    }

    /**
     * 保存时校验登记表：路径必须以 $. 开头且不可重复（空表直接放行）。
     */
    public static void validateDefs(List<ChainInputParam> params) {
        if (params == null || params.isEmpty()) {
            return;
        }
        Set<String> seen = new HashSet<>();
        for (ChainInputParam param : params) {
            String path = param.getPath() == null ? null : param.getPath().trim();
            if (path == null || path.isBlank() || !path.startsWith("$.")) {
                throw new ServiceException("入参登记路径必须以 $. 开头：" + param.getPath());
            }
            if (!seen.add(path)) {
                throw new ServiceException("入参登记路径重复：" + path);
            }
        }
    }

    /**
     * 执行前必填校验：必填路径在入参上取不到（PathNotFoundException）或值为空字符串即拦截。
     * <p>
     * 入参为 null 时按空文档处理——任何必填路径都会失败。
     */
    public static void validateRequired(List<ChainInputParam> params, Object requestData) {
        if (params == null || params.isEmpty()) {
            return;
        }
        DocumentContext document = JsonPath.parse(requestData == null ? "{}" : JsonCodec.toJson(requestData));
        for (ChainInputParam param : params) {
            if (!Boolean.TRUE.equals(param.getRequired())) {
                continue;
            }
            Object value;
            try {
                value = document.read(param.getPath());
            } catch (PathNotFoundException e) {
                throw new ServiceException("缺少必填入参：" + param.getPath(), e);
            }
            if (value == null || value instanceof CharSequence cs && cs.isEmpty()) {
                throw new ServiceException("必填入参不能为空：" + param.getPath());
            }
            if (value instanceof Collection<?> collection && collection.isEmpty()) {
                throw new ServiceException("必填入参不能为空：" + param.getPath());
            }
        }
    }

}
