package org.dromara.databus.agent.support;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.databus.agent.AgentApprovalService;
import org.dromara.databus.domain.DatabusAgentConversationMeta;
import org.dromara.databus.domain.DatabusAgentRun;
import org.dromara.databus.mapper.DatabusAgentConversationMetaMapper;
import org.dromara.databus.mapper.DatabusAgentRunMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 记录会话绑定单测：重复打开幂等、软删恢复、并发撞唯一键后重读。
 *
 * @author databus
 */
@Tag("dev")
@ExtendWith(MockitoExtension.class)
class AgentConversationMetaSupportTest {

    private static final String BIND_TYPE = "EXECUTION_RECORD";
    private static final String BIND_ID = "99";

    @Mock
    private DatabusAgentConversationMetaMapper metaMapper;

    @Mock
    private DatabusAgentRunMapper runMapper;

    @Mock
    private AgentApprovalService approvalService;

    private AgentConversationMetaSupport support;

    @BeforeAll
    static void initTableInfo() {
        // 纯 Mockito 环境下 lambda wrapper 解析列名依赖实体 TableInfo 缓存
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
            DatabusAgentConversationMeta.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
            DatabusAgentRun.class);
    }

    @BeforeEach
    void setUp() {
        support = new AgentConversationMetaSupport(metaMapper, runMapper, approvalService);
    }

    @Test
    void reopensSameRecord_reusesExistingConversation() {
        DatabusAgentConversationMeta existing = existingMeta("c-1", "已定稿标题", "0");
        when(metaMapper.selectOne(any())).thenReturn(existing);

        DatabusAgentConversationMeta result = support.ensureRecordConversation(1L, BIND_TYPE, BIND_ID, "新标题");

        assertSame(existing, result, "重复打开必须复用同一段会话");
        assertEquals("c-1", result.getConversationId());
        assertEquals("已定稿标题", result.getTitle(), "已有标题不被覆盖");
        verify(metaMapper, never()).insert(any(DatabusAgentConversationMeta.class));
        verify(metaMapper).updateById(existing);
    }

    @Test
    void reopensSoftDeletedRecord_restoresConversation() {
        DatabusAgentConversationMeta existing = existingMeta("c-1", null, "1");
        when(metaMapper.selectOne(any())).thenReturn(existing);

        DatabusAgentConversationMeta result = support.ensureRecordConversation(1L, BIND_TYPE, BIND_ID, "恢复标题");

        assertSame(existing, result);
        assertEquals("0", result.getDelFlag(), "软删标记必须复位");
        assertEquals("恢复标题", result.getTitle(), "空标题补写默认标题");
        verify(metaMapper, never()).insert(any(DatabusAgentConversationMeta.class));
        verify(metaMapper).updateById(existing);
    }

    @Test
    void firstOpen_createsBoundConversation() {
        when(metaMapper.selectOne(any())).thenReturn(null);

        DatabusAgentConversationMeta result = support.ensureRecordConversation(1L, BIND_TYPE, BIND_ID, "首次标题");

        assertNotNull(result.getConversationId());
        assertEquals(1L, result.getUserId());
        assertEquals(BIND_TYPE, result.getBindType());
        assertEquals(BIND_ID, result.getBindId());
        assertEquals("首次标题", result.getTitle());
        assertEquals("0", result.getPinned());
        assertEquals("0", result.getDelFlag());
        verify(metaMapper).insert(result);
    }

    @Test
    void concurrentFirstOpen_fallsBackToInsertedRow() {
        DatabusAgentConversationMeta inserted = existingMeta("c-race", "已定稿标题", "0");
        // 先查不到，插入撞唯一键后能重读到并发请求写入的那一行
        when(metaMapper.selectOne(any())).thenReturn(null, inserted);
        when(metaMapper.insert(any(DatabusAgentConversationMeta.class)))
            .thenThrow(new DuplicateKeyException("uk_conv_meta_bind"));

        DatabusAgentConversationMeta result = support.ensureRecordConversation(1L, BIND_TYPE, BIND_ID, "标题");

        assertSame(inserted, result);
        assertEquals("c-race", result.getConversationId());
    }

    @Test
    void missingUser_isRejected() {
        assertThrows(ServiceException.class,
            () -> support.ensureRecordConversation(null, BIND_TYPE, BIND_ID, "标题"));
    }

    private static DatabusAgentConversationMeta existingMeta(String conversationId, String title, String delFlag) {
        DatabusAgentConversationMeta meta = new DatabusAgentConversationMeta();
        meta.setId(10L);
        meta.setConversationId(conversationId);
        meta.setUserId(1L);
        meta.setBindType(BIND_TYPE);
        meta.setBindId(BIND_ID);
        meta.setTitle(title);
        meta.setPinned("0");
        meta.setDelFlag(delFlag);
        return meta;
    }
}