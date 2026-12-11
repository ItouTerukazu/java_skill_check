package jp.automation.javaskill;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;
import static jp.automation.javaskill.ContractFields.*;

/** Finite structural and semantic checks for the current catalog contracts. */
final class CatalogContract {
    private static final Set<String> LAYERS = Set.of("core", "java", "capability", "adapter", "jdk", "experimental");
    private static final Set<String> SOURCE_TYPES = Set.of("international_standard", "standards_body_spec", "government_guidance",
            "industry_framework", "peer_reviewed_paper", "survey_review", "textbook", "de_facto_spec", "benchmark",
            "reference_impl", "official_documentation", "independent_implementation", "empirical_study");
    private static final Set<String> TECH_KINDS = Set.of("jdk", "framework", "library", "middleware", "build_tool", "testing_tool", "specification", "runtime");
    private static final Set<String> AXES = Set.of("authority", "verifiability", "impact", "consistency", "transparency", "novelty");
    private static final Map<String, String> POINTERS = Map.of("source_file", "evidence-sources.json", "technology_profiles_file", "technology-catalog.json",
            "source_reviews_file", "source-reviews.json", "rule_history_file", "rule-history.json", "rule_content_file", "rule-content-history.json");
    private CatalogContract() {}

    static void manifest(Map<String, Object> m) {
        keys(m, "schema_version", "id", "label_ja", "definition_ja", "maturity", "status", "version", "evidence_refs", "scope",
                "source_file", "technology_profiles_file", "source_reviews_file", "fact_catalog", "technology_catalog", "profiles", "modules",
                "core_crosswalk_file", "schema_files", "rule_history_file", "rule_content_file");
        header(m);
        text(m.get("scope"));
        for (var pointer : POINTERS.entrySet()) require(pointer.getValue().equals(m.get(pointer.getKey())), "invalid current index pointer: " + pointer.getKey());
        require(("cko-core-crosswalk-v" + m.get("version") + ".json").equals(m.get("core_crosswalk_file")), "crosswalk path/version mismatch");
        for (String fact : stringList(m.get("fact_catalog"), 1, 500, true)) matches(fact, "[a-z][a-z0-9_]*");
        for (String tech : stringList(m.get("technology_catalog"), 1, 100, true)) matches(tech, "[a-z][a-z0-9-]*");
        require(map(m.get("profiles")).containsKey("default"), "default profile missing");
        for (var p : map(m.get("profiles")).entrySet()) {
            matches(p.getKey(), "[a-z][a-z0-9-]*");
            for (String domain : stringList(p.getValue(), 0, 500, true)) matches(domain, "[A-Z][A-Z0-9]*");
        }
        array(m.get("modules"), 1, 100);
    }

    static void descriptor(Map<String, Object> d) {
        keys(d, "id", "label_ja", "definition_ja", "layer", "maturity", "status", "version", "evidence_refs", "activation", "path", "domains", "rule_ids");
        descriptive(d); choice(d.get("layer"), LAYERS);
        matches(d.get("id"), "cko-dm-java-[a-z0-9-]+");
        matches(d.get("path"), "modules/[a-z0-9-]+\\.json");
        var domains = stringList(d.get("domains"), 1, 500, true);
        for (String domain : domains) matches(domain, "[A-Z][A-Z0-9]*");
        for (String id : stringList(d.get("rule_ids"), 1, 5000, true)) {
            matches(id, "[A-Z][A-Z0-9]*-[0-9]{2,}");
            require(domains.contains(id.substring(0, id.indexOf('-'))), "rule/domain mismatch: " + id);
        }
    }

    static void module(Map<String, Object> m, Map<String, Object> d) {
        keys(m, "schema_version", "id", "label_ja", "definition_ja", "layer", "maturity", "status", "version", "evidence_refs", "rules");
        header(m); choice(m.get("layer"), LAYERS);
        for (String field : List.of("id", "layer", "label_ja", "definition_ja", "version")) {
            require(java.util.Objects.equals(m.get(field), d.get(field)), "module descriptor drift: " + field);
        }
        array(m.get("rules"), 1, 5000);
    }

    static void rule(Map<String, Object> r) {
        keys(r, "id", "domain", "label_ja", "definition_ja", "maturity", "status", "version", "evidence_refs",
                "normative_level", "normative_scope", "applicability", "expected_outcome", "evidence_required", "on_fail", "verification_methods", "effect");
        descriptive(r); matches(r.get("id"), "[A-Z][A-Z0-9]*-[0-9]{2,}");
        matches(r.get("domain"), "[A-Z][A-Z0-9]*"); choice(r.get("normative_level"), LEVEL);
        choice(r.get("normative_scope"), Set.of("selected_protocol", "language_contract", "engineering_guidance"));
        require(!Set.of("must", "must_not").contains(r.get("normative_level")) || !"engineering_guidance".equals(r.get("normative_scope")), "guidance cannot be mandatory");
        verification(r); stringList(r.get("evidence_required"), 1, 100, true);
        require("unmeasured".equals(r.get("effect")), "measured effectiveness requires independent metric evidence");
    }

