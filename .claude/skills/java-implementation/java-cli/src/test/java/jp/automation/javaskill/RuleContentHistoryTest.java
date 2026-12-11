package jp.automation.javaskill;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Independent digest vector and lifecycle rejection cases. */
public final class RuleContentHistoryTest {
    private static int passed;
    private static final String A = "a".repeat(64), B = "b".repeat(64), C = "c".repeat(64);
    private static final class Fixture implements KnowledgeRepository {
        final Map<String, Object> manifest = obj("version", "0.6.0", "rule_content_file", "rule-content-history.json");
        final Map<String, Object> baseline = obj("version", "0.5.0", "source_revision", "a".repeat(40),
                "reason", "baseline", "fingerprints", obj("R-01", A, "R-02", B));
        final Map<String, Object> changed = obj("id", "R-01", "before_sha256", A, "after_sha256", C, "reason", "changed");
        final Map<String, Object> retired = obj("id", "R-02", "before_sha256", B, "after_sha256", null, "reason", "retired");
        final Map<String, Object> added = obj("id", "R-03", "before_sha256", null, "after_sha256", A, "reason", "added");
        final Map<String, Object> step = obj("version", "0.6.0", "source_revision", "b".repeat(40),
                "reason", "revision", "changes", List.of(changed, retired, added));
        final Map<String, Object> history = obj("schema_version", 2, "version", "0.6.0", "algorithm", "sha256-utf16-framed-v1",
                "baseline", baseline, "transitions", List.of(step));
        final Map<String, String> actual = new java.util.LinkedHashMap<>(Map.of("R-01", C, "R-03", A));
        @Override public Map<String, Object> manifest() { return manifest; }
        @Override public List<Map<String, Object>> descriptors() { throw new AssertionError("unnecessary descriptor read"); }
        @Override public Map<String, Object> module(String path) { throw new AssertionError("unnecessary module read"); }
        @Override public Object reference(String path) throws IOException {
            if (!path.equals("rule-content-history.json")) throw new IOException(path);
            return history;
        }
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        passed++;
    }
    private static void reject(java.util.function.Consumer<Fixture> mutation) throws IOException {
        var f = new Fixture(); mutation.accept(f);
        try { new RuleContentHistory(f).validate(f.actual); }
        catch (IllegalArgumentException expected) { passed++; return; }
        throw new AssertionError("invalid content history accepted");
    }
    public static void main(String[] args) throws IOException {
        var vector = obj("x", "日本語😀", "a", Arrays.asList(true, false, null));
        check(RuleContentHistory.digest(vector).equals("050eee83815f5602350ddea1405cb65122541745bc5fc1bac07f3bf78a92c340"), "independent Unicode vector");
        check(RuleContentHistory.digest(vector).equals(RuleContentHistory.digest(obj("a", Arrays.asList(true, false, null), "x", "日本語😀"))), "object order independent");
        check(!RuleContentHistory.digest(List.of("a", "bc")).equals(RuleContentHistory.digest(List.of("ab", "c"))), "framing separates strings");
        var d = obj("id", "module", "layer", "core", "activation", obj("op", "const", "value", true));
        var rule = obj("id", "R-01", "version", "0.5.0", "evidence_refs", List.of("source"));
        String initial = RuleContentHistory.fingerprint(d, rule);
        rule.put("version", "0.6.0");
        check(initial.equals(RuleContentHistory.fingerprint(d, rule)), "version-only change excluded");
        rule.put("evidence_refs", List.of("other"));
        check(!initial.equals(RuleContentHistory.fingerprint(d, rule)), "evidence reference change detected");
        rule.put("evidence_refs", List.of("source"));
        d.put("activation", obj("op", "const", "value", false));
        check(!initial.equals(RuleContentHistory.fingerprint(d, rule)), "module activation change detected");
        var f = new Fixture();
        var result = new RuleContentHistory(f).validate(f.actual);
        check(number(result.get("live_fingerprints")) == 2 && number(result.get("changed")) == 1
                && number(result.get("added")) == 1 && number(result.get("retired")) == 1, "replay change/add/retire");
        reject(x -> x.manifest.put("rule_content_file", "old.json"));
        reject(x -> x.history.put("algorithm", "unknown"));
        reject(x -> x.history.put("version", "0.5.0"));
        reject(x -> x.step.put("source_revision", "unknown"));
        reject(x -> x.step.put("version", "0.5.0"));
        reject(x -> x.step.put("version", "0.7.0"));
        reject(x -> x.changed.put("before_sha256", B));
        reject(x -> x.changed.put("after_sha256", A));
        reject(x -> x.changed.put("reason", ""));
        reject(x -> x.changed.put("after_sha256", "invalid"));
        reject(x -> x.step.put("changes", List.of(x.changed, x.changed)));
        reject(x -> x.actual.put("R-01", B));
        reject(x -> x.actual.remove("R-03"));
        reject(x -> x.actual.put("R-04", C));
        reject(x -> {
            x.manifest.put("version", "0.7.0"); x.history.put("version", "0.7.0");
            x.history.put("transitions", List.of(x.step, obj("version", "0.7.0", "source_revision", "c".repeat(40),
                    "reason", "illegal resurrection", "changes", List.of(obj("id", "R-02", "before_sha256", null, "after_sha256", B, "reason", "reuse")))));
        });
        try { RuleContentHistory.digest(1); throw new AssertionError("numeric contract silently accepted"); }
        catch (IllegalArgumentException expected) { passed++; }
        try { RuleContentHistory.digest("\ud800"); throw new AssertionError("invalid surrogate accepted"); }
        catch (IllegalArgumentException expected) { passed++; }
        System.out.println("RuleContentHistoryTest passed=" + passed);
    }
}
