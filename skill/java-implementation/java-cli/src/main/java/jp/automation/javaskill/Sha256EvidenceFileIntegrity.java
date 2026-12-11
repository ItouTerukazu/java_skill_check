package jp.automation.javaskill;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import static jp.automation.javaskill.JsonValues.*;

/** Bounded, path-confined evidence hash adapter; never executes evidence. */
public final class Sha256EvidenceFileIntegrity implements EvidenceFileIntegrity {
    private static final long MAX_BYTES = 16L * 1024 * 1024;

    @Override
    public String verify(Path root, String relativePath, String claimedSha256, EvidenceReadBudget budget) {
        if (!claimedSha256.matches("[a-f0-9]{64}")) return "unavailable_or_unsafe";
        try {
            if (!relativePath.matches("[a-zA-Z0-9_./-]+") || relativePath.startsWith("/")
                    || relativePath.contains("\\")) return "unavailable_or_unsafe";
            for (String component : relativePath.split("/", -1)) {
                if (component.isEmpty() || component.equals(".") || component.equals("..")) {
                    return "unavailable_or_unsafe";
                }
            }
            Path normalized = Path.of(relativePath).normalize();
            if (normalized.isAbsolute() || normalized.startsWith("..") || normalized.getNameCount() == 0) {
                return "unavailable_or_unsafe";
            }
            Path verifiedRoot = root.toRealPath();
            if (!Files.isDirectory(verifiedRoot, LinkOption.NOFOLLOW_LINKS)) return "unavailable_or_unsafe";
            Path file = verifiedRoot.resolve(normalized).normalize();
            if (!file.startsWith(verifiedRoot)) return "unavailable_or_unsafe";
            // Avoid resolving symlinks: neither parent nor leaf can escape the root.
            Path cursor = verifiedRoot;
            for (Path component : normalized) {
                cursor = cursor.resolve(component);
                if (Files.isSymbolicLink(cursor)) return "unavailable_or_unsafe";
            }
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return "unavailable_or_unsafe";
            long size = Files.size(file);
            if (size > MAX_BYTES) return "unavailable_or_unsafe";
            if (size > budget.remaining()) return "budget_exceeded";

            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                byte[] buffer = new byte[8192];
                long total = 0;
                while (true) {
                    // Allow at most one extra byte to detect growth past the per-file limit.
                    // Never probe EOF when the report-wide byte budget is exhausted.
                    int requested = (int) Math.min(buffer.length, Math.min(MAX_BYTES - total + 1, budget.remaining()));
                    if (requested == 0) return "budget_exceeded";
                    int count = in.read(buffer, 0, requested);
                    if (count == -1) break;
                    budget.recordRead(count);
                    total += count;
                    if (total > MAX_BYTES) return "unavailable_or_unsafe";
                    digest.update(buffer, 0, count);
                }
            }
            return claimedSha256.equals(HexFormat.of().formatHex(digest.digest()))
                    ? "verified" : "mismatch";
        } catch (IOException | IllegalArgumentException | NoSuchAlgorithmException exception) {
            return "unavailable_or_unsafe";
        }
    }
}
