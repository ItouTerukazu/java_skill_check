package jp.automation.javaskill;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/**
 * Non-compensatory library evaluation: scores never override failed gates.
 * Candidate evidence is declared, not independently verified by this service.
 */
public final class LibraryComparisonService {
    private static final List<String> GATES = List.of(
            "requirements", "license", "security", "compatibility", "operability", "maturity");

    public Map<String, Object> compare(Object assessment) {
        Map<String, Object> input = map(assessment);
        keys(input, "schema_version", "objective", "baseline_id", "criteria", "candidates");
        // Assessment schema is separate from the ontology schema; v1 here is
        // deliberate and does not imply ontology-v1 compatibility.
        require(number(input.get("schema_version")) == 1,
                "library-assessment schema v1 required");
        String objective = boundedText(input.get("objective"));
        Object baseline = input.get("baseline_id");
        if (baseline != null) identifier(baseline);
        List<Object> rawCriteria = list(input.get("criteria"));
        List<Object> candidates = list(input.get("candidates"));
        require(!rawCriteria.isEmpty() && rawCriteria.size() <= 20
                        && candidates.size() >= 2 && candidates.size() <= 100,
                "comparison requires criteria and at least two alternatives");

        Map<String, Integer> weights = new LinkedHashMap<>();
        int totalWeight = 0;
        for (Object raw : rawCriteria) {
            Map<String, Object> criterion = map(raw);
            keys(criterion, "id", "definition", "weight");
            String id = identifier(criterion.get("id"));
            boundedText(criterion.get("definition"));
            int weight = number(criterion.get("weight"));
            require(weight > 0 && weight <= 100 && weights.putIfAbsent(id, weight) == null,
                    "invalid or duplicate assessment criterion");
            totalWeight += weight;
        }
        require(totalWeight == 100, "criterion weights must sum to 100");

        List<Object> results = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Object raw : candidates) {
            Map<String, Object> candidate = map(raw);
            keys(candidate, "id", "kind", "version", "description", "gates", "scores");
            String id = identifier(candidate.get("id"));
            String kind = str(candidate.get("kind"));
            require(List.of("retain", "reuse", "improve", "adopt", "custom").contains(kind), "invalid candidate kind");
            boundedText(candidate.get("description"));
            Object version = candidate.get("version");
            if (version != null) boundedText(version);
            require(seen.add(id), "duplicate comparison candidate");
            Map<String, Object> gates = map(candidate.get("gates"));
            require(gates.keySet().equals(Set.copyOf(GATES)), "unexpected or missing gate");
            List<String> failures = new ArrayList<>();
            List<String> missing = new ArrayList<>();
            for (String key : GATES) {
                Map<String, Object> gate = map(gates.get(key));
                keys(gate, "status", "reason", "evidence");
                boundedText(gate.get("reason"));
                List<String> refs = evidenceList(gate.get("evidence"));
                String status = str(gate.get("status"));
                require(List.of("pass", "fail", "unknown").contains(status),
                        "invalid gate status for " + key);
                if (status.equals("fail")) failures.add(key);
                if (status.equals("unknown")) missing.add(key);
                if (!status.equals("unknown")) {
                    require(!refs.isEmpty(),
                            "gate outcome requires evidence: " + key);
                }
            }
            String eligibility = !failures.isEmpty() ? "blocked"
                    : !missing.isEmpty() ? "pending" : "eligible";
            Map<String, Object> scores = map(candidate.get("scores"));
            require(scores.keySet().equals(weights.keySet()), "unexpected or missing score criterion");
            int lower = 0;
            int upper = 0;
            boolean complete = true;
            boolean estimated = false;
            for (var criterion : weights.entrySet()) {
                Map<String, Object> score = map(scores.get(criterion.getKey()));
                keys(score, "value", "basis", "reason", "evidence");
                boundedText(score.get("reason"));
                List<String> refs = evidenceList(score.get("evidence"));
                String basis = str(score.get("basis"));
                require(List.of("unknown", "measured", "documented", "estimated").contains(basis),
                        "invalid score evidence basis");
                if (score.get("value") == null) {
                    require(basis.equals("unknown"), "missing score must have unknown basis");
                    upper += criterion.getValue() * 5;
                    complete = false;
                } else {
                    int value = number(score.get("value"));
                    require(value >= 0 && value <= 5 && !basis.equals("unknown")
                                    && !refs.isEmpty(),
                            "measured or documented score requires evidence");
                    lower += criterion.getValue() * value;
                    upper += criterion.getValue() * value;
                    estimated |= basis.equals("estimated");
                }
            }
            if ("adopt".equals(kind) && version == null
                    && eligibility.equals("eligible")) {
                throw invalid("an adopted library must identify its target version");
            }
            results.add(obj("id", id, "kind", candidate.get("kind"), "version", version,
                    "eligibility", eligibility,
                    "failed_gates", failures, "unknown_gates", missing,
                    "score_interval", obj("min", lower / 5.0, "max", upper / 5.0),
                    "weighted_score", eligibility.equals("eligible") && complete ? lower / 5.0 : null,
                    "contains_estimates", estimated));
        }
        if (baseline != null) require(seen.contains(baseline), "unknown baseline candidate");
        return obj("objective", objective, "baseline_id", baseline,
                "candidates", results,
                "notice", "Scores are declared, never independently verified, and cannot compensate for failed or unknown gates");
    }
    private static String boundedText(Object value) {
        String text = str(value);
        require(text.length() <= 8192, "assessment text too long");
        return text;
    }

    private static String identifier(Object value) {
        String id = boundedText(value);
        require(id.matches("[a-z][a-z0-9-]*"), "invalid assessment identifier");
        return id;
    }

    private static List<String> evidenceList(Object value) {
        List<String> refs = strings(value);
        require(refs.size() <= 100 && new HashSet<>(refs).size() == refs.size(),
                "too many or duplicate evidence references");
        refs.forEach(LibraryComparisonService::boundedText);
        return refs;
    }
}
