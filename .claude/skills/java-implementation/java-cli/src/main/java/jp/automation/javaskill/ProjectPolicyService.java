package jp.automation.javaskill;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Project Policy is an explicitly supplied contract, never an implicit Java language rule. */
public final class ProjectPolicyService {
    private final KnowledgeRepository repository;
    private final RuleConditionEvaluator conditions;

    public ProjectPolicyService(KnowledgeRepository repository, RuleConditionEvaluator conditions) {
        this.repository = java.util.Objects.requireNonNull(repository);
        this.conditions = java.util.Objects.requireNonNull(conditions);
    }

    public void validate(Map<String, Object> policy) {
        ContractFields.fields(policy, Set.of("schema_version", "id", "label_ja", "definition_ja", "maturity",
                "status", "version", "source_locator", "sources", "evidence_refs", "rules"), Set.of("exception_approvals"));
        require(number(policy.get("schema_version")) == 2, "Project Policy v2 only");
        ContractFields.descriptive(policy);
        ContractFields.matches(policy.get("id"), "[a-z][a-z0-9-]*");
        ContractFields.text(policy.get("source_locator"));
        Set<String> sources = new HashSet<>();
        for (Object raw : ContractFields.array(policy.get("sources"), 1, 200)) {
            Map<String, Object> source = map(raw);
            keys(source, "id", "title", "version", "locator", "type");
            String id = ContractFields.matches(source.get("id"), "policy:[a-z][a-z0-9-]*");
            require(sources.add(id), "duplicate Project Policy source");
            require("project_policy".equals(source.get("type")), "unsupported policy source type");
            for (String field : List.of("title", "version", "locator")) ContractFields.text(source.get(field));
        }
        require(!sources.isEmpty(), "Project Policy must contain source definitions");
        checkReferences(policy.get("evidence_refs"), sources, "Project Policy");
        Set<String> baseline = new HashSet<>();
        for (Map<String, Object> descriptor : repository.descriptors()) {
            baseline.addAll(strings(descriptor.get("rule_ids")));
        }
        Set<String> ids = new HashSet<>();
        Set<String> facts = new HashSet<>(strings(repository.manifest().get("fact_catalog")));
        Set<String> technologies = new HashSet<>(strings(repository.manifest().get("technology_catalog")));
        List<Object> rules = ContractFields.array(policy.get("rules"), 1, 1000);
        require(!rules.isEmpty(), "Project Policy requires rules");
        for (Object item : rules) {
            Map<String, Object> rule = map(item);
            ContractFields.fields(rule, Set.of("id", "label_ja", "definition_ja", "maturity", "status", "version",
                    "evidence_refs", "normative_level", "applicability", "expected_outcome", "evidence_required",
                    "on_fail", "verification_methods", "clause"), Set.of("conflicts_with"));
            ContractFields.descriptive(rule);
            ContractFields.choice(rule.get("normative_level"), ContractFields.LEVEL);
            ContractFields.text(rule.get("clause"));
            ContractFields.verification(rule);
            String id = ContractFields.matches(rule.get("id"), "POL-[A-Z0-9]+(?:-[A-Z0-9]+)*");
            require(ids.add(id) && !baseline.contains(id),
                    "duplicate or invalid Project Policy ID: " + id);
            require(str(rule.get("version")).equals(str(policy.get("version"))),
                    "Project Policy rule version mismatch: " + id);
            checkReferences(rule.get("evidence_refs"), sources, id);
            conditions.validate(map(rule.get("applicability")), facts, technologies);
            if (rule.containsKey("conflicts_with")) {
                List<String> refs = ContractFields.stringList(rule.get("conflicts_with"), 1, 500, true);
                require(!refs.isEmpty() && new HashSet<>(refs).size() == refs.size(), "duplicate or empty conflict references");
                for (String ref : refs) {
                    require(baseline.contains(ref), "unknown baseline rule in Policy conflict: " + ref);
                }
            }
        }
        PolicyConflictService.validateApprovals(policy, sources);
    }

    private static void checkReferences(Object raw, Set<String> known, String where) {
        List<String> refs = ContractFields.stringList(raw, 1, 500, true);
        require(!refs.isEmpty(), "missing source references: " + where);
        require(new HashSet<>(refs).size() == refs.size(), "duplicate source references: " + where);
        for (String ref : refs) require(known.contains(ref), "missing source: " + ref);
    }
}
