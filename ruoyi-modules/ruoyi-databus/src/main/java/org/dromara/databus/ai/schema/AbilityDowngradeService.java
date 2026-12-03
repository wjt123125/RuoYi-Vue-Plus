package org.dromara.databus.ai.schema;

import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.databus.ai.llm.LlmModelConfig;
import org.dromara.databus.ai.llm.ResponseFormat;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 模型结构化能力降级服务。
 * <p>
 * 能力只降不升：{@code schema → object → none}。连接声明的结构化能力被网关实际拒绝时，
 * 把降级结果记在进程内存里，本次调用可降级重试一次；后续同版本连接的调用直接按新能力处理。
 * 不写库：能力是运行时探测结果，不是连接上的用户配置项。
 * <p>
 * 内存键带连接配置版本：用户改了连接（地址/密钥/模型名）后版本变化，降级状态自动失效，
 * 下次调用重新按连接声明的能力试探。
 *
 * @author databus
 */
@Slf4j
@Component
public class AbilityDowngradeService {

    private static final String CAPABILITY_SCHEMA = "schema";

    private static final String CAPABILITY_OBJECT = "object";

    private static final String CAPABILITY_NONE = "none";

    /**
     * connectionId@version → 运行期降级后的能力。
     */
    private final Map<String, String> degraded = new ConcurrentHashMap<>();

    /**
     * 按当前能力解析请求格式：schema → JSON_SCHEMA，object → JSON_OBJECT，其它 → TEXT。
     * <p>
     * capability=none 时调用方需把 Schema 写进 Prompt（见 {@link SchemaInPromptBuilder}）。
     *
     * @param cfg 连接配置快照
     * @return 请求格式
     */
    public ResponseFormat resolveFormat(LlmModelConfig cfg) {
        String capability = currentCapability(cfg);
        if (CAPABILITY_SCHEMA.equalsIgnoreCase(capability)) {
            return ResponseFormat.JSON_SCHEMA;
        }
        if (CAPABILITY_OBJECT.equalsIgnoreCase(capability)) {
            return ResponseFormat.JSON_OBJECT;
        }
        return ResponseFormat.TEXT;
    }

    /**
     * 当前生效能力：优先取运行期降级结果，否则用连接声明的能力。
     *
     * @param cfg 连接配置快照，可为空
     * @return 当前能力
     */
    public String currentCapability(LlmModelConfig cfg) {
        if (cfg == null) {
            return null;
        }
        return degraded.getOrDefault(cacheKey(cfg), cfg.jsonCapability());
    }

    /**
     * 能力降级一档：{@code schema → object}、{@code object → none}；已是 none 或未知能力不降级。
     *
     * @param cfg               连接配置快照
     * @param currentCapability 当前能力
     * @return true 表示已降级，可用新能力重试一次；false 表示当前能力不支持降级
     */
    public boolean downgradeOnUnsupported(LlmModelConfig cfg, String currentCapability) {
        String target = downgradeTarget(currentCapability);
        if (target == null) {
            return false;
        }
        if (cfg == null || StringUtils.isBlank(cfg.connectionId())) {
            log.warn("AI 连接能力降级跳过：连接 id 为空");
            return false;
        }
        degraded.put(cacheKey(cfg), target);
        log.info("AI 连接能力降级（本进程内存生效）: connectionId={}, {} -> {}",
            cfg.connectionId(), currentCapability, target);
        return true;
    }

    /**
     * 缓存键 = connectionId@version，连接配置变化后旧降级状态自然失效。
     */
    private String cacheKey(LlmModelConfig cfg) {
        return cfg.connectionId() + "@" + cfg.version();
    }

    /**
     * 计算降级目标能力：schema → object，object → none，其它不降级。
     */
    private String downgradeTarget(String capability) {
        if (CAPABILITY_SCHEMA.equalsIgnoreCase(capability)) {
            return CAPABILITY_OBJECT;
        }
        if (CAPABILITY_OBJECT.equalsIgnoreCase(capability)) {
            return CAPABILITY_NONE;
        }
        return null;
    }
}