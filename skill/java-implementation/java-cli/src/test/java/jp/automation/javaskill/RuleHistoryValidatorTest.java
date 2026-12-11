package jp.automation.javaskill;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Independent lifecycle oracle; history validation must not read module bodies. */
public final class RuleHistoryValidatorTest {
    private static int passed;
    private static final class Fixture implements KnowledgeRepository {
        final Map<String, Object> manifest = obj("version", "0.5.0", "rule_history_file", "rule-history.json");
        final Map<String, Object> descriptor = obj("rule_ids", List.of("R-02", "R-03"));
        final Map<String, Object> baseline = obj("version", "0.3.0", "source_revision", "a".repeat(40),
                "reason", "observed baseline", "rule_ids", List.of("R-01", "R-02"));
        final Map<String, Object> retirement = obj("id", "R-01", "reason", "replaced", "replacement_id", "R-03");
        final Map<String, Object> step = obj("version", "0.4.0", "source_revision", "b".repeat(40),
                "reason", "replacement", "added_rule_ids", List.of("R-03"), "retired_rules", List.of(retirement));
        final Map<String, Object> last = obj("version", "0.5.0", "source_revision", "c".repeat(40),
                "reason", "no ID changes", "added_rule_ids", List.of(), "retired_rules", List.of());
        final Map<String, Object> history = obj("schema_version", 2, "version", "0.5.0", "baseline", baseline,
                "transitions", List.of(step, last));
        @Override public Map<String, Object> manifest() { return manifest; }
        @Override public List<Map<String, Object>> descriptors() { return List.of(descriptor); }
        @Override public Map<String, Object> module(String path) { throw new AssertionError("historical body loaded"); }
        @Override public Object reference(String path) throws IOException {
            if (!path.equals("rule-history.json")) throw new IOException("unexpected reference: " + path);
            return history;
        }
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        passed++;
    }
    private static void reject(java.util.function.Consumer<Fixture> change) throws IOException {
        Fixture fixture = new Fixture();
        change.accept(fixture);
        try { new RuleHistoryValidator(fixture).validate(); }
        catch (IllegalArgumentException expected) { passed++; return; }
        throw new AssertionError("invalid lifecycle accepted");
    }
    public static void main(String[] args) throws IOException {
        var report = new RuleHistoryValidator(new Fixture()).validate();
        check(number(report.get("live_rules")) == 2, "live count");
        check(number(report.get("historical_ids")) == 3, "historical count");
        check(number(report.get("retired_rules")) == 1, "retired count");
        reject(f -> f.manifest.put("rule_history_file", "old-history.json"));
        reject(f -> f.history.put("version", "0.4.0"));
        reject(f -> f.history.put("schema_version", 1));
        reject(f -> f.baseline.put("rule_ids", List.of("R-01", "R-01")));
        reject(f -> f.baseline.put("source_revision", "unknown"));
        reject(f -> f.step.put("version", "0.3.0"));
        reject(f -> f.last.put("version", "0.6.0"));
        reject(f -> f.last.put("added_rule_ids", List.of("R-01")));
        reject(f -> f.step.put("added_rule_ids", List.of("R-03", "R-03")));
        reject(f -> f.retirement.put("id", "R-99"));
        reject(f -> f.retirement.put("replacement_id", "R-99"));
        reject(f -> f.retirement.put("replacement_id", "R-01"));
        reject(f -> f.retirement.put("reason", ""));
        reject(f -> f.step.put("retired_rules", List.of(f.retirement, f.retirement)));
        reject(f -> f.descriptor.put("rule_ids", List.of("R-02")));
        reject(f -> f.descriptor.put("rule_ids", List.of("R-02", "R-03", "R-99")));
        reject(f -> f.descriptor.put("rule_ids", List.of("R-02", "R-02", "R-03")));
        Fixture noReplacement = new Fixture();
        noReplacement.retirement.put("replacement_id", null);
        check(number(new RuleHistoryValidator(noReplacement).validate().get("retired_rules")) == 1, "retirement without successor");
        System.out.println("RuleHistoryValidatorTest passed=" + passed);
    }
}
