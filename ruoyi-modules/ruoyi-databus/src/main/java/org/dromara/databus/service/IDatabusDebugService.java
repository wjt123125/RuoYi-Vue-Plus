package org.dromara.databus.service;

import org.dromara.databus.domain.bo.DebugRunBo;
import org.dromara.databus.domain.vo.DebugInputVo;
import org.dromara.databus.domain.vo.DebugRecordsVo;
import org.dromara.databus.domain.vo.PreviewRunVo;

/**
 * 局部调试服务：读取可挑选的 FULL 档历史执行记录，以其节点输入快照冻结上游，
 * 只执行画布选中的单节点或同一路径连续段。
 *
 * @author databus
 */
public interface IDatabusDebugService {

    /**
     * 列出链路可用的 FULL 档历史执行记录（仅已发布且当前档位为 FULL 时可用）。
     */
    DebugRecordsVo listRecords(Long chainId);

    /**
     * 读取所选历史记录中首个选中节点的输入上下文快照（可手工修改）。
     */
    DebugInputVo loadInput(Long chainId, Long executionRecordId, String tag);

    /**
     * 执行局部调试：只运行选中节点/连续段，不写执行记录历史。
     */
    PreviewRunVo run(DebugRunBo bo);

}
