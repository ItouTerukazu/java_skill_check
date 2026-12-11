package jp.automation.javaskill;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/**
 * Validates the versioned ontology's referential integrity and schema-v2
 * structure. This is not a Java product test or a general JSON Schema engine.
 */
public final class OntologyValidator {
    private final KnowledgeRepository repository;
    private final RuleConditionEvaluator conditions;

    private record ModuleCounts(int modules, int rules, Set<String> domains,
                                Set<String> moduleIds, Map<String, String> fingerprints) {}

    public OntologyValidator(KnowledgeRepository repository, RuleConditionEvaluator conditions) {
        this.repository = java.util.Objects.requireNonNull(repository);
        this.conditions = java.util.Objects.requireNonNull(conditions);
    }

    public Map<String, Object> validate() throws IOException {
        Map<String, Object> manifest = repository.manifest();
        CatalogContract.manifest(manifest);
        require(list(manifest.get("modules")).equals(repository.descriptors()), "manifest descriptor mismatch");
        String version = str(manifest.get("version"));
        Set<String> facts = catalog(manifest.get("fact_catalog"), "fact");
        Set<String> technologies = catalog(manifest.get("technology_catalog"), "technology");
        Set<String> sources = validateSources(version);
        references(manifest.get("evidence_refs"), sources, "manifest");

        ModuleCounts moduleCounts = validateModules(version, facts, technologies, sources);
        validateProfiles(manifest, moduleCounts.domains());
        int technologyCount = validateTechnologyCatalog(version, technologies, sources,
                moduleCounts.moduleIds());
        int sourceReviewCount = validateSourceReviews(version, sources);
        int coreCategoryCount = new KnowledgeIndexValidator(repository).validate(sources);
        Map<String, Object> ruleHistory = new RuleHistoryValidator(repository).validate();
        Map<String, Object> ruleContent = new RuleContentHistory(repository).validate(moduleCounts.fingerprints());
        return obj("status", "valid", "ontology_version", version,
                "module_count", moduleCounts.modules(), "rule_count", moduleCounts.rules(),
                "source_count", sources.size(), "technology_count", technologyCount,
                "source_reviews", sourceReviewCount, "core_category_count", coreCategoryCount,
                "rule_history", ruleHistory, "rule_content_history", ruleContent,
                "validation_scope", "referential and structural only; does not execute Java product tests");
    }

    private static Set<String> catalog(Object input, String type) {
        List<String> identifiers = strings(input);
        require(!identifiers.isEmpty(), "empty " + type + " catalog");
        Set<String> known = new LinkedHashSet<>(identifiers);
        require(identifiers.size() == known.size(), "duplicate " + type + " identifier");
        return known;
    }

    private Set<String> validateSources(String ontologyVersion) throws IOException {
        Map<String, Object> ledger = map(repository.reference(str(repository.manifest().get("source_file"))));
        CatalogContract.ledger(ledger, "sources");
        require(ontologyVersion.equals(str(ledger.get("version"))), "evidence ledger version drift");
        Set<String> ids = new LinkedHashSet<>();
        for (Object raw : list(ledger.get("sources"))) {
            Map<String, Object> source = map(raw);
            CatalogContract.source(source);
            String id = str(source.get("id"));
            require(ids.add(id), "duplicate source: " + id);
            for (String field : List.of("title", "url", "version", "scope", "limits")) {
                str(source.get(field));
            }
            require(str(source.get("url")).startsWith("https://"), "source URL must be https");
        }
        require(!ids.isEmpty(), "source ledger empty");
        references(ledger.get("evidence_refs"), ids, "source ledger");
        return ids;
    }

    private ModuleCounts validateModules(String version, Set<String> facts,
            Set<String> technologies, Set<String> sources) throws IOException {
        Set<String> moduleIds = new LinkedHashSet<>();
        Set<String> files = new LinkedHashSet<>();
        Set<String> ruleIds = new LinkedHashSet<>();
        Map<String, String> fingerprints = new LinkedHashMap<>();
        Set<String> domains = new LinkedHashSet<>();
        for (Map<String, Object> descriptor : repository.descriptors()) {
            CatalogContract.descriptor(descriptor);
            String id = str(descriptor.get("id"));
            String path = str(descriptor.get("path"));
            require(id.startsWith("cko-dm-java-") && moduleIds.add(id),
                    "duplicate or invalid module id: " + id);
            require(files.add(path), "duplicate module file: " + path);
            require(version.equals(str(descriptor.get("version"))), "module version drift");
            references(descriptor.get("evidence_refs"), sources, "module descriptor " + id);
            conditions.validate(map(descriptor.get("activation")), facts, technologies);

            Map<String, Object> module = repository.module(path);
            CatalogContract.module(module, descriptor);
            require(id.equals(str(module.get("id"))), "module identity differs from manifest");
            require(version.equals(str(module.get("version"))), "module content version drift");
            references(module.get("evidence_refs"), sources, "module " + id);

            List<String> declaredIds = strings(descriptor.get("rule_ids"));
            require(!declaredIds.isEmpty(), "module has no rules: " + id);
            List<String> actualIds = new ArrayList<>();
            for (Object raw : list(module.get("rules"))) {
                Map<String, Object> rule = map(raw);
                CatalogContract.rule(rule);
                String ruleId = str(rule.get("id"));
                actualIds.add(ruleId);
                require(ruleIds.add(ruleId), "duplicate rule: " + ruleId);
                fingerprints.put(ruleId, RuleContentHistory.fingerprint(descriptor, rule));
                String domain = str(rule.get("domain"));
                require(ruleId.startsWith(domain + "-"), "rule ID/domain mismatch: " + ruleId);
                require(version.equals(str(rule.get("version"))), "rule version drift: " + ruleId);
                references(rule.get("evidence_refs"), sources, "rule " + ruleId);
                conditions.validate(map(rule.get("applicability")), facts, technologies);
                for (String field : List.of("label_ja", "definition_ja", "expected_outcome", "on_fail")) {
                    str(rule.get(field));
                }
                require(!list(rule.get("evidence_required")).isEmpty(),
                        "rule lacks required evidence: " + ruleId);
                require(!list(rule.get("verification_methods")).isEmpty(),
                        "rule lacks a verification method: " + ruleId);
                require("unmeasured".equals(rule.get("effect")),
                        "measured effectiveness requires independent metric evidence: " + ruleId);
            }
            require(actualIds.equals(declaredIds), "manifest/module index mismatch: " + id);
            domains.addAll(strings(descriptor.get("domains")));
        }
        return new ModuleCounts(moduleIds.size(), ruleIds.size(), domains, moduleIds, fingerprints);
    }

