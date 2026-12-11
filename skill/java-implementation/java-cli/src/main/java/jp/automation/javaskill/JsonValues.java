package jp.automation.javaskill;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Small, side-effect-free JSON value conversions shared by application services.
 *
 * <p>This boundary is deliberately separate from JSON parsing and file access.
 * It provides validated views without silently coercing strings or nulls.
 */
public final class JsonValues {
    private JsonValues() {}

    public static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }

    public static void require(boolean condition, String message) {
        if (!condition) throw invalid(message);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object value) {
        if (!(value instanceof Map<?, ?>)) throw invalid("expected JSON object");
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> list(Object value) {
        if (!(value instanceof List<?>)) throw invalid("expected JSON array");
        return (List<Object>) value;
    }

    public static String str(Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            throw invalid("expected nonempty string");
        }
        return text;
    }

    public static int number(Object value) {
        if (!(value instanceof Number number)) throw invalid("expected number");
        try {
            return new java.math.BigDecimal(number.toString()).intValueExact();
        } catch (ArithmeticException e) {
            throw invalid("expected integral number");
        }
    }

    public static List<String> strings(Object value) {
        List<String> values = new ArrayList<>();
        for (Object item : list(value)) values.add(str(item));
        return values;
    }

    public static Map<String, Object> obj(Object... keyValues) {
        if (keyValues.length % 2 != 0) throw invalid("odd object arguments");
        Map<String, Object> object = new LinkedHashMap<>();
        for (int index = 0; index < keyValues.length; index += 2) {
            if (!(keyValues[index] instanceof String key) || object.containsKey(key)) {
                throw invalid("invalid or duplicate object key");
            }
            object.put(key, keyValues[index + 1]);
        }
        return object;
    }

    public static boolean nonempty(Object value) {
        return value instanceof String text && !text.isBlank();
    }

    public static void keys(Map<String, Object> object, String... requiredNames) {
        Set<String> keys = Set.of(requiredNames);
        require(object.keySet().equals(keys),
                "unexpected object keys: expected=" + keys + ", actual=" + object.keySet());
    }
}
