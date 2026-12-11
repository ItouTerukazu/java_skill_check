package jp.automation.javaskill;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Offline P1 evaluation of explicitly labeled rules; never part of the production CLI. */
public final class ProductRuleEvaluation {
    private static final Set<String> STATES = Set.of("applicable", "not_applicable", "unknown");
    private static final Set<String> PREDICTIONS = Set.of("applicable", "not_applicable", "unknown", "deferred");
    private ProductRuleEvaluation() {}

    public static Map<String, Object> evaluate(KnowledgeRepository repository, Map<String, Object> oracle) throws IOException {
        keys(oracle, "schema_version", "ontology_version", "repository", "revision", "scope", "oracle_method", "context", "labels");
        require(number(oracle.get("schema_version")) == 1, "unsupported evaluation schema");
        require(repository.manifest().get("version").equals(oracle.get("ontology_version")), "oracle ontology version mismatch");
        for (String field : List.of("repository", "scope", "oracle_method")) str(oracle.get(field));
        require(str(oracle.get("revision")).matches("[0-9a-f]{40}"), "oracle must pin a commit SHA");
        var evaluator = new TrivalentRuleConditionEvaluator(new NumericVersionComparator());
        var validator = new ContextValidator(repository);
        var planner = new ModulePlanner(repository, validator, evaluator);
        var service = new RuleSelectionService(repository, validator, planner, evaluator, new ProjectPolicyService(repository, evaluator));
        // All rows in activated modules are returned, even when a rule predicate is false.
        var report = service.select(oracle.get("context"), null, true, false);
        var modules = new HashMap<String, Map<String, Object>>();
        for (Object raw : list(map(report.get("module_plan")).get("modules"))) {
            var m = map(raw);
            require(modules.put(str(m.get("id")), m) == null, "duplicate plan module");
        }
        var owners = new HashMap<String, Map<String, Object>>();
        for (var d : repository.descriptors()) {
            var m = modules.get(str(d.get("id")));
            require(m != null, "missing module plan");
            for (String id : strings(d.get("rule_ids"))) require(owners.put(id, m) == null, "duplicate indexed rule");
        }
        var rows = new HashMap<String, Map<String, Object>>();
        for (Object raw : list(report.get("rows"))) {
            var row = map(raw); String id = str(row.get("id"));
            require(owners.containsKey(id) && rows.put(id, row) == null, "unknown or duplicate selected rule");
            require("not_run".equals(row.get("validation_status")), "selection is not product verification");
        }
        var predictions = new HashMap<String, String>();
        for (var entry : owners.entrySet()) {
            var m = entry.getValue(); String id = entry.getKey(); var row = rows.get(id);
            predictions.put(id, prediction(m, row));
        }
        var result = score(list(oracle.get("labels")), predictions);
        return obj("ontology_version", oracle.get("ontology_version"), "repository", oracle.get("repository"),
                "revision", oracle.get("revision"), "scope", oracle.get("scope"), "oracle_method", oracle.get("oracle_method"),
                "scenario", "current_implementation_only", "evaluation", result,
                "notice", "Only labeled rule IDs are scored. Labels are reviewer claims, not independently authenticated. No product build or semantic verification is implied.");
    }

    static String prediction(Map<String, Object> module, Map<String, Object> row) {
        if (row != null) return str(row.get("implementation_applicability"));
        require(!"applicable".equals(module.get("status")), "missing rule from activated module");
        String state = str(module.get("implementation_applicability"));
        if ("not_applicable".equals(state)) return state;
        if ("experimental".equals(module.get("status"))) return "deferred";
        require("unknown".equals(state), "unexplained absent rule");
        return state;
    }

    static Map<String, Object> score(List<Object> labels, Map<String, String> predictions) {
        require(!labels.isEmpty() && labels.size() <= 5000, "expected 1..5000 labeled rules");
        int tp = 0, fp = 0, tn = 0, fn = 0, negativeAbstentions = 0, uncertainLabels = 0, uncertainDefinite = 0, matches = 0, deferred = 0;
        var seen = new java.util.HashSet<String>(); var detail = new ArrayList<Object>();
        for (Object raw : labels) {
            var label = map(raw); keys(label, "id", "expected", "reason");
            String id = str(label.get("id")), expected = str(label.get("expected")), reason = str(label.get("reason"));
            require(seen.add(id) && STATES.contains(expected), "duplicate rule or invalid expected state: " + id);
            String actual = predictions.get(id);
            require(actual != null && PREDICTIONS.contains(actual), "missing or invalid prediction: " + id);
            if (expected.equals(actual)) matches++;
            if (actual.equals("deferred")) deferred++;
            boolean positive = actual.equals("applicable"), negative = actual.equals("not_applicable");
            if (expected.equals("applicable")) { if (positive) tp++; else fn++; }
            else if (expected.equals("not_applicable")) { if (positive) fp++; else if (negative) tn++; else negativeAbstentions++; }
            else { uncertainLabels++; if (positive || negative) uncertainDefinite++; }
            detail.add(obj("id", id, "expected", expected, "predicted", actual, "reason", reason));
        }
        int known = labels.size() - uncertainLabels;
        long decisiveKnown = detail.stream().map(JsonValues::map).filter(r -> !"unknown".equals(r.get("expected"))
                && Set.of("applicable", "not_applicable").contains(r.get("predicted"))).count();
        return obj("labeled_rules", labels.size(), "known_labels", known, "unknown_labels", uncertainLabels,
                "tp", tp, "fp", fp, "tn", tn, "fn", fn, "negative_abstentions", negativeAbstentions,
                "definite_predictions_on_unknown_labels", uncertainDefinite, "deferred_predictions", deferred,
                "precision", ratio(tp, tp + fp), "recall", ratio(tp, tp + fn), "f1", ratio(2 * tp, 2 * tp + fp + fn),
                "known_label_decisive_coverage", ratio(decisiveKnown, known), "exact_state_agreement", ratio(matches, labels.size()), "rows", detail);
    }

    private static Double ratio(long numerator, long denominator) { return denominator == 0 ? null : (double) numerator / denominator; }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw invalid("usage: ProductRuleEvaluation REFERENCES ORACLE.json");
        var reader = new LocalJsonInput(); var repository = new FileKnowledgeRepository(Path.of(args[0]), reader);
        new OntologyValidator(repository, new TrivalentRuleConditionEvaluator(new NumericVersionComparator())).validate();
        var report = evaluate(repository, map(reader.read(Path.of(args[1]), 2_097_152)));
        System.out.write((Json.stringify(report) + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
