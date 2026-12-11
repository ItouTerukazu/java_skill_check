package jp.automation.javaskill;

import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Checks metric denominators and absence/candidate/experimental semantics independently. */
final class ProductRuleEvaluationTest {
    private int count;
    private void check(boolean ok) { if (!ok) throw new AssertionError("evaluation contract"); count++; }
    private void reject(Runnable call) {
        try { call.run(); } catch (IllegalArgumentException expected) { count++; return; }
        throw new AssertionError("invalid oracle or report accepted");
    }
    private static Map<String, Object> label(String id, String expected) { return obj("id", id, "expected", expected, "reason", "independent fixture"); }
    private static Map<String, Object> module(String status, String current) { return obj("status", status, "implementation_applicability", current); }
    int verify() {
        var labels = List.<Object>of(label("A", "applicable"), label("B", "applicable"), label("C", "not_applicable"),
                label("D", "not_applicable"), label("E", "not_applicable"), label("F", "unknown"), label("G", "unknown"));
        var r = ProductRuleEvaluation.score(labels, Map.of("A", "applicable", "B", "unknown", "C", "applicable", "D", "not_applicable", "E", "deferred", "F", "applicable", "G", "unknown"));
        check(number(r.get("tp")) == 1 && number(r.get("fp")) == 1 && number(r.get("tn")) == 1 && number(r.get("fn")) == 1);
        check(number(r.get("negative_abstentions")) == 1 && number(r.get("definite_predictions_on_unknown_labels")) == 1);
        check(number(r.get("deferred_predictions")) == 1 && number(r.get("known_labels")) == 5 && number(r.get("unknown_labels")) == 2);
        check(Double.valueOf(0.5).equals(r.get("precision")) && Double.valueOf(0.5).equals(r.get("recall")) && Double.valueOf(0.5).equals(r.get("f1")));
        check(Double.valueOf(0.6).equals(r.get("known_label_decisive_coverage")));
        check(Double.valueOf(3.0 / 7).equals(r.get("exact_state_agreement")));
        var unscored = ProductRuleEvaluation.score(List.of(label("A", "unknown")), Map.of("A", "unknown"));
        check(unscored.get("precision") == null && unscored.get("recall") == null && unscored.get("f1") == null && unscored.get("known_label_decisive_coverage") == null);
        check("not_applicable".equals(ProductRuleEvaluation.prediction(module("applicable", "not_applicable"), obj("implementation_applicability", "not_applicable", "purpose", "candidate_evaluation"))));
        check("not_applicable".equals(ProductRuleEvaluation.prediction(module("unknown", "not_applicable"), null)));
        check("unknown".equals(ProductRuleEvaluation.prediction(module("unknown", "unknown"), null)));
        check("deferred".equals(ProductRuleEvaluation.prediction(module("experimental", "applicable"), null)));
        reject(() -> ProductRuleEvaluation.prediction(module("applicable", "applicable"), null));
        reject(() -> ProductRuleEvaluation.score(List.of(), Map.of()));
        reject(() -> ProductRuleEvaluation.score(List.of(label("A", "applicable")), Map.of()));
        reject(() -> ProductRuleEvaluation.score(List.of(label("A", "applicable"), label("A", "unknown")), Map.of("A", "applicable")));
        reject(() -> ProductRuleEvaluation.score(List.of(label("A", "pass")), Map.of("A", "applicable")));
        return count;
    }
}
