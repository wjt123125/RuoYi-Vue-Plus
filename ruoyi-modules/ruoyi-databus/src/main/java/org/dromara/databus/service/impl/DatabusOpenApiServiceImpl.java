package org.dromara.databus.service.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.databus.domain.DatabusChain;
import org.dromara.databus.domain.DatabusExecution;
import org.dromara.databus.domain.DatabusExecutionFile;
import org.dromara.databus.domain.bo.OpenExecuteBo;
import org.dromara.databus.domain.vo.DatabusFileVo;
import org.dromara.databus.domain.vo.ExecutionFileVo;
import org.dromara.databus.domain.vo.OpenExecuteVo;
import org.dromara.databus.domain.vo.OpenFileVo;
import org.dromara.databus.enums.ChainStatusEnum;
import org.dromara.databus.enums.FileSourceEnum;
import org.dromara.databus.enums.TriggerSourceEnum;
import org.dromara.databus.executor.DatabusExecutionResult;
import org.dromara.databus.executor.DatabusExecutor;
import org.dromara.databus.mapper.DatabusChainMapper;
import org.dromara.databus.mapper.DatabusExecutionFileMapper;
import org.dromara.databus.mapper.DatabusExecutionMapper;
import org.dromara.databus.open.DatabusOpenContext;
import org.dromara.databus.open.DatabusOpenContextHolder;
import org.dromara.databus.open.OpenApiException;
import org.dromara.databus.service.IDatabusFileService;
import org.dromara.databus.service.IDatabusFileService.FileContent;
import org.dromara.databus.service.IDatabusOpenApiService;
import org.redisson.api.RBucket;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 对外开放接口实现。
 * <p>
 * 执行内部统一走 {@link DatabusExecutor}，触发来源固定 {@code API}；
 * 异步任务与幂等结果以 JSON 字符串存 Redis（24h），避免对象编解码差异。
 *
 * @author databus
 */
@Slf4j
@Service
public class DatabusOpenApiServiceImpl implements IDatabusOpenApiService {

    private static final Duration RESULT_TTL = Duration.ofHours(24);

    private static final String TASK_KEY_PREFIX = "databus:open:task:";

    private static final String IDEM_KEY_PREFIX = "databus:open:idem:";

    private final DatabusChainMapper chainMapper;

    private final DatabusExecutionMapper executionMapper;

    private final DatabusExecutionFileMapper executionFileMapper;

    private final IDatabusFileService fileService;

    private final DatabusExecutor executor;

    private final ObjectMapper objectMapper = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final ThreadPoolTaskExecutor openExecutor;

    public DatabusOpenApiServiceImpl(DatabusChainMapper chainMapper,
                                     DatabusExecutionMapper executionMapper,
                                     DatabusExecutionFileMapper executionFileMapper,
                                     IDatabusFileService fileService,
                                     DatabusExecutor executor,
                                     @Qualifier("databusOpenExecutor") ThreadPoolTaskExecutor openExecutor) {
        this.chainMapper = chainMapper;
        this.executionMapper = executionMapper;
        this.executionFileMapper = executionFileMapper;
        this.fileService = fileService;
        this.executor = executor;
        this.openExecutor = openExecutor;
    }

    @Override
    public OpenFileVo upload(MultipartFile file) {
        DatabusOpenContext context = DatabusOpenContextHolder.require();
        requireScope(context, "upload");
        DatabusFileVo stored = fileService.upload(file, FileSourceEnum.EXTERNAL);
        OpenFileVo vo = new OpenFileVo();
        vo.setFileId(stored.getId());
        vo.setFileName(stored.getFileName());
        vo.setMimeType(stored.getMimeType());
        vo.setFileSize(stored.getFileSize());
        vo.setSha256(stored.getSha256());
        vo.setDownloadUrl("/databus/open/files/" + stored.getId() + "/content");
        return vo;
    }

