package jp.automation.javaskill;

import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Exercises the production planner and selector with an independent in-memory ontology. */
public final class ScopedSelectionTest {
    private static int assertions;
    private ScopedSelectionTest() {}
    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
        assertions++;
    }
    private static Map<String, Object> tech(String id) { return obj("op", "technology", "id", id); }
    private static Map<String, Object> fact(String id) { return obj("op", "fact", "name", id); }
    private static Map<String, Object> always() { return obj("op", "const", "value", true); }
    private static Map<String, Object> or(Map<String, Object> a, Map<String, Object> b) {
        return obj("op", "or", "args", List.of(a, b));
    }
    private static Map<String, Object> rule(String id, Object predicate, String level) {
        return obj("id", id, "domain", "TEST", "label_ja", id, "maturity", "mature",
                "normative_level", level, "applicability", predicate, "evidence_refs", List.of("fixture"));
    }
    private static Map<String, Object> module(String id, String layer, Object predicate, String... rules) {
        return obj("id", id, "layer", layer, "activation", predicate, "path", id, "rule_ids", List.of(rules));
    }
    private static final class Repository implements KnowledgeRepository {
        private final List<Map<String, Object>> descriptors = List.of(
                ScopedSelectionTest.module("core", "core", always(), "TEST-01", "TEST-02", "TEST-03"),
                ScopedSelectionTest.module("kafka", "adapter", tech("kafka"), "TEST-04"),
                ScopedSelectionTest.module("cache", "adapter", tech("cache"), "TEST-05"),
                ScopedSelectionTest.module("preview", "experimental", fact("preview"), "TEST-06"));
        private int loads;
        @Override public Map<String, Object> manifest() {
            return obj("version", "fixture", "fact_catalog", List.of("required", "preview"),
                    "technology_catalog", List.of("kafka", "spring", "cache"), "profiles", obj("default", List.of("TEST")));
        }
        @Override public List<Map<String, Object>> descriptors() { return descriptors; }
        @Override public Map<String, Object> module(String path) {
            loads++;
            return switch (path) {
                case "core" -> obj("id", path, "rules", List.of(rule("TEST-01", or(tech("kafka"), tech("spring")), "must"),
                        rule("TEST-02", fact("required"), "must"), rule("TEST-03", obj("op", "not", "arg", tech("kafka")), "should")));
                case "kafka" -> obj("id", path, "rules", List.of(rule("TEST-04", always(), "must")));
                default -> throw new AssertionError("inactive module loaded: " + path);
            };
        }
        @Override public Object reference(String path) { throw new AssertionError("unexpected reference read"); }
    }
    private static Map<String, Object> row(Map<String, Object> report, String id) {
        return list(report.get("rows")).stream().map(JsonValues::map)
                .filter(r -> id.equals(r.get("id"))).findFirst().orElseThrow();
    }
    public static void main(String[] args) throws Exception {
        var repository = new Repository();
        var conditions = new TrivalentRuleConditionEvaluator(new NumericVersionComparator());
        var validator = new ContextValidator(repository);
        var planner = new ModulePlanner(repository, validator, conditions);
        var selector = new RuleSelectionService(repository, validator, planner, conditions,
                new ProjectPolicyService(repository, conditions));
        var context = obj("schema_version", 2, "language", "java", "profiles", List.of("default"),
                "facts", obj(), "technologies", obj("kafka", obj("status", "candidate"), "spring", obj("status", "used")));
        var plan = planner.plan(context, false);
        check(repository.loads == 0, "planning reads no module body");
        check(list(plan.get("unresolved")).size() == 1, "only unresolved non-experimental module gates work");
        var result = selector.select(context, null, false, false);
        check(repository.loads == 2, "only core and candidate module loaded");
        check("implementation".equals(row(result, "TEST-01").get("purpose")), "used OR candidate rule remains current");
        check("unknown".equals(row(result, "TEST-02").get("applicability")), "mandatory missing fact stays unknown");
        check("not_applicable".equals(row(result, "TEST-03").get("evaluation_applicability")), "negated candidate does not hide current rule");
        check("candidate_evaluation".equals(row(result, "TEST-04").get("purpose")), "module activation scopes generic rule");
        check(list(result.get("candidate_rule_ids")).equals(List.of("TEST-04")), "candidate IDs exclude current and unknown rules");
        var gates = list(result.get("decision_gates")).stream().map(JsonValues::map).toList();
        check(gates.size() == 2, "module and mandatory rule have independent gates");
        check(gates.stream().anyMatch(g -> "TEST-02".equals(g.get("rule_id"))
                && List.of("fact:required").equals(g.get("implementation_missing"))), "mandatory fact gate identifies missing input");
        check(gates.stream().noneMatch(g -> "preview".equals(g.get("module_id"))), "experimental opt-in is not implicitly required");
        check(Boolean.FALSE.equals(result.get("blocks_adoption")), "unrelated work is not globally blocked by scoped unknowns");
        System.out.println("PASS: ScopedSelectionTest assertions=" + assertions);
    }
}
