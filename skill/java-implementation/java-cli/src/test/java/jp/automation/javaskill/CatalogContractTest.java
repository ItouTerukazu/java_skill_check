package jp.automation.javaskill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static jp.automation.javaskill.JsonValues.*;

/** Mutations of a valid catalog must fail for the intended structural reason. */
final class CatalogContractTest {
    private int count;
    private final Path root;
    CatalogContractTest(Path root) { this.root = root; }
    private void rejects(String path, Consumer<Map<String, Object>> change, String expected) throws Exception {
        Path file = root.resolve(path);
        String original = Files.readString(file);
        var data = map(Json.parse(original)); change.accept(data);
        try {
            Files.writeString(file, Json.stringify(data));
            try {
                new OntologyValidator(new FileKnowledgeRepository(root, new LocalJsonInput()),
                        new TrivalentRuleConditionEvaluator(new NumericVersionComparator())).validate();
            } catch (IllegalArgumentException e) {
                if (!e.getMessage().contains(expected)) throw new AssertionError("expected " + expected + "; got " + e.getMessage(), e);
                count++; return;
            }
            throw new AssertionError("invalid catalog accepted: " + path);
        } finally { Files.writeString(file, original); }
    }
    private static Map<String, Object> first(Map<String, Object> m, String key) { return map(list(m.get(key)).get(0)); }
    int verify() throws Exception {
        rejects("ontology.json", m -> m.put("extra", true), "unexpected object keys");
        rejects("ontology.json", m -> m.remove("scope"), "unexpected object keys");
        rejects("ontology.json", m -> m.put("maturity", "invalid"), "invalid enum value");
        rejects("ontology.json", m -> m.put("source_file", "old.json"), "invalid current index pointer");
        rejects("ontology.json", m -> m.put("fact_catalog", List.of("bad fact")), "invalid identifier or format");
        rejects("ontology.json", m -> map(m.get("profiles")).put("bad profile", List.of()), "invalid identifier or format");
        rejects("ontology.json", m -> first(m, "modules").put("domains", List.of("ERROR")), "rule/domain mismatch");
        rejects("ontology.json", m -> first(m, "modules").put("layer", "invalid"), "invalid enum value");
        rejects("modules/common.json", m -> m.put("label_ja", "wrong"), "module descriptor drift");
        rejects("modules/common.json", m -> m.put("layer", "adapter"), "module descriptor drift");
        rejects("modules/common.json", m -> first(m, "rules").put("normative_level", "invalid"), "invalid enum value");
        rejects("modules/common.json", m -> first(m, "rules").put("normative_level", "must"), "guidance cannot be mandatory");
        rejects("modules/common.json", m -> first(m, "rules").put("verification_methods", List.of(obj("type", "test"))), "unexpected object keys");
        rejects("modules/common.json", m -> first(m, "rules").put("evidence_required", List.of("same", "same")), "duplicate contract reference");
        rejects("modules/common.json", m -> first(m, "rules").put("extra", true), "unexpected object keys");
        rejects("evidence-sources.json", m -> first(m, "sources").put("checked_on", "2026-02-30"), "invalid source date");
        rejects("evidence-sources.json", m -> first(m, "sources").put("evidence_type", "unreviewed"), "invalid enum value");
        rejects("evidence-sources.json", m -> first(m, "sources").put("url", "https:///missing-host"), "invalid identifier or format");
        rejects("evidence-sources.json", m -> m.put("evidence_refs", List.of("missing")), "unresolved source reference");
        rejects("technology-catalog.json", m -> first(m, "entries").put("version", "0.4.0"), "technology entry version drift");
        rejects("technology-catalog.json", m -> first(m, "entries").put("activation_on", List.of("used", "unknown")), "invalid activation states");
        rejects("technology-catalog.json", m -> first(m, "entries").put("kind", "invalid"), "invalid enum value");
        rejects("source-reviews.json", m -> map(m.get("weights")).put("authority", "0.25"), "expected numeric review value");
        rejects("source-reviews.json", m -> { map(m.get("weights")).put("authority", -1); map(m.get("weights")).put("impact", 1.45); }, "review value outside range");
        rejects("source-reviews.json", m -> map(m.get("weights")).remove("novelty"), "source review weight axes mismatch");
        rejects("source-reviews.json", m -> first(m, "assessments").put("id", "review:other"), "source review ID mismatch");
        rejects("source-reviews.json", m -> first(m, "assessments").put("evidence_refs", List.of("missing")), "review evidence mismatch");
        rejects("source-reviews.json", m -> first(m, "assessments").put("year", 1899), "invalid review year");
        rejects("source-reviews.json", m -> map(first(m, "assessments").get("scores")).put("extra", 5), "source review score axes mismatch");
        rejects("source-reviews.json", m -> first(m, "assessments").put("weighted_score", "4.0"), "expected numeric review value");
        rejects("source-reviews.json", m -> first(m, "assessments").put("decision", "invalid"), "invalid enum value");
        return count;
    }
}