    @Override
    public OpenExecuteVo execute(OpenExecuteBo bo) {
        DatabusOpenContext context = DatabusOpenContextHolder.require();
        requireScope(context, "run");
        String chainCode = bo.getChainCode();
        validateChain(chainCode, context);

        Map<String, Object> input = bo.getInput() == null ? new LinkedHashMap<>() : bo.getInput();
        boolean sync = !Boolean.FALSE.equals(bo.getSync());
        RBucket<String> idemBucket = idemBucket(context, bo.getIdempotencyKey());
        if (idemBucket != null && !idemBucket.setIfAbsent(toJson(pending(chainCode)), RESULT_TTL)) {
            String existing = idemBucket.get();
            OpenExecuteVo stored = fromJson(existing, OpenExecuteVo.class);
            if (stored != null) {
                return stored;
            }
        }

        if (!sync) {
            String taskId = UUID.randomUUID().toString().replace("-", "");
            OpenExecuteVo running = pending(chainCode);
            running.setTaskId(taskId);
            saveResult(TASK_KEY_PREFIX + taskId, running);
            if (idemBucket != null) {
                idemBucket.set(toJson(running), RESULT_TTL);
            }
            submitAsync(taskId, chainCode, input, idemBucket);
            return running;
        }

        OpenExecuteVo result = doExecute(chainCode, input);
        if (idemBucket != null) {
            idemBucket.set(toJson(result), RESULT_TTL);
        }
        return result;
    }

    @Override
    public OpenExecuteVo getExecution(Long executionId) {
        DatabusOpenContext context = DatabusOpenContextHolder.require();
        requireScope(context, "query");
        DatabusExecution execution = executionMapper.selectById(executionId);
        if (execution == null) {
            throw new OpenApiException(404, "执行记录不存在");
        }
        if (!context.allowsChain(execution.getChainCode())) {
            throw new OpenApiException(403, "无权查看该链路的执行记录");
        }
        OpenExecuteVo vo = new OpenExecuteVo();
        vo.setExecutionId(execution.getId());
        vo.setChainCode(execution.getChainCode());
        vo.setStatus(execution.getStatus());
        vo.setSuccess("SUCCESS".equals(execution.getStatus()));
        vo.setError(execution.getErrorMsg());
        vo.setCostTime(execution.getDuration());
        vo.setOutput(parseOutput(execution.getResponseData()));
        vo.setFiles(files(execution.getId()));
        return vo;
    }

    @Override
    public OpenExecuteVo getTask(String taskId) {
        DatabusOpenContext context = DatabusOpenContextHolder.require();
        requireScope(context, "query");
        OpenExecuteVo vo = fromJson(RedisUtils.getCacheObject(TASK_KEY_PREFIX + taskId), OpenExecuteVo.class);
        if (vo == null) {
            throw new OpenApiException(404, "任务不存在或已过期");
        }
        if (!context.allowsChain(vo.getChainCode())) {
            throw new OpenApiException(403, "无权查看该链路的执行结果");
        }
        return vo;
    }

    @Override
    public FileContent download(Long fileId) {
        DatabusOpenContext context = DatabusOpenContextHolder.require();
        requireScope(context, "download");
        List<DatabusExecutionFile> refs = executionFileMapper.selectList(
            Wrappers.<DatabusExecutionFile>lambdaQuery().eq(DatabusExecutionFile::getFileId, fileId));
        if (refs.isEmpty()) {
            throw new OpenApiException(404, "文件不存在或未被任何执行引用");
        }
        Set<Long> executionIds = refs.stream().map(DatabusExecutionFile::getExecutionId)
            .collect(Collectors.toCollection(LinkedHashSet::new));
        boolean allowed = executionMapper.selectBatchIds(executionIds).stream()
            .anyMatch(execution -> context.allowsChain(execution.getChainCode()));
        if (!allowed) {
            throw new OpenApiException(403, "无权下载该文件");
        }
        return fileService.content(fileId);
    }

