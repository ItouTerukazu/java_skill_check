package jp.automation.javaskill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

import static jp.automation.javaskill.JsonValues.*;

/** Tests static discovery without executing Maven, Gradle, CI, or project code. */
public final class ContextDiscoveryTest {
    private static int assertions;
    private ContextDiscoveryTest() {}
    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
        assertions++;
    }
    private static final class Repository implements KnowledgeRepository {
        @Override public Map<String, Object> manifest() {
            return obj("technology_catalog", List.of("jdk-compiler", "jdk-target", "jdk-runtime", "maven", "gradle",
                    "spring-framework", "spring-boot", "spring-data-jpa", "spring-kafka", "kafka", "hibernate-orm", "mysql",
                    "openrewrite", "spring-modulith", "graalvm-native-image"));
        }
        @Override public List<Map<String, Object>> descriptors() { throw new AssertionError("unexpected descriptors"); }
        @Override public Map<String, Object> module(String path) { throw new AssertionError("unexpected module"); }
        @Override public Object reference(String path) { throw new AssertionError("unexpected reference"); }
    }
    private static void write(Path root, String path, String content) throws Exception {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
    private static Set<String> versions(Map<String, Object> report, String technology) {
        return list(report.get("confirmations")).stream().map(JsonValues::map)
                .filter(row -> technology.equals(row.get("technology")))
                .findFirst().map(row -> Set.copyOf(strings(row.get("observed_versions")))).orElse(Set.of());
    }
    private static void compilerPluginObservations(Path root, ContextDiscoveryService service) throws Exception {
        Path project = Files.createTempDirectory(root, "compiler-plugin-");
        String namespace = "http://maven.apache.org/POM/4.0.0";
        String properties = "<properties><bytecode.level>1.8</bytecode.level></properties>";
        String plugin = """
                <plugin>
                  <artifactId>maven-compiler-plugin</artifactId>
                  <configuration>
                    <source>${bytecode.level}</source>
                    <target>${bytecode.level}</target>
                  </configuration>
                </plugin>
                """;
        String pom = "<project xmlns=\"" + namespace + "\">\n" + properties
                + "\n<build><plugins>\n" + plugin + "</plugins></build>\n</project>";
        write(project, "pom.xml", pom);
        var report = service.detect(project);
        check(versions(report, "jdk-target").equals(Set.of("8")), "compiler plugin links target to same-POM root literal");
        var technology = map(map(report.get("context")).get("technologies"));
        check("unknown".equals(map(technology.get("jdk-target")).get("status"))
                && !map(technology.get("jdk-target")).containsKey("version"), "plugin target is an observation, not the effective JDK");
        check(!technology.containsKey("jdk-compiler") && !technology.containsKey("jdk-runtime"), "plugin source/target do not establish compiler or runtime");
        var evidence = list(report.get("evidence")).stream().map(JsonValues::map).toList();
        check(evidence.stream().anyMatch(e -> "target".equals(e.get("role")) && "8".equals(e.get("observed_version"))
                && Integer.valueOf(8).equals(e.get("line"))), "compiler target carries declaration line provenance");
        check(evidence.stream().anyMatch(e -> "target_property_value_hint".equals(e.get("role"))
                && Integer.valueOf(2).equals(e.get("line"))), "linked property carries literal line provenance");
        check(evidence.stream().anyMatch(e -> "source_language".equals(e.get("role"))
                && e.get("technology") == null && "8".equals(e.get("observed_version"))), "source language remains separate evidence");
        String prefixed = pom.replace("xmlns=", "xmlns:m=").replaceAll("<(/?)([A-Za-z][A-Za-z0-9_.-]*)", "<$1m:$2");
        write(project, "pom.xml", prefixed);
        check(versions(service.detect(project), "jdk-target").equals(Set.of("8")), "prefixed Maven namespace is recognized");
        write(project, "pom.xml", pom.replace(namespace, "urn:unrelated-model"));
        check(versions(service.detect(project), "jdk-target").isEmpty(), "foreign POM namespace is not Maven evidence");
        write(project, "pom.xml", pom.replace("<configuration>", "<configuration xmlns=\"\">"));
        check(versions(service.detect(project), "jdk-target").isEmpty(), "foreign child namespace cannot borrow root identity");
        write(project, "pom.xml", pom.replace("1.8", "<![CDATA[1<!--literal-text-->7]]>"));
        check(versions(service.detect(project), "jdk-target").isEmpty(), "CDATA comment-like text is not rewritten into a numeric property");
        write(project, "pom.xml", pom.replace("<artifactId>", "<groupId>example.other</groupId><artifactId>"));
        check(versions(service.detect(project), "jdk-target").isEmpty(), "same artifact name under another group is not compiler-plugin");
        write(project, "pom.xml", pom.replace("<artifactId>", "<groupId>org.apache.maven.plugins</groupId><artifactId>")
                .replace("<target>${bytecode.level}</target>", "<release>17</release>"));
        check(versions(service.detect(project), "jdk-target").equals(Set.of("17")), "explicit compiler group and literal release are observed");
        for (String release : List.of("1.8", "${bytecode.level}")) {
            write(project, "pom.xml", pom.replace("<target>${bytecode.level}</target>", "<release>" + release + "</release>"));
            var invalidRelease = service.detect(project);
            check(versions(invalidRelease, "jdk-target").isEmpty()
                    && "unknown".equals(map(map(map(invalidRelease.get("context")).get("technologies")).get("jdk-target")).get("status")),
                    "release does not normalize legacy source/target 1.8, directly or through a property");
        }
        for (String ignored : List.of(
                pom.replace("<build>", "<profiles><profile><build>").replace("</build>", "</build></profile></profiles>"),
                pom.replace("<plugins>", "<pluginManagement><plugins>").replace("</plugins>", "</plugins></pluginManagement>"))) {
            write(project, "pom.xml", ignored);
            check(versions(service.detect(project), "jdk-target").isEmpty(), "conditional/default-only plugin configuration is not root build evidence");
        }
        for (String scopedProperties : List.of("", "<profiles><profile>" + properties + "</profile></profiles>",
                "<properties><bytecode.level>1.8</bytecode.level><bytecode.level>25</bytecode.level></properties>",
                "<properties><bytecode.level>${inherited.value}</bytecode.level></properties>")) {
            write(project, "pom.xml", pom.replace(properties, scopedProperties));
            var unresolved = service.detect(project);
            check(versions(unresolved, "jdk-target").isEmpty()
                    && "unknown".equals(map(map(map(unresolved.get("context")).get("technologies")).get("jdk-target")).get("status")),
                    "unresolved, profile, duplicate or nonliteral property stays unknown");
        }
        write(project, "pom.xml", "<project>" + properties + "</project>");
        write(project, "child/pom.xml", pom.replace(properties, ""));
        check(versions(service.detect(project), "jdk-target").isEmpty(), "child POM cannot borrow a property from another scanned module");
        write(project, "pom.xml", pom);
        write(project, "child/pom.xml", pom.replace("1.8", "11"));
        check(versions(service.detect(project), "jdk-target").equals(Set.of("8", "11")), "different module targets remain separate observations");
        Files.delete(project.resolve("child/pom.xml"));
        for (String rejected : List.of(
                "<!DOCTYPE project SYSTEM \"file:///must-not-be-opened\">" + pom,
                "<!DOCTYPE project [<!ENTITY value SYSTEM \"https://invalid.example/never-fetch\">]>" + pom.replace("1.8", "&value;"),
                "<!DOCTYPE project [<!ENTITY value \"25\">]>" + pom.replace("1.8", "&value;"),
                pom.replace("</project>", ""))) {
            write(project, "pom.xml", rejected);
            check(versions(service.detect(project), "jdk-target").isEmpty(), "DTD, entities and malformed XML cannot create compiler hints");
        }
        String oversized = pom.replace("<build>", " ".repeat(256 * 1024) + "<build>");
        check(ProjectEvidenceSignals.mavenTargetPropertyHints("pom.xml", List.of(oversized)).isEmpty(), "compiler XML parser enforces its own finite input bound");
        String deep = pom.replace("<build>", "<nested>".repeat(65) + "</nested>".repeat(65) + "<build>");
        check(ProjectEvidenceSignals.mavenTargetPropertyHints("pom.xml", List.of(deep)).isEmpty(), "overdeep XML cannot produce partial compiler evidence");
        write(project, "pom.xml", pom);
        var finalReport = service.detect(project);
        check(Boolean.FALSE.equals(finalReport.get("executed_build")) && Boolean.FALSE.equals(finalReport.get("performed_network_requests")), "compiler discovery remains read-only");
    }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("java-context-test-");
        try {
            write(root, "pom.xml", "<maven.compiler.release>17</maven.compiler.release>\n<maven.compiler.source>11</maven.compiler.source>\n<artifactId>spring-boot-starter-web</artifactId>");
            write(root, "module/build.gradle.kts", "languageVersion = JavaLanguageVersion.of(25)\noptions.release.set(21)\nsourceCompatibility = JavaVersion.VERSION_11");
            write(root, "gradle.lockfile", "org.apache.kafka:kafka-clients:4.0.0=runtimeClasspath, compileClasspath\norg.openrewrite:rewrite-core:8.0.0=compileClasspath");
            write(root, ".github/workflows/build.yml", "java-version: '21'");
            write(root, "Dockerfile", "FROM eclipse-temurin:25-jre");
            write(root, "src/main/java/Example.java", "// org.springframework.modulith\nclass Example {}\n// --release 25");
            write(root, "target/generated/Generated.java", "import org.springframework.modulith.X;");
            write(root, ".env", "native-image");
            var service = new ContextDiscoveryService(new Repository(), new LocalProjectSourceCatalog(),
                    new DefaultTechnologySignalCatalog(), RuntimeEnvironment.system());
            var result = service.detect(root);
            var context = map(result.get("context"));
            var technologies = map(context.get("technologies"));
            var evidence = list(result.get("evidence")).stream().map(JsonValues::map).toList();
            check(technologies.keySet().containsAll(Set.of("jdk-compiler", "jdk-target", "maven", "gradle", "spring-boot", "kafka", "openrewrite")), "known static evidence found");
            check(technologies.values().stream().map(JsonValues::map).allMatch(t -> "unknown".equals(t.get("status")) && !t.containsKey("version")), "static evidence cannot choose effective usage or version");
            check(!technologies.containsKey("jdk-runtime"), "CI and container declarations do not prove product runtime");
            check(!technologies.containsKey("spring-modulith") && !technologies.containsKey("graalvm-native-image"), "comments, generated sources and secrets are excluded");
            var targetVersions = new HashSet<Object>();
            for (var item : evidence) if ("jdk-target".equals(item.get("technology"))) targetVersions.add(item.get("observed_version"));
            check(targetVersions.equals(Set.of("17", "21")), "all target declarations retained without first-match bias");
            check(evidence.stream().anyMatch(e -> "jdk-compiler".equals(e.get("technology")) && "25".equals(e.get("observed_version"))), "toolchain distinct from target");
            check(evidence.stream().anyMatch(e -> "ci_jdk".equals(e.get("role")) && e.get("technology") == null), "CI evidence has independent role");
            check(evidence.stream().anyMatch(e -> "container_jdk".equals(e.get("role")) && e.get("technology") == null), "container evidence has independent role");
            check(evidence.stream().anyMatch(e -> "kafka".equals(e.get("technology")) && "4.0.0".equals(e.get("observed_version")) && "dependency_lock_coordinate".equals(e.get("evidence_type"))), "lockfile version and provenance retained");
            check(list(result.get("confirmations")).stream().map(JsonValues::map).anyMatch(q -> "jdk-target".equals(q.get("technology")) && "resolve_scope_or_conflicting_versions".equals(q.get("priority"))), "multiple versions require scope confirmation");
            check(list(map(technologies.get("jdk-target")).get("evidence_refs")).size() == 2, "context links observed version evidence");
            check(Boolean.FALSE.equals(result.get("executed_build")) && Boolean.FALSE.equals(result.get("performed_network_requests")), "no build or network");
            check(!Boolean.TRUE.equals(result.get("evidence_truncated")), "no evidence truncation for fixture");
            ProjectSourceCatalog many = ignored -> List.of(new ProjectSource("pom.xml", java.util.Collections.nCopies(250, "<artifactId>spring-boot-starter</artifactId>")));
            var limited = new ContextDiscoveryService(new Repository(), many, new DefaultTechnologySignalCatalog(), RuntimeEnvironment.system()).detect(root);
            check(Boolean.TRUE.equals(limited.get("evidence_truncated")) && list(limited.get("evidence")).size() == 200, "explicit bound and truncation");
            // Regression of the property alias and starter declaration seen in a real Maven POM.
            Path maven = Files.createTempDirectory(root, "maven-properties-");
            write(maven, "pom.xml", """
                    <project>
                    <properties>
                    <java.version>17</java.version>
                    <maven.compiler.target>${java.version}</maven.compiler.target>
                    <maven.compiler.release>${release.version}</maven.compiler.release>
                    <release.version>21</release.version>
                    <!--
                    <java.version>25</java.version>
                    <artifactId>spring-modulith</artifactId>
                    -->
                    </properties>
                    <artifactId>spring-boot-starter-data-jpa</artifactId>
                    </project>
                    """);
            var aliasResult = service.detect(maven);
            var aliasContext = map(map(aliasResult.get("context")).get("technologies"));
            var aliasEvidence = list(aliasResult.get("evidence")).stream().map(JsonValues::map).toList();
            check(aliasContext.containsKey("spring-data-jpa"), "Boot data JPA starter is a JPA hint");
            check(!aliasContext.containsKey("spring-modulith"), "multi-line POM comment excluded");
            check("unknown".equals(map(aliasContext.get("jdk-target")).get("status")), "alias is not an effective target");
            check(!map(aliasContext.get("jdk-target")).containsKey("version"), "target version not inferred");
            var versions = new HashSet<Object>();
            for (var item : aliasEvidence) if ("jdk-target".equals(item.get("technology")) && item.get("observed_version") != null) versions.add(item.get("observed_version"));
            check(versions.equals(Set.of("17", "21")), "retain all numeric property hints, not comments");
            check(aliasEvidence.stream().anyMatch(e -> "target_property_reference".equals(e.get("role")) && Integer.valueOf(4).equals(e.get("line"))), "reference provenance");
            check(aliasEvidence.stream().anyMatch(e -> "target_property_value_hint".equals(e.get("role")) && Integer.valueOf(3).equals(e.get("line"))), "value provenance");
            check(!aliasContext.containsKey("jdk-runtime") && !aliasContext.containsKey("jdk-compiler"), "target aliases do not infer compiler or runtime");
            check(list(aliasResult.get("confirmations")).stream().map(JsonValues::map).anyMatch(q -> "jdk-target".equals(q.get("technology")) && "resolve_scope_or_conflicting_versions".equals(q.get("priority"))), "conflicting alias hints prompt confirmation");
            write(maven, "pom.xml", "<maven.compiler.target>${missing.property}</maven.compiler.target>");
            var missing = service.detect(maven);
            var missingTech = map(map(map(missing.get("context")).get("technologies")).get("jdk-target"));
            check("unknown".equals(missingTech.get("status")) && !missingTech.containsKey("version"), "unresolved property is still an unconfirmed hint");
            write(maven, "pom.xml", "<project><properties><maven.compiler.release>1.8</maven.compiler.release></properties></project>");
            check(versions(service.detect(maven), "jdk-target").isEmpty(), "legacy release literal does not accept the source/target 1.8 form");
            String legacyAlias = "<project><properties><release.level>1.8</release.level>"
                    + "<maven.compiler.release>${release.level}</maven.compiler.release></properties></project>";
            write(maven, "pom.xml", legacyAlias);
            var invalidReleaseAlias = service.detect(maven);
            check(versions(invalidReleaseAlias, "jdk-target").isEmpty()
                    && "unknown".equals(map(map(map(invalidReleaseAlias.get("context")).get("technologies")).get("jdk-target")).get("status")),
                    "legacy release property reference remains unknown for 1.8");
            write(maven, "pom.xml", legacyAlias.replace("1.8", "8"));
            check(versions(service.detect(maven), "jdk-target").equals(Set.of("8")), "legacy release property accepts the integer release form");
            write(maven, "pom.xml", legacyAlias.replace("maven.compiler.release", "maven.compiler.target"));
            check(versions(service.detect(maven), "jdk-target").equals(Set.of("8")), "legacy target property retains valid 1.8 normalization");
            write(maven, "pom.xml", legacyAlias.replace("</properties>", "<maven.compiler.target>${release.level}</maven.compiler.target></properties>"));
            check(versions(service.detect(maven), "jdk-target").equals(Set.of("8")), "shared property can still supply a valid target alongside an invalid release");
            // Independent synthetic coordinates distinguish a starter/validator from the library it references.
            var locks = new ProjectSource("module/gradle.lockfile", List.of(
                    "org.springframework:spring-core:6.2.0=compileClasspath",
                    "org.springframework.boot:spring-boot-starter-kafka:3.4.0=runtimeClasspath",
                    "org.springframework.boot:spring-boot-starter-data-jpa:3.4.0=runtimeClasspath",
                    "org.springframework.data:spring-data-jpa:3.4.1=runtimeClasspath",
                    "org.springframework.kafka:spring-kafka:3.3.0=runtimeClasspath",
                    "org.apache.kafka:kafka-clients:3.8.0=runtimeClasspath",
                    "org.hibernate.orm:hibernate-core:6.6.0.Final=runtimeClasspath",
                    "org.hibernate.validator:hibernate-validator:8.0.0.Final=runtimeClasspath",
                    "org.hibernate.models:hibernate-models:1.0.0=runtimeClasspath",
                    "mysql:mysql-connector-java:8.0.33=runtimeClasspath",
                    "org.graalvm.buildtools:native-gradle-plugin:0.10.0=runtimeClasspath",
                    "org.springframework:spring-core:malformed",
                    "org.springframework.boot.extra:spring-boot:1.0=runtimeClasspath"));
            var scoped = new ContextDiscoveryService(new Repository(), ignored -> List.of(locks),
                    new DefaultTechnologySignalCatalog(), RuntimeEnvironment.system()).detect(root);
            check(versions(scoped, "spring-framework").equals(Set.of("6.2.0")), "Spring Boot/Data/Kafka versions are not Spring Framework versions");
            check(versions(scoped, "spring-boot").equals(Set.of("3.4.0")), "Boot starter versions belong to Boot");
            check(versions(scoped, "spring-data-jpa").equals(Set.of("3.4.1")), "JPA version comes from direct coordinate");
            check(versions(scoped, "spring-kafka").equals(Set.of("3.3.0")), "Spring Kafka version comes from direct coordinate");
            check(versions(scoped, "kafka").equals(Set.of("3.8.0")), "Kafka client version excludes wrapper versions");
            check(versions(scoped, "hibernate-orm").equals(Set.of("6.6.0.Final")), "Hibernate ORM excludes model and validator releases");
            check(versions(scoped, "mysql").equals(Set.of("8.0.33")), "legacy MySQL driver coordinate accepted");
            check(versions(scoped, "graalvm-native-image").isEmpty(), "native build plugin version is not the runtime version");
            check(map(map(scoped.get("context")).get("technologies")).values().stream().map(JsonValues::map)
                    .allMatch(t -> "unknown".equals(t.get("status")) && !t.containsKey("version")), "lock evidence still never asserts use or effective version");
            compilerPluginObservations(root, service);
            ContextScanDiagnosticsTest.main(new String[0]);
            ContextScanIntegrationTest.main(new String[0]);
            ContextScopeRecoveryTest.main(new String[0]);
            System.out.println("PASS: ContextDiscoveryTest assertions=" + assertions);
        } finally {
            try (var files = Files.walk(root)) {
                for (Path file : files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).toList()) Files.deleteIfExists(file);
            }
        }
    }
}
