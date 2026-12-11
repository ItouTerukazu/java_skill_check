package jp.automation.javaskill;

import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Independent fixture for policy scope, candidate separation and approval claims. */
public final class PolicyConflictTest {
    private static int passed;
    private PolicyConflictTest() {}
    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        passed++;
    }
    private static Map<String, Object> fact(String name) { return obj("op", "fact", "name", name); }
    private static Map<String, Object> always() { return obj("op", "const", "value", true); }
    private static Map<String, Object> tech(String id) { return obj("op", "technology", "id", id); }
    private static Map<String, Object> rule(String id, Object predicate) {
        return obj("id", id, "domain", "TEST", "label_ja", id, "maturity", "mature",
                "normative_level", "must", "applicability", predicate, "evidence_refs", List.of("fixture"));
    }
    private static Map<String, Object> descriptor(String id, Object activation, String rule) {
        return obj("id", id, "path", id, "layer", "adapter", "activation", activation, "rule_ids", List.of(rule));
    }
    private static final class Repository implements KnowledgeRepository {
        int reads;
        @Override public Map<String, Object> manifest() {
            return obj("version", "0.5.0", "fact_catalog", List.of("feature"), "technology_catalog", List.of("kafka"),
                    "profiles", obj("default", List.of()));
        }
        @Override public List<Map<String, Object>> descriptors() {
            return List.of(descriptor("core", always(), "TEST-01"), descriptor("kafka", tech("kafka"), "TEST-02"));
        }
        @Override public Map<String, Object> module(String path) {
            reads++;
            return obj("id", path, "rules", List.of(path.equals("core") ? rule("TEST-01", fact("feature")) : rule("TEST-02", always())));
        }
        @Override public Object reference(String path) { throw new AssertionError("unexpected reference read"); }
    }
    private static Map<String, Object> context(Boolean feature, String kafka, String scope) {
        var c = obj("schema_version", 2, "language", "java", "facts", obj("feature", feature),
                "technologies", obj("kafka", obj("status", kafka)));
        if (scope != null) c.put("decision_scope", scope);
        return c;
    }
    private static Map<String, Object> approval(String baseline, String scenario) {
        return obj("id", "APP-1", "policy_id", "project", "policy_version", "1.0.0", "ontology_version", "0.5.0",
                "policy_rule", "POL-TEST-01", "baseline_rule", baseline, "scenario", scenario,
                "decision_scope", "repo@revision:task", "status", "approved", "reason", "fixture",
                "recorded_by", "test reviewer", "recorded_on", "2026-12-10", "authorization_ref", "fixture-review",
                "evidence_refs", List.of("policy:source"));
    }
    private static Map<String, Object> policy(String baseline, Map<String, Object> approval) {
        var r = rule("POL-TEST-01", always());
        r.remove("domain");
        r.put("version", "1.0.0"); r.put("evidence_refs", List.of("policy:source"));
        r.put("definition_ja", "fixture"); r.put("status", "active");
        r.put("expected_outcome", "fixture"); r.put("evidence_required", List.of("fixture"));
        r.put("on_fail", "fixture"); r.put("verification_methods", List.of(obj("type", "test", "description_ja", "fixture")));
        r.put("clause", "2.1");
        r.put("conflicts_with", List.of(baseline));
        var p = obj("schema_version", 2, "id", "project", "version", "1.0.0", "source_locator", "fixture", "label_ja", "fixture", "definition_ja", "fixture", "maturity", "provisional", "status", "proposed",
                "sources", List.of(obj("id", "policy:source", "title", "fixture", "version", "1.0.0", "locator", "fixture", "type", "project_policy")),
                "evidence_refs", List.of("policy:source"), "rules", List.of(r));
        if (approval != null) p.put("exception_approvals", List.of(approval));
        return p;
    }
    private static Map<String, Object> report(Repository repo, Map<String, Object> c, Map<String, Object> p) throws Exception {
        var conditions = new TrivalentRuleConditionEvaluator(new NumericVersionComparator());
        var validator = new ContextValidator(repo);
        return new RuleSelectionService(repo, validator, new ModulePlanner(repo, validator, conditions), conditions,
                new ProjectPolicyService(repo, conditions)).select(c, p, false, false);
    }
    private static Map<String, Object> conflict(Map<String, Object> result) {
        return map(list(result.get("unresolved_policy_conflicts")).get(0));
    }
    private static void reject(Map<String, Object> p) throws Exception {
        try { report(new Repository(), context(true, "absent", "repo@revision:task"), p); }
        catch (IllegalArgumentException expected) { passed++; return; }
        throw new AssertionError("invalid approval accepted");
    }
    private static void verifyProfileOrder() throws Exception {
        var base = new Repository();
        KnowledgeRepository profileRepo = new KnowledgeRepository() {
            @Override public Map<String, Object> manifest() {
                var m = base.manifest(); map(m.get("profiles")).put("events", List.of("EVENT")); return m;
            }
            @Override public List<Map<String, Object>> descriptors() { return base.descriptors(); }
            @Override public Map<String, Object> module(String path) {
                var m = base.module(path);
                if (path.equals("kafka")) map(list(m.get("rules")).get(0)).put("domain", "EVENT");
                return m;
            }
            @Override public Object reference(String path) { return base.reference(path); }
        };
        var conditions = new TrivalentRuleConditionEvaluator(new NumericVersionComparator());
        var validator = new ContextValidator(profileRepo);
        var selector = new RuleSelectionService(profileRepo, validator, new ModulePlanner(profileRepo, validator, conditions), conditions,
                new ProjectPolicyService(profileRepo, conditions));
        var c = context(true, "used", null);
        var ordinary = selector.select(c, null, false, false);
        c.put("profiles", List.of("events"));
        var ordered = selector.select(c, null, false, false);
        check("TEST-01".equals(map(list(ordinary.get("rows")).get(0)).get("id")), "default order");
        check("TEST-02".equals(map(list(ordered.get("rows")).get(0)).get("id")), "profile prioritizes requested domain");
        check(ordinary.get("loaded_modules").equals(ordered.get("loaded_modules")) && ordinary.get("counts").equals(ordered.get("counts")), "profile cannot change applicability");
    }
    public static void main(String[] args) throws Exception {
        var repo = new Repository();
        var result = report(repo, context(false, "absent", null), policy("TEST-01", null));
        check(Boolean.FALSE.equals(result.get("blocks_adoption")), "false baseline not a conflict");
        check("not_applicable".equals(conflict(result).get("status")), "inactive conflict reported explicitly");
        check(repo.reads == 1, "inactive module not loaded");
        repo = new Repository();
        result = report(repo, context(true, "unknown", null), policy("TEST-02", null));
        check(repo.reads == 1, "unknown module not loaded");
        check("unknown".equals(conflict(result).get("implementation_applicability")), "unknown baseline preserved");
        check("confirm_applicability".equals(map(conflict(result).get("implementation")).get("status")), "unknown gate");
        result = report(new Repository(), context(true, "candidate", null), policy("TEST-02", null));
        check(Boolean.FALSE.equals(result.get("blocks_current_implementation")), "candidate conflict does not block current");
        check(Boolean.TRUE.equals(result.get("blocks_candidate_evaluation")), "candidate scenario blocked");
        var a = approval("TEST-01", "implementation");
        result = report(new Repository(), context(true, "absent", "repo@revision:task"), policy("TEST-01", a));
        var current = map(conflict(result).get("implementation"));
        check("approval_recorded_unverified".equals(current.get("status")), "exact approval record recognized");
        check("not_run".equals(current.get("approval_verification")), "no authority inferred");
        check(Boolean.TRUE.equals(result.get("blocks_adoption")), "approval claim never clears gate");
        check(map(conflict(result).get("evaluation")).get("approval_record") == null, "approval restricted to one scenario");
        result = report(new Repository(), context(true, "absent", "repo@different:task"), policy("TEST-01", a));
        check(map(conflict(result).get("implementation")).get("approval_record") == null, "different scope does not match");
        result = report(new Repository(), context(true, "absent", null), policy("TEST-01", a));
        check(map(conflict(result).get("implementation")).get("approval_record") == null, "missing scope does not match");
        a.put("ontology_version", "0.4.0");
        result = report(new Repository(), context(true, "absent", "repo@revision:task"), policy("TEST-01", a));
        check(map(conflict(result).get("implementation")).get("approval_record") == null, "old ontology approval not reused");
        a = approval("TEST-01", "implementation"); a.put("policy_version", "0.9.0");
        result = report(new Repository(), context(true, "absent", "repo@revision:task"), policy("TEST-01", a));
        check(map(conflict(result).get("implementation")).get("approval_record") == null, "old policy approval not reused");
        a = approval("TEST-01", "implementation"); a.put("status", "revoked");
        result = report(new Repository(), context(true, "absent", "repo@revision:task"), policy("TEST-01", a));
        check(Boolean.TRUE.equals(result.get("blocks_adoption")), "revoked record never clears gate");
        a = approval("TEST-01", "implementation"); a.put("recorded_on", "2026-02-30"); reject(policy("TEST-01", a));
        a = approval("TEST-01", "implementation"); a.put("policy_id", "other"); reject(policy("TEST-01", a));
        a = approval("TEST-01", "implementation"); a.put("evidence_refs", List.of("policy:missing")); reject(policy("TEST-01", a));
        reject(policy("TEST-02", approval("TEST-01", "implementation")));
        a = approval("TEST-01", "implementation"); a.put("authorization_ref", ""); reject(policy("TEST-01", a));
        a = approval("TEST-01", "implementation"); var duplicate = policy("TEST-01", a);
        var a2 = approval("TEST-01", "implementation"); a2.put("id", "APP-2");
        duplicate.put("exception_approvals", List.of(a, a2)); reject(duplicate);
        var strict = policy("TEST-01", null);
        strict.put("extra", true); reject(strict);
        strict = policy("TEST-01", null); strict.remove("label_ja"); reject(strict);
        strict = policy("TEST-01", null); strict.put("status", "invalid"); reject(strict);
        strict = policy("TEST-01", null); strict.put("source_locator", " "); reject(strict);
        strict = policy("TEST-01", null); map(list(strict.get("sources")).get(0)).remove("type"); reject(strict);
        strict = policy("TEST-01", null); map(list(strict.get("sources")).get(0)).put("id", "policy:invalid!"); reject(strict);
        strict = policy("TEST-01", null); map(list(strict.get("rules")).get(0)).put("normative_level", "invalid"); reject(strict);
        strict = policy("TEST-01", null); map(list(strict.get("rules")).get(0)).remove("clause"); reject(strict);
        strict = policy("TEST-01", null); map(list(strict.get("rules")).get(0)).put("domain", "TEST"); reject(strict);
        strict = policy("TEST-01", null); map(list(strict.get("rules")).get(0)).put("conflicts_with", null); reject(strict);
        strict = policy("TEST-01", null); map(list(strict.get("rules")).get(0)).put("verification_methods", List.of(obj("type", "test"))); reject(strict);
        strict = policy("TEST-01", null); map(list(strict.get("rules")).get(0)).put("evidence_required", List.of()); reject(strict);
        var currentPolicy = report(new Repository(), context(true, "absent", null), policy("TEST-01", null));
        var policyRow = list(currentPolicy.get("rows")).stream().map(JsonValues::map)
                .filter(row -> "POL-TEST-01".equals(row.get("id"))).findFirst().orElseThrow();
        check(map(policyRow.get("policy_source")).equals(obj("locator", "fixture", "clause", "2.1")), "policy selection retains clause and source");
        verifyProfileOrder();
        System.out.println("PolicyConflictTest passed=" + passed);
    }
}
