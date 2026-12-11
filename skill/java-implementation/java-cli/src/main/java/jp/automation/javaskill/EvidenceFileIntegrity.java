package jp.automation.javaskill;

import java.nio.file.Path;

/** Port for verifying one untrusted evidence attachment against a claimed hash. */
@FunctionalInterface
public interface EvidenceFileIntegrity {
    String verify(Path evidenceRoot, String relativePath, String claimedSha256, EvidenceReadBudget budget);
}
