package jp.automation.javaskill;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

public final class KnowledgeIndexValidatorTest {
    private static int count;
    private static final class Fixture implements KnowledgeRepository {
        final Map<String, Object> descriptor = obj("id", "m", "path", "modules/m.json", "layer", "core", "rule_ids", List.of("R1"), "domains", List.of("R"));
        final Map<String, Object> module = obj("id", "m", "module_path", "modules/m.json", "layer", "core", "version", "0.5.0", "rule_ids", List.of("R1"), "coverage_domains", List.of("R"), "upper_category_refs", List.of("c"), "evidence_refs", List.of("s"));
        final Map<String, Object> category = obj("id", "c", "version", "0.5.0", "linked_module_refs", List.of("m"), "evidence_refs", List.of("s"));
        final Map<String, Object> crosswalk = obj("meta", obj("version", "0.5.0"), "domain_modules", List.of(module), "upper_categories", List.of(category));
        final Map<String, Object> manifest = obj("version", "0.5.0", "core_crosswalk_file", "cko-core-crosswalk-v0.5.0.json", "source_file", "evidence-sources.json", "technology_profiles_file", "technology-catalog.json", "source_reviews_file", "source-reviews.json", "schema_files", obj("manifest", "ontology.schema.json", "module", "module.schema.json", "context", "context.schema.json", "source_reviews", "source-reviews.schema.json", "technology_catalog", "technology-catalog.schema.json", "rule_history", "rule-history.schema.json", "rule_content", "rule-content-history.schema.json"), "rule_history_file", "rule-history.json", "rule_content_file", "rule-content-history.json");
        int schemaVersion = 2;
        @Override public Map<String, Object> manifest() { return manifest; }
        @Override public List<Map<String, Object>> descriptors() { return List.of(descriptor); }
        @Override public Map<String, Object> module(String path) { throw new AssertionError("index validation must not load module body"); }
        @Override public Object reference(String path) throws IOException {
            if (path.equals("cko-core-crosswalk-v0.5.0.json")) return crosswalk;
            if (path.endsWith(".schema.json")) return obj("$schema", "https://json-schema.org/draft/2020-12/schema", "properties", obj("schema_version", obj("const", schemaVersion)));
            throw new IOException("unexpected reference: " + path);
        }
    }
    private static void rejects(java.util.function.Consumer<Fixture> change) throws IOException {
        var fixture = new Fixture(); change.accept(fixture);
        try { new KnowledgeIndexValidator(fixture).validate(Set.of("s")); }
        catch (IllegalArgumentException expected) { count++; return; }
        throw new AssertionError("invalid current knowledge index accepted");
    }
    public static void main(String[] args) throws IOException {
        if (new KnowledgeIndexValidator(new Fixture()).validate(Set.of("s")) != 1) throw new AssertionError("category count");
        count++;
        rejects(f -> f.manifest.put("core_crosswalk_file", "cko-core-crosswalk-v0.4.0.json"));
        rejects(f -> f.manifest.put("source_file", "old-sources.json"));
        rejects(f -> f.manifest.put("rule_history_file", "old-history.json"));
        rejects(f -> f.manifest.put("rule_content_file", "old-body-history.json"));
        rejects(f -> f.manifest.put("schema_files", obj()));
        rejects(f -> f.schemaVersion = 1);
        rejects(f -> map(f.crosswalk.get("meta")).put("version", "0.4.0"));
        rejects(f -> f.crosswalk.put("domain_modules", List.of()));
        rejects(f -> f.crosswalk.put("domain_modules", List.of(f.module, f.module)));
        rejects(f -> f.module.put("rule_ids", List.of("R2")));
        rejects(f -> f.module.put("module_path", "modules/old.json"));
        rejects(f -> f.category.put("linked_module_refs", List.of()));
        rejects(f -> f.module.put("upper_category_refs", List.of()));
        rejects(f -> f.module.put("evidence_refs", List.of("missing")));
        rejects(f -> f.module.put("coverage_domains", List.of("R", "R")));
        System.out.println("KnowledgeIndexValidatorTest passed=" + count);
    }
}
