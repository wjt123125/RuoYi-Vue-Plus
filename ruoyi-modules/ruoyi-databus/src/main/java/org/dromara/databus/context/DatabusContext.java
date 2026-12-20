package org.dromara.databus.context;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;
import com.jayway.jsonpath.TypeRef;
import com.jayway.jsonpath.spi.json.JacksonJsonProvider;
import com.jayway.jsonpath.spi.mapper.JacksonMappingProvider;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.databus.connector.Connection;
import org.dromara.databus.config.properties.DatabusFileProperties;
import org.dromara.databus.el.bean.ChainVariable;
import org.dromara.databus.executor.trace.ExecutionTrace;
import org.dromara.databus.file.DatabusFileAccess;
import org.dromara.databus.service.IDatabusFileService;
import org.dromara.databus.util.JsonCodec;
import org.dromara.databus.util.PathResolver;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.dromara.databus.constant.ChainConstants.MAX_LOOP_DEPTH;

/**
 * 数据总线执行上下文。
 * <p>
 * 内部持 jayway {@link DocumentContext}，根区是封闭集合：{@code $.nodes.<节点标识>.<字段>}（节点产出）与
 * {@code $.vars.<变量名>}（整条链的变量），其余根区读写一律拒绝。
 * 支持 {@code {{ $.path }}} 动态标记解析（整字段表达式保留原值类型，嵌入表达式片段替换），
 * 这是数据总线参数绑定的特有需求，
 * LiteFlow 原生 {@code getContextValue}（基于 POJO 反射）不支持动态 JSON 文档。
 * <p>
 * 与原系统 {@code OperationContext} 的区别：
 * <ul>
 *     <li>去除 BPM 运行时依赖（userContext / processInstance / taskInstance）</li>
 *     <li>纯路径读写直接走 jayway 原生 API，不重复造轮子</li>
 *     <li>仅保留 {@code {{ }} 表达式解析与自动建路径写入两个数据总线特有能力</li>
 * </ul>
 *
 * @author databus
 */
@Slf4j
public class DatabusContext {

    /**
     * jayway 配置：使用 Jackson 作为 JSON 提供者与映射提供者（与 RuoYi-Vue-Plus 默认 JSON 库一致）。
     */
    private static final Configuration CONFIGURATION = Configuration.builder()
        .jsonProvider(new JacksonJsonProvider())
        .mappingProvider(new JacksonMappingProvider())
        .build();

    /**
     * 当前流程执行可用的连接实例注册表：{@code connectionId → Connection}。
     * <p>组件层通过 {@link #getConnection(String)} 取出后传给对应 Connector（决策 9.3）。
     * <p>Connector 类型注册表不放这里（Connector 是无状态单例，放 {@code ConnectorRegistry} Spring Bean）。
     */
    private final Map<String, Connection> connections = new LinkedHashMap<>();

    /**
     * 数据空间与连接表的读写锁：保护 WHEN 并行下对共享 jayway 文档树的并发访问
     * （底层是普通 LinkedHashMap/ArrayList，详见 docs/wiki/databus-context-concurrency.md）。
     * <p>锁分配：
     * <ul>
     *     <li>读锁：{@code read* / resolve / resolveMixedPath / exists /
     *     snapshotDataSpace / toJsonString / getConnection / allConnections}；</li>
     *     <li>写锁：{@code write / output / registerConnection}；
     *     private 的 {@code createPath} 不单独加锁，契约上只允许在已持有写锁时调用。</li>
     * </ul>
     * <p>必须守住的不变量：<b>禁止在读锁内升级写锁</b>（读写锁不支持锁升级会永久阻塞）；
     * 写锁内重入读锁/写锁（锁降级）是安全的。
     * <p>公开方法不直接写 lock/unlock，统一走 {@link #withReadLock} / {@link #withWriteLock}，
     * 由这两个入口保证 try-finally 释放，避免漏解锁。
     */
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    /**
     * 组件自报的本步人话摘要。
     * <p>必须用 ThreadLocal 而非普通字段：WHEN 并行时多个节点共享同一个 DatabusContext，
     * 但 process 与执行后采集钩子在同一工作线程内成对执行，线程隔离即节点隔离。
     * 采集钩子消费后立即 remove，避免线程池线程复用造成摘要串台。
     */
    private final ThreadLocal<String> stepSummary = new ThreadLocal<>();

