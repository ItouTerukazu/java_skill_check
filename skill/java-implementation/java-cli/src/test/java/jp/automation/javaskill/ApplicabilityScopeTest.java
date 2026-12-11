package jp.automation.javaskill;

import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Independent expected-value tests for candidate and unknown applicability. */
public final class ApplicabilityScopeTest {
    private static int assertions;
    private ApplicabilityScopeTest() {}
    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
        assertions++;
    }
    private static Map<String, Object> tech(String id) { return obj("op", "technology", "id", id); }
    private static Map<String, Object> fact(String id) { return obj("op", "fact", "name", id); }
    private static Map<String, Object> context(Map<String, Object> technologies, Map<String, Object> facts) {
        return obj("schema_version", 2, "language", "java", "technologies", technologies,
                "facts", facts, "profiles", List.of("default"));
    }
    public static void main(String[] args) {
        RuleConditionEvaluator evaluator = new TrivalentRuleConditionEvaluator(new NumericVersionComparator());
        var original = context(obj("kafka", obj("status", "candidate", "version", "4"),
                "spring-framework", obj("status", "used"), "jdk-runtime", obj("status", "used", "version", "25-ea")),
                obj("messaging", true));
        var scope = new ApplicabilityScope(evaluator, original);
        var candidate = scope.assess(tech("kafka"));
        check(candidate.implementation() == Truth.FALSE, "candidate not current");
        check(candidate.evaluation() == Truth.TRUE, "candidate evaluated");
        check("candidate_evaluation".equals(candidate.purpose(false)), "candidate purpose");
        var either = scope.assess(obj("op", "or", "args", List.of(tech("kafka"), tech("spring-framework"))));
        check(either.implementation() == Truth.TRUE, "used branch independently sufficient");
        check("implementation".equals(either.purpose(false)), "candidate does not hide current rule");
        var both = scope.assess(obj("op", "and", "args", List.of(tech("kafka"), tech("spring-framework"))));
        check("candidate_evaluation".equals(both.purpose(false)), "candidate required for conjunction");
        var negated = scope.assess(obj("op", "not", "arg", tech("kafka")));
        check(negated.implementation() == Truth.TRUE && negated.evaluation() == Truth.FALSE,
                "retain current rule when candidate would deactivate it");
        check(negated.combined() == Truth.TRUE, "union loads current-only module");
        var unknown = scope.assess(obj("op", "or", "args", List.of(tech("kafka"), fact("event_sourcing"))));
        check(unknown.implementation() == Truth.UNKNOWN, "current remains unknown");
        check(unknown.evaluation() == Truth.TRUE, "candidate can resolve evaluation scenario only");
        check(unknown.implementationMissing().equals(List.of("fact:event_sourcing")), "missing current fact");
        check(unknown.evaluationMissing().isEmpty(), "resolved branch has no gate");
        var resolved = scope.assess(obj("op", "or", "args", List.of(fact("messaging"), fact("event_sourcing"))));
        check(!resolved.unresolved() && resolved.implementationMissing().isEmpty(), "irrelevant unknown not reported");
        var version = scope.assess(obj("op", "version_at_least", "id", "jdk-runtime", "version", "21"));
        check(version.implementation() == Truth.UNKNOWN, "unsupported version is unknown");
        check(version.implementationMissing().equals(List.of("technology_version:jdk-runtime")), "version evidence requested");
        var gated = scope.assess(tech("kafka"), obj("op", "const", "value", true));
        check("candidate_evaluation".equals(gated.purpose(false)), "module activation gates generic rule");
        var mixed = scope.assess(obj("op", "or", "args", List.of(tech("kafka"), fact("messaging"))),
                fact("messaging"));
        check("implementation".equals(mixed.purpose(false)), "confirmed capability retains implementation rule");
        check("experimental_review".equals(candidate.purpose(true)), "experimental separate");
        check("candidate".equals(map(map(original.get("technologies")).get("kafka")).get("status")),
                "input context unchanged");
        System.out.println("PASS: ApplicabilityScopeTest assertions=" + assertions);
    }
}
