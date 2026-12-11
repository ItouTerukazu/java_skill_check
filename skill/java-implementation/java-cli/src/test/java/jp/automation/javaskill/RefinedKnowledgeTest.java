package jp.automation.javaskill;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Real-catalog acceptance of the narrowly scoped facts introduced by the P1 pilot. */
final class RefinedKnowledgeTest {
    private int count;
    private final RuleSelectionService service;
    RefinedKnowledgeTest(KnowledgeRepository repository) {
        var conditions = new TrivalentRuleConditionEvaluator(new NumericVersionComparator());
        var context = new ContextValidator(repository);
        service = new RuleSelectionService(repository, context, new ModulePlanner(repository, context, conditions), conditions,
                new ProjectPolicyService(repository, conditions));
    }
    private void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        count++;
    }
    private Map<String, Object> select(Map<String, Object> facts) throws IOException {
        return service.select(obj("schema_version", 2, "language", "java", "facts", facts), null, true, false);
    }
    private void expect(String id, Map<String, Object> facts, String status) throws IOException {
        var result = select(facts);
        var row = list(result.get("rows")).stream().map(JsonValues::map).filter(r -> id.equals(r.get("id"))).findFirst().orElseThrow();
        check(status.equals(row.get("implementation_applicability")), "wrong relevance for " + id + " under " + facts);
        check("not_run".equals(row.get("validation_status")), "selection must not certify product");
    }
    int verify() throws IOException {
        // A general types fact alone is not evidence of equality or a generic/unchecked boundary.
        for (var entry : Map.of("TYPE-02", "equality_ordering", "TYPE-04", "type_safety_boundary",
                "TYPE-05", "mutable_state_boundary", "IO-04", "text_byte_conversion").entrySet()) {
            expect(entry.getKey(), obj("types", true, entry.getValue(), true), "applicable");
            expect(entry.getKey(), obj("types", true, entry.getValue(), false), "not_applicable");
            expect(entry.getKey(), obj("types", true), "unknown");
        }
        for (var x : List.of(List.of("NULL-02", "external_input", "null_value_contract"),
                List.of("IO-03", "io", "text_byte_conversion"), List.of("VERIFY-06", "domain_logic", "property_based_verification"))) {
            expect(x.get(0), obj(x.get(1), false, x.get(2), true), "applicable");
            expect(x.get(0), obj(x.get(1), true, x.get(2), false), "applicable");
            expect(x.get(0), obj(x.get(1), false, x.get(2), false), "not_applicable");
            expect(x.get(0), obj(x.get(1), false), "unknown");
        }
        var shown = service.show(List.of("TYPE-05", "IO-04"), null);
        var ids = list(shown.get("sources")).stream().map(JsonValues::map).map(s -> s.get("id")).toList();
        check(ids.containsAll(List.of("secure", "jdk17-string-charset", "jdk17-charset-decoder", "jdk17-charset-encoder", "jdk17-base64-decoder", "rfc4648")), "missing primary evidence");
        check(list(shown.get("rules")).stream().map(JsonValues::map).allMatch(r -> "should".equals(r.get("normative_level")) && "unmeasured".equals(r.get("effect"))), "guidance is not a mandatory guarantee or a measured effect");
        return count;
    }
}
