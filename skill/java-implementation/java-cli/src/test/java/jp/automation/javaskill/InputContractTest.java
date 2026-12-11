package jp.automation.javaskill;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Strict input boundaries: reject misspelled fields, retain unknown version semantics. */
public final class InputContractTest {
    private static int passed;
    private static final class Repository implements KnowledgeRepository {
        @Override public Map<String, Object> manifest() {
            return obj("fact_catalog", List.of("feature"), "technology_catalog", List.of("jdk-runtime"),
                    "profiles", obj("default", List.of()));
        }
        @Override public List<Map<String, Object>> descriptors() { throw new AssertionError("unexpected read"); }
        @Override public Map<String, Object> module(String path) { throw new AssertionError("unexpected read"); }
        @Override public Object reference(String path) { throw new AssertionError("unexpected read"); }
    }
    private static final ContextValidator CONTEXT = new ContextValidator(new Repository());
    private static final RuleConditionEvaluator CONDITIONS = new TrivalentRuleConditionEvaluator(new NumericVersionComparator());
    private static Map<String, Object> context() { return obj("schema_version", 2, "language", "java"); }
    private static Map<String, Object> technology(Object... fields) {
        var c = context(); c.put("technologies", obj("jdk-runtime", obj(fields))); return c;
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        passed++;
    }
    private static void reject(Runnable action) {
        try { action.run(); }
        catch (IllegalArgumentException expected) { passed++; return; }
        throw new AssertionError("malformed input accepted");
    }
    private static void badContext(String field, Object value) {
        var c = context(); c.put(field, value); reject(() -> CONTEXT.validate(c));
    }
    private static void badTechnology(Object... fields) { reject(() -> CONTEXT.validate(technology(fields))); }
    private static void badPredicate(Object... fields) {
        reject(() -> CONDITIONS.validate(obj(fields), Set.of("feature"), Set.of("jdk-runtime")));
    }
    public static void main(String[] args) {
        var normalized = CONTEXT.validate(context());
        check(map(normalized.get("facts")).isEmpty() && map(normalized.get("technologies")).isEmpty(), "optional objects default empty");
        badContext("fact", obj("feature", true));
        badContext("facts", null);
        badContext("technologies", null);
        badContext("facts", obj("unknown", true));
        badContext("facts", obj("feature", "true"));
        badContext("profiles", List.of("default", "default"));
        badContext("profiles", List.of());
        badContext("profiles", List.of("other"));
        badContext("decision_scope", " ");
        badTechnology("status", "used", "verison", "21");
        badTechnology("status", "maybe");
        badTechnology("version", "21");
        badTechnology("status", "absent", "version", "21");
        badTechnology("status", "used", "version", 21);
        badTechnology("status", "used", "version", "");
        badTechnology("status", "used", "evidence_refs", null);
        badTechnology("status", "used", "evidence_refs", List.of("e", "e"));
        badTechnology("status", "used", "evidence_refs", List.of(""));
        var version = obj("op", "version_at_least", "id", "jdk-runtime", "version", "21");
        CONDITIONS.validate(version, Set.of("feature"), Set.of("jdk-runtime"));
        check(CONDITIONS.evaluate(version, CONTEXT.validate(technology("status", "used", "version", "21.0.12.1"))) == Truth.TRUE, "numeric version is comparable");
        check(CONDITIONS.evaluate(version, CONTEXT.validate(technology("status", "used", "version", "21.0.12.1+1-1-deb13u1-Debian"))) == Truth.UNKNOWN, "opaque vendor version retained, not miscompared");
        check(CONDITIONS.evaluate(version, CONTEXT.validate(technology("status", "used", "version", null))) == Truth.UNKNOWN, "null version remains unknown");
        check(CONDITIONS.evaluate(version, CONTEXT.validate(technology("status", "unknown", "version", "99"))) == Truth.UNKNOWN, "unconfirmed version cannot decide");
        badPredicate("op", "const", "value", true, "extra", true);
        badPredicate("op", "fact", "name", "feature", "value", false);
        badPredicate("op", "technology", "id", "jdk-runtime", "version", "21");
        badPredicate("op", "version_at_least", "id", "jdk-runtime", "version", "21", "extra", true);
        badPredicate("op", "version_at_least", "id", "jdk-runtime", "version", "21-ea");
        badPredicate("op", "not", "arg", obj("op", "const", "value", true), "args", List.of());
        badPredicate("op", "and", "args", List.of());
        badPredicate("op", "or", "args", List.of(obj("op", "const", "value", true), obj("op", "fact", "name", "feature", "extra", true)));
        System.out.println("InputContractTest passed=" + passed);
    }
}
