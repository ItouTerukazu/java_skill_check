package jp.automation.javaskill;

import java.util.Map;
import java.util.Set;

/** Domain port for JSON-v2 applicability expressions. */
public interface RuleConditionEvaluator {
    void validate(Map<String, Object> predicate, Set<String> knownFacts, Set<String> knownTechnologies);
    Truth evaluate(Map<String, Object> predicate, Map<String, Object> validatedContext);
}
