package org.dromara.databus.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 会话绑定类型（databus_agent_conversation_meta.bind_type）。
 * <p>
 * 绑定为空即普通 AI 会话；绑定非空表示该会话由某类业务对象开启，一段会话最多绑定一个对象。
 *
 * @author databus
 */
@Getter
@AllArgsConstructor
public enum ConversationBindTypeEnum {

    /**
     * 执行记录会话：打开一条执行记录时创建的会话。
     */
    EXECUTION_RECORD("EXECUTION_RECORD", "执行记录");

    /**
     * 绑定类型编码。
     */
    private final String code;

    /**
     * 绑定类型说明。
     */
    private final String info;

}