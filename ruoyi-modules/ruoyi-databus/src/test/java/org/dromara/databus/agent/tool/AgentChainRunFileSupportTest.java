package org.dromara.databus.agent.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.agent.run.AgentRunContext;
import org.dromara.databus.domain.DatabusAgentAttachment;
import org.dromara.databus.domain.DatabusFile;
import org.dromara.databus.domain.vo.DatabusFileVo;
import org.dromara.databus.mapper.DatabusAgentAttachmentMapper;
import org.dromara.databus.service.IDatabusFileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * chain_run 文件入参单测：附件转描述符、数组追加、会话/归属校验、输出文件清单。
 * <p>
 * 断言重点是「上下文只有 {"$file":"id"}，不带文件名/大小/字节」。
 */
@Tag("dev")
@ExtendWith(MockitoExtension.class)
class AgentChainRunFileSupportTest {

    @Mock
    private DatabusAgentAttachmentMapper attachmentMapper;

    @Mock
    private IDatabusFileService fileService;

    private AgentChainRunFileSupport support;

    private AgentRunContext context;

    @BeforeEach
    void setUp() {
        support = new AgentChainRunFileSupport(attachmentMapper, fileService, new ObjectMapper());
        context = new AgentRunContext("run-1", "conv-1", 7L, List.of(), 1);
    }

    @Test
    void prepareRegistersAttachmentAndWritesDescriptor() {
        DatabusAgentAttachment row = attachment(11L, "conv-1", 7L);
        when(attachmentMapper.selectById(11L)).thenReturn(row);
        when(fileService.register(anyString(), anyString(), anyString(), anyLong(), anyString(), any()))
            .thenReturn(fileVo(100L, "a.txt", 5L));

        AgentChainRunFileSupport.PreparedRequest prepared = support.prepare(context,
            "{\"request\":{\"file\":\"placeholder\"}}", List.of(new AgentChainRunFileSupport.FileInput("$.request.file", 11L, null)));

        assertTrue(prepared.payloadJson().contains("\"file\":{\"$file\":\"100\"}"));
        assertFalse(prepared.payloadJson().contains("a.txt"), "上下文描述符不应带文件名");
        assertFalse(prepared.payloadJson().contains("text/plain"), "上下文描述符不应带类型");
        assertEquals(Set.of(100L), prepared.inputFileIds());
        assertEquals("a.txt", prepared.files().get(0).fileName());
    }

    @Test
    void prepareAppendsToExistingArray() {
        DatabusAgentAttachment row = attachment(12L, "conv-1", 7L);
        when(attachmentMapper.selectById(12L)).thenReturn(row);
        when(fileService.register(anyString(), anyString(), anyString(), anyLong(), anyString(), any()))
            .thenReturn(fileVo(200L, "b.txt", 6L));

        AgentChainRunFileSupport.PreparedRequest prepared = support.prepare(context,
            "{\"request\":{\"files\":[{\"$file\":\"9\"}]}}",
            List.of(new AgentChainRunFileSupport.FileInput("$.request.files", 12L, null)));

        assertTrue(prepared.payloadJson().contains("\"files\":[{\"$file\":\"9\"},{\"$file\":\"200\"}]"));
    }

    @Test
    void prepareRejectsAttachmentFromOtherConversation() {
        when(attachmentMapper.selectById(13L)).thenReturn(attachment(13L, "conv-2", 7L));
        ServiceException error = assertThrows(ServiceException.class, () -> support.prepare(context,
            "{}", List.of(new AgentChainRunFileSupport.FileInput("$.request.file", 13L, null))));
        assertTrue(error.getMessage().contains("无权引用该附件"));
    }

    @Test
    void prepareRejectsExistingFileOfOtherUser() {
        DatabusFile row = new DatabusFile();
        row.setId(300L);
        row.setFileName("c.txt");
        row.setStatus("READY");
        row.setCreateBy(8L);
        when(fileService.meta(300L)).thenReturn(row);
        ServiceException error = assertThrows(ServiceException.class, () -> support.prepare(context,
            "{}", List.of(new AgentChainRunFileSupport.FileInput("$.request.file", null, 300L))));
        assertTrue(error.getMessage().contains("无权引用该文件"));
    }

    @Test
    void outputFilesExcludesInputsAndReturnsMetadataOnly() {
        DatabusFile output = new DatabusFile();
        output.setId(500L);
        output.setFileName("out.xlsx");
        output.setMimeType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        output.setFileSize(1024L);
        when(fileService.meta(500L)).thenReturn(output);

        List<Map<String, Object>> files = support.outputFiles(
            "{\"result\":{\"files\":[{\"$file\":\"100\"},{\"$file\":\"500\"}]}}", Set.of(100L), 8L);

        assertEquals(1, files.size());
        Map<String, Object> item = files.get(0);
        assertEquals("500", item.get("fileId"));
        assertEquals("out.xlsx", item.get("fileName"));
        assertEquals(1024L, item.get("size"));
        assertEquals("/databus/file/500/content", item.get("downloadUrl"));
        verify(fileService, never()).meta(100L);
    }

    private DatabusAgentAttachment attachment(Long id, String conversationId, Long owner) {
        DatabusAgentAttachment row = new DatabusAgentAttachment();
        row.setId(id);
        row.setConversationId(conversationId);
        row.setStorageKey("databus/agent/a.txt");
        row.setOriginalName("a.txt");
        row.setMimeType("text/plain");
        row.setFileSize(5L);
        row.setContentHash("hash-a");
        row.setCreateBy(owner);
        return row;
    }

    private DatabusFileVo fileVo(Long id, String name, Long size) {
        DatabusFileVo vo = new DatabusFileVo();
        vo.setId(id);
        vo.setFileName(name);
        vo.setFileSize(size);
        return vo;
    }

}