    private void submitAsync(String taskId, String chainCode, Map<String, Object> input, RBucket<String> idemBucket) {
        try {
            openExecutor.execute(() -> {
                try {
                    OpenExecuteVo result = doExecute(chainCode, input);
                    result.setTaskId(taskId);
                    saveResult(TASK_KEY_PREFIX + taskId, result);
                    if (idemBucket != null) {
                        idemBucket.set(toJson(result), RESULT_TTL);
                    }
                } catch (Exception e) {
                    log.error("[databus-open] 异步执行失败 taskId={} chain={}", taskId, chainCode, e);
                    OpenExecuteVo failed = new OpenExecuteVo();
                    failed.setTaskId(taskId);
                    failed.setChainCode(chainCode);
                    failed.setStatus("FAILED");
                    failed.setSuccess(false);
                    failed.setError(e.getMessage());
                    saveResult(TASK_KEY_PREFIX + taskId, failed);
                    if (idemBucket != null) {
                        idemBucket.set(toJson(failed), RESULT_TTL);
                    }
                }
            });
        } catch (TaskRejectedException e) {
            throw new OpenApiException(429, "当前执行任务过多，请稍后再试");
        }
    }

    private OpenExecuteVo doExecute(String chainCode, Map<String, Object> input) {
        DatabusExecutionResult result = executor.execute(chainCode, input, TriggerSourceEnum.API);
        OpenExecuteVo vo = new OpenExecuteVo();
        vo.setChainCode(chainCode);
        vo.setExecutionId(result.getRecordId());
        vo.setStatus(result.isSuccess() ? "SUCCESS" : "FAILED");
        vo.setSuccess(result.isSuccess());
        vo.setError(result.getMessage());
        vo.setCostTime(result.getCostTime());
        vo.setOutput(parseOutput(result.getContextJson()));
        vo.setFiles(files(result.getRecordId()));
        return vo;
    }

    private void validateChain(String chainCode, DatabusOpenContext context) {
        if (!context.allowsChain(chainCode)) {
            throw new OpenApiException(403, "应用未被授权执行该链路");
        }
        DatabusChain chain = chainMapper.selectOne(
            Wrappers.<DatabusChain>lambdaQuery().eq(DatabusChain::getChainCode, chainCode).last("limit 1"));
        if (chain == null) {
            throw new OpenApiException(404, "链路不存在");
        }
        if (!ChainStatusEnum.ENABLED.getCode().equals(chain.getStatus())) {
            throw new OpenApiException(403, "链路未发布或已下线");
        }
    }

    private RBucket<String> idemBucket(DatabusOpenContext context, String idempotencyKey) {
        if (StrUtil.isBlank(idempotencyKey)) {
            return null;
        }
        return RedisUtils.getClient().<String>getBucket(
            IDEM_KEY_PREFIX + context.appId() + ":" + idempotencyKey.trim());
    }

    private OpenExecuteVo pending(String chainCode) {
        OpenExecuteVo vo = new OpenExecuteVo();
        vo.setChainCode(chainCode);
        vo.setStatus("RUNNING");
        vo.setSuccess(null);
        return vo;
    }

    private void saveResult(String key, OpenExecuteVo vo) {
        RedisUtils.setCacheObject(key, toJson(vo), RESULT_TTL);
    }

    private List<OpenFileVo> files(Long executionId) {
        if (executionId == null) {
            return new ArrayList<>();
        }
        List<ExecutionFileVo> rows = executionFileMapper.selectFilesByExecutionId(executionId);
        List<OpenFileVo> result = new ArrayList<>(rows.size());
        for (ExecutionFileVo row : rows) {
            OpenFileVo vo = new OpenFileVo();
            vo.setFileId(row.getFileId());
            vo.setFileName(row.getFileName());
            vo.setMimeType(row.getMimeType());
            vo.setFileSize(row.getFileSize());
            vo.setSha256(row.getSha256());
            vo.setDirection(row.getDirection());
            vo.setDownloadUrl("/databus/open/files/" + row.getFileId() + "/content");
            result.add(vo);
        }
        return result;
    }

    private void requireScope(DatabusOpenContext context, String scope) {
        if (!context.hasScope(scope)) {
            throw new OpenApiException(403, "缺少授权范围：" + scope);
        }
    }

    private Object parseOutput(String json) {
        if (StrUtil.isBlank(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (Exception e) {
            log.warn("[databus-open] 输出 JSON 解析失败 msg={}", e.getMessage());
            return json;
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("序列化失败", e);
        }
    }

    private <T> T fromJson(String json, Class<T> type) {
        if (StrUtil.isBlank(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            log.warn("[databus-open] 结果反序列化失败 type={} msg={}", type.getSimpleName(), e.getMessage());
            return null;
        }
    }

}