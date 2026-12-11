package jp.automation.javaskill;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Evaluates rule predicates without I/O or a technology-specific dependency.
 *
 * <p>Disjunction and conjunction implement Kleene's three-valued logic. A
 * missing fact, technology, or release version is an explicit UNKNOWN.
 */
public final class TrivalentRuleConditionEvaluator implements RuleConditionEvaluator {
    private static final int MAX_DEPTH = 32;
    private final VersionComparator versionComparator;

    public TrivalentRuleConditionEvaluator(VersionComparator versionComparator) {
        this.versionComparator = java.util.Objects.requireNonNull(versionComparator);
    }

    @Override
    public void validate(Map<String, Object> predicate, Set<String> facts, Set<String> technologies) {
        validate(predicate, facts, technologies, 0);
    }

    private void validate(Map<String, Object> predicate, Set<String> facts,
            Set<String> technologies, int depth) {
        JsonValues.require(depth <= MAX_DEPTH, "predicate nesting exceeds limit");
        String operator = JsonValues.str(predicate.get("op"));
        switch (operator) {
            case "const" -> {
                JsonValues.keys(predicate, "op", "value");
                JsonValues.require(predicate.get("value") instanceof Boolean, "const predicate requires boolean value");
            }
            case "fact" -> {
                JsonValues.keys(predicate, "op", "name");
                JsonValues.require(facts.contains(JsonValues.str(predicate.get("name"))),
                        "unknown predicate fact: " + predicate.get("name"));
            }
            case "technology" -> {
                JsonValues.keys(predicate, "op", "id");
                JsonValues.require(technologies.contains(JsonValues.str(predicate.get("id"))),
                        "unknown predicate technology: " + predicate.get("id"));
            }
            case "version_at_least", "version_at_most" -> {
                JsonValues.keys(predicate, "op", "id", "version");
                JsonValues.require(technologies.contains(JsonValues.str(predicate.get("id"))),
                        "unknown versioned predicate technology");
                String version = JsonValues.str(predicate.get("version"));
                JsonValues.require(version.matches("[0-9]+(?:\\.[0-9]+){0,3}")
                        && versionComparator.compare(version, version).isPresent(),
                        "predicate version is not numeric");
            }
            case "not" -> {
                JsonValues.keys(predicate, "op", "arg");
                validate(JsonValues.map(predicate.get("arg")), facts, technologies, depth + 1);
            }
            case "and", "or" -> {
                JsonValues.keys(predicate, "op", "args");
                List<Object> arguments = JsonValues.list(predicate.get("args"));
                JsonValues.require(!arguments.isEmpty() && arguments.size() <= 32,
                        "compound predicate needs one to 32 arguments");
                for (Object argument : arguments) {
                    validate(JsonValues.map(argument), facts, technologies, depth + 1);
                }
            }
            default -> throw JsonValues.invalid("unknown predicate operator: " + operator);
        }
    }

    @Override
    public Truth evaluate(Map<String, Object> predicate, Map<String, Object> context) {
        return evaluate(predicate, context, 0);
    }

    private Truth evaluate(Map<String, Object> predicate, Map<String, Object> context, int depth) {
        JsonValues.require(depth <= MAX_DEPTH, "predicate nesting exceeds limit");
        String operator = JsonValues.str(predicate.get("op"));
        switch (operator) {
            case "const":
                return Truth.of((Boolean) predicate.get("value"));
            case "fact":
                return Truth.of((Boolean) JsonValues.map(context.get("facts")).get(predicate.get("name")));
            case "technology": {
                Map<String, Object> tech = technology(context, predicate.get("id"));
                if (tech == null) return Truth.UNKNOWN;
                return switch (JsonValues.str(tech.get("status"))) {
                    case "used", "candidate" -> Truth.TRUE;
                    case "absent" -> Truth.FALSE;
                    default -> Truth.UNKNOWN;
                };
            }
            case "version_at_least", "version_at_most": {
                Map<String, Object> tech = technology(context, predicate.get("id"));
                if (tech == null) return Truth.UNKNOWN;
                String status = JsonValues.str(tech.get("status"));
                if (status.equals("absent")) return Truth.FALSE;
                if (status.equals("unknown") || tech.get("version") == null) return Truth.UNKNOWN;
                var comparison = versionComparator.compare(
                        JsonValues.str(tech.get("version")), JsonValues.str(predicate.get("version")));
                if (comparison.isEmpty()) return Truth.UNKNOWN;
                return Truth.of(operator.equals("version_at_least")
                        ? comparison.getAsInt() >= 0 : comparison.getAsInt() <= 0);
            }
            case "not":
                return evaluate(JsonValues.map(predicate.get("arg")), context, depth + 1).not();
            case "and": {
                boolean hasUnknown = false;
                for (Object arg : JsonValues.list(predicate.get("args"))) {
                    Truth value = evaluate(JsonValues.map(arg), context, depth + 1);
                    if (value == Truth.FALSE) return Truth.FALSE;
                    if (value == Truth.UNKNOWN) hasUnknown = true;
                }
                return hasUnknown ? Truth.UNKNOWN : Truth.TRUE;
            }
            case "or": {
                boolean hasUnknown = false;
                for (Object arg : JsonValues.list(predicate.get("args"))) {
                    Truth value = evaluate(JsonValues.map(arg), context, depth + 1);
                    if (value == Truth.TRUE) return Truth.TRUE;
                    if (value == Truth.UNKNOWN) hasUnknown = true;
                }
                return hasUnknown ? Truth.UNKNOWN : Truth.FALSE;
            }
            default:
                throw JsonValues.invalid("unknown predicate operator: " + operator);
        }
    }

    private static Map<String, Object> technology(Map<String, Object> context, Object id) {
        Object value = JsonValues.map(context.get("technologies")).get(id);
        return value == null ? null : JsonValues.map(value);
    }
}
