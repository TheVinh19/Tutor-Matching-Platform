package vn.giasu.ai.control;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON schemas of answers, with only what all three providers understand: no lengths and no optional fields, so counts and lengths are checked
 * in code. A model writes the fields in the order given here.
 */
public final class AiSchema {
    public static final Map<String, Object> TEXT = Map.of("type", "string");
    public static final Map<String, Object> NUMBER = Map.of("type", "integer");

    private AiSchema() {}

    /** One of these texts or whole numbers. */
    public static Map<String, Object> oneOf(List<?> values) {
        return Map.of("type", values.getFirst() instanceof Integer ? "integer" : "string", "enum", values);
    }

    public static Map<String, Object> listOf(Map<String, Object> items) { return Map.of("type", "array", "items", items); }

    public static Map<String, Object> object(Map<String, Map<String, Object>> fields) {
        return Map.of("type", "object", "additionalProperties", false, "properties", fields, "required", List.copyOf(fields.keySet()));
    }

    /** A whole answer: it first says whether the request belongs here at all, see {@link AiAnswer}. */
    public static Map<String, Object> answer(Map<String, Map<String, Object>> fields) {
        Map<String, Map<String, Object>> all = fields();
        all.put("refusal", oneOf(List.of("NONE", "OUT_OF_SCOPE")));
        all.putAll(fields);
        return object(all);
    }

    /** Keeps the order the fields are put in. */
    public static Map<String, Map<String, Object>> fields() { return new LinkedHashMap<>(); }
}
