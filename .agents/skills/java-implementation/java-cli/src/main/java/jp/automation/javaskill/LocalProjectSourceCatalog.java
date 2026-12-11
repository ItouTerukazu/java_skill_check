package jp.automation.javaskill;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.FileVisitResult;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Bounded, read-only project discovery. Generated subtrees are pruned. */
public final class LocalProjectSourceCatalog implements ProjectSourceCatalog {
    private static final int MAX_FILES = 2000;
    private static final int MAX_VISITED = 50000;
    private static final int MAX_BYTES = 256 * 1024;
    private static final int MAX_DEPTH = 16;
    private static final Set<String> EXCLUDED = Set.of("target", "build", ".git", ".gradle", "node_modules", "out");

    private static final class Coverage {
        int visited;
        int excluded;
        int depthLimited;
        int symbolic;
        int oversized;
        int traversalFailures;
        int readFailures;
        boolean incomplete() {
            return depthLimited > 0 || symbolic > 0 || oversized > 0 || traversalFailures > 0 || readFailures > 0;
        }
    }

    @Override
    public List<ProjectSource> inspect(Path projectRoot) throws IOException {
        return scan(projectRoot).sources();
    }

    @Override
    public Scan scan(Path projectRoot) throws IOException {
        Path root = projectRoot.toRealPath();
        require(Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS), "project root not directory");
        List<Path> candidates = new ArrayList<>();
        Coverage coverage = new Coverage();
        Files.walkFileTree(root, Set.of(), MAX_DEPTH, new SimpleFileVisitor<Path>() {
            private void bounded() {
                require(++coverage.visited <= MAX_VISITED, "project traversal limit exceeded; narrow scope");
            }
            private boolean excluded(Path path) {
                return !path.equals(root) && EXCLUDED.contains(path.getFileName().toString());
            }
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                bounded();
                if (excluded(dir)) {
                    coverage.excluded++;
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                bounded();
                // walkFileTree supplies directories at maxDepth through visitFile.
                if (attrs.isDirectory()) {
                    if (excluded(file)) coverage.excluded++;
                    else coverage.depthLimited++;
                } else if (attrs.isSymbolicLink()) {
                    coverage.symbolic++;
                } else if (attrs.isRegularFile() && !ProjectEvidenceSignals.kind(relative(root, file)).equals("unsupported")) {
                    if (attrs.size() > MAX_BYTES) coverage.oversized++;
                    else {
                        candidates.add(file);
                        require(candidates.size() <= MAX_FILES, "project contains >2000 inspected files; narrow scope");
                    }
                }
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFileFailed(Path file, IOException failure) {
                bounded();
                coverage.traversalFailures++;
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path dir, IOException failure) {
                if (failure != null) coverage.traversalFailures++;
                return FileVisitResult.CONTINUE;
            }
        });
        candidates.sort(Comparator.comparing(file -> relative(root, file)));
        List<ProjectSource> observed = new ArrayList<>();
        for (Path file : candidates) {
            if (hasSymbolicParent(root, file)) {
                coverage.symbolic++;
                continue;
            }
            try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                // Bound the actual read even if a file grows after traversal.
                byte[] bytes = input.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) {
                    coverage.oversized++;
                    continue;
                }
                String contents = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                observed.add(new ProjectSource(relative(root, file), List.of(contents.split("\\R", -1))));
            } catch (IOException | IllegalArgumentException exception) {
                coverage.readFailures++;
            }
        }
        return new Scan(observed, obj("diagnostics_available", true, "files_read", observed.size(),
                "eligible_candidates_queued", candidates.size(), "visited_entries", coverage.visited,
                "excluded_subtrees", coverage.excluded, "depth_limited_directories", coverage.depthLimited,
                "skipped_symbolic_entries", coverage.symbolic, "oversized_supported_files", coverage.oversized,
                "traversal_failures", coverage.traversalFailures, "read_failures", coverage.readFailures,
                "known_incomplete", coverage.incomplete(), "max_file_bytes", MAX_BYTES, "max_depth", MAX_DEPTH));
    }
    private static String relative(Path root, Path file) { return root.relativize(file).toString().replace('\\', '/'); }
    private static boolean hasSymbolicParent(Path root, Path file) {
        Path current = root;
        for (Path item : root.relativize(file)) {
            current = current.resolve(item);
            if (Files.isSymbolicLink(current)) return true;
        }
        return false;
    }
}