    static void ledger(Map<String, Object> ledger, String collection) {
        keys(ledger, "schema_version", "id", "label_ja", "definition_ja", "maturity", "status", "version", "evidence_refs", collection);
        header(ledger);
        array(ledger.get(collection), 1, collection.equals("entries") ? 200 : 5000);
    }

    static void source(Map<String, Object> s) {
        keys(s, "id", "title", "url", "version", "scope", "checked_on", "evidence_type", "limits");
        matches(s.get("id"), "[a-z][a-z0-9-]*");
        for (String field : List.of("title", "version", "scope", "limits")) text(s.get(field));
        matches(s.get("url"), "https://[^/\\s]+(?:/[^\\s]*)?");
        String date = matches(s.get("checked_on"), "[0-9]{4}-[0-9]{2}-[0-9]{2}");
        try { require(LocalDate.parse(date).toString().equals(date), "invalid source date"); }
        catch (DateTimeParseException e) { throw invalid("invalid source date"); }
        choice(s.get("evidence_type"), SOURCE_TYPES);
    }

    static void technology(Map<String, Object> t, String version) {
        keys(t, "id", "label_ja", "definition_ja", "kind", "maturity", "evidence_refs", "status", "version", "module_refs", "activation_on", "excluded_on", "supported_versions", "reconsider_when");
        descriptive(t); choice(t.get("kind"), TECH_KINDS);
        require(version.equals(t.get("version")), "technology entry version drift");
        text(t.get("supported_versions")); text(t.get("reconsider_when"));
        stringList(t.get("module_refs"), 0, 150, true);
        require(new HashSet<>(stringList(t.get("activation_on"), 1, 4, true)).equals(Set.of("used", "candidate")), "invalid activation states");
        require(new HashSet<>(stringList(t.get("excluded_on"), 1, 4, true)).equals(Set.of("absent", "unknown")), "invalid excluded states");
    }

    static void reviews(Map<String, Object> r) {
        keys(r, "schema_version", "id", "label_ja", "definition_ja", "maturity", "status", "version", "evidence_refs", "weights", "methodology", "assessments");
        header(r); text(r.get("methodology")); array(r.get("assessments"), 1, 5000);
        var weights = map(r.get("weights"));
        require(weights.keySet().equals(AXES), "source review weight axes mismatch");
        for (Object weight : weights.values()) boundedDecimal(weight, BigDecimal.ONE);
    }

    static void assessment(Map<String, Object> a) {
        keys(a, "id", "label_ja", "definition_ja", "maturity", "evidence_refs", "status", "version", "source_id", "year", "scores", "weighted_score", "decision", "decision_reason", "reconsider_if", "assessment_level", "source_limitations");
        descriptive(a); String source = matches(a.get("source_id"), "[a-z][a-z0-9-]*");
        require(("review:" + source).equals(a.get("id")), "source review ID mismatch");
        require(stringList(a.get("evidence_refs"), 1, 500, true).contains(source), "review evidence mismatch");
        choice(a.get("decision"), Set.of("adopt", "experimental", "reject"));
        for (String field : List.of("decision_reason", "reconsider_if", "assessment_level", "source_limitations")) text(a.get(field));
        if (a.get("year") != null) { int year = number(a.get("year")); require(year >= 1900 && year <= 2100, "invalid review year"); }
        require(map(a.get("scores")).keySet().equals(AXES), "source review score axes mismatch");
        boundedDecimal(a.get("weighted_score"), BigDecimal.valueOf(5));
    }

    static BigDecimal boundedDecimal(Object raw, BigDecimal max) {
        require(raw instanceof Number, "expected numeric review value");
        BigDecimal value = new BigDecimal(raw.toString());
        require(value.signum() >= 0 && value.compareTo(max) <= 0, "review value outside range");
        return value;
    }

    private static void header(Map<String, Object> row) {
        require(number(row.get("schema_version")) == 2, "catalog requires schema v2");
        descriptive(row); matches(row.get("version"), "[0-9]+\\.[0-9]+\\.[0-9]+");
        stringList(row.get("evidence_refs"), 1, 500, true);
    }
}
