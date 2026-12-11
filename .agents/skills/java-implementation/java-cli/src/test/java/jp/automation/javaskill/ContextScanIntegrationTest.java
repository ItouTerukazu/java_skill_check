package jp.automation.javaskill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static jp.automation.javaskill.JsonValues.*;

/** Exercise the real discovery service with in-memory source and catalog ports. */
public final class ContextScanIntegrationTest {
    private static int assertions;
    private ContextScanIntegrationTest() {}
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        assertions++;
    }
    private static ContextDiscoveryService service(List<ProjectSource> sources) {
        KnowledgeRepository repository = new KnowledgeRepository() {
            public Map<String, Object> manifest() { return obj("technology_catalog", List.of("jdk-compiler", "jdk-target", "jdk-runtime", "spring-boot", "kafka")); }
            public List<Map<String, Object>> descriptors() { throw new AssertionError("not needed"); }
            public Map<String, Object> module(String path) { throw new AssertionError("not needed"); }
            public Object reference(String path) { throw new AssertionError("not needed"); }
        };
        TechnologySignalCatalog hints = new TechnologySignalCatalog() {
            public Map<String, Pattern> hints() { return Map.of("spring-boot", Pattern.compile("spring-boot"), "kafka", Pattern.compile("kafka")); }
            public Map<String, Pattern> lockHints() { return Map.of(); }
        };
        return new ContextDiscoveryService(repository, ignored -> sources, hints, () -> obj("fixture", true));
    }
    public static void main(String[] args) throws Exception {
        assertions = 0;
        Path root = Path.of(".");
        var mixed = service(List.of(new ProjectSource(".github/workflows/test.yml", List.of(
                "java-version: ${{ matrix.java }}", "java-version: ${{ inputs.java }}", "java-version: '21'",
                "run: |", "  java-version: 99")), new ProjectSource("pom.xml", List.of("<maven.compiler.release>17</maven.compiler.release>")))).detect(root);
        var evidence = list(mixed.get("evidence")).stream().map(JsonValues::map).toList();
        check(evidence.size() == 4, "three workflow hints and one target, no script false positive");
        check(evidence.stream().filter(e -> "ci_jdk".equals(e.get("role"))).count() == 3, "CI role count");
        check(mixed.get("unresolved_ci_jdk_hints").equals(2L), "unresolved count includes matrix and input");
        check(evidence.stream().anyMatch(e -> "ci_java_version_matrix_expression".equals(e.get("collection_method")) && e.get("observed_version") == null && e.get("technology") == null), "matrix remains unconfirmed and unassigned");
        check(evidence.stream().anyMatch(e -> "ci_java_version".equals(e.get("collection_method")) && "21".equals(e.get("observed_version"))), "literal CI hint retained");
        var technologies = map(map(mixed.get("context")).get("technologies"));
        check(technologies.keySet().equals(java.util.Set.of("jdk-target")) && "unknown".equals(map(technologies.get("jdk-target")).get("status")), "CI never infers product JDK");
        check(!mixed.toString().contains("${{"), "raw expression not returned");
        check(Boolean.FALSE.equals(mixed.get("executed_build")) && Boolean.FALSE.equals(mixed.get("performed_network_requests")), "non-executing scan");

        var truncated = service(List.of(new ProjectSource("a/src/Many.java", Collections.nCopies(202, "spring-boot")),
                new ProjectSource("b/src/Kafka.java", List.of("kafka")),
                new ProjectSource(".github/workflows/late.yml", List.of("java-version: ${{matrix.java}}")))).detect(root);
        check(Boolean.TRUE.equals(truncated.get("evidence_truncated")) && list(truncated.get("evidence")).size() == 200, "retention bound");
        var coverage = map(truncated.get("evidence_coverage"));
        check(coverage.get("hints_seen").equals(204L) && coverage.get("hints_omitted").equals(4L), "exact omitted accounting");
        check(coverage.get("omitted_scope_groups").equals(List.of(obj("path_group", "a", "omitted_hints", 2L), obj("path_group", ".github", "omitted_hints", 1L), obj("path_group", "b", "omitted_hints", 1L))), "omitted source groups");
        check(truncated.get("unresolved_ci_jdk_hints").equals(1L), "dropped unresolved CI hint counted");
        var questions = list(truncated.get("confirmations")).stream().map(JsonValues::map).toList();
        check(questions.stream().anyMatch(q -> "kafka".equals(q.get("technology")) && "retrieve_unrecorded_evidence".equals(q.get("priority")) && q.get("omitted_evidence_count").equals(1L) && list(q.get("evidence_refs")).isEmpty()), "omitted-only technology needs evidence");
        check(questions.stream().anyMatch(q -> "spring-boot".equals(q.get("technology")) && q.get("omitted_evidence_count").equals(2L)), "partially omitted technology reported");
        check(map(map(map(truncated.get("context")).get("technologies")).get("kafka")).get("status").equals("unknown"), "no false negative from truncation");
        System.out.println("PASS: ContextScanIntegrationTest assertions=" + assertions);

        if (args.length > 0) {
            var workflows = new ArrayList<ProjectSource>();
            for (String path : args) workflows.add(new ProjectSource(".github/workflows/" + Path.of(path).getFileName(), Files.readAllLines(Path.of(path))));
            var actual = service(workflows).detect(root);
            var actualEvidence = list(actual.get("evidence")).stream().map(JsonValues::map).toList();
            for (var item : actualEvidence) System.out.println("OBSERVED: " + item.get("path") + ":" + item.get("line") + " " + item.get("collection_method") + " version=" + item.get("observed_version"));
            System.out.println("Workflow-only coverage: " + actual.get("evidence_coverage") + " unresolved_ci_jdk_hints=" + actual.get("unresolved_ci_jdk_hints"));
        }
    }
}
