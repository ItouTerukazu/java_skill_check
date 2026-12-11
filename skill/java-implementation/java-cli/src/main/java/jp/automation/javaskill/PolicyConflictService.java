package jp.automation.javaskill;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Validates declared exceptions and reports conflicts without granting authority. */
public final class PolicyConflictService {
    private static final Set<String> SCENARIOS = Set.of("implementation", "evaluation");
    private static final Set<String> STATUSES = Set.of("pending", "approved", "rejected", "revoked");

    private PolicyConflictService() {}

    public static void validateApprovals(Map<String, Object> policy, Set<String> sources) {
        Set<List<String>> targets = new HashSet<>();
        Set<String> ids = new HashSet<>();
        for (Object raw : approvals(policy)) {
            var a = map(raw);
            keys(a, "id", "policy_id", "policy_version", "ontology_version", "policy_rule",
                    "baseline_rule", "scenario", "decision_scope", "status", "reason",
                    "recorded_by", "recorded_on", "authorization_ref", "evidence_refs");
            require(ids.add(str(a.get("id"))), "duplicate exception approval ID");
            require(str(policy.get("id")).equals(str(a.get("policy_id"))), "approval belongs to another policy");
            String pv = str(a.get("policy_version"));
            String ov = str(a.get("ontology_version"));
            String rule = str(a.get("policy_rule"));
            String baseline = str(a.get("baseline_rule"));
            String scenario = str(a.get("scenario"));
            String scope = str(a.get("decision_scope"));
            require(SCENARIOS.contains(scenario), "invalid approval scenario");
            require(STATUSES.contains(str(a.get("status"))), "invalid approval status");
            require(targets.add(List.of(pv, ov, rule, baseline, scenario, scope)), "duplicate exception approval target");
            boolean declared = list(policy.get("rules")).stream().map(JsonValues::map)
                    .anyMatch(r -> rule.equals(r.get("id")) && r.get("conflicts_with") != null
                            && strings(r.get("conflicts_with")).contains(baseline));
            // Historical approvals can be retained even when the conflict no longer exists.
            require(!pv.equals(policy.get("version")) || declared, "approval for undeclared conflict");
            for (String field : List.of("reason", "recorded_by", "authorization_ref")) str(a.get(field));
            String date = str(a.get("recorded_on"));
            try {
                require(date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"), "invalid approval date");
                LocalDate.parse(date);
            } catch (DateTimeParseException e) {
                throw invalid("invalid approval date");
            }
            List<String> evidence = strings(a.get("evidence_refs"));
            require(!evidence.isEmpty() && new HashSet<>(evidence).size() == evidence.size()
                    && sources.containsAll(evidence), "invalid exception approval evidence");
        }
    }

    private static List<Object> approvals(Map<String, Object> policy) {
        return policy.containsKey("exception_approvals") ? list(policy.get("exception_approvals")) : List.of();
    }

    public static Map<String, Object> describe(Map<String, Object> policy, Map<String, Object> rule,
            String baseline, String ontologyVersion, Object decisionScope,
            ApplicabilityScope.Decision policyDecision, ApplicabilityScope.Decision baselineDecision) {
        Truth current = both(policyDecision.implementation(), baselineDecision.implementation());
        Truth proposed = both(policyDecision.evaluation(), baselineDecision.evaluation());
        Map<String, Object> implementation = scenario(policy, rule, baseline, ontologyVersion,
                decisionScope, "implementation", current);
        Map<String, Object> evaluation = scenario(policy, rule, baseline, ontologyVersion,
                decisionScope, "evaluation", proposed);
        boolean currentBlocked = current != Truth.FALSE;
        boolean evaluationBlocked = proposed != Truth.FALSE;
        return obj("policy_rule", rule.get("id"), "baseline_rule", baseline,
                "status", currentBlocked || evaluationBlocked ? "unresolved" : "not_applicable",
                "requires_approval", currentBlocked || evaluationBlocked,
                "implementation_applicability", current.applicability(),
                "evaluation_applicability", proposed.applicability(),
                "blocks_current_implementation", currentBlocked,
                "blocks_candidate_evaluation", evaluationBlocked,
                "implementation", implementation, "evaluation", evaluation,
                "policy_id", policy.get("id"), "policy_version", policy.get("version"),
                "ontology_version", ontologyVersion, "decision_scope", decisionScope,
                "source_locator", policy.get("source_locator"));
    }

    private static Map<String, Object> scenario(Map<String, Object> policy, Map<String, Object> rule,
            String baseline, String ontologyVersion, Object scope, String scenario, Truth truth) {
        Map<String, Object> match = null;
        if (truth != Truth.FALSE && scope != null) {
            for (Object raw : approvals(policy)) {
                var record = map(raw);
                if (rule.get("id").equals(record.get("policy_rule")) && baseline.equals(record.get("baseline_rule"))
                        && policy.get("version").equals(record.get("policy_version"))
                        && ontologyVersion.equals(record.get("ontology_version"))
                        && scope.equals(record.get("decision_scope")) && scenario.equals(record.get("scenario"))) {
                    match = record;
                    break;
                }
            }
        }
        String state = truth == Truth.FALSE ? "not_applicable" : truth == Truth.UNKNOWN ? "confirm_applicability"
                : match == null ? "approval_required" : "approval_recorded_unverified";
        // An input record is not proof of the approver's authority, validity or consent.
        // Even a claimed approval never suppresses the rule or clears the decision gate.
        return obj("applicability", truth.applicability(), "status", state,
                "requires_approval", truth != Truth.FALSE, "approval_record", match,
                "approval_verification", match == null ? "not_provided" : "not_run");
    }

    private static Truth both(Truth a, Truth b) {
        if (a == Truth.FALSE || b == Truth.FALSE) return Truth.FALSE;
        if (a == Truth.UNKNOWN || b == Truth.UNKNOWN) return Truth.UNKNOWN;
        return Truth.TRUE;
    }
}