    /**
     * 循环索引占位符机制（FOR/WHILE/ITERATOR，详见 docs/wiki/databus-loop-component.md）。
     * <p>
     * 三层 ThreadLocal 状态全部线程隔离：WHEN 并行体在工作线程执行时各自重建，
     * 不与主线程或其他分支串台。状态由节点执行前的生命周期钩子驱动
     * （{@code LoopSupport.sync}），组件与上下文自身不感知循环进出：
     * <ul>
     *     <li>{@link #loopVarStack}：当前线程仍在体的循环变量名栈（外→内），
     *     深度由 LiteFlow 的 getLoopIndex/getPreNLoopIndex 探测，进层压名、出层截断，
     *     无需监听循环结束事件；</li>
     *     <li>{@link #pendingLoopVars}：循环控制组件（forLoop/iteratorLoop）在
     *     processXxx 时注册的自定义变量名，首个循环体节点执行前被消费一次；
     *     0 轮循环残留的待消费名由下一个循环控制节点执行前的钩子清空；</li>
     *     <li>{@link #loopIndexMap}：变量名 → 当前轮下标（0 基），read/write/resolve
     *     入口只对已注册的名字做词边界替换，未注册的 {@code $xxx} 原样不动。</li>
     * </ul>
     */
    private final ThreadLocal<Deque<String>> loopVarStack = ThreadLocal.withInitial(ArrayDeque::new);

    private final ThreadLocal<Deque<String>> pendingLoopVars = ThreadLocal.withInitial(ArrayDeque::new);

    /**
     * 变量清单的声明式绑定：变量名 → 来源节点产出（{@code $.nodes.<nodeId>.<field>}）。
     * <p>
     * 执行器在开始执行前按链路变量清单挂上一次；读 {@code $.vars.<变量名>} 时解析到来源产出，
     * 来源节点未执行就快速失败并写明「来源节点未执行」。
     */
    private record VariableBinding(String nodeId, String field) {
    }

    private volatile Map<String, VariableBinding> variableBindings = Map.of();

    /** 路径片段标记：{{ ... }} */
    private static final Pattern PATH_BINDING_MARKER = Pattern.compile("\\{\\{(.*?)}}", Pattern.DOTALL);

    /**
     * 挂载变量清单的声明式绑定（执行器开始执行前调用一次）：
     * BIND / COMPUTED 来源的变量绑定到来源节点的产出字段；INPUT 来源留在 {@code $.vars} 原值上。
     *
     * @param variables 链路变量清单（可空）
     */
    public void bindVariables(List<ChainVariable> variables) {
        if (variables == null || variables.isEmpty()) {
            this.variableBindings = Map.of();
            return;
        }
        Map<String, VariableBinding> bindings = new LinkedHashMap<>();
        for (ChainVariable variable : variables) {
            if (variable == null || variable.getName() == null || variable.getName().isBlank()) {
                continue;
            }
            String source = variable.getSource();
            boolean boundSource = ChainVariable.SOURCE_BIND.equals(source)
                || ChainVariable.SOURCE_COMPUTED.equals(source);
            if (boundSource && variable.getNodeId() != null && !variable.getNodeId().isBlank()
                && variable.getField() != null && !variable.getField().isBlank()) {
                bindings.put(variable.getName().trim(),
                    new VariableBinding(variable.getNodeId().trim(), variable.getField().trim()));
            }
        }
        this.variableBindings = Map.copyOf(bindings);
    }

    /**
     * 显式注册单个变量绑定（单测 / 内部使用）。
     */
    public void bindVariable(String name, String nodeId, String field) {
        if (name == null || name.isBlank() || nodeId == null || field == null) {
            return;
        }
        Map<String, VariableBinding> merged = new LinkedHashMap<>(variableBindings);
        merged.put(name.trim(), new VariableBinding(nodeId.trim(), field.trim()));
        this.variableBindings = Map.copyOf(merged);
    }

