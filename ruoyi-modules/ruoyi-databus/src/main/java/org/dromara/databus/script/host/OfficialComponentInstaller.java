package org.dromara.databus.script.host;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.databus.component.schema.annotation.DatabusCmp;
import org.dromara.databus.component.schema.enums.EditorKind;
import org.dromara.databus.domain.DatabusComponent;
import org.dromara.databus.domain.DatabusComponentVersion;
import org.dromara.databus.enums.ComponentStatusEnum;
import org.dromara.databus.enums.OwnerTypeEnum;
import org.dromara.databus.mapper.DatabusComponentVersionMapper;
import org.dromara.databus.mapper.DatabusComponentMapper;
import org.dromara.databus.service.support.component.ComponentConnectorDepSupport;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.dromara.databus.constant.ComponentConstants.CATEGORY_DEFAULT;
import static org.dromara.databus.constant.ComponentConstants.DEPRECATED_NO;
import static org.dromara.databus.constant.ComponentConstants.SCRIPT_LANG_JAVA;

/**
 * 官方组件「正本入库」：仓库里的 Java 源码就是正本，启动时编译并物化成 {@code owner_type=SYSTEM} 的组件行。
 *
 * <p>为什么要有这一层：官方组件（如 aiChat）不再以 jar 里的 {@code @LiteflowComponent} 存在，
 * 而是和用户脚本件走同一条宿主链路——源码存库、编译注册、随版本发布。唯一的区别是
 * 官方件的源码正本在仓库资源里，不经人手编造，启动时由本装载器覆盖写入数据库。
 *
 * <p>装载顺序 {@code @Order(150)}：排在内置注解件扫描（100）之后、库存脚本件注册（200）之前。
 * 这样本次写入的官方行会立刻被 {@link ScriptComponentStartupRegistrar} 捞到并注册进 FlowBus。
 *
 * <p>三条纪律：
 * <ul>
 *   <li>只认 {@code owner_type=SYSTEM}：同编码若已是用户组件，直接 fail-fast，绝不静默覆盖用户数据；</li>
 *   <li>源码变化才升版本：正文逐字相同则整行跳过，避免每次重启都刷版本号；</li>
 *   <li>尊重运维状态：已有行的 {@code status}（启用/停用）保持不动，装载器只维护脚本与契约。</li>
 * </ul>
 *
 * <p>官方件编译不过就抛异常中止启动——这是发布物的一部分，不能像用户脚本那样只记病志混过去。
 *
 * @author databus
 */
@Slf4j
@Component
@RequiredArgsConstructor
@Order(150)
public class OfficialComponentInstaller implements ApplicationRunner {

    /**
     * 官方组件源码目录（classpath；fat jar 内同样可读）。
     */
    private static final String RESOURCE_PATTERN = "classpath*:databus/official-components/*.java";

    /**
     * 官方件脚本语言。
     */
    private static final String SCRIPT_LANG = SCRIPT_LANG_JAVA;

    private final DatabusComponentMapper componentMapper;

    private final DatabusComponentVersionMapper componentVersionMapper;

    private final JavaSourceCompiler scriptCompiler;

    private final ComponentConnectorDepSupport depSupport;

    private final ResourcePatternResolver resourceResolver = new PathMatchingResourcePatternResolver();

    @Override
    public void run(ApplicationArguments args) throws Exception {
        Resource[] resources = resourceResolver.getResources(RESOURCE_PATTERN);
        if (resources.length == 0) {
            log.info("[databus-official] 未发现官方组件源码，跳过装载");
            return;
        }
        Arrays.sort(resources, Comparator.comparing(r -> String.valueOf(r.getFilename())));
        // 同一次扫描内 code → 文件名的登记：两个文件声明同一个 code 属于发布物缺陷
        // （最常见于源码重命名后构建产物残留旧文件），必须 fail-fast 点名，
        // 否则后加载的那份会静默覆盖先加载的正文，数据库版本号涨了、内容却是旧的
        Map<String, String> codeOwners = new LinkedHashMap<>();
        int installed = 0;
        for (Resource resource : resources) {
            String fileName = String.valueOf(resource.getFilename());
            try {
                String source = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                ScriptArtifact artifact = scriptCompiler.compile(source);
                DatabusCmp cmp = AnnotationUtils.findAnnotation(artifact.primaryClass(), DatabusCmp.class);
                if (cmp == null) {
                    throw new ServiceException("官方组件主类缺少 @DatabusCmp");
                }
                String code = artifact.declaredCode();
                if (StringUtils.isBlank(code)) {
                    throw new ServiceException("官方组件源码必须显式声明 @DatabusCmp(code=...)，文件名=" + fileName);
                }
                String previousOwner = codeOwners.put(code, fileName);
                if (previousOwner != null) {
                    throw new ServiceException("官方组件 code 冲突：'" + code + "' 同时出现在 "
                        + previousOwner + " 与 " + fileName + "，请清理重复的源码文件");
                }
                install(code, cmp, source, artifact, fileName);
                installed++;
            } catch (Exception e) {
                throw new ServiceException("官方组件装载失败 file=" + fileName + "：" + e.getMessage(), e);
            }
        }
        log.info("[databus-official] 官方组件装载完成：{} 个（共 {} 个源码文件）", installed, resources.length);
    }

