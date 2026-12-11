package jp.automation.javaskill;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Executable, dependency-free tests for SOLID ports and domain-level invariants. */
public final class SolidArchitectureTest {
    private static int passed;

    private SolidArchitectureTest() {}

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        passed++;
    }

    private static Map<String, Object> predicate(String op, String property, Object value) {
        return obj("op", op, property, value);
    }

    private static Map<String, Object> rule(String id, Object applicability) {
        return obj("id", id, "domain", id.split("-")[0],
                "label_ja", id, "maturity", "mature", "normative_level", "should",
                "applicability", applicability, "evidence_refs", List.of("fixture:source"));
    }

    private static Map<String, Object> module(String name, String layer, Object activation,
            String id) {
        return obj("id", "cko-dm-java-" + name, "layer", layer,
                "activation", activation, "path", "modules/" + name + ".json",
                "rule_ids", List.of(id));
    }

    private static final class InMemoryKnowledge implements KnowledgeRepository {
        private final Map<String, Object> manifest;
        private final Map<String, Map<String, Object>> content = new LinkedHashMap<>();
        private int moduleLoads;

        private InMemoryKnowledge() {
            var common = SolidArchitectureTest.module("core", "core", obj("op", "const", "value", true), "VERIFY-01");
            var spring = SolidArchitectureTest.module("spring", "adapter", predicate("technology", "id", "spring-framework"), "TX-01");
            var experimental = SolidArchitectureTest.module("preview", "experimental", predicate("fact", "name", "preview_api"), "RUNTIME-01");
            manifest = obj("version", "0.5.0",
                    "fact_catalog", List.of("preview_api", "http_api"),
                    "technology_catalog", List.of("spring-framework", "jdk-runtime"),
                    "profiles", obj("default", List.of("VERIFY")),
                    "modules", List.of(common, spring, experimental));
            content.put("modules/core.json", obj("id", common.get("id"),
                    "rules", List.of(rule("VERIFY-01", obj("op", "const", "value", true)))));
            content.put("modules/spring.json", obj("id", spring.get("id"),
                    "rules", List.of(rule("TX-01", predicate("technology", "id", "spring-framework")))));
            content.put("modules/preview.json", obj("id", experimental.get("id"),
                    "rules", List.of(rule("RUNTIME-01", predicate("fact", "name", "preview_api")))));
        }

        @Override public Map<String, Object> manifest() { return manifest; }
        @Override public List<Map<String, Object>> descriptors() {
            List<Map<String, Object>> modules = new ArrayList<>();
            for (Object raw : list(manifest.get("modules"))) modules.add(map(raw));
            return modules;
        }
        @Override public Map<String, Object> module(String name) {
            moduleLoads++;
            if (!content.containsKey(name)) throw invalid("no fixture module: " + name);
            return content.get(name);
        }
        @Override public Object reference(String name) {
            return obj("sources", List.of(obj("id", "fixture:source")));
        }
    }

    private static Map<String, Object> context(Map<String, Object> technologies, Map<String, Object> facts) {
        return obj("schema_version", 2, "language", "java",
                "facts", facts, "technologies", technologies, "profiles", List.of("default"));
    }

    private static RuleConditionEvaluator conditions() {
        return new TrivalentRuleConditionEvaluator(new NumericVersionComparator());
    }

    private static void verifyOpenClosedAndLiskov() throws Exception {
        InMemoryKnowledge fakeRepository = new InMemoryKnowledge();
        ContextValidator validation = new ContextValidator(fakeRepository);
        ModulePlanner planner = new ModulePlanner(fakeRepository, validation, conditions());
        ProjectPolicyService policies = new ProjectPolicyService(fakeRepository, conditions());
        RuleSelectionService selector = new RuleSelectionService(fakeRepository, validation,
                planner, conditions(), policies);
        Map<String, Object> candidate = context(
                obj("spring-framework", obj("status", "candidate", "version", "7.0")), obj());
        Map<String, Object> plan = planner.plan(candidate, false);
        check(fakeRepository.moduleLoads == 0, "module planning must never read module bodies");
        check(list(plan.get("modules")).size() == 3, "fake store can substitute filesystem store");
        Map<String, Object> selected = selector.select(candidate, null, false, false);
        check(fakeRepository.moduleLoads == 2, "selector must load core and candidate only");
        check(list(selected.get("candidate_rule_ids")).contains("TX-01"),
                "candidate must be evaluated, not automatically adopted");
        Map<String, Object> candidateRow = list(selected.get("rows")).stream().map(JsonValues::map)
                .filter(row -> "TX-01".equals(row.get("id"))).findFirst().orElseThrow();
        check("not_applicable".equals(candidateRow.get("implementation_applicability"))
                && "applicable".equals(candidateRow.get("evaluation_applicability")),
                "candidate module and rule are evaluated independently");
        check(list(selected.get("decision_gates")).isEmpty(),
                "disabled experimental knowledge does not require confirmation");
        check(list(selected.get("rows")).stream().map(JsonValues::map)
                .allMatch(row -> "not_run".equals(row.get("validation_status"))),
                "selection cannot invent test results");
        check(list(selected.get("rows")).stream().map(JsonValues::map)
                .anyMatch(row -> "implementation".equals(row.get("purpose"))),
                "core rules still guide current implementation");
        Map<String, Object> unknown = planner.plan(context(obj(), obj()), false);
        check(!list(unknown.get("unresolved")).isEmpty(), "missing technology remains unknown");
        check(!list(selector.select(context(obj(), obj()), null, false, false).get("decision_gates")).isEmpty(),
                "unresolved module conditions are visible as scoped decision gates");

        Map<String, Object> withPreview = context(obj(), obj("preview_api", true));
        Map<String, Object> previewPlan = planner.plan(withPreview, false);
        check(list(previewPlan.get("modules")).stream().map(JsonValues::map)
                .anyMatch(row -> "experimental".equals(row.get("status"))),
                "experimental opt-in is mandatory");
        check(list(planner.plan(withPreview, true).get("modules")).stream().map(JsonValues::map)
                .anyMatch(row -> "applicable".equals(row.get("status"))
                        && String.valueOf(row.get("id")).endsWith("preview")),
                "explicit experimental flag enables experimental knowledge");

        // A new comparison strategy can be injected without changing the
        // rule evaluator, repository, module planner, or CLI code.
        RuleConditionEvaluator injected = new TrivalentRuleConditionEvaluator((a, b) -> OptionalInt.of(0));
        Map<String, Object> version = obj("op", "version_at_least",
                "id", "jdk-runtime", "version", "27");
        Map<String, Object> jdk17 = context(obj("jdk-runtime", obj("status", "used", "version", "17")), obj());
        check(injected.evaluate(version, jdk17) == Truth.TRUE,
                "version comparison strategy can be substituted through an interface");
        check(conditions().evaluate(version, jdk17) == Truth.FALSE,
                "real comparator recognizes Java 17 < 27");
        check(conditions().evaluate(version, context(
                obj("jdk-runtime", obj("status", "used", "version", "27-ea")), obj())) == Truth.UNKNOWN,
                "early-access versions are not treated as stable");
    }

    private static void verifyEvidenceAndDiscoveryPorts() throws Exception {
        InMemoryKnowledge fakeRepository = new InMemoryKnowledge();
        EvidenceFileIntegrity fakeDigest = (root, file, expected, budget) -> "verified";
        EvidenceVerificationService verifier = new EvidenceVerificationService(fakeRepository, fakeDigest);
        Map<String, Object> report = obj("schema_version", 2, "ontology_version", "0.5.0",
                "claimed_revision", "unverified", "checks", List.of(obj("id", "VERIFY-01",
                "claimed_result", "pass", "evidence", List.of(obj("path", "offline/log.txt",
                        "sha256", "a".repeat(64))))));
        EvidenceVerificationService.Result response = verifier.verify(report, Path.of("/not-real"));
        check(response.exitCode() == 0, "digest strategy is injectable");
        check("not_run".equals(map(list(response.report().get("rows")).get(0))
                .get("semantic_verification")), "integrity does not prove semantics");

        ProjectSourceCatalog synthetic = root -> List.of(new ProjectSource("pom.xml", List.of(
                "<groupId>org.springframework</groupId>",
                "<maven.compiler.release>17</maven.compiler.release>")));
        RuntimeEnvironment runtime = () -> obj("vendor", "Fake JDK");
        ContextDiscoveryService discovery = new ContextDiscoveryService(fakeRepository,
                synthetic, new DefaultTechnologySignalCatalog(), runtime);
        Map<String, Object> observed = discovery.detect(Path.of(".") );
        check(Boolean.FALSE.equals(observed.get("executed_build")),
                "source catalog never runs a build");
        check(Boolean.FALSE.equals(observed.get("performed_network_requests")),
                "context detector performs no network calls");
        Map<String, Object> technologies = map(map(observed.get("context")).get("technologies"));
        check("unknown".equals(map(technologies.get("spring-framework")).get("status")),
                "unconfirmed dependency cannot force used status");
    }

    private static void verifyJsonAndGateSemantics() {
        check(Json.parse("{\"pair\":\"\\uD83D\\uDE00\"}") instanceof Map,
                "supplementary Unicode pair parses correctly");
        String text = Json.stringify(obj("pair", "😀"));
        check("😀".equals(map(Json.parse(text)).get("pair")),
                "JSON Unicode round-trip");
        reject(() -> Json.parse("{\"x\":1,\"x\":2}"), "duplicate key");
        reject(() -> Json.parse("\"\\uD83D\""), "unpaired high surrogate");
        reject(() -> Json.parse("[01]"), "leading zero");
        reject(() -> Json.stringify("\ud800"), "unpaired surrogate on serialization");
        reject(() -> CliOptions.parse(List.of("--context", "one", "--context", "two"),
                Set.of("--context"), Set.of()), "duplicate CLI options");
    }

    private static void reject(Runnable action, String description) {
        try {
            action.run();
            throw new AssertionError("input unexpectedly accepted: " + description);
        } catch (IllegalArgumentException expected) {
            passed++;
        }
    }

    public static void main(String[] args) throws Exception {
        verifyOpenClosedAndLiskov();
        verifyEvidenceAndDiscoveryPorts();
        verifyJsonAndGateSemantics();
        System.out.println(Json.stringify(obj("result", "passed", "assertions", passed,
                "language_release", 17, "runtime", RuntimeEnvironment.system().describe())));
    }
}