    /**
     * 拆解 {@code $.vars.<变量名>[余下路径]}：返回 {变量名, 余下路径}；不是变量区路径返回 null。
     * <p>
     * 支持 {@code $.vars.订单号}、{@code $.vars.订单号.子字段}、{@code $.vars['本月 总额']} 三种写法。
     */
    private static String[] splitVarsPath(String path) {
        if (path == null) {
            return null;
        }
        if (path.startsWith("$.vars.")) {
            String rest = path.substring("$.vars.".length());
            int end = rest.length();
            for (int i = 0; i < rest.length(); i++) {
                char c = rest.charAt(i);
                if (c == '.' || c == '[') {
                    end = i;
                    break;
                }
            }
            return end == 0 ? null : new String[]{rest.substring(0, end), rest.substring(end)};
        }
        if (path.startsWith("$.vars[") && path.length() >= 6) {
            String rest = path.substring("$.vars".length());
            char quote = rest.charAt(1);
            if (quote == '\'' || quote == '"') {
                int close = rest.indexOf(quote + "]", 2);
                if (close > 1) {
                    return new String[]{rest.substring(2, close), rest.substring(close + 2)};
                }
            }
        }
        return null;
    }

    /**
     * 变量绑定改写到具体节点产出路径。
     * <p>
     * 未绑定（入参变量或普通写值）返回原路径；来源节点未执行时：{@code failOnMissing=true}
     * 抛业务异常（写明「来源节点未执行」），{@code false}（探测类读取）返回 null 表示取不到。
     */
    private String resolveBoundPath(String path, boolean failOnMissing) {
        Map<String, VariableBinding> bindings = this.variableBindings;
        if (bindings.isEmpty()) {
            return path;
        }
        String[] parts = splitVarsPath(path);
        if (parts == null) {
            return path;
        }
        VariableBinding binding = bindings.get(parts[0]);
        if (binding == null) {
            return path;
        }
        String target = "$['nodes']" + quoteKey(binding.nodeId()) + quoteKey(binding.field()) + parts[1];
        if (failOnMissing && !PathResolver.pathExists(document, target)) {
            throw new ServiceException("变量 \"" + parts[0] + "\" 的来源节点 " + binding.nodeId()
                + " 未执行（来源字段: " + binding.field() + "）");
        }
        if (!failOnMissing && !PathResolver.pathExists(document, target)) {
            return null;
        }
        return target;
    }

    private static String quoteKey(String key) {
        return "['" + key.replace("\\", "\\\\").replace("'", "\\'") + "']";
    }

    /**
     * 把模板里 {@code {{ $.vars.名 }}} 的绑定变量改写成具体节点产出路径（供嵌入表达式求值）。
     */
    private String rewriteTemplateBindings(String template) {
        if (template == null || variableBindings.isEmpty()) {
            return template;
        }
        Matcher matcher = PATH_BINDING_MARKER.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String inner = matcher.group(1) == null ? "" : matcher.group(1).trim();
            String rewritten = inner.startsWith("$") ? resolveBoundPath(inner, true) : inner;
            matcher.appendReplacement(sb, Matcher.quoteReplacement("{{ " + rewritten + " }}"));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private final ThreadLocal<Map<String, Integer>> loopIndexMap = ThreadLocal.withInitial(LinkedHashMap::new);

    /** 各层默认变量名（不含 {@code $}）：最外层 $i、第二层 $j、第三层 $k。 */
    public static final List<String> DEFAULT_LOOP_VARS = List.of("i", "j", "k");

    /** 自定义循环变量名校验：字母/下划线开头，字母数字下划线，不含 {@code $}。 */
    private static final Pattern LOOP_VAR_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /**
     * 合法数据空间名（EL tag 形如 {@code http1}/{@code boCreate2}），命中可直接拼 {@code $.nodes.<tag>}。
     */
    private static final Pattern SAFE_TAG = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private final DocumentContext document;

    /**
     * 本次执行的审计追踪牌（仅正式执行且 log_level≠OFF 时由执行器挂上；试运行不挂）。
     * <p>
     * 必须排除序列化：它不参与数据树内容（{@link #toJsonString()} 只序列化 jayway 文档根），
     * 但牌内持有节点行队列与 ThreadLocal，任何 Jackson 路径的上下文序列化都不该触及它
     * （设计档 §4.3 红线：trace 字段 {@code @JsonIgnore}/transient 双保险，防循环引用与快照污染）。
     */
    @JsonIgnore
    private transient ExecutionTrace executionTrace;

    /**
     * 当前执行绑定的文件访问对象（懒创建，与组件基类 {@code files()} 共用同一实例）。
     * <p>只缓存元数据句柄，不缓存文件字节；同样排除序列化。
     */
    @JsonIgnore
    private transient volatile DatabusFileAccess fileAccess;

    private DatabusContext(DocumentContext document) {
        this.document = document;
    }

    /**
     * 挂上本次执行的追踪牌（执行器入口调用一次；null 表示不审计）。
     */
    public void attachTrace(ExecutionTrace trace) {
        this.executionTrace = trace;
    }

    /**
     * 取本次执行的追踪牌；未挂牌（OFF/试运行/非数据总线链路）返回 null，
     * 采集钩子与落库钩子凭「有无追踪牌」决定是否工作。
     */
    public ExecutionTrace getExecutionTrace() {
        return executionTrace;
    }

    /** 根区之一：节点产出区（{@code $.nodes.<节点标识>.<字段>}）。 */
    public static final String ROOT_NODES = "nodes";

    /** 根区之二：变量区（{@code $.vars.<变量名>}）。 */
    public static final String ROOT_VARS = "vars";

    /**
     * 创建一个空上下文（根节点为封闭两区：{@code {"nodes":{},"vars":{}}}）。
     */
    public static DatabusContext empty() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put(ROOT_NODES, new LinkedHashMap<>());
        root.put(ROOT_VARS, new LinkedHashMap<>());
        return new DatabusContext(JsonPath.using(CONFIGURATION).parse(root));
    }