    /**
     * 按编码落一行 SYSTEM 组件：首次插入，之后仅在源码正文变化时升版更新。
     */
    private void install(String code, DatabusCmp cmp, String source, ScriptArtifact artifact, String fileName) {
        DatabusComponent existing = componentMapper.selectOne(Wrappers.<DatabusComponent>lambdaQuery()
            .eq(DatabusComponent::getComponentCode, code));

        if (existing == null) {
            DatabusComponent row = new DatabusComponent();
            row.setComponentCode(code);
            row.setOwnerType(OwnerTypeEnum.SYSTEM.getCode());
            row.setStatus(ComponentStatusEnum.ENABLED.getCode());
            row.setDeprecated(DEPRECATED_NO);
            applyGovernance(row, cmp);
            applyScript(row, source, artifact, 1);
            componentMapper.insert(row);
            insertVersion(row.getId(), 1, source, "官方组件首次装载：" + fileName);
            depSupport.writeConnectorDeps(code, artifact.fields());
            log.info("[databus-official] 已装载 code={}, id={}, version=1, file={}", code, row.getId(), fileName);
            return;
        }

        if (!OwnerTypeEnum.SYSTEM.getCode().equals(existing.getOwnerType())) {
            throw new ServiceException("官方组件编码 '" + code + "' 已被用户组件占用（id=" + existing.getId()
                + "），拒绝覆盖；请先处理该用户组件");
        }
        if (source.equals(existing.getScriptBody())) {
            log.debug("[databus-official] 官方组件无变化，跳过 code={}, version={}", code, existing.getVersion());
            return;
        }

        int nextVersion = (existing.getVersion() == null ? 0 : existing.getVersion()) + 1;
        DatabusComponent update = new DatabusComponent();
        update.setId(existing.getId());
        applyGovernance(update, cmp);
        applyScript(update, source, artifact, nextVersion);
        componentMapper.updateById(update);
        insertVersion(existing.getId(), nextVersion, source, "官方组件更新：" + fileName);
        depSupport.writeConnectorDeps(code, artifact.fields());
        log.info("[databus-official] 已更新 code={}, version={} → {}, file={}",
            code, existing.getVersion(), nextVersion, fileName);
    }

    /**
     * 治理列取自注解，与源码同源；status/deprecated 已有值不动。
     */
    private void applyGovernance(DatabusComponent row, DatabusCmp cmp) {
        row.setComponentName(cmp.name());
        row.setShortName(StringUtils.isBlank(cmp.shortName()) ? null : cmp.shortName());
        row.setCategory(resolveCategory(cmp.group()));
        row.setGroupName(cmp.group());
        row.setIcon(cmp.icon());
        row.setColor(cmp.color());
        row.setSort(cmp.sort());
        row.setDescription(cmp.description());
    }

    /**
     * 契约与工件列取自编译产物。
     */
    private void applyScript(DatabusComponent row, String source, ScriptArtifact artifact, int version) {
        row.setScriptLang(SCRIPT_LANG);
        row.setScriptBody(source);
        row.setVersion(version);
        row.setNodeType(artifact.nodeType().name());
        row.setEditor(EditorKind.FORM.jsonValue());
        row.setParamSchema(artifact.paramSchemaJson());
        if (artifact.dataExample() != null) {
            row.setDataExample(artifact.dataExample());
        }
    }

    /**
     * 台账五分类只有 AI 组能稳定推导，其余官方件归 PLATFORM。
     */
    private String resolveCategory(String group) {
        return "ai".equalsIgnoreCase(group) ? "AI" : CATEGORY_DEFAULT;
    }

    private void insertVersion(Long componentId, int versionNo, String source, String remark) {
        DatabusComponentVersion version = new DatabusComponentVersion();
        version.setComponentId(componentId);
        version.setVersionNo(versionNo);
        version.setScriptLang(SCRIPT_LANG);
        version.setScriptBody(source);
        version.setRemark(remark);
        componentVersionMapper.insert(version);
    }
}