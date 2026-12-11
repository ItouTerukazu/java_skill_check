package jp.automation.javaskill;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/**
 * Verifies file integrity only. Never promotes self-reported results to a
 * semantic PASS and never binds the report to a revision without independent proof.
 */
public final class EvidenceVerificationService {
    public record Result(Map<String, Object> report, int exitCode) {}

    private static final long DEFAULT_READ_BUDGET = 256L * 1024 * 1024;
    private final long readBudgetBytes;
    private final KnowledgeRepository repository;
    private final EvidenceFileIntegrity integrity;

    public EvidenceVerificationService(KnowledgeRepository repository, EvidenceFileIntegrity integrity) {
        this(repository, integrity, DEFAULT_READ_BUDGET);
    }

    EvidenceVerificationService(KnowledgeRepository repository, EvidenceFileIntegrity integrity, long readBudgetBytes) {
        require(readBudgetBytes > 0, "nonpositive evidence read budget");
        this.readBudgetBytes = readBudgetBytes;
        this.repository = java.util.Objects.requireNonNull(repository);
        this.integrity = java.util.Objects.requireNonNull(integrity);
    }

    public Result verify(Map<String, Object> report, Path evidenceRoot) {
        keys(report, "schema_version", "ontology_version", "claimed_revision", "checks");
        require(number(report.get("schema_version")) == 2, "evidence schema v2 required");
        require(str(report.get("ontology_version")).equals(repository.manifest().get("version")),
                "report ontology version mismatch");
        String revision = str(report.get("claimed_revision"));
        require(revision.length() <= 4096 && revision.matches("[a-zA-Z0-9_./-]+"), "invalid claimed revision");
        Set<String> known = new HashSet<>();
        for (Map<String, Object> descriptor : repository.descriptors()) {
            known.addAll(strings(descriptor.get("rule_ids")));
        }
        Set<String> seen = new HashSet<>();
        EvidenceReadBudget budget = new EvidenceReadBudget(readBudgetBytes);
        int budgetExceeded = 0;
        int verified = 0;
        int invalid = 0;
        List<Object> rows = new ArrayList<>();
        List<Object> checks = list(report.get("checks"));
        require(!checks.isEmpty() && checks.size() <= 500, "invalid check count");
        for (Object item : checks) {
            Map<String, Object> check = map(item);
            keys(check, "id", "claimed_result", "evidence");
            String id = str(check.get("id"));
            require(id.matches("[A-Z][A-Z0-9]*-[0-9]{2,}"), "invalid rule ID");
            require(known.contains(id) && seen.add(id), "unknown or duplicate check: " + id);
            String claimedResult = str(check.get("claimed_result"));
            require(List.of("pass", "fail", "inconclusive", "not_run").contains(claimedResult),
                    "invalid claimed test status");
            List<Object> evidence = list(check.get("evidence"));
            require(evidence.size() <= 40, "too many evidence attachments");
            if (claimedResult.equals("pass") || claimedResult.equals("fail")) {
                require(!evidence.isEmpty(), "claimed outcome has no evidence: " + id);
            }
            if (claimedResult.equals("not_run")) {
                require(evidence.isEmpty(), "not_run must not include evidence");
            }
            Set<String> paths = new HashSet<>();
            List<Object> attachments = new ArrayList<>();
            for (Object raw : evidence) {
                Map<String, Object> itemData = map(raw);
                keys(itemData, "path", "sha256");
                String relativePath = str(itemData.get("path"));
                require(relativePath.length() <= 4096 && relativePath.matches("[a-zA-Z0-9_./-]+"), "invalid evidence path syntax");
                String hash = str(itemData.get("sha256"));
                require(hash.matches("[a-f0-9]{64}"), "invalid SHA-256");
                require(paths.add(relativePath), "duplicate attachment path");
                String status = budget.remaining() == 0 ? "budget_exceeded"
                        : integrity.verify(evidenceRoot, relativePath, hash, budget);
                if ("budget_exceeded".equals(status)) budgetExceeded++;
                if (status.equals("verified")) verified++;
                else invalid++;
                attachments.add(obj("path", relativePath, "integrity", status));
            }
            String integrityStatus = attachments.stream().map(JsonValues::map)
                    .allMatch(a -> "verified".equals(a.get("integrity")))
                    ? "verified" : "invalid";
            rows.add(obj("id", id, "claimed_result", claimedResult,
                    "evidence", attachments, "evidence_integrity", integrityStatus,
                    "semantic_verification", "not_run"));
        }
        Map<String, Object> response = obj("ontology_version", repository.manifest().get("version"),
                "claimed_revision", revision,
                "result", invalid == 0 ? "integrity_checked" : "invalid_evidence",
                "evidence_files_verified", verified, "evidence_files_invalid", invalid,
                "evidence_read_budget_bytes", readBudgetBytes, "evidence_bytes_read", budget.consumed(),
                "evidence_files_budget_exceeded", budgetExceeded,
                "rows", rows,
                "notice", "SHA-256 integrity alone does not verify test execution, revision, business semantics or correctness");
        return new Result(response, invalid == 0 ? 0 : 1);
    }
}
