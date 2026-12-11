package jp.automation.javaskill;

import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Replays the ID lifecycle without loading historical rule bodies. */
public final class RuleHistoryValidator {
    private final KnowledgeRepository repository;
    private final VersionComparator versions;

    public RuleHistoryValidator(KnowledgeRepository repository) {
        this.repository = java.util.Objects.requireNonNull(repository);
        this.versions = new NumericVersionComparator();
    }

    public Map<String, Object> validate() throws IOException {
        Map<String, Object> manifest = repository.manifest();
        require("rule-history.json".equals(manifest.get("rule_history_file")), "invalid rule history pointer");
        Map<String, Object> history = map(repository.reference("rule-history.json"));
        keys(history, "schema_version", "version", "baseline", "transitions");
        require(number(history.get("schema_version")) == 2, "rule history requires schema v2");
        String current = str(manifest.get("version"));
        require(current.equals(history.get("version")), "rule history version drift");
        Map<String, Object> baseline = map(history.get("baseline"));
        keys(baseline, "version", "source_revision", "reason", "rule_ids");
        String previous = metadata(baseline);
        Set<String> live = ids(baseline.get("rule_ids"));
        require(!live.isEmpty(), "empty rule history baseline");
        Set<String> ever = new HashSet<>(live);
        int retired = 0;
        List<Object> transitions = list(history.get("transitions"));
        for (Object raw : transitions) {
            Map<String, Object> step = map(raw);
            keys(step, "version", "source_revision", "reason", "added_rule_ids", "retired_rules");
            String version = metadata(step);
            require(versions.compare(version, previous).orElse(0) > 0, "rule history versions must strictly increase");
            Set<String> added = ids(step.get("added_rule_ids"));
            for (String id : added) require(ever.add(id), "rule ID reused: " + id);
            Set<String> removed = new HashSet<>();
            for (Object item : list(step.get("retired_rules"))) {
                Map<String, Object> removal = map(item);
                keys(removal, "id", "reason", "replacement_id");
                String id = ruleId(removal.get("id"));
                str(removal.get("reason"));
                require(live.contains(id) && removed.add(id), "unknown or duplicate retired rule: " + id);
            }
            live.removeAll(removed);
            live.addAll(added);
            for (Object item : list(step.get("retired_rules"))) {
                Map<String, Object> removal = map(item);
                if (removal.get("replacement_id") != null) {
                    String replacement = ruleId(removal.get("replacement_id"));
                    require(live.contains(replacement), "replacement must be live after the transition: " + replacement);
                }
            }
            retired += removed.size();
            previous = version;
        }
        require(previous.equals(current), "rule history does not reach current ontology version");
        Set<String> indexed = new LinkedHashSet<>();
        for (Map<String, Object> descriptor : repository.descriptors()) {
            for (String id : ids(descriptor.get("rule_ids"))) require(indexed.add(id), "duplicate indexed rule: " + id);
        }
        Set<String> missing = new LinkedHashSet<>(live);
        missing.removeAll(indexed);
        Set<String> unexpected = new LinkedHashSet<>(indexed);
        unexpected.removeAll(live);
        require(missing.isEmpty() && unexpected.isEmpty(),
                "rule history/index mismatch; missing=" + missing + ", unexpected=" + unexpected);
        return obj("live_rules", live.size(), "historical_ids", ever.size(), "retired_rules", retired,
                "transitions", transitions.size(), "scope", "ID lifecycle only; source revisions are recorded, not fetched or authenticated");
    }

    private static String metadata(Map<String, Object> entry) {
        String version = str(entry.get("version"));
        require(version.matches("[0-9]+\\.[0-9]+\\.[0-9]+"), "invalid rule history version");
        require(str(entry.get("source_revision")).matches("[0-9a-f]{40}"), "invalid source revision");
        str(entry.get("reason"));
        return version;
    }

    private static Set<String> ids(Object raw) {
        Set<String> result = new LinkedHashSet<>();
        for (Object id : list(raw)) require(result.add(ruleId(id)), "duplicate rule history ID: " + id);
        return result;
    }

    private static String ruleId(Object raw) {
        String id = str(raw);
        require(id.matches("[A-Z][A-Z0-9]*-\\d{2,}"), "invalid rule history ID: " + id);
        return id;
    }
}
