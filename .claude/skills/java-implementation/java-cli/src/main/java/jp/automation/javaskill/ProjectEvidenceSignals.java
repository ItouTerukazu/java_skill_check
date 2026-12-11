package jp.automation.javaskill;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** Recognizes bounded, literal declarations without evaluating build scripts. */
public final class ProjectEvidenceSignals {
    private static final Set<String> BUILD = Set.of("pom.xml", "build.gradle", "build.gradle.kts",
            "settings.gradle", "settings.gradle.kts", "gradle-wrapper.properties",
            "gradle.properties", "maven-wrapper.properties", "libs.versions.toml", "jvm.config");
    private static final Set<String> CONFIG = Set.of("application.properties", "application.yml", "application.yaml");
    private static final Pattern LOCK = Pattern.compile("^\\s*([\\w.-]+:[\\w.-]+):([^=\\s]+)=[\\w.-]+(?:\\s*,\\s*[\\w.-]+)*\\s*$");
    private record Signature(String role, String technology, String method, Pattern pattern) {}
    public record VersionHint(String role, String technology, String method, String version) {}
    public record MavenAnalysis(Map<Integer, List<VersionHint>> hints, boolean structuredUnresolved) {}
    private static final Pattern MAVEN_TARGET_PROPERTY = Pattern.compile(
            "<maven\\.compiler\\.(target|release)>\\s*\\$\\{([A-Za-z_][A-Za-z0-9_.-]{0,127})}\\s*</maven\\.compiler\\.\\1>");
    private static final Pattern MAVEN_NUMERIC_PROPERTY = Pattern.compile(
            "<([A-Za-z_][A-Za-z0-9_.-]{0,127})>\\s*(1\\.\\d+|\\d+)\\s*</\\1>");
    private static final List<Signature> MAVEN = List.of(
            signature("target", "jdk-target", "maven_release", "<maven\\.compiler\\.release>\\s*(\\d+)\\s*</"),
            signature("target", "jdk-target", "maven_target", "<maven\\.compiler\\.target>\\s*(1\\.\\d+|\\d+)\\s*</"),
            signature("source_language", null, "maven_source", "<maven\\.compiler\\.source>\\s*(1\\.\\d+|\\d+)\\s*</"),
            signature("build_jdk_hint", null, "maven_java_property", "<java\\.version>\\s*(1\\.\\d+|\\d+)\\s*</"));
    private static final List<Signature> GRADLE = List.of(
            signature("toolchain", "jdk-compiler", "gradle_toolchain", "languageVersion\\s*(?:=|\\.set\\s*\\()\\s*JavaLanguageVersion\\.of\\s*\\(\\s*(\\d+)\\s*\\)"),
            signature("target", "jdk-target", "gradle_release", "options\\.release\\s*(?:=|\\.set\\s*\\()\\s*(\\d+)\\b"),
            signature("target", "jdk-target", "gradle_target", "targetCompatibility\\s*=\\s*JavaVersion\\.VERSION_(1_\\d+|\\d+)\\b"),
            signature("source_language", null, "gradle_source", "sourceCompatibility\\s*=\\s*JavaVersion\\.VERSION_(1_\\d+|\\d+)\\b"));
    private static final List<Signature> CI = List.of(
            signature("ci_jdk", null, "ci_java_version", "^\\s*java-version\\s*:\\s*['\"]?(\\d+(?:\\.\\d+){0,3})['\"]?\\s*(?:#.*)?$"));
    private static final List<Signature> CONTAINER = List.of(
            signature("container_jdk", null, "container_base_image", "(?i)^\\s*FROM\\s+(?:[^\\s/]+/)*(?:eclipse-temurin|openjdk|amazoncorretto):([0-9]+)(?:[-.][^\\s]+)?(?:\\s|$)"));
    private static final List<Signature> LOCAL = List.of(
            signature("local_jdk", null, "local_java_version", "^\\s*(?:java=)?(\\d+(?:\\.\\d+){0,3})(?:-[a-zA-Z0-9.-]+)?\\s*$"));
    private static Signature signature(String role, String technology, String method, String regex) {
        return new Signature(role, technology, method, Pattern.compile(regex));
    }
    private ProjectEvidenceSignals() {}
    private static String name(String path) { return path.substring(path.lastIndexOf('/') + 1); }
    public static String kind(String path) {
        String name = name(path);
        if (name.endsWith(".java")) return "source_reference";
        if (name.endsWith(".lockfile")) return "dependency_lock_hint";
        if (Set.of("dependency-tree.txt", "dependency-list.txt", "dependencies.txt").contains(name)) return "dependency_report_hint";
        if (path.startsWith(".github/workflows/") && (name.endsWith(".yml") || name.endsWith(".yaml"))
                || Set.of(".gitlab-ci.yml", "Jenkinsfile").contains(name)) return "ci_configuration";
        if (Set.of("Dockerfile", "Containerfile").contains(name)) return "container_build";
        if (Set.of(".java-version", ".sdkmanrc").contains(name)) return "local_jdk_configuration";
        if (BUILD.contains(name) || CONFIG.contains(name)) return "build_or_config_declaration";
        return "unsupported";
    }
    /** Remove XML comments before inspecting a POM, preserving evidence line indexes. */
    public static List<String> observationLines(String path, List<String> lines) {
        if (!name(path).equals("pom.xml")) return lines;
        List<String> clean = new ArrayList<>(lines.size());
        boolean comment = false;
        for (String line : lines) {
            StringBuilder visible = new StringBuilder();
            int offset = 0;
            while (offset < line.length()) {
                String delimiter = comment ? "-->" : "<!--";
                int next = line.indexOf(delimiter, offset);
                if (!comment) visible.append(line, offset, next < 0 ? line.length() : next);
                if (next < 0) break;
                comment = !comment;
                offset = next + delimiter.length();
                if (comment) visible.append(' ');
            }
            clean.add(visible.toString());
        }
        return List.copyOf(clean);
    }

