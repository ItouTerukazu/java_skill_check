package jp.automation.javaskill;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/**
 * Determines which modules may be loaded. Never reads a module or invents a
 * technology selection; unknown inputs generate explicit confirmation tasks.
 */
public final class ModulePlanner {
    private final KnowledgeRepository repository;
    private final ContextValidator contextValidator;
    private final RuleConditionEvaluator conditions;

    public ModulePlanner(KnowledgeRepository repository, ContextValidator contextValidator,
            RuleConditionEvaluator conditions) {
        this.repository = java.util.Objects.requireNonNull(repository);
        this.contextValidator = java.util.Objects.requireNonNull(contextValidator);
        this.conditions = java.util.Objects.requireNonNull(conditions);
    }

    public Map<String, Object> plan(Object contextInput, boolean includeExperimental) {
        Map<String, Object> context = contextValidator.validate(contextInput);
        ApplicabilityScope scope = new ApplicabilityScope(conditions, context);
        Map<String, Object> counts = obj("applicable", 0, "not_applicable", 0,
                "unknown", 0, "experimental", 0);
        List<Object> rows = new ArrayList<>();
        List<Object> unresolved = new ArrayList<>();

        Set<String> knownFacts = new LinkedHashSet<>(strings(repository.manifest().get("fact_catalog")));
        Set<String> knownTechnologies = new LinkedHashSet<>(strings(repository.manifest().get("technology_catalog")));
        for (Map<String, Object> descriptor : repository.descriptors()) {
            Map<String, Object> activation = map(descriptor.get("activation"));
            conditions.validate(activation, knownFacts, knownTechnologies);
            ApplicabilityScope.Decision decision = scope.assess(activation);
            Truth truth = decision.combined();
            boolean experimental = "experimental".equals(descriptor.get("layer"));
            String state = experimental && !includeExperimental && truth == Truth.TRUE
                    ? "experimental" : truth.applicability();
            counts.put(state, number(counts.get(state)) + 1);

            rows.add(obj("id", descriptor.get("id"), "layer", descriptor.get("layer"),
                    "rule_count", list(descriptor.get("rule_ids")).size(),
                    "status", state, "purpose", decision.purpose(experimental),
                    "implementation_applicability", decision.implementation().applicability(),
                    "evaluation_applicability", decision.evaluation().applicability(),
                    "activation", activation,
                    "path", state.equals("applicable") ? descriptor.get("path") : null));

            if (decision.unresolved() && (!experimental || includeExperimental)) {
                Set<String> missing = new LinkedHashSet<>(decision.implementationMissing());
                missing.addAll(decision.evaluationMissing());
                unresolved.add(obj("module_id", descriptor.get("id"),
                        "affected_rules", descriptor.get("rule_ids"),
                        "missing_conditions", List.copyOf(missing),
                        "implementation_missing", decision.implementationMissing(),
                        "evaluation_missing", decision.evaluationMissing(),
                        "priority", "adapter".equals(descriptor.get("layer"))
                                ? "confirm_before_technology_adoption" : "review_if_related_to_task",
                        "decision_gate", "confirm_before_related_change",
                        "question", "Confirm applicability of " + descriptor.get("id")
                                + " using project code, dependency resolution and runtime evidence"));
            }
        }
        return obj("ontology_version", repository.manifest().get("version"),
                "counts", counts, "modules", rows, "unresolved", unresolved,
                "notice", "Current implementation and candidate scenario are distinct; unknown is not false; gates apply only to related work; module planning does not read module contents");
    }

}
