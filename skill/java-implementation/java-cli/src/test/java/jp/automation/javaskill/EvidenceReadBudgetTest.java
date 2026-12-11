package jp.automation.javaskill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Real filesystem tests for cumulative evidence reads, including repeated claims. */
public final class EvidenceReadBudgetTest {
    private static int passed;
    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
        passed++;
    }
    private static final class Repository implements KnowledgeRepository {
        @Override public Map<String, Object> manifest() { return obj("version", "0.5.0"); }
        @Override public List<Map<String, Object>> descriptors() {
            return List.of(obj("rule_ids", List.of("TEST-01", "TEST-02", "TEST-03")));
        }
        @Override public Map<String, Object> module(String path) { throw new AssertionError("unexpected module load"); }
        @Override public Object reference(String path) { throw new AssertionError("unexpected reference load"); }
    }
    private static Map<String, Object> claim(String id, String file, String hash) {
        return obj("id", id, "claimed_result", "pass", "evidence", List.of(obj("path", file, "sha256", hash)));
    }
    private static Map<String, Object> report(List<Map<String, Object>> claims) {
        return obj("schema_version", 2, "ontology_version", "0.5.0", "claimed_revision", "fixture", "checks", claims);
    }
    private static String status(EvidenceVerificationService.Result result, int row) {
        return str(map(list(map(list(result.report().get("rows")).get(row)).get("evidence")).get(0)).get("integrity"));
    }
    private static long count(EvidenceVerificationService.Result result, String key) {
        return ((Number) result.report().get(key)).longValue();
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("evidence-budget-");
        try {
            byte[] data = {1, 2, 3, 4, 5};
            Files.write(root.resolve("log.bin"), data);
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
            var service = new EvidenceVerificationService(new Repository(), new Sha256EvidenceFileIntegrity(), 12);
            var input = report(List.of(claim("TEST-01", "log.bin", sha), claim("TEST-02", "log.bin", sha),
                    claim("TEST-03", "log.bin", sha)));
            var result = service.verify(input, root);
            check(result.exitCode() == 1, "repeated references exhaust the report budget");
            check(status(result, 0).equals("verified") && status(result, 1).equals("verified"), "first two reads verified");
            check(status(result, 2).equals("budget_exceeded"), "unread evidence never succeeds");
            check(count(result, "evidence_bytes_read") == 10, "actual bytes counted across checks");
            check(count(result, "evidence_files_budget_exceeded") == 1, "budget status counted");
            check(count(result, "evidence_files_invalid") == 1, "budget status is invalid evidence");
            check(count(result, "evidence_read_budget_bytes") == 12, "budget reported");
            check(status(service.verify(input, root), 0).equals("verified"), "budget reset per report");
            result = service.verify(report(List.of(claim("TEST-01", "log.bin", "0".repeat(64)),
                    claim("TEST-02", "log.bin", sha), claim("TEST-03", "log.bin", sha))), root);
            check(status(result, 0).equals("mismatch") && status(result, 2).equals("budget_exceeded"), "failed digest charges bytes");
            result = service.verify(report(List.of(claim("TEST-01", "missing.bin", sha), claim("TEST-02", "log.bin", sha))), root);
            check(count(result, "evidence_bytes_read") == 5, "missing file does not charge unread bytes");
            var exact = new EvidenceVerificationService(new Repository(), new Sha256EvidenceFileIntegrity(), 5);
            result = exact.verify(report(List.of(claim("TEST-01", "log.bin", sha))), root);
            check(result.exitCode() == 1 && status(result, 0).equals("budget_exceeded"), "exact exhaustion cannot prove EOF");
            check(count(result, "evidence_bytes_read") == 5, "EOF probe does not exceed budget");
            try (var f = new java.io.RandomAccessFile(root.resolve("large.bin").toFile(), "rw")) {
                f.setLength(16L * 1024 * 1024 + 1);
            }
            result = new EvidenceVerificationService(new Repository(), new Sha256EvidenceFileIntegrity())
                    .verify(report(List.of(claim("TEST-01", "large.bin", sha))), root);
            check(status(result, 0).equals("unavailable_or_unsafe") && count(result, "evidence_bytes_read") == 0, "per-file ceiling preserved");
            check(count(result, "evidence_read_budget_bytes") == 256L * 1024 * 1024, "default report ceiling");
            System.out.println("EvidenceReadBudgetTest passed=" + passed);
        } finally {
            try (var files = Files.walk(root)) {
                for (Path file : files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).toList()) Files.deleteIfExists(file);
            }
        }
    }
}
