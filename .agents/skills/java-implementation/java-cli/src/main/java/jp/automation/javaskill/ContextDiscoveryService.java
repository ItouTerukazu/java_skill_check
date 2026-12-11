package jp.automation.javaskill;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static jp.automation.javaskill.JsonValues.*;

/** Read-only discovery of evidence candidates, never an adoption or execution decision. */
public final class ContextDiscoveryService {
    private static final int MAX_EVIDENCE = 200;
    private static final int MAX_ANALYSIS_LINE = 4096;
    private final KnowledgeRepository repository;
    private final ProjectSourceCatalog sources;
    private final TechnologySignalCatalog hints;
    private final RuntimeEnvironment runtime;

    public ContextDiscoveryService(KnowledgeRepository repository, ProjectSourceCatalog sources,
            TechnologySignalCatalog hints, RuntimeEnvironment runtime) {
        this.repository = java.util.Objects.requireNonNull(repository);
        this.sources = java.util.Objects.requireNonNull(sources);
        this.hints = java.util.Objects.requireNonNull(hints);
        this.runtime = java.util.Objects.requireNonNull(runtime);
    }

    private static final class Observations {
        final List<Object> evidence = new ArrayList<>();
        final Map<String, Set<String>> refs = new TreeMap<>();
        final Map<String, Set<String>> versions = new TreeMap<>();
        final ContextObservationBudget budget = new ContextObservationBudget(MAX_EVIDENCE);
        final Map<String, Long> omittedByTechnology = new TreeMap<>();
        long unresolvedCiJdkHints;
        long longLinesSkipped;
        long filesWithLongLines;
        long unsupportedWorkflowTabLines;
        long unresolvedMavenParents;
        long unresolvedMavenStructuredPoms;
        void record(String technology, String path, int line, String kind, String method, String role, String version) {
            if (technology != null) refs.computeIfAbsent(technology, ignored -> new LinkedHashSet<>());
            if ("ci_jdk".equals(role) && version == null) unresolvedCiJdkHints++;
            if ("maven_parent_declaration".equals(method)) unresolvedMavenParents++;
            if (!budget.admit(path)) {
                if (technology != null) omittedByTechnology.merge(technology, 1L, Long::sum);
                return;
            }
            String id = "observation-" + (evidence.size() + 1);
            evidence.add(obj("id", id, "technology", technology, "path", path, "line", line,
                    "evidence_type", kind, "collection_method", method, "role", role,
                    "observed_version", version, "observation_status", "unconfirmed"));
            if (technology != null) {
                refs.get(technology).add(id);
                if (version != null) versions.computeIfAbsent(technology, ignored -> new LinkedHashSet<>()).add(version);
            }
        }
    }

