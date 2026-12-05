package org.dromara.databus.ai.llm;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.databus.connector.Connection;
import org.dromara.databus.service.IDatabusConnectionService;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * LLM 客户端工厂：按连接 ID 返回「客户端 + 配置快照」。
 * <p>
 * 每次取用都按 connectionId 查一次连接（AI 节点按需调用，频率低，一次查询可接受），
 * 比对新旧 {@code version}（连接配置内容哈希）：连接里任一配置项（地址、密钥、模型名、生成参数、
 * 超时等）变更后自动重建客户端；
 * 连接被停用或不存在时由连接服务直接拒绝。
 * 缓存为 ConcurrentHashMap，WHEN 并行下多线程同时重建只会多建一次，无状态错误。
 *
 * @author databus
 */
@Component
@RequiredArgsConstructor
public class LlmClientFactory {

    /**
     * OpenAI 兼容协议标识。
     */
    private static final String PROTOCOL_OPENAI = "openai";

    /**
     * Ollama 原生协议标识。
     */
    private static final String PROTOCOL_OLLAMA = "ollama";

    private final IDatabusConnectionService connectionService;

    /**
     * connectionId → 客户端与配置快照。
     */
    private final Map<String, LlmHandle> cache = new ConcurrentHashMap<>();

    /**
     * 取指定连接的调用句柄（客户端 + 当次配置快照）。
     *
     * @param connectionId 大模型连接 ID
     * @throws ServiceException 连接不存在、已停用或协议不支持
     */
    public LlmHandle getHandle(String connectionId) {
        if (StringUtils.isBlank(connectionId)) {
            throw new ServiceException("请先为节点选择大模型连接");
        }
        // 连接不存在/停用/未装连接器时，这里会给出可读的业务异常
        Connection connection = connectionService.loadRuntimeConnection(connectionId);
        LlmModelConfig config = LlmModelConfig.from(connection);
        LlmHandle cached = cache.get(connectionId);
        if (cached != null && cached.config().version() == config.version()) {
            return cached;
        }
        LlmHandle handle = new LlmHandle(config, createClient(config));
        cache.put(connectionId, handle);
        return handle;
    }

    /**
     * 清除指定连接的缓存句柄。
     *
     * @param connectionId 连接 ID，可为空（空则忽略）
     */
    public void evict(String connectionId) {
        if (StringUtils.isNotBlank(connectionId)) {
            cache.remove(connectionId);
        }
    }

    /**
     * 按协议创建客户端；协议未知属于配置错误，直接拒绝并给出可读提示。
     */
    private LlmClient createClient(LlmModelConfig config) {
        String protocol = config.protocol() == null ? "" : config.protocol().trim();
        if (PROTOCOL_OPENAI.equalsIgnoreCase(protocol)) {
            return new OpenAiCompatLlmClient();
        }
        if (PROTOCOL_OLLAMA.equalsIgnoreCase(protocol)) {
            return new OllamaLlmClient();
        }
        throw new ServiceException("大模型连接协议不支持: " + protocol
            + "（支持 openai / ollama），connectionId=" + config.connectionId());
    }

    /**
     * 调用句柄：配置快照与对应协议的客户端。
     */
    public record LlmHandle(LlmModelConfig config, LlmClient client) {
    }
}