    /**
     * 从 JSON 字符串创建上下文（原样解析，不包根区；供提示词渲染等只读场景使用）。
     */
    public static DatabusContext fromJson(String json) {
        if (json == null || json.isBlank()) {
            return empty();
        }
        return new DatabusContext(JsonPath.using(CONFIGURATION).parse(json));
    }

    /**
     * 从执行入参创建上下文：入参整体落入变量区 {@code $.vars}。
     * <p>
     * 入参为 JSON 对象时，对象键即变量名；非对象入参包成 {@code $.vars.value}，不丢数据。
     */
    public static DatabusContext fromObject(Object obj) {
        DatabusContext context = empty();
        if (obj == null) {
            return context;
        }
        Object parsed = JsonCodec.parse(JsonCodec.toJson(obj));
        context.withWriteLock(() -> {
            Map<String, Object> vars = context.ensureChildMap(ROOT_VARS);
            if (parsed instanceof Map<?, ?> map) {
                map.forEach((key, value) -> vars.put(String.valueOf(key), value));
            } else {
                vars.put("value", parsed);
            }
        });
        return context;
    }

    /**
     * 取根区下的 Map 子节点，不存在则建（调用方必须已持有写锁）。
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> ensureChildMap(String rootKey) {
        Object root = document.json();
        if (!(root instanceof Map<?, ?> rootMap)) {
            throw new ServiceException("上下文根节点不是对象，无法写入根区: " + rootKey);
        }
        Map<String, Object> typedRoot = (Map<String, Object>) rootMap;
        Object child = typedRoot.get(rootKey);
        if (child instanceof Map<?, ?> childMap) {
            return (Map<String, Object>) childMap;
        }
        Map<String, Object> created = new LinkedHashMap<>();
        typedRoot.put(rootKey, created);
        return created;
    }

    /**
     * 组件写自己的产出区：固定落在 {@code $.nodes.<节点标识>.<字段>}，这是组件唯一写入口。
     *
     * @param nodeId 节点标识（EL tag）
     * @param field  产出字段名（支持任意中文/特殊字符，按 Map 键直接写入）
     * @param value  产出值
     */
    public void output(String nodeId, String field, Object value) {
        if (nodeId == null || nodeId.isBlank()) {
            throw new ServiceException("节点标识为空，无法写入产出");
        }
        if (field == null || field.isBlank()) {
            throw new ServiceException("产出字段名为空（节点=" + nodeId + "）");
        }
        withWriteLock(() -> {
            Map<String, Object> nodes = ensureChildMap(ROOT_NODES);
            Object node = nodes.get(nodeId);
            if (!(node instanceof Map<?, ?>)) {
                node = new LinkedHashMap<String, Object>();
                nodes.put(nodeId, node);
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> nodeOutputs = (Map<String, Object>) node;
            nodeOutputs.put(field, value);
        });
    }

    /**
     * 读取指定路径的值（路径必须存在，否则抛异常）。
     *
     * @param path JSONPath，如 {@code $.user.name}；循环体内可含已注册索引占位符
     *             （如 {@code $.items[$i].name}）；整串恰为 {@code $i} 时返回当前轮下标整数
     * @throws ServiceException 路径不存在时抛出
     */
    @SuppressWarnings("unchecked")
    public <T> T read(String path) {
        return withReadLock(() -> {
            Integer index = directLoopIndex(path);
            if (index != null) {
                return (T) index;
            }
            try {
                return (T) document.read(resolveBoundPath(substituteLoopVars(path), true));
            } catch (PathNotFoundException e) {
                throw new ServiceException("JSON路径不存在: " + path, e);
            }
        });
    }

    /**
     * 读取指定路径的值并按 {@link TypeRef} 转换。
     */
    public <T> T read(String path, TypeRef<T> typeRef) {
        return withReadLock(() -> {
            try {
                return document.read(resolveBoundPath(substituteLoopVars(path), true), typeRef);
            } catch (PathNotFoundException e) {
                throw new ServiceException("JSON路径不存在: " + path, e);
            }
        });
    }

    /**
     * 读取指定路径的值（路径不存在时返回 {@code null}）。
     */
    public <T> T readOptional(String path) {
        return withReadLock(() -> {
            Integer index = directLoopIndex(path);
            if (index != null) {
                return (T) index;
            }
            try {
                String effective = resolveBoundPath(substituteLoopVars(path), false);
                if (effective == null) {
                    return null;
                }
                return document.read(effective);
            } catch (PathNotFoundException e) {
                log.debug("JSON路径不存在: {}，返回 null", path);
                return null;
            }
        });
    }

    /**
     * 读取指定路径的值（路径不存在时返回默认值）。
     */
    public <T> T readOptional(String path, T defaultValue) {
        return withReadLock(() -> {
            T value = readOptional(path);
            return value != null ? value : defaultValue;
        });
    }

    /**
     * 写入指定路径的值；若父路径不存在则自动创建（对象逐层建 Map，数组按索引扩容）。
     * <p>
     * 根区是封闭集合：只允许 {@code $.nodes.*} 与 {@code $.vars.*}，其余根区一律拒绝。
     *
     * @param path  JSONPath，如 {@code $.vars.orderId}、{@code $.nodes.http1.body}；
     *              循环体内可含已注册索引占位符（如 {@code $.nodes.items[$i].name}）
     * @param value 要写入的值
     */
    public void write(String path, Object value) {
        String resolvedPath = substituteLoopVars(path);
        assertWritableRoot(path);
        withWriteLock(() -> {
            try {
                document.set(resolvedPath, value);
            } catch (Exception e) {
                // createPath 契约：调用方必须已持有写锁（此处已持有，禁止移到锁外）
                createPath(resolvedPath);
                document.set(resolvedPath, value);
            }
        });
    }

    /**
     * 根区封闭校验：只允许 {@code $.nodes.} / {@code $.vars.} 开头的写路径。
     */
    private static void assertWritableRoot(String path) {
        if (path == null || !(path.startsWith("$." + ROOT_NODES + ".")
            || path.startsWith("$." + ROOT_VARS + "."))) {
            throw new ServiceException("根区不合法，只允许写入 $.nodes.* 或 $.vars.*，实际: " + path);
        }
    }

    /**
     * 取当前执行绑定的文件访问对象。
     * <p>
     * Java 组件基类 {@code files()} 与 Groovy 脚本 {@code databusContext.files()} 返回同一实例；
     * 文件内容一律走句柄现取现放，不进入上下文文档、执行记录与模型上下文。
     */
    public DatabusFileAccess files() {
        DatabusFileAccess access = this.fileAccess;
        if (access == null) {
            synchronized (this) {
                access = this.fileAccess;
                if (access == null) {
                    access = new DatabusFileAccess(this,
                        SpringUtils.getBean(IDatabusFileService.class),
                        SpringUtils.getBean(DatabusFileProperties.class));
                    this.fileAccess = access;
                }
            }
        }
        return access;
    }

    /**
     * 判断路径是否存在。
     */
    public boolean exists(String path) {
        return withReadLock(() -> {
            String effective = resolveBoundPath(substituteLoopVars(path), false);
            return effective != null && PathResolver.pathExists(document, effective);
        });
    }

    /**
     * 解析嵌入表达式的模板：先展开已注册的循环索引占位符（{@code $i} 等，
     * 含 {@code {{ $.items[$i].name }}} 片段内部），再把模板中所有
     * {@code {{ }}} 片段求值并拼接为字符串。
     *
     * @param template 含 {@code {{ }}} 片段或循环索引占位符的模板，如 {@code 用户{{ $.user.name }}}
     * @return 拼接后的字符串
     */
    public String resolveMixedPath(String template) {
        return withReadLock(() -> {
            if (template == null) {
                return null;
            }
            return PathResolver.resolveEmbedded(rewriteTemplateBindings(substituteLoopVars(template)), document, true);
        });
    }

    /**
     * 统一参数解析入口，依据输入的字段角色自动分发（语法档 §4.6）：
     * <ul>
     *     <li>整串恰为已注册循环变量（{@code $i}）→ 当前轮下标整数；</li>
     *     <li>整字段恰为单个 {@code {{ 表达式 }}} → 展开索引占位符后求值，保留原始类型；</li>
     *     <li>模板中嵌入 {@code {{ }}} → 逐个求值后拼接为字符串；</li>
     *     <li>不含 {@code {{} → 原样返回（写目标位置名与普通字面量同路径）；</li>
     *     <li>其他类型 → 原样返回</li>
     * </ul>
     */
    public Object resolve(Object input) {
        return withReadLock(() -> {
            if (input instanceof String str) {
                Integer direct = directLoopIndex(str);
                if (direct != null) {
                    return direct;
                }
                String effective = substituteLoopVars(str);
                String wholeExpression = PathResolver.wholeExpression(effective);
                if (wholeExpression != null) {
                    // 整字段单表达式：直接求值并保留原始类型；路径不存在 / 来源节点未执行一律快速失败
                    try {
                        return document.read(resolveBoundPath(wholeExpression, true));
                    } catch (PathNotFoundException e) {
                        throw new ServiceException("引用求值失败：路径不存在 \"" + wholeExpression + "\"（" + str + "）", e);
                    }
                }
                if (PathResolver.containsExpression(effective)) {
                    return PathResolver.resolveEmbedded(rewriteTemplateBindings(effective), document, true);
                }
                // 不含动态标记（含仅替换循环下标后的串，如 "name-$i"）：原样返回
                return effective;
            }
            return input;
        });
    }

    /**
     * 注册一个连接实例到当前上下文（执行前由 Executor / 试运行入口注入）。
     * <p>同一 id 重复注册时覆盖（便于重新执行覆盖旧连接）。
     */
    public void registerConnection(Connection connection) {
        withWriteLock(() -> {
            if (connection == null || connection.getId() == null || connection.getId().isBlank()) {
                throw new ServiceException("连接实例缺少 id");
            }
            connections.put(connection.getId(), connection);
        });
    }

    /**
     * 按 connectionId 取已注册的连接实例。
     *
     * @throws ServiceException 未注册时抛出（组件层调 Connector 前必须先取到 Connection）
     */
    public Connection getConnection(String connectionId) {
        return withReadLock(() -> {
            Connection conn = connections.get(connectionId);
            if (conn == null) {
                throw new ServiceException("未注册的 connectionId: " + connectionId
                    + "，已注册: " + connections.keySet());
            }
            return conn;
        });
    }

    /**
     * 列出当前上下文所有已注册连接实例（不可变视图）。
     */
    public Map<String, Connection> allConnections() {
        return withReadLock(() -> Collections.unmodifiableMap(connections));
    }

    /**
     * 把当前上下文序列化为 JSON 字符串。
     */
    public String toJsonString() {
        return withReadLock(document::jsonString);
    }

    /**
     * 组件在 process 收尾时自报一句「人话执行结果」（如「新建 BO 2 个」），
     * 由执行后采集钩子在同一线程消费。
     */
    public void reportStepSummary(String summary) {
        if (summary != null && !summary.isBlank()) {
            stepSummary.set(summary);
        }
    }

    /**
     * 采集钩子消费本线程的步骤摘要并清空（取走后即删，防线程复用串台）。
     */
    public String consumeStepSummary() {
        String value = stepSummary.get();
        stepSummary.remove();
        return value;
    }

    // ==================== 循环索引占位符 ====================

    /**
     * 循环控制组件在 processFor/processIterator 中注册本层变量名。
     * <p>
     * 此刻循环体尚未执行，名字先入待消费队列；首个循环体节点执行前的生命周期钩子
     * 探测到深度增加时按序消费（{@link #reconcileLoopIndices}）。
     *
     * @param name 变量名（不含 {@code $}）；空白表示用默认名，由钩子按深度补 i/j/k
     * @param depth 本循环所在层（1 基），用于默认名选取与超深/重名校验
     */
    public void pushPendingLoopVar(String name, int depth) {
        if (depth > MAX_LOOP_DEPTH) {
            throw new ServiceException("循环嵌套超过 " + MAX_LOOP_DEPTH + " 层，数据总线最多支持 "
                + MAX_LOOP_DEPTH + " 层嵌套");
        }
        if (name == null || name.isBlank()) {
            // 空白入队也行，但默认名在消费时按深度补更直观，这里不入队
            return;
        }
        String trimmed = name.trim();
        if (!LOOP_VAR_NAME.matcher(trimmed).matches()) {
            throw new ServiceException("循环变量名不合法: " + trimmed
                + "（字母/下划线开头，只能含字母、数字、下划线，且不要带 $）");
        }
        if (loopVarStack.get().contains(trimmed)) {
            throw new ServiceException("循环变量名与外层循环重名: $" + trimmed
                + "，嵌套循环请使用不同变量名（如外层 $i、内层 $j）");
        }
        pendingLoopVars.get().addLast(trimmed);
    }

    /**
     * 丢弃全部待消费变量名（0 轮循环残留防护）。
     */
    public void clearPendingLoopVars() {
        pendingLoopVars.get().clear();
    }

    /**
     * 节点执行前按 LiteFlow 探测到的真实循环深度对账本线程变量栈与索引表。
     * <p>
     * 每个节点执行前都调一次（成本极低），因此不依赖循环进出事件：
     * 进层（体首个节点）消费待消费自定义名或补默认名；出层（循环后首个节点）截断栈；
     * 同层逐轮仅刷新索引值。
     *
     * @param depth           当前节点所处循环深度（0 = 不在任何循环体内）
     * @param indexAtDepth    层（1 基）→ 该层当前轮下标（0 基）
     */
    public void reconcileLoopIndices(int depth, IntFunction<Integer> indexAtDepth) {
        Deque<String> names = loopVarStack.get();
        while (names.size() < depth) {
            String custom = pendingLoopVars.get().pollFirst();
            String name = custom != null ? custom : DEFAULT_LOOP_VARS.get(names.size());
            names.addLast(name);
        }
        while (names.size() > depth) {
            names.pollLast();
        }
        Map<String, Integer> indexes = loopIndexMap.get();
        indexes.clear();
        if (depth == 0) {
            // 出清所有循环层：待消费队列一并清掉，防线程池线程复用串到下次执行
            pendingLoopVars.get().clear();
            return;
        }
        int d = 1;
        for (String name : names) {
            Integer idx = indexAtDepth.apply(d);
            if (idx != null) {
                indexes.put(name, idx);
            }
            d++;
        }
    }

    /**
     * 清空本线程全部循环状态（链路执行结束后由 Executor 调用，防线程池复用）。
     */
    public void clearLoopState() {
        loopVarStack.get().clear();
        pendingLoopVars.get().clear();
        loopIndexMap.get().clear();
    }

    /**
     * 整串恰为已注册循环变量（如 {@code $i}）时返回当前下标，否则返回 null。
     */
    public Integer directLoopIndex(String token) {
        if (token == null || token.length() < 2 || token.charAt(0) != '$') {
            return null;
        }
        return loopIndexMap.get().get(token.substring(1));
    }

    /**
     * 把字符串中已注册的循环变量占位符（{@code $i} 等）按词边界替换为当前轮下标数字。
     * <p>
     * 只替换本线程已注册的名字（注册制）：{@code $i} 不会误伤 {@code $index0}，
     * 未注册的 {@code $xxx} 原样保留。无注册变量时零成本直接返回原串。
     */
    public String substituteLoopVars(String text) {
        if (text == null) {
            return null;
        }
        Map<String, Integer> indexes = loopIndexMap.get();
        if (indexes.isEmpty() || text.indexOf('$') < 0) {
            return text;
        }
        String result = text;
        // 长名优先，避免 $item 与 $i 同时存在时前缀干扰（词边界已兜底，双保险）
        List<String> names = new ArrayList<>(indexes.keySet());
        names.sort((a, b) -> b.length() - a.length());
        for (String name : names) {
            Matcher m = Pattern.compile("\\$" + Pattern.quote(name) + "(?![A-Za-z0-9_])").matcher(result);
            result = m.replaceAll(Matcher.quoteReplacement(String.valueOf(indexes.get(name))));
        }
        return result;
    }

    /**
     * 当场拍摄指定数据空间 {@code $.<tag>} 子树的 JSON 快照。
     * <p>必须在节点执行结束的当下调用并序列化为字符串：循环中同一 tag 会执行多轮，
     * 事后再读只能看到最后一轮的状态。
     *
     * @param tag 组件数据空间标识
     * @return 子树 JSON；tag 为空或该子树不存在时返回 null
     */
    public String snapshotDataSpace(String tag) {
        return withReadLock(() -> {
            if (tag == null || tag.isBlank()) {
                return null;
            }
            String safeTag = SAFE_TAG.matcher(tag).matches()
                ? tag
                : "['" + tag.replace("'", "\\'") + "']";
            String path = "$." + ROOT_NODES + "." + safeTag;
            // 读锁可重入：readOptional 内部再取读锁；
            // 整段（读子树 + 遍历序列化）持锁，保证 WHEN 并行下不会拍到半构建的树
            Object subtree = readOptional(path);
            return subtree == null ? null : JsonCodec.toJson(subtree);
        });
    }

    // ==================== 锁辅助 ====================

    /** 在读锁保护下执行有返回值的操作（读锁可重入）。 */
    private <T> T withReadLock(Supplier<T> action) {
        lock.readLock().lock();
        try {
            return action.get();
        } finally {
            lock.readLock().unlock();
        }
    }

    /** 在写锁保护下执行无返回值的操作（写锁可重入，锁内可读）。 */
    private void withWriteLock(Runnable action) {
        lock.writeLock().lock();
        try {
            action.run();
        } finally {
            lock.writeLock().unlock();
        }
    }

    // ==================== 自动建路径 ====================

    /**
     * 递归创建路径结构（对象逐层建 Map，数组按索引扩容）。
     * <p>
     * 提炼自原系统 {@code DocumentUtil.createPath}，去除 AWS SDK 依赖。
     * <p>
     * <b>加锁契约：本方法不自行加锁，调用方必须已持有写锁。</b>
     * 内部含 pathExists→put 的 check-then-act 复合操作，只有在写锁保护下才原子
     * （详见 docs/wiki/databus-context-concurrency.md §5）。
     */
    private void createPath(String path) {
        if (path == null || !path.startsWith("$.")) {
            throw new IllegalArgumentException("路径必须以 '$.' 开始");
        }
        String[] parts = path.substring(2).split("\\.");
        StringBuilder currentPath = new StringBuilder("$");
        for (String part : parts) {
            if (isArrayNotation(part)) {
                handleArrayPath(currentPath, part);
            } else {
                handleObjectPath(currentPath, part);
            }
        }
    }

    private void handleObjectPath(StringBuilder currentPath, String part) {
        String nextPath = currentPath + "." + part;
        if (!PathResolver.pathExists(document, nextPath)) {
            document.put(currentPath.toString(), part, new LinkedHashMap<>());
        }
        currentPath.append(".").append(part);
    }

    @SuppressWarnings("unchecked")
    private void handleArrayPath(StringBuilder currentPath, String part) {
        String field = part.replaceAll("\\[\\d+]$", "");
        int index = Integer.parseInt(part.replaceAll(".*\\[(\\d+)]$", "$1"));

        String arrayPath = field.isEmpty() ? currentPath.toString() : currentPath + "." + field;
        if (!PathResolver.pathExists(document, arrayPath)) {
            document.put(currentPath.toString(), field.isEmpty() ? "" : field, new ArrayList<>());
        }
        List<Object> list = document.read(arrayPath);
        while (list.size() <= index) {
            list.add(new LinkedHashMap<>());
        }
        document.set(arrayPath, list);

        currentPath.setLength(0);
        currentPath.append(arrayPath).append("[").append(index).append("]");
    }

    private static boolean isArrayNotation(String part) {
        return part.matches("(\\w+)?\\[\\d+]$");
    }
}
