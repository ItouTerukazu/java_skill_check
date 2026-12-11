package jp.automation.javaskill;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Provenance and single-read regressions for explicitly requested rule details. */
public final class RuleShowTest {
    private static int passed;
    private RuleShowTest() {}
    private static final class Repository implements KnowledgeRepository {
        int moduleReads;
        int sourceReads;
        List<Object> ledger = List.of(obj("id", "source"), obj("id", "unused"));
        @Override public Map<String, Object> manifest() {
            return obj("version", "0.5.0", "fact_catalog", List.of(), "technology_catalog", List.of(),
                    "profiles", obj("default", List.of()), "source_file", "evidence-sources.json");
        }
        @Override public List<Map<String, Object>> descriptors() {
            return List.of(obj("id", "module", "path", "modules/core.json", "layer", "core",
                    "activation", obj("op", "const", "value", true), "rule_ids", List.of("TEST-01", "TEST-02")));
        }
        @Override public Map<String, Object> module(String path) {
            moduleReads++;
            return obj("id", "module", "rules", List.of(rule("TEST-01", "source"), rule("TEST-02", "source")));
        }
        @Override public Object reference(String path) {
            sourceReads++;
            return obj("sources", ledger);
        }
    }
    private static Map<String, Object> rule(String id, String source) {
        return obj("id", id, "version", "1.0.0", "applicability", obj("op", "const", "value", true),
                "evidence_refs", List.of(source));
    }
    private static Map<String, Object> policy() {
        var r = rule("POL-TEST-01", "policy:source");
        r.putAll(obj("label_ja", "fixture", "definition_ja", "fixture", "maturity", "provisional", "status", "active",
                "normative_level", "must", "expected_outcome", "fixture", "evidence_required", List.of("fixture"),
                "on_fail", "fixture", "verification_methods", List.of(obj("type", "test", "description_ja", "fixture")), "clause", "2.1"));
        return obj("schema_version", 2, "id", "policy", "version", "1.0.0", "label_ja", "fixture", "definition_ja", "fixture",
                "maturity", "provisional", "status", "proposed", "source_locator", "fixture",
                "sources", List.of(obj("id", "policy:source", "title", "policy fixture", "version", "1.0.0", "locator", "fixture", "type", "project_policy")),
                "evidence_refs", List.of("policy:source"), "rules", List.of(r));
    }
    private static RuleSelectionService selector(Repository r) {
        var conditions = new TrivalentRuleConditionEvaluator(new NumericVersionComparator());
        var validator = new ContextValidator(r);
        return new RuleSelectionService(r, validator, new ModulePlanner(r, validator, conditions), conditions,
                new ProjectPolicyService(r, conditions));
    }
    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        passed++;
    }
    private static void reject(Repository r, List<String> ids) throws IOException {
        try { selector(r).show(ids, null); }
        catch (IllegalArgumentException expected) { passed++; return; }
        throw new AssertionError("invalid lookup accepted");
    }
    public static void main(String[] args) throws IOException {
        var r = new Repository();
        var result = selector(r).show(List.of("TEST-02", "POL-TEST-01", "TEST-01"), policy());
        check(r.moduleReads == 1, "same module read once");
        check(r.sourceReads == 1, "source ledger read once");
        check(list(result.get("rules")).stream().map(JsonValues::map).map(m -> m.get("id")).toList()
                .equals(List.of("TEST-02", "POL-TEST-01", "TEST-01")), "request order preserved");
        check(list(result.get("sources")).size() == 1, "only cited baseline sources returned");
        check("source".equals(map(list(result.get("sources")).get(0)).get("id")), "baseline source identity");
        check(list(result.get("policy_sources")).size() == 1, "policy source separately returned");
        var policyDetail = map(list(result.get("rules")).get(1));
        check("project_policy".equals(policyDetail.get("normative_scope")) && "fixture".equals(policyDetail.get("source_locator")), "policy detail preserves explicit scope and locator");
        check("policy:source".equals(map(list(result.get("policy_sources")).get(0)).get("id")), "policy source identity");
        r = new Repository();
        result = selector(r).show(List.of("POL-TEST-01"), policy());
        check(r.moduleReads == 0 && r.sourceReads == 0, "policy-only lookup does not read baseline bodies or ledger");
        check(list(result.get("sources")).isEmpty(), "no unrelated baseline sources");
        reject(new Repository(), List.of("TEST-01", "TEST-01"));
        reject(new Repository(), List.of("TEST-99"));
        r = new Repository(); r.ledger = List.of(); reject(r, List.of("TEST-01"));
        r = new Repository(); r.ledger = List.of(obj("id", "source"), obj("id", "source")); reject(r, List.of("TEST-01"));
        System.out.println("RuleShowTest passed=" + passed);
    }
}
