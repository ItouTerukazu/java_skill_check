package jp.automation.javaskill;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Separates current implementation from the hypothetical candidate scenario. */
public final class ApplicabilityScope {
    public record Decision(Truth implementation, Truth evaluation,
            List<String> implementationMissing, List<String> evaluationMissing) {
        public Truth combined() {
            if (implementation == Truth.TRUE || evaluation == Truth.TRUE) return Truth.TRUE;
            if (implementation == Truth.UNKNOWN || evaluation == Truth.UNKNOWN) return Truth.UNKNOWN;
            return Truth.FALSE;
        }

        public String purpose(boolean experimental) {
            if (experimental) return "experimental_review";
            if (implementation == Truth.TRUE) return "implementation";
            if (evaluation == Truth.TRUE) return "candidate_evaluation";
            return combined() == Truth.UNKNOWN ? "unresolved" : "not_applicable";
        }

        public boolean unresolved() {
            return implementation == Truth.UNKNOWN || evaluation == Truth.UNKNOWN;
        }
    }

    private final RuleConditionEvaluator evaluator;
    private final Map<String, Object> implementation;
    private final Map<String, Object> evaluation;

    public ApplicabilityScope(RuleConditionEvaluator evaluator, Map<String, Object> context) {
        this.evaluator = java.util.Objects.requireNonNull(evaluator);
        evaluation = context;
        implementation = new LinkedHashMap<>(context);
        Map<String, Object> current = new LinkedHashMap<>();
        for (var entry : map(context.get("technologies")).entrySet()) {
            Map<String, Object> technology = map(entry.getValue());
            // A candidate is explicitly proposed, not part of the current implementation.
            current.put(entry.getKey(), "candidate".equals(technology.get("status"))
                    ? obj("status", "absent") : technology);
        }
        implementation.put("technologies", current);
    }

    public Decision assess(Map<String, Object> expression) {
        return assess(List.of(expression));
    }

    public Decision assess(Map<String, Object> activation, Map<String, Object> expression) {
        return assess(List.of(activation, expression));
    }

    private Decision assess(List<Map<String, Object>> expressions) {
        Truth current = conjunction(expressions, implementation);
        Truth proposed = conjunction(expressions, evaluation);
        return new Decision(current, proposed, missing(expressions, implementation, current),
                missing(expressions, evaluation, proposed));
    }

    private Truth conjunction(List<Map<String, Object>> expressions, Map<String, Object> context) {
        boolean unknown = false;
        for (Map<String, Object> expression : expressions) {
            Truth truth = evaluator.evaluate(expression, context);
            if (truth == Truth.FALSE) return Truth.FALSE;
            unknown |= truth == Truth.UNKNOWN;
        }
        return unknown ? Truth.UNKNOWN : Truth.TRUE;
    }

    private List<String> missing(List<Map<String, Object>> expressions,
            Map<String, Object> context, Truth truth) {
        if (truth != Truth.UNKNOWN) return List.of();
        Set<String> result = new LinkedHashSet<>();
        for (Map<String, Object> expression : expressions) collectMissing(expression, context, result);
        return List.copyOf(result);
    }

    private void collectMissing(Map<String, Object> expression, Map<String, Object> context,
            Set<String> result) {
        // Do not report unknown children of already resolved branches.
        if (evaluator.evaluate(expression, context) != Truth.UNKNOWN) return;
        String op = str(expression.get("op"));
        switch (op) {
            case "fact" -> result.add("fact:" + str(expression.get("name")));
            case "technology" -> result.add("technology:" + str(expression.get("id")));
            case "version_at_least", "version_at_most" -> {
                String id = str(expression.get("id"));
                Object raw = map(context.get("technologies")).get(id);
                if (raw == null || "unknown".equals(map(raw).get("status"))) {
                    result.add("technology:" + id);
                } else {
                    // Includes an absent version and an unsupported version format.
                    result.add("technology_version:" + id);
                }
            }
            case "not" -> collectMissing(map(expression.get("arg")), context, result);
            case "and", "or" -> {
                for (Object child : list(expression.get("args"))) collectMissing(map(child), context, result);
            }
            default -> throw invalid("unknown result for predicate: " + op);
        }
    }
}
