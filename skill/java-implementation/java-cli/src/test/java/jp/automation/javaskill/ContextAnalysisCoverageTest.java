package jp.automation.javaskill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static jp.automation.javaskill.JsonValues.*;

/** Long-line lexical budget and independent structured POM observations. */
public final class ContextAnalysisCoverageTest {
    private static int assertions;
    private ContextAnalysisCoverageTest() {}
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        assertions++;
    }
    private static Map<String, Object> technology(Map<String, Object> report, String id) {
        return map(map(map(report.get("context")).get("technologies")).get(id));
    }
    private static boolean observed(Map<String, Object> report, String version, String method) {
        return list(report.get("evidence")).stream().map(JsonValues::map).anyMatch(row ->
                "jdk-target".equals(row.get("technology")) && version.equals(row.get("observed_version"))
                        && method.equals(row.get("collection_method")));
    }
    public static void main(String[] args) throws Exception {
        assertions = 0;
        Path root = Files.createTempDirectory("context-analysis-");
        try {
            KnowledgeRepository repository = new KnowledgeRepository() {
                public Map<String, Object> manifest() { return obj("technology_catalog", List.of("maven", "jdk-target", "jdk-runtime", "kafka")); }
                public List<Map<String, Object>> descriptors() { throw new AssertionError("not needed"); }
                public Map<String, Object> module(String path) { throw new AssertionError("not needed"); }
                public Object reference(String path) { throw new AssertionError("not needed"); }
            };
            var service = new ContextDiscoveryService(repository, new LocalProjectSourceCatalog(),
                    new DefaultTechnologySignalCatalog(), RuntimeEnvironment.system());
            Path pom = root.resolve("pom.xml");
            String padding = " ".repeat(4100);
            Files.writeString(pom, "<project><properties><maven.compiler.release>17</maven.compiler.release></properties>" + padding + "</project>");
            var longPom = service.detect(root);
            check(observed(longPom, "17", "maven_root_property_stax"), "minified POM root release recovered");
            check("unknown".equals(technology(longPom, "jdk-target").get("status")), "release observation is not effective target");
            check(!technology(longPom, "jdk-target").containsKey("version"), "effective version remains unknown");
            var coverage = map(longPom.get("analysis_coverage"));
            check(coverage.get("long_lines_skipped").equals(1L), "one long lexical line skipped");
            check(coverage.get("files_with_long_lines_skipped").equals(1L), "one affected file");
            check(Boolean.TRUE.equals(coverage.get("known_incomplete")), "analysis limitation visible");
            check(Boolean.FALSE.equals(map(longPom.get("source_coverage")).get("known_incomplete")), "source read is not incomplete");
            check(Boolean.FALSE.equals(longPom.get("evidence_truncated")), "retention is independent");
            Files.writeString(pom, "<project>\n<properties>\n<maven.compiler.release>17</maven.compiler.release>\n</properties>\n</project>");
            var control = service.detect(root);
            check(observed(control, "17", "maven_release"), "ordinary POM path retained");
            check(Boolean.FALSE.equals(map(control.get("analysis_coverage")).get("known_incomplete")), "no known lexical omissions in control");
            Files.writeString(pom, "<project><build><plugins><plugin><artifactId>maven-compiler-plugin</artifactId><configuration><release>21</release></configuration></plugin></plugins></build>" + padding + "</project>");
            check(observed(service.detect(root), "21", "maven_compiler_plugin_release"), "long-line structured plugin evidence retained");
            Files.writeString(pom, "<project><properties><maven.compiler.release>1.8</maven.compiler.release></properties>" + padding + "</project>");
            check(!observed(service.detect(root), "8", "maven_root_property_stax"), "invalid release not normalized");
            Files.writeString(pom, "<project><profiles><profile><properties><maven.compiler.release>25</maven.compiler.release></properties></profile></profiles>" + padding + "</project>");
            check(!observed(service.detect(root), "25", "maven_root_property_stax"), "profile not inferred as root property");
            Files.writeString(pom, "<project><properties><maven.compiler.release>17</maven.compiler.release><maven.compiler.release>21</maven.compiler.release></properties>" + padding + "</project>");
            var duplicates = service.detect(root);
            check(!observed(duplicates, "17", "maven_root_property_stax") && !observed(duplicates, "21", "maven_root_property_stax"), "ambiguous property not resolved");
            Files.writeString(pom, "<project><properties><maven.compiler.release>17</maven.compiler.release></properties>" + padding);
            check(!observed(service.detect(root), "17", "maven_root_property_stax"), "malformed XML not promoted by structured scan");
            Files.writeString(pom, "<project/>");
            Files.writeString(root.resolve("Long.java"), "class A {}" + padding + " org.apache.kafka");
            var workflow = root.resolve(".github/workflows/build.yml");
            Files.createDirectories(workflow.getParent());
            Files.writeString(workflow, "java-version: 17\t# unsupported lexical syntax\n");
            var mixed = service.detect(root);
            coverage = map(mixed.get("analysis_coverage"));
            check(coverage.get("long_lines_skipped").equals(1L), "ordinary source omission reported");
            check(coverage.get("workflow_tab_lines_unresolved").equals(1L), "unsupported workflow tab line reported");
            check(Boolean.TRUE.equals(coverage.get("known_incomplete")), "known analysis omissions retained");
            check(Boolean.FALSE.equals(mixed.get("executed_build")) && Boolean.FALSE.equals(mixed.get("performed_network_requests")), "no build or network");
            Files.delete(root.resolve("Long.java"));
            Files.delete(workflow);
            String parent = "<parent><groupId>example</groupId><artifactId>parent</artifactId><version>1</version>"
                    + "<relativePath>../not-inspected.xml</relativePath></parent>";
            Files.writeString(pom, "<project>" + parent + "</project>");
            var inherited = service.detect(root);
            coverage = map(inherited.get("analysis_coverage"));
            check(coverage.get("maven_parent_declarations_unresolved").equals(1L), "parent presence counted");
            check(coverage.get("maven_structured_poms_unresolved").equals(0L), "valid parent POM parsed");
            check(Boolean.TRUE.equals(coverage.get("known_incomplete")), "unresolved inheritance is visible");
            var parentEvidence = list(inherited.get("evidence")).stream().map(JsonValues::map)
                    .filter(row -> "maven_parent_declaration".equals(row.get("collection_method"))).toList();
            check(parentEvidence.size() == 1 && parentEvidence.get(0).get("technology") == null
                    && parentEvidence.get(0).get("observed_version") == null && parentEvidence.get(0).get("line").equals(1), "parent declaration location, no effective version");
            check(!map(map(inherited.get("context")).get("technologies")).containsKey("jdk-target"), "parent alone does not establish target version");
            check(!inherited.toString().contains("not-inspected.xml"), "parent relativePath not exposed");
            check(Boolean.FALSE.equals(inherited.get("performed_network_requests")) && Boolean.FALSE.equals(inherited.get("executed_build")), "no parent resolution or execution");
            Files.writeString(pom, "<project>" + parent + "<properties><maven.compiler.release>21</maven.compiler.release></properties></project>");
            var local = service.detect(root);
            check(observed(local, "21", "maven_release"), "local declared target still retained");
            check("unknown".equals(technology(local, "jdk-target").get("status")) && !technology(local, "jdk-target").containsKey("version"), "local target not effective inherited version");
            Files.writeString(pom, "<project><profiles><profile>" + parent + "</profile></profiles></project>");
            check(map(service.detect(root).get("analysis_coverage")).get("maven_parent_declarations_unresolved").equals(0L), "nested parent is not root inheritance");
            Files.writeString(pom, "<project xmlns=\"urn:not-maven\">" + parent + "</project>");
            coverage = map(service.detect(root).get("analysis_coverage"));
            check(coverage.get("maven_parent_declarations_unresolved").equals(0L) && coverage.get("maven_structured_poms_unresolved").equals(1L), "foreign root unresolved");
            Files.writeString(pom, "<project>" + parent);
            coverage = map(service.detect(root).get("analysis_coverage"));
            check(coverage.get("maven_parent_declarations_unresolved").equals(0L) && coverage.get("maven_structured_poms_unresolved").equals(1L), "malformed POM cannot emit partial structured parent evidence");
            Files.writeString(pom, "<project>" + "<nested>".repeat(65) + "</nested>".repeat(65) + "</project>");
            check(map(service.detect(root).get("analysis_coverage")).get("maven_structured_poms_unresolved").equals(1L), "structured depth rejection counted");
            Files.writeString(pom, "<project/>");
            check(Boolean.FALSE.equals(map(service.detect(root).get("analysis_coverage")).get("known_incomplete")), "clean control has no known limitation");
            System.out.println("PASS: ContextAnalysisCoverageTest assertions=" + assertions);
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }
}
