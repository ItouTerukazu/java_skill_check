package jp.automation.javaskill;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Closed-field validation for the skill's finite JSON contracts, not a generic schema engine. */
final class ContractFields {
    static final Set<String> MATURITY = Set.of("established", "mature", "provisional");
    static final Set<String> STATUS = Set.of("active", "proposed", "deprecated");
    static final Set<String> LEVEL = Set.of("must", "must_not", "should", "should_not", "may");

    private ContractFields() {}

    static void fields(Map<String, Object> row, Set<String> required, Set<String> optional) {
        require(row.keySet().containsAll(required), "missing required fields: " + required.stream().filter(k -> !row.containsKey(k)).sorted().toList());
        require(row.keySet().stream().allMatch(k -> required.contains(k) || optional.contains(k)), "unknown fields: " + row.keySet().stream().filter(k -> !required.contains(k) && !optional.contains(k)).sorted().toList());
    }

    static String text(Object value) {
        String s = str(value);
        require(s.length() <= 8192, "contract string too long");
        return s;
    }

    static String matches(Object value, String pattern) {
        String s = text(value);
        require(s.matches(pattern), "invalid identifier or format: " + s);
        return s;
    }

    static void choice(Object value, Set<String> allowed) {
        require(value instanceof String && allowed.contains(value), "invalid enum value: " + value);
    }

    static List<Object> array(Object value, int min, int max) {
        List<Object> values = list(value);
        require(values.size() >= min && values.size() <= max, "array size outside contract");
        return values;
    }

    static List<String> stringList(Object value, int min, int max, boolean unique) {
        List<String> values = array(value, min, max).stream().map(ContractFields::text).toList();
        require(!unique || new HashSet<>(values).size() == values.size(), "duplicate contract reference");
        return values;
    }

    static void descriptive(Map<String, Object> row) {
        for (String field : List.of("id", "label_ja", "definition_ja", "version")) text(row.get(field));
        choice(row.get("maturity"), MATURITY);
        choice(row.get("status"), STATUS);
    }

    static void verification(Map<String, Object> row) {
        text(row.get("expected_outcome"));
        text(row.get("on_fail"));
        stringList(row.get("evidence_required"), 1, 100, false);
        for (Object raw : array(row.get("verification_methods"), 1, 50)) {
            var method = map(raw);
            keys(method, "type", "description_ja");
            text(method.get("type"));
            text(method.get("description_ja"));
        }
    }
}
