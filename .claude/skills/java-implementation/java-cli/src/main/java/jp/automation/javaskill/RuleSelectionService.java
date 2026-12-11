package jp.automation.javaskill;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/**
 * Application service for selecting rules and explaining policy conflicts.
 * Planning, condition evaluation, and storage are injected collaborators.
 */
public final class RuleSelectionService {
    private final KnowledgeRepository repository;
    private final ContextValidator contextValidator;
    private final ModulePlanner planner;
    private final RuleConditionEvaluator conditions;
    private final ProjectPolicyService policies;

    public RuleSelectionService(KnowledgeRepository repository, ContextValidator contextValidator,
            ModulePlanner planner, RuleConditionEvaluator conditions, ProjectPolicyService policies) {
        this.repository = java.util.Objects.requireNonNull(repository);
        this.contextValidator = java.util.Objects.requireNonNull(contextValidator);
        this.planner = java.util.Objects.requireNonNull(planner);
        this.conditions = java.util.Objects.requireNonNull(conditions);
        this.policies = java.util.Objects.requireNonNull(policies);
    }

    public Map<String, Object> select(Object contextInput, Object optionalPolicy,
            boolean includeInactive, boolean includeExperimental) throws IOException {
        Map<String, Object> context = contextValidator.validate(contextInput);
        Map<String, Object> plan = planner.plan(context, includeExperimental);
        ApplicabilityScope scope = new ApplicabilityScope(conditions, context);
        List<Object> gates = new ArrayList<>(list(plan.get("unresolved")));
        List<Object> results = new ArrayList<>();
        List<Object> loaded = new ArrayList<>();
        List<Object> candidateRules = new ArrayList<>();
        List<Object> unknownRules = new ArrayList<>();
        List<Object> conflicts = new ArrayList<>();
        Map<String, ApplicabilityScope.Decision> baselineDecisions = new HashMap<>();
        Map<String, Object> counts = obj("applicable", 0, "not_applicable", 0, "unknown", 0);

        for (Object moduleRow : list(plan.get("modules"))) {
            Map<String, Object> descriptor = map(moduleRow);
            if (!"applicable".equals(descriptor.get("status"))) {
                if (optionalPolicy != null) {
                    // An unloaded rule may be false or unknown; do not load its body just to check a conflict.
                    var activation = scope.assess(map(descriptor.get("activation")));
                    boolean disabled = "experimental".equals(descriptor.get("layer")) && !includeExperimental;
                    var unavailable = new ApplicabilityScope.Decision(
                            disabled || activation.implementation() == Truth.FALSE ? Truth.FALSE : Truth.UNKNOWN,
                            disabled || activation.evaluation() == Truth.FALSE ? Truth.FALSE : Truth.UNKNOWN,
                            activation.implementationMissing(), activation.evaluationMissing());
                    for (var indexed : repository.descriptors()) {
                        if (descriptor.get("id").equals(indexed.get("id"))) {
                            for (String id : strings(indexed.get("rule_ids"))) baselineDecisions.put(id, unavailable);
                            break;
                        }
                    }
                }
                continue;
            }
            Map<String, Object> module = repository.module(str(descriptor.get("path")));
            loaded.add(descriptor.get("id"));
            for (Object value : list(module.get("rules"))) {
                Map<String, Object> rule = map(value);
                Map<String, Object> expression = map(rule.get("applicability"));
                conditions.validate(expression,
                        new HashSet<>(strings(repository.manifest().get("fact_catalog"))),
                        new HashSet<>(strings(repository.manifest().get("technology_catalog"))));
                ApplicabilityScope.Decision decision = scope.assess(map(descriptor.get("activation")), expression);
                if (optionalPolicy != null) baselineDecisions.put(str(rule.get("id")), decision);
                Truth truth = decision.combined();
                String applicability = truth.applicability();
                if (!includeInactive && truth == Truth.FALSE) continue;
                increment(counts, applicability);
                String purpose = decision.purpose("experimental".equals(descriptor.get("layer")));
                if (truth == Truth.TRUE && purpose.equals("candidate_evaluation")) candidateRules.add(rule.get("id"));
                if (decision.unresolved()) {
                    Map<String, Object> unresolved = unresolvedRule(rule, descriptor.get("id"), decision, purpose);
                    unknownRules.add(unresolved);
                    if (mandatory(rule)) gates.add(unresolved);
                }
                results.add(obj("id", rule.get("id"), "domain", rule.get("domain"),
                        "module_id", module.get("id"), "label_ja", rule.get("label_ja"),
                        "maturity", rule.get("maturity"), "level", rule.get("normative_level"),
                        "applicability", applicability, "purpose", purpose,
                        "implementation_applicability", decision.implementation().applicability(),
                        "evaluation_applicability", decision.evaluation().applicability(),
                        "validation_status", "not_run", "evidence_refs", rule.get("evidence_refs")));
            }
        }
        if (optionalPolicy != null) {
            Map<String, Object> policy = map(optionalPolicy);
            policies.validate(policy);
            loaded.add("policy:" + str(policy.get("id")));
            for (Object raw : list(policy.get("rules"))) {
                Map<String, Object> rule = map(raw);
                ApplicabilityScope.Decision decision = scope.assess(map(rule.get("applicability")));
                Truth truth = decision.combined();
                String state = truth.applicability();
                if (rule.get("conflicts_with") != null) {
                    for (String baseline : strings(rule.get("conflicts_with"))) {
                        var baselineDecision = baselineDecisions.get(baseline);
                        require(baselineDecision != null, "missing indexed baseline rule: " + baseline);
                        conflicts.add(PolicyConflictService.describe(policy, rule, baseline,
                                str(repository.manifest().get("version")), context.get("decision_scope"),
                                decision, baselineDecision));
                    }
                }
                if (!includeInactive && truth == Truth.FALSE) continue;
                increment(counts, state);
                String purpose = decision.implementation() == Truth.TRUE ? "project_policy" : decision.purpose(false);
                if (truth == Truth.TRUE && purpose.equals("candidate_evaluation")) candidateRules.add(rule.get("id"));
                if (decision.unresolved()) {
                    Map<String, Object> unresolved = unresolvedRule(rule, "policy:" + policy.get("id"), decision, purpose);
                    unknownRules.add(unresolved);
                    if (mandatory(rule)) gates.add(unresolved);
                }
                results.add(obj("id", rule.get("id"), "domain", "POLICY",
                        "module_id", "policy:" + policy.get("id"),
                        "label_ja", rule.get("label_ja"), "maturity", rule.get("maturity"),
                        "level", rule.get("normative_level"), "applicability", state,
                        "purpose", purpose, "validation_status", "not_run",
                        "implementation_applicability", decision.implementation().applicability(),
                        "evaluation_applicability", decision.evaluation().applicability(),
                        "evidence_refs", rule.get("evidence_refs"),
                        "policy_source", obj("locator", policy.get("source_locator"), "clause", rule.get("clause"))));
            }
        }
        // Profiles prioritize display only. They must never alter applicability or loading.
        Set<String> priority = new HashSet<>();
        for (String profile : strings(context.get("profiles"))) {
            priority.addAll(strings(map(repository.manifest().get("profiles")).get(profile)));
        }
        results.sort(java.util.Comparator.comparingInt(row -> priority.contains(map(row).get("domain")) ? 0 : 1));
        boolean blocksAdoption = conflicts.stream().map(JsonValues::map)
                .anyMatch(item -> Boolean.TRUE.equals(item.get("requires_approval")));
        return obj("ontology_version", repository.manifest().get("version"),
                "module_plan", plan, "loaded_modules", loaded,
                "counts", counts, "total_returned", results.size(),
                "candidate_rule_ids", candidateRules,
                "unresolved_rules", unknownRules,
                "unresolved_policy_conflicts", conflicts,
                "decision_gates", gates,
                "blocks_adoption", blocksAdoption,
                "blocks_current_implementation", conflicts.stream().map(JsonValues::map)
                        .anyMatch(item -> Boolean.TRUE.equals(item.get("blocks_current_implementation"))),
                "blocks_candidate_evaluation", conflicts.stream().map(JsonValues::map)
                        .anyMatch(item -> Boolean.TRUE.equals(item.get("blocks_candidate_evaluation"))),
                "gate_notice", "Resolve decision gates only for the affected module or rule before related changes; unrelated work may continue. blocks_adoption reports explicit policy conflicts.",
                "rows", results,
                "verification_notice", "Rule selection is not execution. Candidate rules evaluate adoption options, not mandatory production changes.");
    }

