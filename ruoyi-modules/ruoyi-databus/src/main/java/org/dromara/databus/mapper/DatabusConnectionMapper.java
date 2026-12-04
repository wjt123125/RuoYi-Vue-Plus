package org.dromara.databus.mapper;

import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;
import org.dromara.databus.domain.DatabusConnection;
import org.dromara.databus.domain.vo.DatabusConnectionVo;

/**
 * 数据总线连接管理 Mapper 接口。
 *
 * <p>沿用 RuoYi-Vue-Plus 范式：{@link BaseMapperPlus} 已提供 selectVoById /
 * selectVoPage / insert / updateById / deleteByIds 等全部 CRUD 能力，无需 xml。
 *
 * @author databus
 */
public interface DatabusConnectionMapper extends BaseMapperPlus<DatabusConnection, DatabusConnectionVo> {

}
