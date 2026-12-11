package jp.automation.javaskill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Independent filesystem fixture for source exclusions and the bounded read. */
public final class ProjectSourceCoverageTest {
    private static int assertions;
    private ProjectSourceCoverageTest() {}
    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
        assertions++;
    }
    private static void write(Path root, String path, byte[] bytes) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }
    public static void main(String[] args) throws Exception {
        assertions = 0;
        Path root = Files.createTempDirectory("source-coverage-");
        try {
            write(root, "pom.xml", "<project/>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            write(root, "Boundary.java", new byte[256 * 1024]);
            write(root, "Oversized.java", new byte[256 * 1024 + 1]);
            write(root, "Malformed.java", new byte[]{(byte) 0xc3, 0x28});
            write(root, "ignored.txt", new byte[256 * 1024 + 1]);
            write(root, "target/generated/Excluded.java", new byte[]{0});
            Path nested = root;
            for (int i = 0; i < 16; i++) nested = nested.resolve("d" + i);
            Files.createDirectories(nested);
            Files.writeString(nested.resolve("Hidden.java"), "class Hidden {}");
            boolean symbolic = false;
            try {
                Files.createSymbolicLink(root.resolve("Link.java"), Path.of("pom.xml"));
                symbolic = true;
            } catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
                System.out.println("SKIP: symbolic link fixture unavailable on this host");
            }
            var catalog = new LocalProjectSourceCatalog();
            var scan = catalog.scan(root);
            var c = scan.coverage();
            check(Boolean.TRUE.equals(c.get("diagnostics_available")), "diagnostics available");
            check(c.get("files_read").equals(2), "two readable eligible files");
            check(c.get("eligible_candidates_queued").equals(3), "oversize rejected before queue");
            check(c.get("oversized_supported_files").equals(1), "only supported oversized file counted");
            check(c.get("read_failures").equals(1), "malformed UTF-8 counted");
            check(c.get("excluded_subtrees").equals(1), "intentional generated exclusion counted");
            check(c.get("depth_limited_directories").equals(1), "depth boundary counted");
            check(c.get("skipped_symbolic_entries").equals(symbolic ? 1 : 0), "symbolic entry never followed");
            check(c.get("traversal_failures").equals(0), "no unexpected traversal failures");
            check(Boolean.TRUE.equals(c.get("known_incomplete")), "omissions explicitly indicated");
            check(scan.sources().stream().map(ProjectSource::relativePath).toList().equals(List.of("Boundary.java", "pom.xml")), "supported bytes only, sorted");
            check(catalog.inspect(root).equals(scan.sources()), "existing inspection API preserved");
            ProjectSourceCatalog fixture = ignored -> List.of(new ProjectSource("pom.xml", List.of("<project/>")));
            check(Boolean.FALSE.equals(fixture.scan(root).coverage().get("diagnostics_available")), "custom source cannot claim diagnostic coverage");
            KnowledgeRepository repository = new KnowledgeRepository() {
                public Map<String, Object> manifest() { return obj("technology_catalog", List.of("maven")); }
                public List<Map<String, Object>> descriptors() { throw new AssertionError("not needed"); }
                public Map<String, Object> module(String path) { throw new AssertionError("not needed"); }
                public Object reference(String path) { throw new AssertionError("not needed"); }
            };
            var service = new ContextDiscoveryService(repository, catalog, new DefaultTechnologySignalCatalog(), RuntimeEnvironment.system());
            var result = service.detect(root);
            check(map(result.get("source_coverage")).equals(c), "report carries source diagnostics");
            check(Boolean.FALSE.equals(result.get("evidence_truncated")), "source incompleteness differs from evidence truncation");
            check(result.get("files_examined").equals(c.get("files_read")), "report file count agrees");
            check(Boolean.FALSE.equals(result.get("executed_build")) && Boolean.FALSE.equals(result.get("performed_network_requests")), "read-only scan");
            Path smaller = Files.createDirectory(root.resolve("small"));
            Files.writeString(smaller.resolve("pom.xml"), "<project/>");
            var narrow = catalog.scan(smaller);
            check(Boolean.FALSE.equals(narrow.coverage().get("known_incomplete")), "clean narrow scope has no known source omissions");
            check(narrow.sources().size() == 1, "narrow scope reads its own file");
            System.out.println("PASS: ProjectSourceCoverageTest assertions=" + assertions + " symlink_fixture=" + symbolic);
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }
}
