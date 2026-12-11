package jp.automation.javaskill;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/** Catalog-wide acceptance using the same planner and selector as the CLI. */
public final class KnowledgeCoverageTest {
    private KnowledgeCoverageTest() {}

    private static final class ObservedRepository implements KnowledgeRepository {
        private final KnowledgeRepository delegate;
        final Set<String> reads = new LinkedHashSet<>();
        ObservedRepository(KnowledgeRepository delegate) { this.delegate = delegate; }
        @Override public Map<String, Object> manifest() { return delegate.manifest(); }
        @Override public List<Map<String, Object>> descriptors() { return delegate.descriptors(); }
        @Override public Map<String, Object> module(String path) throws IOException {
            reads.add(path);
            return delegate.module(path);
        }
        @Override public Object reference(String path) throws IOException { return delegate.reference(path); }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Map<String, Object> context(KnowledgeRepository repository, boolean enabled) {
        var facts = obj();
        for (String id : strings(repository.manifest().get("fact_catalog"))) facts.put(id, enabled);
        var technologies = obj();
        for (String id : strings(repository.manifest().get("technology_catalog"))) {
            technologies.put(id, enabled ? obj("status", "used", "version", "26") : obj("status", "absent"));
        }
        return obj("schema_version", 2, "language", "java", "facts", facts,
                "technologies", technologies, "profiles", List.of("default"));
    }

    private static Map<String, Object> row(Map<String, Object> report, Object id) {
        return list(report.get("modules")).stream().map(JsonValues::map)
                .filter(r -> id.equals(r.get("id"))).findFirst().orElseThrow();
    }

    public static Map<String, Object> verify(KnowledgeRepository source) throws IOException {
        var repository = new ObservedRepository(source);
        var conditions = new TrivalentRuleConditionEvaluator(new NumericVersionComparator());
        var validator = new ContextValidator(repository);
        var planner = new ModulePlanner(repository, validator, conditions);
        var selector = new RuleSelectionService(repository, validator, planner, conditions,
                new ProjectPolicyService(repository, conditions));
        Set<String> expectedModules = new LinkedHashSet<>();
        Set<String> expectedPaths = new LinkedHashSet<>();
        Set<String> expectedRules = new LinkedHashSet<>();
        for (var descriptor : repository.descriptors()) {
            check(expectedModules.add(str(descriptor.get("id"))), "duplicate module");
            check(expectedPaths.add(str(descriptor.get("path"))), "duplicate module path");
            for (String rule : strings(descriptor.get("rule_ids"))) check(expectedRules.add(rule), "duplicate rule: " + rule);
        }
        check(!expectedRules.isEmpty(), "empty knowledge catalog");
        var all = context(repository, true);
        var plan = planner.plan(all, true);
        check(repository.reads.isEmpty(), "planning loaded a module body");
        for (var descriptor : repository.descriptors()) {
            check("applicable".equals(row(plan, descriptor.get("id")).get("status")),
                    "all-enabled coverage context no longer activates " + descriptor.get("id") + "; update acceptance context explicitly");
        }
        var selection = selector.select(all, null, true, true);
        check(repository.reads.equals(expectedPaths), "all-enabled selection did not read every indexed module");
        check(new LinkedHashSet<>(strings(selection.get("loaded_modules"))).equals(expectedModules), "loaded module IDs differ");
        Set<String> selected = new LinkedHashSet<>();
        for (Object raw : list(selection.get("rows"))) {
            var result = map(raw);
            check(selected.add(str(result.get("id"))), "duplicate selected rule");
            check("not_run".equals(result.get("validation_status")), "selection must not certify implementation");
        }
        check(selected.equals(expectedRules), "selection coverage differs from manifest");
        repository.reads.clear();
        var shown = selector.show(new ArrayList<>(expectedRules), null);
        Set<String> shownIds = new LinkedHashSet<>();
        Set<String> cited = new LinkedHashSet<>();
        for (Object raw : list(shown.get("rules"))) {
            var rule = map(raw);
            check(shownIds.add(str(rule.get("id"))), "duplicate displayed rule");
            cited.addAll(strings(rule.get("evidence_refs")));
        }
        Set<String> sources = new LinkedHashSet<>();
        for (Object raw : list(shown.get("sources"))) check(sources.add(str(map(raw).get("id"))), "duplicate displayed source");
        check(shownIds.equals(expectedRules) && sources.equals(cited), "rule detail or source coverage differs");
        int adapterCases = 0;
        for (var descriptor : repository.descriptors()) {
            if (!"adapter".equals(descriptor.get("layer"))) continue;
            var activation = map(descriptor.get("activation"));
            check("technology".equals(activation.get("op")), "adapter activation contract changed; add explicit acceptance case");
            String id = str(activation.get("id"));
            for (String status : List.of("used", "candidate", "absent", "unknown")) {
                var c = context(repository, false);
                map(c.get("technologies")).put(id, obj("status", status));
                repository.reads.clear();
                var module = row(planner.plan(c, false), descriptor.get("id"));
                boolean active = status.equals("used") || status.equals("candidate");
                String expected = active ? "applicable" : status.equals("absent") ? "not_applicable" : "unknown";
                check(expected.equals(module.get("status")), id + ": " + status + " plan mismatch");
                check(repository.reads.isEmpty(), "isolated plan read module body");
                var result = selector.select(c, null, false, false);
                check(repository.reads.contains(descriptor.get("path")) == active, id + ": adapter loaded in wrong state");
                for (var other : repository.descriptors()) {
                    if ("adapter".equals(other.get("layer")) && !descriptor.get("id").equals(other.get("id"))) {
                        check(!repository.reads.contains(other.get("path")), "unrelated adapter loaded: " + other.get("id"));
                    }
                }
                if (status.equals("candidate")) {
                    for (Object raw : list(result.get("rows"))) {
                        var selectedRule = map(raw);
                        if (descriptor.get("id").equals(selectedRule.get("module_id"))) {
                            check(!"applicable".equals(selectedRule.get("implementation_applicability")), "candidate rule leaked into implementation");
                        }
                    }
                }
                adapterCases++;
            }
        }
        return obj("status", "passed", "module_count", expectedModules.size(), "rule_count", expectedRules.size(),
                "source_count", cited.size(), "adapter_state_cases", adapterCases,
                "scope", "synthetic contexts against supplied catalog; not product integration or performance evidence");
    }
}
