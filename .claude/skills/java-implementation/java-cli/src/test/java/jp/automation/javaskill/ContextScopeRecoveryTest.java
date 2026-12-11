package jp.automation.javaskill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Actual filesystem traversal and explicit narrower-root recovery, not a whole-product build. */
public final class ContextScopeRecoveryTest {
    private static int assertions;
    private ContextScopeRecoveryTest() {}
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        assertions++;
    }
    private static void write(Path root, String relative, String content) throws Exception {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
    private static ContextDiscoveryService service() {
        KnowledgeRepository repository = new KnowledgeRepository() {
            public Map<String, Object> manifest() { return obj("technology_catalog", List.of("maven", "jdk-target", "jdk-runtime", "spring-boot", "kafka")); }
            public List<Map<String, Object>> descriptors() { throw new AssertionError("not needed"); }
            public Map<String, Object> module(String path) { throw new AssertionError("not needed"); }
            public Object reference(String path) { throw new AssertionError("not needed"); }
        };
        return new ContextDiscoveryService(repository, new LocalProjectSourceCatalog(), new DefaultTechnologySignalCatalog(), RuntimeEnvironment.system());
    }
    private static Map<String, Object> technology(Map<String, Object> report, String id) {
        return map(map(map(report.get("context")).get("technologies")).get(id));
    }
    public static void main(String[] args) throws Exception {
        assertions = 0;
        ProjectSourceCoverageTest.main(new String[0]);
        ContextAnalysisCoverageTest.main(new String[0]);
        if (args.length > 1) throw new IllegalArgumentException("optional original workflow path");
        Path root = Files.createTempDirectory("context-scope-");
        try {
            String workflow = args.length == 1 ? Files.readString(Path.of(args[0])) : "java-version: ${{matrix.java}}\n";
            write(root, ".github/workflows/ci.yml", workflow);
            write(root, "pom.xml", "<project><properties><maven.compiler.release>17</maven.compiler.release></properties></project>");
            StringBuilder many = new StringBuilder("class Many {\n");
            for (int i = 0; i < 205; i++) many.append("String marker").append(i).append(" = \"spring-boot\";\n");
            write(root, "a/src/main/java/Many.java", many.append("}\n").toString());
            write(root, "b/pom.xml", "<project><properties><maven.compiler.release>21</maven.compiler.release></properties></project>");
            write(root, "b/src/main/java/B.java", "import org.apache.kafka.clients.consumer.KafkaConsumer;\nclass B {}\n");
            write(root, "target/generated/Excluded.java", "import org.apache.kafka.clients.consumer.KafkaConsumer;\n");
            write(root, "ignored.txt", "spring-boot\n");
            var service = service();
            var full = service.detect(root);
            var coverage = map(full.get("evidence_coverage"));
            check(full.get("files_examined").equals(5), "only supported non-generated files");
            check(Boolean.TRUE.equals(full.get("evidence_truncated")), "full scope truncated");
            check(coverage.get("hints_seen").equals(211L) && coverage.get("hints_retained").equals(200), "whole fixture observations");
            check(coverage.get("hints_omitted").equals(11L), "whole fixture omitted count");
            check(coverage.get("omitted_scope_groups").equals(List.of(obj("path_group", "a", "omitted_hints", 6L), obj("path_group", "b", "omitted_hints", 3L), obj("path_group", ".", "omitted_hints", 2L))), "ordered omitted groups");
            check(full.get("unresolved_ci_jdk_hints").equals(1L), "workflow expression not evaluated");
            check(list(technology(full, "kafka").get("evidence_refs")).isEmpty(), "later module evidence omitted");
            check("unknown".equals(technology(full, "kafka").get("status")), "not a negative use assertion");
            var narrow = service.detect(root.resolve("b"));
            var recovered = map(narrow.get("evidence_coverage"));
            check(narrow.get("files_examined").equals(2), "explicit narrower root");
            check(Boolean.FALSE.equals(narrow.get("evidence_truncated")) && recovered.get("hints_omitted").equals(0L), "no truncation in smaller scope");
            check(recovered.get("hints_seen").equals(3L), "module evidence recovered");
            check(list(technology(narrow, "kafka").get("evidence_refs")).size() == 1, "Kafka evidence now available");
            var versions = list(narrow.get("evidence")).stream().map(JsonValues::map)
                    .filter(e -> "jdk-target".equals(e.get("technology"))).map(e -> e.get("observed_version")).toList();
            check(Set.copyOf(versions).equals(Set.of("21")), "module declaration, not root inheritance");
            check(!technology(narrow, "jdk-target").containsKey("version"), "observed version is not effective version");
            check(narrow.get("unresolved_ci_jdk_hints").equals(0L), "shared root workflow must be inspected separately");
            check(Boolean.FALSE.equals(narrow.get("executed_build")) && Boolean.FALSE.equals(narrow.get("performed_network_requests")), "no project code execution");
            System.out.println("PASS: ContextScopeRecoveryTest assertions=" + assertions + " full=211/200/11 narrow=3/3/0");
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }
}