    private static boolean mandatory(Map<String, Object> rule) {
        return Set.of("must", "must_not").contains(rule.get("normative_level"));
    }

    private static Map<String, Object> unresolvedRule(Map<String, Object> rule, Object moduleId,
            ApplicabilityScope.Decision decision, String purpose) {
        Set<String> missing = new java.util.LinkedHashSet<>(decision.implementationMissing());
        missing.addAll(decision.evaluationMissing());
        return obj("rule_id", rule.get("id"), "module_id", moduleId, "purpose", purpose,
                "missing_conditions", List.copyOf(missing),
                "implementation_missing", decision.implementationMissing(),
                "evaluation_missing", decision.evaluationMissing(),
                "priority", mandatory(rule) ? "required_before_related_change" : "review_if_related_to_task",
                "decision_gate", mandatory(rule) ? "confirm_before_related_change" : "review");
    }

    private static void increment(Map<String, Object> counts, String status) {
        counts.put(status, number(counts.get(status)) + 1);
    }

    public Map<String, Object> show(List<String> ids, Object optionalPolicy) throws IOException {
        require(!ids.isEmpty(), "rules show requires rule IDs");
        Set<String> requested = new HashSet<>();
        Map<String, Object> policy = optionalPolicy == null ? null : map(optionalPolicy);
        if (policy != null) policies.validate(policy);
        List<Object> result = new ArrayList<>();
        Set<String> cited = new HashSet<>();
        Set<String> policyCited = new HashSet<>();
        Map<String, Map<String, Object>> moduleCache = new HashMap<>();
        for (String requestedId : ids) {
            require(requested.add(requestedId), "duplicate rule ID requested: " + requestedId);
            boolean found = false;
            if (policy != null) {
                for (Object raw : list(policy.get("rules"))) {
                    Map<String, Object> rule = map(raw);
                    if (!requestedId.equals(rule.get("id"))) continue;
                    Map<String, Object> detail = new java.util.LinkedHashMap<>(rule);
                    detail.put("normative_scope", "project_policy");
                    detail.put("source_locator", policy.get("source_locator"));
                    result.add(detail);
                    policyCited.addAll(strings(rule.get("evidence_refs")));
                    found = true;
                    break;
                }
            }
            if (found) continue;
            for (Map<String, Object> descriptor : repository.descriptors()) {
                if (!strings(descriptor.get("rule_ids")).contains(requestedId)) continue;
                String path = str(descriptor.get("path"));
                Map<String, Object> module = moduleCache.get(path);
                if (module == null) {
                    module = repository.module(path);
                    moduleCache.put(path, module);
                }
                for (Object raw : list(module.get("rules"))) {
                    Map<String, Object> rule = map(raw);
                    if (!requestedId.equals(rule.get("id"))) continue;
                    result.add(rule);
                    cited.addAll(strings(rule.get("evidence_refs")));
                    found = true;
                    break;
                }
                break;
            }
            require(found, "unknown rule: " + requestedId);
        }
        List<Object> sources = cited.isEmpty() ? List.of() : citedSources(
                list(map(repository.reference(str(repository.manifest().get("source_file")))).get("sources")), cited);
        List<Object> policySources = policy == null ? List.of() : citedSources(list(policy.get("sources")), policyCited);
        return obj("rules", result, "sources", sources, "policy_sources", policySources,
                "verification_notice", "Viewing rules does not execute checks or verify Java products");
    }

    private static List<Object> citedSources(List<Object> ledger, Set<String> cited) {
        List<Object> sources = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Object raw : ledger) {
            Map<String, Object> source = map(raw);
            String id = str(source.get("id"));
            if (cited.contains(id)) {
                require(seen.add(id), "duplicate cited source: " + id);
                sources.add(source);
            }
        }
        require(seen.equals(cited), "unresolved cited source reference");
        return sources;
    }
}
