package org.dromara.databus.agent.attachment;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.oss.factory.OssFactory;
import org.dromara.databus.domain.DatabusAgentAttachment;
import org.dromara.databus.mapper.DatabusAgentAttachmentMapper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;

/**
 * 文档异步解析：上传只落存储并记 PARSING，真正的解析在这里跑完回写 READY / FAILED。
 * <p>
 * 放在独立 Bean 里，保证 {@link Async} 走代理；解析过程不依赖登录上下文，线程内只需读文件、解析、写库。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DatabusAgentAttachmentParseWorker {

    private static final String STATUS_PARSING = "PARSING";
    private static final String STATUS_READY = "READY";
    private static final String STATUS_FAILED = "FAILED";
    private static final int FAIL_REASON_MAX = 480;

    private final DatabusAgentAttachmentMapper attachmentMapper;
    private final AgentDocumentParser documentParser;

    /**
     * 解析指定附件；只有仍处于 PARSING 的文档才会被处理，重复提交或已撤回的直接跳过。
     *
     * @param id 附件主键
     */
    @Async("attachmentParseExecutor")
    public void parse(Long id) {
        DatabusAgentAttachment row = id == null ? null : attachmentMapper.selectById(id);
        if (row == null || !STATUS_PARSING.equalsIgnoreCase(row.getStatus())) {
            return;
        }
        try {
            byte[] bytes = download(row.getStorageKey());
            AgentDocumentParser.ParsedDocument parsed =
                documentParser.parse(bytes, row.getOriginalName(), row.getMimeType());
            // 扫描件偶发解析为空：再试一次，仍为空才判失败，避免一次抖动就报错
            if (StrUtil.isBlank(parsed.markdown())) {
                log.info("[databus-agent] 附件解析正文为空，重试一次 id={} name={}", id, row.getOriginalName());
                parsed = documentParser.parse(bytes, row.getOriginalName(), row.getMimeType());
            }
            if (StrUtil.isBlank(parsed.markdown())) {
                throw new ServiceException("文档未解析出可用正文");
            }
            attachmentMapper.update(null, Wrappers.<DatabusAgentAttachment>lambdaUpdate()
                .eq(DatabusAgentAttachment::getId, id)
                .set(DatabusAgentAttachment::getParsedContent, parsed.markdown())
                .set(DatabusAgentAttachment::getParseEngine, parsed.engine())
                .set(DatabusAgentAttachment::getTokenCount, AgentTokenEstimator.estimate(parsed.markdown()))
                .set(DatabusAgentAttachment::getFailReason, null)
                .set(DatabusAgentAttachment::getStatus, STATUS_READY));
        } catch (Throwable e) {
            // 兜住 Error（如依赖冲突的 NoSuchMethodError），否则线程池只记一条 error、状态会永久停在 PARSING
            log.warn("[databus-agent] 附件解析失败 id={} name={}", id, row.getOriginalName(), e);
            attachmentMapper.update(null, Wrappers.<DatabusAgentAttachment>lambdaUpdate()
                .eq(DatabusAgentAttachment::getId, id)
                .set(DatabusAgentAttachment::getStatus, STATUS_FAILED)
                .set(DatabusAgentAttachment::getFailReason, failReasonOf(e)));
        }
    }

    /**
     * 从对象存储取回原文件。
     *
     * @param storageKey 对象 key
     * @return 文件字节
     */
    private byte[] download(String storageKey) {
        if (StrUtil.isBlank(storageKey)) {
            throw new IllegalStateException("附件缺少存储信息");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        OssFactory.instance().download(storageKey, out);
        return out.toByteArray();
    }

    /**
     * 解析异常转成可展示的失败原因，超长截断避免撑破列宽。
     *
     * @param e 解析异常
     * @return 失败原因
     */
    private static String failReasonOf(Throwable e) {
        String message = StrUtil.blankToDefault(e.getMessage(), "文档解析失败");
        return message.length() <= FAIL_REASON_MAX ? message : message.substring(0, FAIL_REASON_MAX);
    }
}