    private static void validateProfiles(Map<String, Object> manifest, Set<String> domains) {
        Map<String, Object> profiles = map(manifest.get("profiles"));
        require(profiles.containsKey("default"), "default profile missing");
        for (Object raw : profiles.values()) {
            for (String domain : strings(raw)) {
                require(domains.contains(domain), "unknown domain in profile: " + domain);
            }
        }
    }

    private int validateTechnologyCatalog(String version, Set<String> technologyIds,
            Set<String> sources, Set<String> moduleIds) throws IOException {
        Map<String, Object> catalog = map(repository.reference(str(repository.manifest().get("technology_profiles_file"))));
        CatalogContract.ledger(catalog, "entries");
        require(version.equals(str(catalog.get("version"))), "technology catalog version drift");
        references(catalog.get("evidence_refs"), sources, "technology catalog");
        Set<String> actualIds = new LinkedHashSet<>();
        for (Object raw : list(catalog.get("entries"))) {
            Map<String, Object> technology = map(raw);
            CatalogContract.technology(technology, version);
            String id = str(technology.get("id"));
            require(technologyIds.contains(id) && actualIds.add(id),
                    "unknown or duplicate technology: " + id);
            references(technology.get("evidence_refs"), sources, "technology " + id);
            for (String ref : strings(technology.get("module_refs"))) {
                require(moduleIds.contains(ref), "unknown module in technology profile: " + ref);
            }
        }
        require(actualIds.equals(technologyIds), "missing technology profiles");
        return actualIds.size();
    }

    private int validateSourceReviews(String version, Set<String> sources) throws IOException {
        Map<String, Object> ledger = map(repository.reference(str(repository.manifest().get("source_reviews_file"))));
        CatalogContract.reviews(ledger);
        require(version.equals(str(ledger.get("version"))), "source review version drift");
        references(ledger.get("evidence_refs"), sources, "source reviews");
        Map<String, Object> weights = map(ledger.get("weights"));
        BigDecimal total = BigDecimal.ZERO;
        for (Object weight : weights.values()) {
            total = total.add(CatalogContract.boundedDecimal(weight, BigDecimal.ONE));
        }
        require(total.compareTo(BigDecimal.ONE) == 0, "source weights must sum to 1");

        Set<String> reviewed = new LinkedHashSet<>();
        for (Object raw : list(ledger.get("assessments"))) {
            Map<String, Object> assessment = map(raw);
            CatalogContract.assessment(assessment);
            String source = str(assessment.get("source_id"));
            require(sources.contains(source) && reviewed.add(source),
                    "unreferenced or duplicate review source: " + source);
            require(version.equals(str(assessment.get("version"))),
                    "source review version drift: " + source);
            references(assessment.get("evidence_refs"), sources, "source assessment " + source);
            Map<String, Object> scores = map(assessment.get("scores"));
            BigDecimal weighted = BigDecimal.ZERO;
            for (var weight : weights.entrySet()) {
                int score = number(scores.get(weight.getKey()));
                require(score >= 0 && score <= 5, "score out of range for " + source);
                weighted = weighted.add(new BigDecimal(weight.getValue().toString())
                        .multiply(BigDecimal.valueOf(score)));
            }
            BigDecimal claimed = CatalogContract.boundedDecimal(assessment.get("weighted_score"), BigDecimal.valueOf(5));
            require(weighted.subtract(claimed).abs().compareTo(new BigDecimal("0.011")) < 0,
                    "weighted source score mismatch: " + source);
        }
        require(reviewed.equals(sources), "source review coverage is incomplete");
        return reviewed.size();
    }

    private static void references(Object data, Set<String> known, String where) {
        List<String> ids = ContractFields.stringList(data, 1, 500, true);
        require(!ids.isEmpty(), "missing source references at " + where);
        require(new HashSet<>(ids).size() == ids.size(), "duplicate source references at " + where);
        for (String id : ids) {
            require(known.contains(id), "unresolved source reference " + id + " at " + where);
        }
    }
}
