package jp.automation.javaskill;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.concurrent.TimeUnit;

import static jp.automation.javaskill.JsonValues.*;

/** Independent expected values ported from the former Node assessment/evidence tests. */
public final class ComparisonEvidenceContractTest {
    private static int count;
    private static final List<String> GATES = List.of("requirements", "license", "security", "compatibility", "operability", "maturity");
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        count++;
    }
    private static Map<String, Object> gate(String state) {
        return obj("status", state, "reason", "synthetic", "evidence", state.equals("unknown") ? List.of() : List.of("fixture"));
    }
    private static Map<String, Object> score(Integer value, String basis) {
        return obj("value", value, "basis", basis, "reason", "synthetic", "evidence", value == null ? List.of() : List.of("fixture"));
    }
    private static Map<String, Object> candidate(String id, String kind, String version, boolean known) {
        var gates = obj();
        for (String key : GATES) gates.put(key, gate(known ? "pass" : "unknown"));
        return obj("id", id, "kind", kind, "version", version, "description", "synthetic only", "gates", gates,
                "scores", obj("fit", score(known ? 3 : null, known ? "documented" : "unknown"),
                        "cost", score(known ? 3 : null, known ? "estimated" : "unknown")));
    }
    private static Map<String, Object> assessment() {
        return obj("schema_version", 1, "objective", "synthetic comparison", "baseline_id", "existing",
                "criteria", List.of(obj("id", "fit", "definition", "fit", "weight", 70), obj("id", "cost", "definition", "cost", "weight", 30)),
                "candidates", new ArrayList<>(List.of(candidate("existing", "retain", "fixture-v1", true), candidate("new-library", "adopt", null, false))));
    }
    private static Map<String, Object> candidateAt(Map<String, Object> input, int index) {
        return map(list(input.get("candidates")).get(index));
    }
    private static Map<String, Object> gateAt(Map<String, Object> input, String id) {
        return map(map(candidateAt(input, 0).get("gates")).get(id));
    }
    private static Map<String, Object> scoreAt(Map<String, Object> input, String id) {
        return map(map(candidateAt(input, 0).get("scores")).get(id));
    }
    private static Map<String, Object> compare(Map<String, Object> input) {
        return new LibraryComparisonService().compare(input);
    }
    private static void rejects(Consumer<Map<String, Object>> mutate) {
        var input = assessment(); mutate.accept(input);
        try { compare(input); }
        catch (IllegalArgumentException expected) { count++; return; }
        throw new AssertionError("invalid library input accepted");
    }
    private static double numeric(Object value) { return ((Number) value).doubleValue(); }
    private static void comparison() {
        var a = assessment(); var result = compare(a);
        var first = candidateAt(result, 0); var second = candidateAt(result, 1);
        check("eligible".equals(first.get("eligibility")) && numeric(first.get("weighted_score")) == 60 && Boolean.TRUE.equals(first.get("contains_estimates")), "old baseline eligible");
        check("pending".equals(second.get("eligibility")) && second.get("weighted_score") == null && numeric(map(second.get("score_interval")).get("min")) == 0 && numeric(map(second.get("score_interval")).get("max")) == 100, "old unknown adoption pending");
        check(!result.containsKey("winner") && !result.containsKey("selected"), "no automatic adoption");
        gateAt(a, "license").put("status", "fail"); scoreAt(a, "fit").put("value", 5); scoreAt(a, "cost").put("value", 5);
        first = candidateAt(compare(a), 0);
        check("blocked".equals(first.get("eligibility")) && first.get("weighted_score") == null && numeric(map(first.get("score_interval")).get("max")) == 100, "failed gate cannot be offset");
        a = assessment(); map(candidateAt(a, 0).get("scores")).put("cost", score(null, "unknown")); first = candidateAt(compare(a), 0);
        check(first.get("weighted_score") == null && numeric(map(first.get("score_interval")).get("min")) == 42 && numeric(map(first.get("score_interval")).get("max")) == 72, "unknown score interval");
        a = assessment(); gateAt(a, "security").put("status", "unknown"); check(candidateAt(compare(a), 0).get("weighted_score") == null, "unknown gate prevents score");
        a = assessment(); second = candidateAt(a, 1); first = candidateAt(a, 0); second.put("version", "synthetic-v1"); second.put("gates", first.get("gates")); second.put("scores", first.get("scores"));
        check(numeric(candidateAt(compare(a), 1).get("weighted_score")) == 60, "new library eligible with version and evidence");
        rejects(x -> candidateAt(x, 1).put("gates", candidateAt(x, 0).get("gates")));
        rejects(x -> gateAt(x, "security").put("evidence", List.of()));
        rejects(x -> scoreAt(x, "fit").put("evidence", List.of()));
        rejects(x -> map(list(x.get("criteria")).get(0)).put("weight", 99));
        rejects(x -> map(candidateAt(x, 0).get("scores")).remove("cost"));
        rejects(x -> list(x.get("candidates")).add(candidateAt(x, 0)));
        rejects(x -> x.put("baseline_id", "not-found"));
        rejects(x -> map(map(candidateAt(x, 1).get("scores")).get("fit")).put("value", 0));
        rejects(x -> x.remove("baseline_id"));
        rejects(x -> x.put("unexpected", true));
        rejects(x -> candidateAt(x, 1).put("kind", "invented"));
        rejects(x -> candidateAt(x, 0).put("version", " "));
        rejects(x -> gateAt(x, "security").put("reason", " "));
        rejects(x -> gateAt(x, "security").put("evidence", List.of("fixture", "fixture")));
        rejects(x -> scoreAt(x, "fit").put("evidence", List.of(42)));
        rejects(x -> scoreAt(x, "fit").remove("value"));
        rejects(x -> map(candidateAt(x, 0).get("gates")).put("other", gate("pass")));
        rejects(x -> map(candidateAt(x, 0).get("scores")).put("other", score(5, "measured")));
    }
    private static String digest(String content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
    }
    private static Map<String, Object> report(String path, String hash) {
        return obj("schema_version", 2, "ontology_version", "0.5.0", "claimed_revision", "example",
                "checks", new ArrayList<>(List.of(obj("id", "VERIFY-05", "claimed_result", "pass", "evidence", new ArrayList<>(List.of(obj("path", path, "sha256", hash)))))));
    }
    private static Map<String, Object> firstCheck(Map<String, Object> report) { return map(list(report.get("checks")).get(0)); }
    private static Map<String, Object> attachment(Map<String, Object> report) { return map(list(firstCheck(report).get("evidence")).get(0)); }
    private static void write(Path file, Object json) throws Exception { Files.writeString(file, Json.stringify(json)); }
    private record Invocation(int code, String stdout, String stderr) {}
    private static Invocation invoke(Path root, String... args) throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        if (!Files.isRegularFile(java)) java = java.resolveSibling("java.exe");
        if (!Files.isRegularFile(java)) throw new AssertionError("same JDK launcher missing");
        Path classes = Path.of(Cli.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var values = new ArrayList<>(List.of(java.toString(), "-cp", classes.toString(), Cli.class.getName(),
                "--knowledge-root", root.toString()));
        values.addAll(List.of(args));
        Path out = root.resolve("stdout.json"); Path err = root.resolve("stderr.json");
        Process process = new ProcessBuilder(values).redirectOutput(out.toFile()).redirectError(err.toFile()).start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly(); process.waitFor(5, TimeUnit.SECONDS);
            throw new AssertionError("CLI subprocess timed out: " + List.of(args));
        }
        return new Invocation(process.exitValue(), Files.readString(out, StandardCharsets.UTF_8),
                Files.readString(err, StandardCharsets.UTF_8));
    }
    private static void utf8(Path root) throws Exception {
        String objective = "日本語の比較結果 😀";
        var input = assessment();
        input.put("objective", objective);
        Path file = root.resolve("utf8-assessment.json");
        write(file, input);
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        try (var stdout = new PrintStream(out, false, StandardCharsets.US_ASCII);
             var stderr = new PrintStream(err, false, StandardCharsets.US_ASCII)) {
            int exit = Cli.run(List.of("--knowledge-root", root.toString(), "library", "compare", "--assessment", file.toString()), stdout, stderr);
            check(exit == 0 && err.size() == 0, "ASCII console accepts UTF-8 success output");
            check(objective.equals(map(Json.parse(out.toString(StandardCharsets.UTF_8))).get("objective")), "Japanese and supplementary character preserved in stdout");
            out.reset(); err.reset();
            exit = Cli.run(List.of("--knowledge-root", root.toString(), "不明な命令"), stdout, stderr);
            check(exit == 2 && out.size() == 0, "ASCII console accepts UTF-8 error output");
            check(str(map(Json.parse(err.toString(StandardCharsets.UTF_8))).get("error")).contains("不明な命令"), "Japanese preserved in stderr");
        }
    }
    private static void evidence(Path root) throws Exception {
        write(root.resolve("ontology.json"), obj("version", "0.5.0", "modules", List.of(obj("path", "modules/fixture.json", "rule_ids", List.of("VERIFY-05")))));
        Path input = root.resolve("assessment.json"); write(input, assessment());
        var inv = invoke(root, "library", "compare", "--assessment", input.toString());
        check(inv.code() == 0 && inv.stderr().isEmpty() && list(map(Json.parse(inv.stdout())).get("candidates")).size() == 2, "old CLI assessment");
        inv = invoke(root, "library", "compare", "--unknown", input.toString());
        check(inv.code() == 2 && inv.stdout().isEmpty() && map(Json.parse(inv.stderr())).containsKey("error"), "old CLI rejects bad option");
        Files.writeString(root.resolve("log.txt"), "good\n"); String sha = digest("good\n"); Path proof = root.resolve("report.json");
        write(proof, report("log.txt", sha));
        inv = invoke(root, "evidence-verify", "--results", proof.toString(), "--root", root.toString());
        var result = map(Json.parse(inv.stdout()));
        check(inv.code() == 0 && "integrity_checked".equals(result.get("result")) && number(result.get("evidence_files_verified")) == 1 && "not_run".equals(map(list(result.get("rows")).get(0)).get("semantic_verification")), "old digest matches, no semantics");
        write(proof, report("log.txt", digest("other")));
        inv = invoke(root, "evidence-verify", "--results", proof.toString(), "--root", root.toString());
        check(inv.code() == 1 && "invalid_evidence".equals(map(Json.parse(inv.stdout())).get("result")), "old digest mismatch exit 1");
        for (String path : List.of("../outside", "missing.log", "/etc/passwd", "./log.txt", "sub/../log.txt", "sub//log.txt")) {
            write(proof, report(path, sha)); inv = invoke(root, "evidence-verify", "--results", proof.toString(), "--root", root.toString());
            check(inv.code() == 1 && "invalid_evidence".equals(map(Json.parse(inv.stdout())).get("result")), "unsafe path: " + path);
        }
        List<Consumer<Map<String, Object>>> mutations = List.of(
                p -> firstCheck(p).put("id", "VERIFY-99"), p -> firstCheck(p).put("evidence", List.of()),
                p -> list(p.get("checks")).add(firstCheck(p)), p -> p.put("ontology_version", "0.2.0"),
                p -> p.put("claimed_revision", "revision with spaces"), p -> p.put("extra", true),
                p -> firstCheck(p).put("extra", true), p -> attachment(p).put("extra", true),
                p -> attachment(p).put("path", "log name"), p -> attachment(p).put("sha256", "invalid"));
        for (var mutate : mutations) {
            var p = report("log.txt", sha); mutate.accept(p); write(proof, p);
            inv = invoke(root, "evidence-verify", "--results", proof.toString(), "--root", root.toString());
            check(inv.code() == 2 && inv.stdout().isEmpty() && map(Json.parse(inv.stderr())).containsKey("error"), "malformed proof must exit 2");
        }
    }
    public static void main(String[] args) throws Exception {
        comparison(); Path root = Files.createTempDirectory("comparison-evidence-contract-");
        try { evidence(root); utf8(root); }
        finally { try (var files = Files.walk(root)) { for (Path file : files.sorted((a,b) -> b.getNameCount() - a.getNameCount()).toList()) Files.deleteIfExists(file); } }
        System.out.println("ComparisonEvidenceContractTest passed=" + count);
    }
}
