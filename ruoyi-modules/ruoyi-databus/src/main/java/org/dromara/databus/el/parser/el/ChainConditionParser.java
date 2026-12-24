package org.dromara.databus.el.parser.el;

import cn.hutool.core.util.StrUtil;
import org.dromara.databus.el.bean.CmpProperty;
import org.dromara.databus.el.enums.ExpressParserEnum;
import org.dromara.databus.el.parser.base.AbstractExpressParser;
import com.yomahub.liteflow.enums.ConditionTypeEnum;
import com.yomahub.liteflow.flow.element.Condition;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * CHAIN（子流程引用）解析器：JSON→EL 输出 {@code chainRef.tag("x").data("{chainId,inputs,outputs}")}。
 * <p>
 * CHAIN 叶子不是 Condition 语法（{@link ConditionTypeEnum} 没有 chain 项）：
 * <ul>
 *   <li>{@code parserType()} 返回 null：EL→JSON 方向由 {@code AbstractExpressParser.nodeMapper}
 *       识别 id=chainRef 的节点还原为 CHAIN 叶子，不走 Condition 路由；历史 {@code subChain.tag("x")}
 *       形态仍由 {@code buildChildrenChain} 兼容解析；</li>
 *   <li>覆盖 {@code parserKey()} 返回 "chain"：当画布 JSON 根节点就是 CHAIN
 *       （整条链只有一个子流程引用节点）时，{@code builderEL} 按 type "chain" 路由到本解析器。</li>
 * </ul>
 * CHAIN 作为父表达式子项时，{@code generateNodeComponent} 对非空 id 统一走
 * {@code appendNodeIdTagData}，其内部对 CHAIN 类型转调 {@code appendChainRefIdTagData}。
 *
 * @author databus
 * @since 2026/10/7
 */
@Component
public class ChainConditionParser extends AbstractExpressParser {

    /**
     * 注册 key：chain（与画布 JSON 的 CmpProperty.type 小写一致）。
     * CHAIN 不是 Condition 类型，靠覆盖本方法注册进 PARSER_MAP。
     */
    @Override
    public String parserKey() {
        return ExpressParserEnum.CHAIN.getType();
    }

    /** CHAIN 引用不对应任何 Condition 类型，返回 null（不参与 Condition 路由） */
    @Override
    public ConditionTypeEnum parserType() {
        return null;
    }

    /** EL→JSON 反向映射不会被调用到（Chain 不走 Condition 路由），接口完备性实现 */
    @Override
    public ExpressParserEnum getExpressType(Condition condition) {
        return ExpressParserEnum.CHAIN;
    }

    /** CHAIN 叶子没有条件位 */
    @Override
    public CmpProperty builderCondition(Condition condition) {
        return null;
    }

    /** CHAIN 叶子没有子分支 */
    @Override
    public List<CmpProperty> builderChildren(Condition condition) {
        return null;
    }

    /** 第 1 步：CHAIN 叶子没有外层函数，模板就是占位符本身 */
    @Override
    public String generateELMethod(CmpProperty jsonEl) {
        return elPlaceholder;
    }

    /** 第 2 步：无条件位，模板原样返回 */
    @Override
    public String generateCondition(CmpProperty jsonEl, String elExpress) {
        return elExpress;
    }

    /**
     * 第 3 步：填充引用本体——走公共的 id.tag("x").data("y") 拼接；
     * CHAIN 类型在内部渲染为 {@code chainRef.tag("x").data("{chainId,...}")}。
     */
    @Override
    public String generateCmp(CmpProperty jsonEl, String elExpress) {
        return StrUtil.format(elExpress, appendNodeIdTagData(jsonEl, ""));
    }

    /** 第 4 步：tag/data 已在第 3 步随节点拼接，原样返回防重复 */
    @Override
    public String generateIdAndTag(CmpProperty jsonEl, String elExpress) {
        return elExpress;
    }
}