    public Map<String, Object> detect(Path directory) throws IOException {
        var scan = sources.scan(directory);
        List<ProjectSource> observed = scan.sources();
        Set<String> technologies = new LinkedHashSet<>(strings(repository.manifest().get("technology_catalog")));
        Observations observations = new Observations();
        var patterns = new TreeMap<>(hints.hints());
        var lockPatterns = new TreeMap<>(hints.lockHints());
        for (ProjectSource file : observed) {
            String path = file.relativePath();
            String kind = ProjectEvidenceSignals.kind(path);
            if (kind.equals("unsupported")) continue;
            String name = path.substring(path.lastIndexOf('/') + 1);
            for (String tool : List.of("maven", "gradle")) {
                if (!technologies.contains(tool)) continue;
                if (tool.equals("maven") && name.equals("pom.xml")
                        || tool.equals("gradle") && (name.startsWith("build.gradle") || name.startsWith("settings.gradle") || name.equals("gradle-wrapper.properties"))) {
                    observations.record(tool, path, 1, kind, "build_file_name", "build_tool_hint", null);
                }
            }
            List<String> lines = ProjectEvidenceSignals.observationLines(path, file.lines());
            var mavenAnalysis = ProjectEvidenceSignals.mavenAnalysis(path, file.lines());
            var mavenPropertyHints = mavenAnalysis.hints();
            if (mavenAnalysis.structuredUnresolved()) observations.unresolvedMavenStructuredPoms++;
            boolean workflow = CiJavaVersionSignal.supports(path);
            var ciHints = workflow ? CiJavaVersionSignal.inspect(lines) : Map.<Integer, CiJavaVersionSignal.Hint>of();
            boolean fileHasLongLine = false;
            for (int index = 0; index < lines.size(); index++) {
                String line = lines.get(index);
                boolean comment = line.stripLeading().startsWith("//") || line.stripLeading().startsWith("#")
                        || line.stripLeading().startsWith("<!--");
                if (!comment && line.length() > MAX_ANALYSIS_LINE) {
                    observations.longLinesSkipped++;
                    fileHasLongLine = true;
                }
                boolean lexicalSkipped = comment || line.length() > MAX_ANALYSIS_LINE;
                if (lexicalSkipped) {
                    // Retain independently parsed, bounded StAX observations even when
                    // lexical scans deliberately skip this line.
                    for (var declaration : mavenPropertyHints.getOrDefault(index, List.of())) {
                        if (declaration.technology() == null || technologies.contains(declaration.technology())) {
                            observations.record(declaration.technology(), path, index + 1, kind,
                                    declaration.method(), declaration.role(), declaration.version());
                        }
                    }
                    continue;
                }
                if (workflow && line.indexOf('\t') >= 0) observations.unsupportedWorkflowTabLines++;
                if (workflow) {
                    var declaration = ciHints.get(index);
                    if (declaration != null) observations.record(null, path, index + 1, kind,
                            declaration.method(), "ci_jdk", declaration.version());
                } else {
                    for (var declaration : ProjectEvidenceSignals.jdkDeclarations(path, line)) {
                        String tech = technologies.contains(declaration.technology()) ? declaration.technology() : null;
                        observations.record(tech, path, index + 1, kind, declaration.method(), declaration.role(), declaration.version());
                    }
                }
                for (var declaration : mavenPropertyHints.getOrDefault(index, List.of())) {
                    if (declaration.technology() == null || technologies.contains(declaration.technology())) {
                        observations.record(declaration.technology(), path, index + 1, kind,
                                declaration.method(), declaration.role(), declaration.version());
                    }
                }
                if (kind.equals("dependency_lock_hint")) {
                    var coordinate = ProjectEvidenceSignals.lockCoordinate(path, line);
                    if (coordinate != null) {
                        for (var hint : lockPatterns.entrySet()) {
                            if (technologies.contains(hint.getKey()) && hint.getValue().matcher(coordinate.groupArtifact()).matches()) {
                                observations.record(hint.getKey(), path, index + 1, "dependency_lock_coordinate",
                                        "gradle_lock_coordinate", "technology_hint", coordinate.version());
                            }
                        }
                    }
                    continue; // Never apply fuzzy source/build patterns to lockfile version attribution.
                }
                for (var hint : patterns.entrySet()) {
                    if (hint.getKey().equals("maven") || hint.getKey().equals("gradle")
                            || !technologies.contains(hint.getKey()) || !hint.getValue().matcher(line).find()) continue;
                    observations.record(hint.getKey(), path, index + 1, kind,
                            "read_only_regex", "technology_hint", null);
                }
            }
            if (fileHasLongLine) observations.filesWithLongLines++;
        }
        Map<String, Object> proposed = new LinkedHashMap<>();
        List<Object> questions = new ArrayList<>();
        for (var entry : observations.refs.entrySet()) {
            String id = entry.getKey();
            List<String> versions = List.copyOf(observations.versions.getOrDefault(id, Set.of()));
            List<String> refs = List.copyOf(entry.getValue());
            proposed.put(id, obj("status", "unknown", "evidence_refs", refs));
            long omitted = observations.omittedByTechnology.getOrDefault(id, 0L);
            String priority = omitted > 0 ? "retrieve_unrecorded_evidence"
                    : versions.size() > 1 ? "resolve_scope_or_conflicting_versions" : "confirm_usage_and_effective_version";
            questions.add(obj("technology", id, "priority", priority,
                    "observed_versions", versions, "evidence_refs", refs, "omitted_evidence_count", omitted,
                    "question", "Confirm actual usage, module/profile and effective version; static declarations are not execution evidence"));
        }
        Map<String, Object> context = obj("schema_version", 2, "language", "java",
                "facts", obj(), "technologies", proposed, "profiles", List.of("default"));
        return obj("context", context, "project_root", directory.toAbsolutePath().normalize().toString(),
                "files_examined", observed.size(), "source_coverage", scan.coverage(),
                "analysis_coverage", obj("max_lexical_line_chars", MAX_ANALYSIS_LINE,
                        "long_lines_skipped", observations.longLinesSkipped,
                        "files_with_long_lines_skipped", observations.filesWithLongLines,
                        "workflow_tab_lines_unresolved", observations.unsupportedWorkflowTabLines,
                        "maven_parent_declarations_unresolved", observations.unresolvedMavenParents,
                        "maven_structured_poms_unresolved", observations.unresolvedMavenStructuredPoms,
                        "known_incomplete", observations.longLinesSkipped > 0 || observations.unsupportedWorkflowTabLines > 0
                                || observations.unresolvedMavenParents > 0 || observations.unresolvedMavenStructuredPoms > 0),
                "evidence", observations.evidence,
                "evidence_truncated", observations.budget.truncated(), "evidence_coverage", observations.budget.summary(),
                "unresolved_ci_jdk_hints", observations.unresolvedCiJdkHints, "confirmations", questions,
                "skill_jdk", runtime.describe(), "executed_build", false, "performed_network_requests", false,
                "warning", "Bounded static observations may be incomplete; no used/candidate/absent status or effective JDK is inferred; CI expressions are not evaluated");
    }
}
