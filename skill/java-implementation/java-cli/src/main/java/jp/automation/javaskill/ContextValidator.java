package jp.automation.javaskill;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

import static jp.automation.javaskill.JsonValues.*;

/** Validates external context without inferring a technology from its dependency declaration. */
public final class ContextValidator {
    private final KnowledgeRepository repository;

    public ContextValidator(KnowledgeRepository repository) {
        this.repository = java.util.Objects.requireNonNull(repository);
    }

    public Map<String, Object> validate(Object value) {
        Map<String, Object> context = map(value);
        require(Set.of("schema_version", "language", "facts", "technologies", "profiles", "decision_scope")
                .containsAll(context.keySet()), "unknown context field");
        require(number(context.get("schema_version")) == 2 && "java".equals(context.get("language")),
                "context schema v2 with language java is required");
        Map<String, Object> facts = context.containsKey("facts") ? map(context.get("facts")) : Map.of();
        Map<String, Object> technologies = context.containsKey("technologies")
                ? map(context.get("technologies")) : Map.of();
        Set<String> knownFacts = new HashSet<>(strings(repository.manifest().get("fact_catalog")));
        Set<String> knownTechnologies = new HashSet<>(strings(repository.manifest().get("technology_catalog")));

        for (var entry : facts.entrySet()) {
            require(knownFacts.contains(entry.getKey())
                    && (entry.getValue() == null || entry.getValue() instanceof Boolean),
                    "unknown or invalid context fact: " + entry.getKey());
        }
        for (var entry : technologies.entrySet()) {
            require(knownTechnologies.contains(entry.getKey()),
                    "unknown context technology: " + entry.getKey());
            Map<String, Object> technology = map(entry.getValue());
            require(Set.of("status", "version", "evidence_refs").containsAll(technology.keySet()),
                    "unknown technology field: " + entry.getKey());
            String status = str(technology.get("status"));
            require(List.of("used", "candidate", "absent", "unknown").contains(status),
                    "invalid technology status");
            if (technology.get("version") != null) {
                str(technology.get("version"));
                require(!status.equals("absent"), "absent technology must not have a version");
            }
            if (technology.containsKey("evidence_refs")) {
                List<String> refs = strings(technology.get("evidence_refs"));
                require(new HashSet<>(refs).size() == refs.size(), "duplicate technology evidence references");
            }
        }
        List<String> profiles = context.containsKey("profiles")
                ? strings(context.get("profiles")) : List.of("default");
        require(!profiles.isEmpty() && new HashSet<>(profiles).size() == profiles.size(),
                "context requires unique profiles");
        for (String profile : profiles) {
            require(map(repository.manifest().get("profiles")).containsKey(profile),
                    "unknown context profile: " + profile);
        }
        Map<String, Object> result = obj("schema_version", 2, "language", "java", "facts", facts,
                "technologies", technologies, "profiles", profiles);
        if (context.containsKey("decision_scope")) result.put("decision_scope", str(context.get("decision_scope")));
        return result;
    }
}
