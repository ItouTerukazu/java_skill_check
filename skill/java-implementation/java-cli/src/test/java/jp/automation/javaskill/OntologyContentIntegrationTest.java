package jp.automation.javaskill;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Real historical rule vector through the production ontology validator. */
public final class OntologyContentIntegrationTest {
    private static int passed;
    private static final String VERSION = "0.5.0";
    private static final String REVISION = "7b7d7bfabbdf8dde23c482421ddc40af08c8f4bd";
    private static final String MODULE = "cko-dm-java-software-design";
    private static final String PATH = "modules/software-design.json";
    private static final String RULE = "ARCH-01";
    private static final String DIGEST = "d61440b16ec985f2b3f4cf37d5c645d909c720ade16ebcecb84ca1550c737c2d";
    private static final class Fixture implements KnowledgeRepository {
        final Map<String, Object> descriptor = obj("id", MODULE, "layer", "core", "activation", obj("op", "const", "value", true),
                "version", VERSION, "label_ja", "fixture", "definition_ja", "fixture", "maturity", "mature", "status", "proposed", "path", PATH, "domains", List.of("ARCH"), "rule_ids", List.of(RULE), "evidence_refs", List.of("review"));
        final Map<String, Object> rule = obj("id", RULE, "domain", "ARCH", "label_ja", "最小複雑性",
                "definition_ja", "既存設計と要求を比較し、必要な保証を満たす構成を選ぶ。", "maturity", "established",
                "evidence_refs", List.of("review"), "status", "active", "version", VERSION,
                "normative_level", "should", "normative_scope", "engineering_guidance", "applicability", obj("op", "const", "value", true),
                "expected_outcome", "既存設計と要求を比較し、必要な保証を満たす構成を選ぶ。",
                "evidence_required", List.of("変更理由、代替案と運用負担を記録。"),
                "on_fail", "影響を評価し、原因を修正するか、根拠付き例外を審査して再検証する。",
                "verification_methods", List.of(obj("type", "project_specific", "description_ja", "変更理由、代替案と運用負担を記録。")),
                "effect", "unmeasured");
        final Map<String, Object> body = obj("schema_version", 2, "id", MODULE, "version", VERSION, "label_ja", "fixture", "definition_ja", "fixture", "layer", "core", "maturity", "mature", "status", "proposed", "rules", List.of(rule), "evidence_refs", List.of("review"));
        final Map<String, Object> schemas = obj("manifest", "ontology.schema.json", "module", "module.schema.json",
                "context", "context.schema.json", "source_reviews", "source-reviews.schema.json", "technology_catalog", "technology-catalog.schema.json",
                "rule_history", "rule-history.schema.json", "rule_content", "rule-content-history.schema.json");
        final Map<String, Object> manifest = obj("schema_version", 2, "id", "fixture", "label_ja", "fixture", "definition_ja", "fixture", "maturity", "mature", "status", "proposed", "scope", "fixture", "modules", List.of(descriptor), "version", VERSION, "fact_catalog", List.of("fixture_fact"),
                "technology_catalog", List.of("fixture-tech"), "evidence_refs", List.of("review"), "profiles", obj("default", List.of("ARCH")),
                "source_file", "evidence-sources.json", "technology_profiles_file", "technology-catalog.json", "source_reviews_file", "source-reviews.json",
                "core_crosswalk_file", "cko-core-crosswalk-v0.5.0.json", "schema_files", schemas,
                "rule_history_file", "rule-history.json", "rule_content_file", "rule-content-history.json");
        final Map<String, Object> history = obj("schema_version", 2, "version", VERSION, "baseline",
                obj("version", VERSION, "source_revision", REVISION, "reason", "fixture", "rule_ids", List.of(RULE)), "transitions", List.of());
        final Map<String, Object> content = obj("schema_version", 2, "version", VERSION, "algorithm", "sha256-utf16-framed-v1", "baseline",
                obj("version", VERSION, "source_revision", REVISION, "reason", "fixture", "fingerprints", obj(RULE, DIGEST)), "transitions", List.of());
        int bodyReads;
        @Override public Map<String, Object> manifest() { return manifest; }
        @Override public List<Map<String, Object>> descriptors() { return List.of(descriptor); }
        @Override public Map<String, Object> module(String path) {
            if (!PATH.equals(path)) throw new AssertionError("unexpected module");
            bodyReads++;
            return body;
        }
        @Override public Object reference(String path) throws IOException {
            return switch (path) {
                case "evidence-sources.json" -> obj("schema_version", 2, "version", VERSION, "id", "sources", "label_ja", "fixture", "definition_ja", "fixture", "maturity", "mature", "status", "proposed", "evidence_refs", List.of("review"), "sources", List.of(obj("id", "review", "title", "fixture", "url", "https://example.invalid/spec", "version", "fixture", "scope", "fixture", "checked_on", "2026-12-10", "evidence_type", "official_documentation", "limits", "fixture")));
                case "technology-catalog.json" -> obj("schema_version", 2, "version", VERSION, "id", "tech", "label_ja", "fixture", "definition_ja", "fixture", "maturity", "mature", "status", "proposed", "evidence_refs", List.of("review"), "entries", List.of(obj("id", "fixture-tech", "label_ja", "fixture", "definition_ja", "fixture", "kind", "library", "maturity", "mature", "status", "active", "version", VERSION, "evidence_refs", List.of("review"), "module_refs", List.of(MODULE), "activation_on", List.of("used", "candidate"), "excluded_on", List.of("absent", "unknown"), "supported_versions", "fixture", "reconsider_when", "fixture")));
                case "source-reviews.json" -> obj("schema_version", 2, "version", VERSION, "id", "reviews", "label_ja", "fixture", "definition_ja", "fixture", "maturity", "provisional", "status", "proposed", "evidence_refs", List.of("review"), "methodology", "fixture", "weights", obj("authority", 1, "verifiability", 0, "impact", 0, "consistency", 0, "transparency", 0, "novelty", 0), "assessments", List.of(obj("id", "review:review", "label_ja", "fixture", "definition_ja", "fixture", "maturity", "provisional", "status", "proposed", "source_id", "review", "version", VERSION, "evidence_refs", List.of("review"), "year", null, "scores", obj("authority", 4, "verifiability", 4, "impact", 4, "consistency", 4, "transparency", 4, "novelty", 4), "weighted_score", 4, "decision", "adopt", "decision_reason", "fixture", "reconsider_if", "fixture", "assessment_level", "fixture", "source_limitations", "fixture")));
                case "cko-core-crosswalk-v0.5.0.json" -> obj("meta", obj("version", VERSION), "domain_modules", List.of(obj("id", MODULE, "version", VERSION, "module_path", PATH, "layer", "core", "rule_ids", List.of(RULE), "coverage_domains", List.of("ARCH"), "evidence_refs", List.of("review"), "upper_category_refs", List.of("fixture-core"))), "upper_categories", List.of(obj("id", "fixture-core", "version", VERSION, "evidence_refs", List.of("review"), "linked_module_refs", List.of(MODULE))));
                case "rule-history.json" -> history;
                case "rule-content-history.json" -> content;
                default -> {
                    if (!schemas.containsValue(path)) throw new IOException("unexpected reference: " + path);
                    yield obj("$schema", "https://json-schema.org/draft/2020-12/schema", "properties", obj("schema_version", obj("const", 2)));
                }
            };
        }
    }
    private static Map<String, Object> validate(Fixture fixture) throws IOException {
        return new OntologyValidator(fixture, new TrivalentRuleConditionEvaluator(new NumericVersionComparator())).validate();
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        passed++;
    }
    private static void reject(java.util.function.Consumer<Fixture> mutation, String expected) throws IOException {
        var f = new Fixture(); mutation.accept(f);
        try { validate(f); }
        catch (IllegalArgumentException e) {
            check(e.getMessage().contains(expected), "unexpected error: " + e.getMessage()); return;
        }
        throw new AssertionError("mutated ontology accepted");
    }
    public static void main(String[] args) throws IOException {
        var fixture = new Fixture();
        check(DIGEST.equals(RuleContentHistory.fingerprint(fixture.descriptor, fixture.rule)), "fixed actual ARCH-01 fingerprint");
        var report = validate(fixture);
        check("valid".equals(report.get("status")), "integrated valid report");
        check(number(map(report.get("rule_content_history")).get("live_fingerprints")) == 1, "integrated content history output");
        check(fixture.bodyReads == 1, "body fingerprint does not reread module");
        reject(f -> f.rule.put("label_ja", "変更"), "unrecorded rule body change");
        reject(f -> f.descriptor.put("activation", obj("op", "const", "value", false)), "unrecorded rule body change");
        reject(f -> f.rule.put("version", "0.4.0"), "rule version drift");
        reject(f -> f.manifest.put("rule_content_file", "old.json"), "invalid current index pointer");
        System.out.println("OntologyContentIntegrationTest passed=" + passed);
    }
}
