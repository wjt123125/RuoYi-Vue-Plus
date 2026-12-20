package org.dromara.databus.component;

import com.jayway.jsonpath.TypeRef;
import com.yomahub.liteflow.core.NodeComponent;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.context.DatabusContext;
import org.dromara.databus.file.DatabusFileAccess;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 数据总线组件基类。
 * <p>
 * 继承 LiteFlow {@link NodeComponent}，封装从 {@link DatabusContext} 取参 / 写参的通用方法，
 * 对应原系统 {@code BaseProcessor} 的 JSONPath get/save 能力，但去除 BPM 运行时依赖。
 * <p>
 * 子类只需实现 {@link #process()}，在其中通过 {@link #get(String)} 读上下文、{@link #output(String, Object)}
 * 写自己的产出区（{@code $.nodes.<节点标识>.<字段>}），无需关心 LiteFlow slot 与上下文获取细节。
 *
 * @author databus
 */
@Slf4j
public abstract class DatabusNodeComponent extends NodeComponent {

    /**
     * 获取数据总线上下文（从 LiteFlow slot 中取出当前执行绑定的 DatabusContext）。
     */
    protected DatabusContext getDatabusContext() {
        return getContextBean(DatabusContext.class);
    }

    /**
     * 从上下文读取指定路径的值（路径必须存在）。
     *
     * @param path JSONPath，如 {@code $.vars.userId}
     */
    protected <T> T get(String path) {
        return getDatabusContext().read(path);
    }

    /**
     * 从上下文读取指定路径的值并按 {@link TypeRef} 转换。
     */
    protected <T> T get(String path, TypeRef<T> typeRef) {
        return getDatabusContext().read(path, typeRef);
    }

    /**
     * 从上下文读取指定路径的值（路径不存在时返回 {@code null}）。
     */
    protected <T> T getOptional(String path) {
        return getDatabusContext().readOptional(path);
    }

    /**
     * 从上下文读取指定路径的值（路径不存在时返回默认值）。
     */
    protected <T> T getOrDefault(String path, T defaultValue) {
        return getDatabusContext().readOptional(path, defaultValue);
    }

    /**
     * 写自己的产出区：固定写到 {@code $.nodes.<当前节点标识>.<字段>}，这是组件唯一写入口。
     * <p>
     * 任意路径写接口已封掉：组件只算数、不指写入位置。
     *
     * @param field 产出字段名（对应 {@code @DatabusOut.name()}）
     * @param value 产出值
     */
    protected void output(String field, Object value) {
        String tag = getTag();
        if (tag == null || tag.isBlank()) {
            tag = getNodeId();
        }
        if (tag == null || tag.isBlank()) {
            throw new ServiceException("当前节点缺少标识 tag，无法写入产出: " + field);
        }
        getDatabusContext().output(tag, field, value);
    }

    /**
     * 解析参数：含 {@code {{ }}} 的字段求值（整字段保留原类型 / 嵌入拼接），不含的原样返回。
     * <p>
     * 不再对文件描述符 {@code {"$file":"<id>"}} 做任何自动展开——上下文里文件只有引用，
     * 需要内容时必须显式调用 {@link #files()} 拿到句柄后现取现放。
     *
     * @param input 参数原始值
     * @return 求值后的值
     */
    protected Object resolveParam(Object input) {
        return getDatabusContext().resolve(input);
    }

    /**
     * 当前执行绑定的文件访问对象（与 Groovy 脚本的 {@code databusContext.files()} 是同一个对象）。
     * <p>
     * 只读引用清单用 {@code files().at(path)}，产出文件用 {@code files().publish(...)}。
     */
    protected DatabusFileAccess files() {
        return getDatabusContext().files();
    }

    /**
     * 把「要数据」字段的求值结果规整为对象数组（{@code List<Map<String, Object>>}）：
     * 非数组、元素非对象直接抛配置错误。供各组件从用户配置的 sourcePath 表达式取 records。
     *
     * @param value  resolve 后的原始值
     * @param source 原始表达式（仅用于错误信息）
     */
    @SuppressWarnings("unchecked")
    protected List<Map<String, Object>> toRecordList(Object value, String source) {
        if (!(value instanceof List<?> list)) {
            throw new ServiceException("表达式未取到对象数组: " + source + "，实际=" + value);
        }
        List<Map<String, Object>> records = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?>)) {
                throw new ServiceException("表达式数组元素不是对象: " + source);
            }
            records.add((Map<String, Object>) item);
        }
        return records;
    }

    /**
     * 自报一句「人话执行结果」，显示在试运行结果步骤表的「执行结果」列。
     * <p>风格：动宾 + 数量 + 关键标识（必要时附带对 tag 外数据的影响，如「ID 已回写来源 N 条」），
     * 一句长中文 30 字以内；在 {@link #process()} 收尾处调用，不调用时前端兜底显示「完成」。
     * <p><b>只写同一行表格上没有的增量信息</b>——步骤表已有数据空间 tag、组件名、成败、耗时四列，
     * 摘要中禁止出现：成败词（成功/失败/完成/已创建/已启动等）、耗时、tag 与组件名，
     * 以及无行动意义的流水信息（如「响应 N 字节」）。区分业务分支状态的词不算违规
     * （如「此前已结束」「成功 N 个任务」）。准则与反例见
     * {@code docs/wiki/databus-preview-step-result.md} §3。
     *
     * @param text 结果摘要，如 {@code "新建 BO 2 个：BO-001、BO-002"}
     */
    protected void resultSummary(String text) {
        getDatabusContext().reportStepSummary(text);
    }
}
