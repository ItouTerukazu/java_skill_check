package jp.automation.javaskill;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Checks the current manifest's schema and Core crosswalk references. */
public final class KnowledgeIndexValidator {
    private static final Map<String, String> SCHEMAS = Map.of(
            "manifest", "ontology.schema.json", "module", "module.schema.json",
            "context", "context.schema.json", "source_reviews", "source-reviews.schema.json",
            "technology_catalog", "technology-catalog.schema.json", "rule_history", "rule-history.schema.json",
            "rule_content", "rule-content-history.schema.json");
    private final KnowledgeRepository repository;

    public KnowledgeIndexValidator(KnowledgeRepository repository) {
        this.repository = java.util.Objects.requireNonNull(repository);
    }

    public int validate(Set<String> sourceIds) throws IOException {
        var manifest = repository.manifest();
        String version = str(manifest.get("version"));
        require(version.matches("[0-9]+\\.[0-9]+\\.[0-9]+"), "invalid ontology version");
        for (var pointer : Map.of("source_file", "evidence-sources.json",
                "technology_profiles_file", "technology-catalog.json", "source_reviews_file", "source-reviews.json",
                "rule_history_file", "rule-history.json", "rule_content_file", "rule-content-history.json").entrySet()) {
            require(pointer.getValue().equals(manifest.get(pointer.getKey())), "invalid current index pointer: " + pointer.getKey());
        }
        var schemas = map(manifest.get("schema_files"));
        require(schemas.equals(SCHEMAS), "schema index mismatch");
        for (String file : SCHEMAS.values()) {
            var schema = map(repository.reference(file));
            require("https://json-schema.org/draft/2020-12/schema".equals(schema.get("$schema")), "schema dialect mismatch: " + file);
            require(number(map(map(schema.get("properties")).get("schema_version")).get("const")) == 2,
                    "schema version mismatch: " + file);
        }
        String path = str(manifest.get("core_crosswalk_file"));
        require(path.equals("cko-core-crosswalk-v" + version + ".json"), "crosswalk path/version mismatch");
        var crosswalk = map(repository.reference(path));
        require(version.equals(map(crosswalk.get("meta")).get("version")), "crosswalk version mismatch");
        var modules = index(repository.descriptors(), "module");
        var domains = index(list(crosswalk.get("domain_modules")).stream().map(JsonValues::map).toList(), "crosswalk module");
        var categories = index(list(crosswalk.get("upper_categories")).stream().map(JsonValues::map).toList(), "upper category");
        require(!categories.isEmpty(), "empty Core category index");
        require(modules.keySet().equals(domains.keySet()), "crosswalk module coverage mismatch");
        for (var entry : domains.entrySet()) {
            var row = entry.getValue(); var descriptor = modules.get(entry.getKey());
            require(version.equals(row.get("version")), "crosswalk row version mismatch");
            require(descriptor.get("path").equals(row.get("module_path")) && descriptor.get("layer").equals(row.get("layer")), "crosswalk module location/layer mismatch");
            require(unique(descriptor.get("rule_ids")).equals(unique(row.get("rule_ids"))), "crosswalk rule IDs mismatch");
            require(unique(descriptor.get("domains")).equals(unique(row.get("coverage_domains"))), "crosswalk domain mismatch");
            require(sourceIds.containsAll(unique(row.get("evidence_refs"))), "unresolved crosswalk evidence");
            for (String category : unique(row.get("upper_category_refs"))) {
                require(categories.containsKey(category) && unique(categories.get(category).get("linked_module_refs")).contains(entry.getKey()), "crosswalk missing reverse category link");
            }
        }
        for (var entry : categories.entrySet()) {
            var row = entry.getValue();
            require(version.equals(row.get("version")), "Core category version mismatch");
            require(sourceIds.containsAll(unique(row.get("evidence_refs"))), "unresolved Core evidence");
            for (String module : unique(row.get("linked_module_refs"))) {
                require(domains.containsKey(module) && unique(domains.get(module).get("upper_category_refs")).contains(entry.getKey()), "crosswalk missing reverse module link");
            }
        }
        return categories.size();
    }

    private static Map<String, Map<String, Object>> index(List<Map<String, Object>> rows, String kind) {
        var result = new HashMap<String, Map<String, Object>>();
        for (var row : rows) require(result.putIfAbsent(str(row.get("id")), row) == null, "duplicate " + kind + " ID");
        return result;
    }

    private static Set<String> unique(Object raw) {
        List<String> values = strings(raw);
        var result = new HashSet<>(values);
        require(values.size() == result.size(), "duplicate crosswalk index reference");
        return result;
    }
}
