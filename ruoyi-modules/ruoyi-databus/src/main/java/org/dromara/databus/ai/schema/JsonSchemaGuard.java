package org.dromara.databus.ai.schema;

import org.dromara.common.core.exception.ServiceException;
import tools.jackson.databind.JsonNode;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * 用户自定义 JSON Schema 的平台限制校验。
 * <p>
 * 运行时 AI 节点的 Schema 由前端字段表生成，必须收敛在可维护的子集内：
 * <ul>
 *     <li>根节点必须是 {@code type=object}；</li>
 *     <li>最多两层：根对象为第一层，第一层字段可以是 primitive / object / array；
 *     第二层（第一层 object 的 properties，或第一层 array 的 items.properties）只允许
 *     primitive，或 primitive 数组，不能再嵌套 object / array-of-object；</li>
 *     <li>禁止任何 {@code $ref}（包括本地引用）：直接禁止最省事，也避免运行时再去解析引用；</li>
 *     <li>每个 object 节点必须显式声明布尔值 {@code additionalProperties}。</li>
 * </ul>
 * 不合法时抛 {@link ServiceException}，消息带字段位置，便于配置面板直接展示。
 *
 * @author databus
 */
public final class JsonSchemaGuard {

    /**
     * 第二层允许的 primitive 类型。
     */
    private static final Set<String> PRIMITIVE_TYPES = Set.of("string", "number", "integer", "boolean");

    private JsonSchemaGuard() {
    }

    /**
     * 校验用户定义的 Schema 是否满足平台限制。
     *
     * @param schema 用户定义的 JSON Schema（Jackson 3 节点，与校验库一致）
     * @throws ServiceException Schema 不合法
     */
    public static void check(JsonNode schema) {
        if (schema == null || !schema.isObject()) {
            throw new ServiceException("Schema 根必须是 JSON 对象，且 type 必须是 object");
        }
        String rootType = typeOf(schema, "根节点");
        if (!"object".equals(rootType)) {
            throw new ServiceException("Schema 根节点的 type 必须是 object，当前为: " + rootType);
        }
        checkNoRef(schema, "$");
        checkObjectSchema(schema, "$", 1);
    }

    /**
     * 校验一个 object 节点：additionalProperties 必填，并递归检查其字段。
     *
     * @param objectSchema object 节点
     * @param path         位置（用于报错）
     * @param level        该对象在实例中的层级（根为 1）
     */
    private static void checkObjectSchema(JsonNode objectSchema, String path, int level) {
        requireAdditionalProperties(objectSchema, path);
        JsonNode properties = objectSchema.get("properties");
        if (properties == null || properties.isNull()) {
            return;
        }
        if (!properties.isObject()) {
            throw new ServiceException(path + ".properties 必须是对象");
        }
        Iterator<Map.Entry<String, JsonNode>> fields = properties.properties().iterator();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String fieldPath = "$".equals(path)
                ? entry.getKey()
                : path + ".properties." + entry.getKey();
            checkField(entry.getValue(), fieldPath, level);
        }
    }

    /**
     * 校验 object 的一个字段：primitive 直接放行；object / array 按层级限制继续检查。
     */
    private static void checkField(JsonNode field, String path, int level) {
        if (field == null || !field.isObject()) {
            throw new ServiceException(path + ": 字段定义必须是对象");
        }
        String type = typeOf(field, path);
        if (PRIMITIVE_TYPES.contains(type)) {
            return;
        }
        if ("object".equals(type)) {
            rejectNested(level, path, type);
            checkObjectSchema(field, path, level + 1);
            return;
        }
        if ("array".equals(type)) {
            JsonNode items = field.get("items");
            if (items == null || !items.isObject()) {
                throw new ServiceException(path + ".items: 数组必须声明 items（对象），且只允许 primitive 或 object");
            }
            String itemsType = typeOf(items, path + ".items");
            if (PRIMITIVE_TYPES.contains(itemsType)) {
                return;
            }
            if ("object".equals(itemsType)) {
                rejectNested(level, path + ".items", itemsType);
                checkObjectSchema(items, path + ".items", level + 1);
                return;
            }
            throw new ServiceException(path + ".items: 数组元素只允许 primitive 或 object（object 字段只能是 primitive），当前为: " + itemsType);
        }
        throw new ServiceException(path + ": 字段类型只允许 string/number/integer/boolean/object/array，当前为: " + type);
    }

    /**
     * 第二层不能再出现 object / array-of-object：直接报错并提示拆节点。
     */
    private static void rejectNested(int level, String path, String type) {
        if (level >= 2) {
            throw new ServiceException(path + ": 最多支持两层，第二层字段只能是 string/number/integer/boolean"
                + "（或 primitive 数组），当前为: " + type + "，如需更深请拆成两个节点");
        }
    }

    /**
     * 每个 object 节点必须显式声明布尔值 additionalProperties。
     */
    private static void requireAdditionalProperties(JsonNode objectSchema, String path) {
        JsonNode additional = objectSchema.get("additionalProperties");
        if (additional == null || additional.isNull()) {
            throw new ServiceException(path + ": object 必须显式声明 additionalProperties（true/false）");
        }
        if (!additional.isBoolean()) {
            throw new ServiceException(path + ": additionalProperties 必须是布尔值 true/false");
        }
    }

    /**
     * 读取字段 type；缺失或非字符串（不支持 type 数组）都视为配置错误。
     */
    private static String typeOf(JsonNode node, String path) {
        JsonNode type = node.get("type");
        if (type == null || type.isNull()) {
            throw new ServiceException(path + ": 必须声明 type");
        }
        if (!type.isTextual()) {
            throw new ServiceException(path + ": type 必须是字符串（不支持 type 数组）");
        }
        return type.asText();
    }

    /**
     * 禁止任何 $ref：外部引用有 SSRF 风险，本地引用也会让两层限制难以静态检查，统一不允许。
     */
    private static void checkNoRef(JsonNode node, String path) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            if (node.has("$ref")) {
                throw new ServiceException(path + ": 不支持 $ref（包括本地引用），请把 Schema 展开为内联结构");
            }
            Iterator<Map.Entry<String, JsonNode>> fields = node.properties().iterator();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                checkNoRef(entry.getValue(), path + "." + entry.getKey());
            }
            return;
        }
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                checkNoRef(node.get(i), path + "[" + i + "]");
            }
        }
    }
}