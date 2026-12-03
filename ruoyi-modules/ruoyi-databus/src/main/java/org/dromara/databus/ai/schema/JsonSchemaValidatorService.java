package org.dromara.databus.ai.schema;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.networknt.schema.path.NodePath;
import org.dromara.common.core.exception.ServiceException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * 基于 networknt 的 JSON Schema 校验服务。
 * <p>
 * 负责把校验库的英文消息整理成「实例路径: 中文原因」，
 * 最多保留 20 条，避免一次输出几千条错误刷屏。
 * <p>
 * 校验库 3.0.x 与工程主 JSON 工具一致，均使用 Jackson 3（{@code tools.jackson}），
 * 不再与业务层存在两套 Jackson 节点混用的问题。
 *
 * @author databus
 */
@Component
public class JsonSchemaValidatorService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 固定使用 2020-12 规范，与前端字段表生成规则保持一致。
     */
    private static final SchemaRegistry REGISTRY =
        SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    /**
     * 单次校验最多保留的错误条数。
     */
    private static final int MAX_ERRORS = 20;

    /**
     * 单条错误原因最大长度（防止把模型输出大段贴进日志/界面）。
     */
    private static final int MAX_REASON_LENGTH = 160;

    /**
     * 校验 JSON 文本。
     *
     * @param schema   用户定义的 Schema
     * @param jsonText 模型输出文本
     * @return 校验结果；文本不是合法 JSON 时返回带一条错误的失败结果
     */
    public SchemaValidationResult validate(JsonNode schema, String jsonText) {
        if (jsonText == null || jsonText.isBlank()) {
            return SchemaValidationResult.fail(List.of("输出为空"));
        }
        JsonNode node;
        try {
            node = MAPPER.readTree(jsonText);
        } catch (JacksonException e) {
            return SchemaValidationResult.fail(List.of("输出不是合法 JSON: " + firstLine(jsonText)));
        }
        return validate(schema, node);
    }

    /**
     * 校验已解析的 JSON 节点。
     *
     * @param schema 用户定义的 Schema
     * @param node   模型输出节点
     * @return 校验结果
     */
    public SchemaValidationResult validate(JsonNode schema, JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return SchemaValidationResult.fail(List.of("输出为空"));
        }
        Schema compiled = compile(schema);
        List<Error> messages = compiled.validate(node);
        if (messages == null || messages.isEmpty()) {
            return SchemaValidationResult.ok();
        }
        List<String> errors = new ArrayList<>(Math.min(messages.size(), MAX_ERRORS));
        for (Error message : messages) {
            errors.add(describe(message));
            if (errors.size() >= MAX_ERRORS) {
                break;
            }
        }
        return SchemaValidationResult.fail(errors);
    }

    /**
     * 编译 Schema；Schema 本身写错时转成可读的业务异常。
     */
    private Schema compile(JsonNode schema) {
        if (schema == null || schema.isNull()) {
            throw new ServiceException("JSON Schema 不能为空");
        }
        try {
            return REGISTRY.getSchema(schema);
        } catch (RuntimeException e) {
            throw new ServiceException("JSON Schema 无效: " + truncate(e.getMessage(), MAX_REASON_LENGTH));
        }
    }

    /**
     * 把一条校验消息转成「路径: 中文原因」。
     */
    private String describe(Error message) {
        String keyword = message.getKeyword();
        String path = instancePath(message);
        Object[] args = message.getArguments();

        if ("required".equals(keyword) && args != null && args.length > 0) {
            return appendProperty(path, String.valueOf(args[0])) + ": 缺少必填字段";
        }
        if ("additionalProperties".equals(keyword) && args != null && args.length > 0) {
            return appendProperty(path, String.valueOf(args[0])) + ": 不允许额外字段（additionalProperties=false）";
        }
        if ("type".equals(keyword) && args != null && args.length >= 2) {
            return path + ": 应为 " + args[1] + "，实际 " + args[0];
        }
        return path + ": " + localize(keyword, args, message.getMessage());
    }

    /**
     * 实例路径：把 3.x 的 NodePath 拼成 {@code $.items[0].confidence} 形式。
     * <p>
     * 3.x 的 {@code toString()} 输出是 JSON Pointer（{@code /items/0/confidence}），
     * 与界面和提示词里的 {@code $.} 写法不一致，这里按元素类型重新拼接。
     */
    private String instancePath(Error message) {
        NodePath location = message.getInstanceLocation();
        if (location == null || location.getNameCount() == 0) {
            return "$";
        }
        StringBuilder path = new StringBuilder("$");
        for (int i = 0; i < location.getNameCount(); i++) {
            Object element = location.getElement(i);
            if (element instanceof Integer index) {
                path.append('[').append(index).append(']');
            } else {
                path.append('.').append(element);
            }
        }
        return path.toString();
    }

    /**
     * 在根路径上追加字段名，生成 $.a.b 形式。
     */
    private String appendProperty(String path, String property) {
        return "$".equals(path) ? "$." + property : path + "." + property;
    }

    /**
     * keyword 中文化；未知 keyword 保留英文，附带截断后的原始消息便于排查。
     */
    private String localize(String keyword, Object[] args, String rawMessage) {
        if (keyword == null) {
            return "校验失败: " + truncate(rawMessage, MAX_REASON_LENGTH);
        }
        return switch (keyword) {
            case "enum" -> "取值不在允许范围内";
            case "const" -> "取值不符合固定值";
            case "format" -> "格式不符合要求";
            case "pattern" -> "格式不符合要求";
            case "minLength" -> "长度小于最小值" + firstArg(args);
            case "maxLength" -> "长度超过最大值" + firstArg(args);
            case "minimum" -> "数值小于最小值" + firstArg(args);
            case "maximum" -> "数值超过最大值" + firstArg(args);
            case "exclusiveMinimum" -> "数值必须大于" + firstArg(args);
            case "exclusiveMaximum" -> "数值必须小于" + firstArg(args);
            case "multipleOf" -> "不是指定数值的倍数" + firstArg(args);
            case "minItems" -> "数组元素少于最小值" + firstArg(args);
            case "maxItems" -> "数组元素超过最大值" + firstArg(args);
            case "uniqueItems" -> "数组元素重复";
            case "anyOf" -> "不符合任意一种允许的结构";
            case "oneOf" -> "必须且只能符合一种允许的结构";
            case "allOf" -> "不符合组合约束";
            case "not" -> "命中了禁止的结构";
            case "dependentRequired" -> "缺少依赖字段";
            default -> keyword + " 校验失败: " + truncate(rawMessage, MAX_REASON_LENGTH);
        };
    }

    private String firstArg(Object[] args) {
        return args != null && args.length > 0 ? "（" + args[0] + "）" : "";
    }

    /**
     * 截断到指定长度，只用于错误消息，绝不拼接完整输出。
     */
    private String truncate(String text, int maxLength) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ').replace('\r', ' ').trim();
        return oneLine.length() <= maxLength ? oneLine : oneLine.substring(0, maxLength) + "…";
    }

    /**
     * 只取输出首行并截断，用于「不是合法 JSON」的定位提示。
     */
    private String firstLine(String text) {
        int newline = text.indexOf('\n');
        String first = newline >= 0 ? text.substring(0, newline) : text;
        return truncate(first, 80);
    }
}