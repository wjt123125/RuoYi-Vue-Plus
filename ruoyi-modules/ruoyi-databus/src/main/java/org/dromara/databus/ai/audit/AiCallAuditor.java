package org.dromara.databus.ai.audit;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.databus.domain.DatabusAiCall;
import org.dromara.databus.mapper.DatabusAiCallMapper;
import org.springframework.stereotype.Component;

/**
 * AI 调用审计写入辅助。
 * <p>
 * 审计是旁路能力：插入或更新失败只记 warn，绝不让节点失败，也不影响已拿到的模型结果。
 * 错误说明统一截断到表字段长度（1000），避免超长导致插入失败。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiCallAuditor {

    /**
     * error_msg 列长度上限。
     */
    private static final int MAX_ERROR_MSG_LENGTH = 1000;

    private final DatabusAiCallMapper aiCallMapper;

    /**
     * 插入一行审计并返回主键。
     *
     * @param row 审计行
     * @return 插入成功返回主键；失败返回 null
     */
    public Long record(DatabusAiCall row) {
        if (row == null) {
            return null;
        }
        try {
            int rows = aiCallMapper.insert(row);
            if (rows <= 0) {
                log.warn("[databus] AI 调用审计写入未生效: model={}, status={}",
                    row.getModel(), row.getStatus());
                return null;
            }
            return row.getId();
        } catch (RuntimeException e) {
            log.warn("[databus] AI 调用审计写入失败（不影响业务）: model={}, reason={}",
                row.getModel(), e.getMessage());
            return null;
        }
    }

    /**
     * 只更新审计行的 status / error_msg（用于事后把成功响应标记为输出不合 Schema）。
     *
     * @param id       审计行主键，为空时跳过
     * @param status   新状态
     * @param errorMsg 错误说明，可为空
     */
    public void markStatus(Long id, String status, String errorMsg) {
        if (id == null) {
            return;
        }
        try {
            aiCallMapper.update(null, Wrappers.<DatabusAiCall>lambdaUpdate()
                .eq(DatabusAiCall::getId, id)
                .set(DatabusAiCall::getStatus, status)
                .set(DatabusAiCall::getErrorMsg, truncate(errorMsg)));
        } catch (RuntimeException e) {
            log.warn("[databus] AI 调用审计状态更新失败（不影响业务）: id={}, reason={}",
                id, e.getMessage());
        }
    }

    /**
     * 错误说明截断：只保留前 1000 个字符，避免超长插库失败。
     */
    public static String truncate(String text) {
        if (text == null || text.length() <= MAX_ERROR_MSG_LENGTH) {
            return text;
        }
        return text.substring(0, MAX_ERROR_MSG_LENGTH);
    }
}