    /** Link literal same-POM property hints to explicit target/release references.
     * These are observations, not effective-model interpolation: parent, profile,
     * CLI and environment overrides remain unresolved. No Maven execution occurs.
     */
    public static Map<Integer, List<VersionHint>> mavenTargetPropertyHints(String path, List<String> sourceLines) {
        return mavenAnalysis(path, sourceLines).hints();
    }

    public static MavenAnalysis mavenAnalysis(String path, List<String> sourceLines) {
        if (!name(path).equals("pom.xml")) return new MavenAnalysis(Map.of(), false);
        List<String> lines = observationLines(path, sourceLines);
        Map<Integer, List<VersionHint>> result = new LinkedHashMap<>();
        Map<String, Set<String>> referenced = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.length() > 4096) continue;
            var ref = MAVEN_TARGET_PROPERTY.matcher(line);
            while (ref.find()) {
                referenced.computeIfAbsent(ref.group(2), ignored -> new LinkedHashSet<>()).add(ref.group(1));
                result.computeIfAbsent(i, ignored -> new ArrayList<>()).add(new VersionHint(
                        "target_property_reference", "jdk-target", "maven_target_property_reference", null));
            }
        }
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.length() > 4096) continue;
            var value = MAVEN_NUMERIC_PROPERTY.matcher(line);
            while (value.find()) {
                Set<String> options = referenced.get(value.group(1));
                if (options == null) continue;
                String version = literalJdkVersion(value.group(2), !options.contains("target"));
                if (version == null) continue;
                result.computeIfAbsent(i, ignored -> new ArrayList<>()).add(new VersionHint(
                        "target_property_value_hint", "jdk-target", "maven_target_property_literal", version));
            }
        }
        var structured = compilerPluginHints(sourceLines);
        for (var entry : structured.hints().entrySet()) {
            result.computeIfAbsent(entry.getKey(), ignored -> new ArrayList<>()).addAll(entry.getValue());
        }
        return new MavenAnalysis(result, structured.structuredUnresolved());
    }

    private record PomValue(String name, String value, int line) {}
    private static final class CompilerPlugin {
        String group;
        String artifact;
        int groups;
        int artifacts;
        final List<PomValue> configuration = new ArrayList<>();
        boolean recognized() {
            return artifacts == 1 && "maven-compiler-plugin".equals(artifact) && groups <= 1
                    && (groups == 0 || "org.apache.maven.plugins".equals(group));
        }
    }

    /** Observe root build/plugins only; never construct Maven's effective model. */
    private static MavenAnalysis compilerPluginHints(List<String> lines) {
        long length = lines.stream().mapToLong(line -> (long) line.length() + 1).sum();
        if (length > 256 * 1024) return new MavenAnalysis(Map.of(), true);
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setXMLResolver((publicId, systemId, baseUri, namespace) -> {
            throw new XMLStreamException("external XML resources are forbidden");
        });
        var properties = new LinkedHashMap<String, List<PomValue>>();
        var declarations = new ArrayList<PomValue>();
        var parentLines = new ArrayList<Integer>();
        var path = new ArrayList<String>();
        CompilerPlugin plugin = null;
        XMLStreamReader reader = null;
        try {
            reader = factory.createXMLStreamReader(new StringReader(String.join("\n", lines)));
            int elements = 0;
            String rootNamespace = null;
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.DTD || event == XMLStreamConstants.ENTITY_REFERENCE) return new MavenAnalysis(Map.of(), true);
                if (event == XMLStreamConstants.START_ELEMENT) {
                    if (++elements > 8192 || path.size() >= 64) return new MavenAnalysis(Map.of(), true);
                    String namespace = reader.getNamespaceURI() == null ? "" : reader.getNamespaceURI();
                    if (path.isEmpty()) rootNamespace = namespace;
                    String name = namespace.equals(rootNamespace)
                            && (namespace.isEmpty() || namespace.equals("http://maven.apache.org/POM/4.0.0"))
                            ? reader.getLocalName() : "#foreign";
                    path.add(name);
                    if (path.size() == 1 && !name.equals("project")) return new MavenAnalysis(Map.of(), true);
                    if (path.equals(List.of("project", "parent"))) parentLines.add(reader.getLocation().getLineNumber() - 1);
                    if (path.equals(List.of("project", "build", "plugins", "plugin"))) plugin = new CompilerPlugin();
                    boolean property = path.size() == 3 && path.subList(0, 2).equals(List.of("project", "properties"))
                            && name.matches("[A-Za-z_][A-Za-z0-9_.-]{0,127}");
                    boolean identity = plugin != null && path.size() == 5
                            && path.subList(0, 4).equals(List.of("project", "build", "plugins", "plugin"))
                            && Set.of("groupId", "artifactId").contains(name);
                    boolean configuration = plugin != null && path.size() == 6
                            && path.subList(0, 5).equals(List.of("project", "build", "plugins", "plugin", "configuration"))
                            && Set.of("source", "target", "release").contains(name);
                    if (property || identity || configuration) {
                        int line = reader.getLocation().getLineNumber() - 1;
                        var value = new PomValue(name, reader.getElementText().trim(), line);
                        if (property) properties.computeIfAbsent(name, ignored -> new ArrayList<>()).add(value);
                        if (identity && name.equals("groupId")) { plugin.group = value.value(); plugin.groups++; }
                        if (identity && name.equals("artifactId")) { plugin.artifact = value.value(); plugin.artifacts++; }
                        if (configuration) plugin.configuration.add(value);
                        path.remove(path.size() - 1); // getElementText consumes this element's end event.
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    if (path.equals(List.of("project", "build", "plugins", "plugin"))) {
                        if (plugin != null && plugin.recognized()) declarations.addAll(plugin.configuration);
                        plugin = null;
                    }
                    path.remove(path.size() - 1);
                }
            }
        } catch (XMLStreamException exception) {
            return new MavenAnalysis(Map.of(), true); // No partial structured evidence from rejected XML.
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (XMLStreamException ignored) { /* String-backed reader only. */ }
            }
        }
        var result = new LinkedHashMap<Integer, List<VersionHint>>();
        // Parent presence is only a scope limitation; never read relativePath or resolve a parent.
        for (int line : parentLines) {
            result.computeIfAbsent(line, ignored -> new ArrayList<>()).add(new VersionHint(
                    "build_configuration_inheritance", null, "maven_parent_declaration", null));
        }
        // Root properties on long lines cannot reach the bounded lexical scanner.
        // Reuse the already validated XML structure; do not evaluate parent/profile overrides.
        for (String property : List.of("maven.compiler.release", "maven.compiler.target", "maven.compiler.source", "java.version")) {
            List<PomValue> values = properties.getOrDefault(property, List.of());
            if (values.size() != 1) continue;
            PomValue value = values.get(0);
            if (value.line() < 0 || value.line() >= lines.size() || lines.get(value.line()).length() <= 4096) continue;
            boolean target = property.equals("maven.compiler.release") || property.equals("maven.compiler.target");
            String version = literalJdkVersion(value.value(), property.equals("maven.compiler.release"));
            if (version == null) continue;
            String role = target ? "target" : property.equals("maven.compiler.source") ? "source_language" : "build_jdk_hint";
            result.computeIfAbsent(value.line(), ignored -> new ArrayList<>()).add(new VersionHint(
                    role, target ? "jdk-target" : null, "maven_root_property_stax", version));
        }
        for (PomValue declaration : declarations) {
            String technology = declaration.name().equals("source") ? null : "jdk-target";
            String role = declaration.name().equals("source") ? "source_language" : "target";
            String method = "maven_compiler_plugin_" + declaration.name();
            boolean release = declaration.name().equals("release");
            String version = literalJdkVersion(declaration.value(), release);
            var reference = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_.-]{0,127})}").matcher(declaration.value());
            if (reference.matches()) {
                List<PomValue> values = properties.getOrDefault(reference.group(1), List.of());
                version = values.size() == 1 ? literalJdkVersion(values.get(0).value(), release) : null;
                if (version != null) {
                    result.computeIfAbsent(values.get(0).line(), ignored -> new ArrayList<>()).add(new VersionHint(
                            technology == null ? "source_property_value_hint" : "target_property_value_hint",
                            technology, "maven_compiler_plugin_property_literal", version));
                }
                method += "_property_reference";
            }
            result.computeIfAbsent(declaration.line(), ignored -> new ArrayList<>()).add(new VersionHint(role, technology, method, version));
        }
        return new MavenAnalysis(result, false);
    }

    private static String literalJdkVersion(String value, boolean release) {
        if (!value.matches(release ? "\\d+" : "1\\.\\d+|\\d+")) return null;
        return value.startsWith("1.") ? value.substring(2) : value;
    }

    public record LockCoordinate(String groupArtifact, String version) {}

    public static LockCoordinate lockCoordinate(String path, String line) {
        if (!kind(path).equals("dependency_lock_hint")) return null;
        var match = LOCK.matcher(line);
        return match.matches() ? new LockCoordinate(match.group(1), match.group(2)) : null;
    }
    public static List<VersionHint> jdkDeclarations(String path, String line) {
        String name = name(path);
        List<Signature> signatures = switch (kind(path)) {
            case "ci_configuration" -> CI;
            case "container_build" -> CONTAINER;
            case "local_jdk_configuration" -> LOCAL;
            case "build_or_config_declaration" -> name.equals("pom.xml") ? MAVEN
                    : name.startsWith("build.gradle") ? GRADLE : List.of();
            default -> List.of();
        };
        List<VersionHint> hints = new ArrayList<>();
        for (Signature signature : signatures) {
            var matcher = signature.pattern().matcher(line);
            while (matcher.find()) {
                String version = matcher.group(1).replace('_', '.');
                if (version.matches("1\\.\\d+")) version = version.substring(2);
                hints.add(new VersionHint(signature.role(), signature.technology(), signature.method(), version));
            }
        }
        return List.copyOf(hints);
    }
}
