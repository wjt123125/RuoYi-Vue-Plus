package org.dromara.databus.file;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.config.properties.DatabusFileProperties;
import org.dromara.databus.enums.FileDirectionEnum;
import org.dromara.databus.service.IDatabusFileService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 执行前文件绑定：遍历入参 JSON，收集文件描述符并登记到执行台账。
 * <p>
 * 所有执行入口（试运行、手动执行、定时、对外接口、AI 试跑）最终都汇聚到
 * {@code DatabusExecutor}，因此绑定只在这一处接线：
 * <ul>
 *     <li>无执行记录（试运行草稿 / 日志关闭）时只做归属与可用性校验，保留 24h 临时寿命；</li>
 *     <li>有执行记录时写 {@code databus_execution_file(INPUT)} 并把文件寿命延长到执行保留期。</li>
 * </ul>
 * 旧链路内联 {@code {fileName, fileContent, fileSize}} 不视为描述符，原样放行。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FileBindingService {

    private final IDatabusFileService fileService;

    private final DatabusFileResolver fileResolver;

    private final DatabusFileProperties properties;

    /**
     * 校验并绑定入参中的文件描述符。
     *
     * @param requestData 执行入参（任意 JSON 结构）
     * @param executionId 执行记录 id；为空表示无持久化执行（只校验不登记）
     */
    public void bind(Object requestData, Long executionId) {
        List<FileRef> refs = new ArrayList<>();
        collect(requestData, "$", refs);
        if (refs.isEmpty()) {
            return;
        }
        Set<Long> distinct = new LinkedHashSet<>();
        for (FileRef ref : refs) {
            distinct.add(ref.fileId());
        }
        if (distinct.size() > properties.getMaxFilesPerRun()) {
            throw new ServiceException("单次执行最多引用 " + properties.getMaxFilesPerRun() + " 个文件");
        }
        // 先整体校验，避免部分绑定成功后再报错
        for (Long fileId : distinct) {
            fileService.requireBindable(fileId);
        }
        if (executionId == null) {
            return;
        }
        for (FileRef ref : refs) {
            fileService.bindToExecution(executionId, ref.fileId(), FileDirectionEnum.INPUT, ref.path());
        }
        log.debug("执行 {} 绑定运行文件 {} 个", executionId, distinct.size());
    }

    /**
     * 递归收集描述符；命中描述符后不再向下遍历。
     *
     * @param value 当前节点
     * @param path  当前路径（如 $.request.files[0]）
     * @param out   收集结果
     */
    private void collect(Object value, String path, List<FileRef> out) {
        if (value instanceof Map<?, ?> map) {
            Long fileId = fileResolver.fileId(value);
            if (fileId != null) {
                out.add(new FileRef(fileId, path));
                return;
            }
            map.forEach((key, item) -> collect(item, path + "." + key, out));
            return;
        }
        if (value instanceof Collection<?> collection) {
            int index = 0;
            for (Object item : collection) {
                collect(item, path + "[" + index + "]", out);
                index++;
            }
        }
    }

    /**
     * 描述符引用位置。
     *
     * @param fileId 文件 id
     * @param path   上下文路径
     */
    public record FileRef(Long fileId, String path) {
    }

}