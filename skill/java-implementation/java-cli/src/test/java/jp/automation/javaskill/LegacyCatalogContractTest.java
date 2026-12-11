package jp.automation.javaskill;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static jp.automation.javaskill.JsonValues.*;

/** Expected values ported from the v0.5.0 Node catalog tests (ed6c7999). */
public final class LegacyCatalogContractTest {
    private int cases;
    private final KnowledgeRepository repository;
    private final RuleConditionEvaluator conditions = new TrivalentRuleConditionEvaluator(new NumericVersionComparator());
    private final ContextValidator contexts;
    private final ModulePlanner planner;
    private final RuleSelectionService selector;

    public LegacyCatalogContractTest(KnowledgeRepository repository) {
        this.repository = repository;
        contexts = new ContextValidator(repository);
        planner = new ModulePlanner(repository, contexts, conditions);
        selector = new RuleSelectionService(repository, contexts, planner, conditions, new ProjectPolicyService(repository, conditions));
    }

    private static Map<String, Object> context(Map<String, Object> facts, Map<String, Object> technologies) {
        return obj("schema_version", 2, "language", "java", "facts", facts, "technologies", technologies);
    }
    private static Map<String, Object> tech(String status) { return obj("status", status); }
    private static Map<String, Object> tech(String status, String version) { return obj("status", status, "version", version); }
    private static Map<String, Object> fact(String name) { return obj("op", "fact", "name", name); }
    private static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    private void passed(String name) { cases++; System.out.println("PASS legacy: " + name); }
    private static Map<String, Object> row(Map<String, Object> report, String collection, String id) {
        return list(report.get(collection)).stream().map(JsonValues::map).filter(r -> id.equals(r.get("id"))).findFirst().orElseThrow();
    }
    private static boolean has(Map<String, Object> report, String id) {
        return list(report.get("rows")).stream().map(JsonValues::map).anyMatch(r -> id.equals(r.get("id")));
    }
    private static String status(Map<String, Object> plan, String suffix) {
        return str(row(plan, "modules", "cko-dm-java-" + suffix).get("status"));
    }
    private Map<String, Object> select(Map<String, Object> c) throws IOException { return selector.select(c, null, false, false); }
    private static boolean loaded(Map<String, Object> r, String suffix) {
        return strings(r.get("loaded_modules")).stream().anyMatch(id -> id.endsWith(suffix));
    }
    private static final class Observed implements KnowledgeRepository {
        final KnowledgeRepository delegate;
        final List<String> paths = new ArrayList<>();
        Observed(KnowledgeRepository delegate) { this.delegate = delegate; }
        @Override public Map<String, Object> manifest() { return delegate.manifest(); }
        @Override public List<Map<String, Object>> descriptors() { return delegate.descriptors(); }
        @Override public Map<String, Object> module(String path) throws IOException { paths.add(path); return delegate.module(path); }
        @Override public Object reference(String path) throws IOException { paths.add(path); return delegate.reference(path); }
    }

    /** Selection expectations can also be exercised with an independently verified selection projection. */
    public int verifySelection(Object policy, Object assessment) throws IOException {
        int start = cases;
        var c = context(obj("virtual_threads", true), obj("jdk-runtime", tech("used", "17"), "kafka", tech("absent"), "gradle", tech("absent")));
        var plan = planner.plan(c, false);
        for (String id : List.of("adapter-kafka", "adapter-gradle", "jdk-virtual-threads", "jdk24-security-manager", "jdk26-final-fields")) {
            check("not_applicable".equals(status(plan, id)), "Java17 excluded: " + id);
        }
        var selected = select(c);
        check(!loaded(selected, "adapter-kafka") && !loaded(selected, "adapter-gradle"), "unused adapters not loaded");
        passed("java17-exclusions");
        check("unknown".equals(status(planner.plan(context(obj("annotation_processing", true), obj("jdk-compiler", tech("used"))), false), "jdk23-annotation-processing")), "unknown compiler version");
        passed("unknown-version");
        for (String version : List.of("25", "26", "26-ea")) {
            String expected = version.equals("26") ? "applicable" : version.equals("25") ? "not_applicable" : "unknown";
            check(expected.equals(status(planner.plan(context(obj(), obj("jdk-runtime", tech("used", version))), false), "jdk26-final-fields")), "runtime version " + version);
        }
        passed("version-prerelease");
        c = context(obj("annotation_processing", true, "virtual_threads", true), obj("jdk-compiler", tech("used", "25"), "jdk-target", tech("used", "17"), "jdk-runtime", tech("used", "17")));
        plan = planner.plan(c, false);
        check("applicable".equals(status(plan, "jdk23-annotation-processing")), "compiler gate");
        check("not_applicable".equals(status(plan, "jdk-virtual-threads")) && "not_applicable".equals(status(plan, "jdk24-security-manager")), "runtime gate independent of compiler");
        passed("compiler-target-runtime");
        c = contexts.validate(context(obj("external_input", true, "external_io", null), obj()));
        check(conditions.evaluate(obj("op", "and", "args", List.of(fact("external_input"), fact("external_io"))), c) == Truth.UNKNOWN, "and unknown");
        check(conditions.evaluate(obj("op", "or", "args", List.of(fact("external_input"), fact("external_io"))), c) == Truth.TRUE, "or true");
        check(conditions.evaluate(obj("op", "not", "arg", fact("external_io")), c) == Truth.UNKNOWN, "not unknown");
        passed("three-valued-logic");
        c = context(obj(), obj()); c.put("profiles", List.of("event-driven"));
        check(!loaded(select(c), "adapter-kafka"), "profile does not infer technology");
        passed("profile-does-not-infer");
        var observed = new Observed(repository);
        var observedContexts = new ContextValidator(observed);
        var observedSelector = new RuleSelectionService(observed, observedContexts, new ModulePlanner(observed, observedContexts, conditions), conditions, new ProjectPolicyService(observed, conditions));
        selected = observedSelector.select(context(obj(), obj()), null, false, false);
        check(observed.paths.size() == list(selected.get("loaded_modules")).size() && observed.paths.stream().allMatch(path -> path.startsWith("modules/")), "unknown module not read");
        check(list(selected.get("rows")).stream().map(JsonValues::map).allMatch(r -> "not_run".equals(r.get("validation_status"))), "selection cannot certify");
        passed("unknown-module-lazy-load");
        selected = select(context(obj("native", true), obj("graalvm-native-image", tech("absent"))));
        check(has(selected, "RUNTIME-02") && !has(selected, "RUNTIME-01"), "generic native only");
        check(has(select(context(obj("native", true), obj("graalvm-native-image", tech("used", "25")))), "RUNTIME-01"), "GraalVM activated");
        passed("native-isolation");
        selected = select(context(obj("transactions", true), obj("spring-framework", tech("candidate", "7.0.1"))));
        check(has(selected, "TX-02") && "candidate_evaluation".equals(row(selected, "rows", "TX-02").get("purpose")), "Spring candidate is proposal");
        passed("spring-candidate");
        c = context(obj("preview_api", true), obj("jdk-runtime", tech("used", "25"), "jdk-compiler", tech("used", "25")));
        check("experimental".equals(status(planner.plan(c, false), "jdk-preview")) && "applicable".equals(status(planner.plan(c, true), "jdk-preview")), "explicit opt-in");
        passed("experimental-opt-in");
        try { contexts.validate(obj("language", "java")); throw new AssertionError("legacy context accepted"); }
        catch (IllegalArgumentException expected) { /* expected */ }
        passed("reject-legacy-context");
        check(list(new LibraryComparisonService().compare(assessment).get("candidates")).size() >= 2, "optional comparator");
        passed("optional-comparison");
        var project = map(policy);
        new ProjectPolicyService(repository, conditions).validate(project);
        selected = selector.select(context(obj("http_api", true), obj()), project, false, false);
        var policyRow = row(selected, "rows", "POL-EXAMPLE-01");
        check("policy:example-project-policy".equals(policyRow.get("module_id")) && "must".equals(policyRow.get("level")) && "not_run".equals(policyRow.get("validation_status")) && has(selected, "API-01"), "project policy and baseline coexist");
        check(map(policyRow.get("policy_source")).get("clause").equals("2.1"), "clause provenance");
        passed("policy-v2-scoped");
        selected = select(context(obj("messaging", true), obj("kafka", tech("used", "4.0"), "rabbitmq", tech("absent"), "spring-kafka", tech("absent"))));
        check(has(selected, "EVENT-50") && !has(selected, "EVENT-42") && !loaded(selected, "adapter-rabbitmq"), "Kafka/RabbitMQ isolation");
        passed("unused-adapters");
        selected = select(context(obj("transactions", true), obj("spring-framework", tech("used", "7.0"), "spring-data-jpa", tech("absent"), "mysql", tech("absent"))));
        check(has(selected, "TX-50") && has(selected, "TX-51") && !has(selected, "TX-42") && !has(selected, "TX-40"), "Spring/MySQL/JPA isolation");
        passed("spring-transaction-isolation");
        c = context(obj("external_input", true, "external_io", true), obj("opa", tech("candidate", "1.0")));
        selected = select(c);
        check(has(selected, "SEC-42") && has(selected, "SEC-43") && "candidate".equals(map(map(c.get("technologies")).get("opa")).get("status")), "OPA is not adopted");
        check("candidate_evaluation".equals(row(selected, "rows", "SEC-42").get("purpose")), "OPA evaluation purpose");
        passed("opa-candidate");
        for (String version : new String[]{"2.2.0", "1.7.1", null}) {
            c = context(obj("external_io", true), obj("resilience4j", version == null ? tech("used") : tech("used", version)));
            selected = selector.select(c, null, true, false);
            String expected = version == null ? "unknown" : version.startsWith("2") ? "applicable" : "not_applicable";
            check(expected.equals(row(selected, "rows", "DEP-52").get("applicability")), "Resilience4j version " + version);
        }
        passed("resilience4j-version");
        selected = select(context(obj("types", true), obj("jdk-runtime", tech("used", "17"), "kafka", tech("absent"), "gradle", tech("absent"))));
        check(strings(selected.get("loaded_modules")).stream().noneMatch(id -> id.contains("adapter-")) && has(selected, "TYPE-01"), "plain Java does not infer adapters");
        check(list(selected.get("rows")).stream().map(JsonValues::map).allMatch(r -> "not_run".equals(r.get("validation_status"))), "plain selection does not certify");
        passed("plain-java");
        return cases - start;
    }

    private static final class MutationRepository implements KnowledgeRepository {
        private final KnowledgeRepository source;
        private final String target;
        private final Consumer<Map<String, Object>> mutation;
        MutationRepository(KnowledgeRepository source, String target, Consumer<Map<String, Object>> mutation) {
            this.source = source; this.target = target; this.mutation = mutation;
        }
        private Map<String, Object> modify(String path, Map<String, Object> value) {
            if (!target.equals(path)) return value;
            var copy = map(Json.parse(Json.stringify(value))); mutation.accept(copy); return copy;
        }
        @Override public Map<String, Object> manifest() { return modify("ontology.json", source.manifest()); }
        @Override public List<Map<String, Object>> descriptors() { return source.descriptors(); }
        @Override public Map<String, Object> module(String path) throws IOException { return modify(path, source.module(path)); }
        @Override public Object reference(String path) throws IOException { return modify(path, map(source.reference(path))); }
    }
    private void rejects(String path, Consumer<Map<String, Object>> mutation) throws IOException {
        try {
            new OntologyValidator(new MutationRepository(repository, path, mutation), conditions).validate();
        } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("invalid catalog accepted: " + path);
    }
    private record Invocation(int code, String stdout, String stderr) {}
    private static Invocation run(Path knowledge, Path temp, String... args) throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        if (!Files.isRegularFile(java)) java = java.resolveSibling("java.exe");
        Path classes = Path.of(Cli.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var cmd = new ArrayList<>(List.of(java.toString(), "-cp", classes.toString(), Cli.class.getName(), "--knowledge-root", knowledge.toString()));
        cmd.addAll(List.of(args));
        Path out = temp.resolve("stdout.json"), err = temp.resolve("stderr.json");
        Process p = new ProcessBuilder(cmd).redirectOutput(out.toFile()).redirectError(err.toFile()).start();
        if (!p.waitFor(30, TimeUnit.SECONDS)) { p.destroyForcibly(); p.waitFor(5, TimeUnit.SECONDS); throw new AssertionError("CLI timed out"); }
        return new Invocation(p.exitValue(), Files.readString(out, StandardCharsets.UTF_8), Files.readString(err, StandardCharsets.UTF_8));
    }

    /** Full acceptance requires the actual catalog, not a synthetic fixture or selection projection. */
    public Map<String, Object> verifyFull(Path knowledge, Path assets) throws Exception {
        var input = new LocalJsonInput();
        Object policy = input.read(assets.resolve("policy.example.json"), 2_097_152);
        Object assessment = input.read(assets.resolve("library-assessment.example.json"), 2_097_152);
        int selection = verifySelection(policy, assessment);
        var report = new OntologyValidator(repository, conditions).validate();
        if ("0.5.0".equals(repository.manifest().get("version"))) {
            check(number(report.get("rule_count")) == 186 && number(report.get("module_count")) == 51
                    && number(report.get("source_count")) == 83 && number(report.get("technology_count")) == 31
                    && number(report.get("source_reviews")) == 83, "v0.5.0 count baseline");
        } else if ("0.6.0".equals(repository.manifest().get("version"))) {
            check(number(report.get("rule_count")) == 188 && number(report.get("module_count")) == 51
                    && number(report.get("source_count")) == 88 && number(report.get("technology_count")) == 31
                    && number(report.get("source_reviews")) == 88, "v0.6.0 count baseline");
        }
        passed("catalog-counts-and-integrity");
        rejects("ontology.json", m -> m.put("schema_version", 1));
        // Combined with the legacy context rejection, this covers the former v1 rejection test.
        passed("reject-legacy-manifest");
        String first = str(repository.descriptors().get(0).get("path"));
        rejects(first, m -> map(list(m.get("rules")).get(0)).put("evidence_refs", List.of("missing-source")));
        passed("reject-invalid-evidence-reference");
        rejects(str(repository.manifest().get("source_reviews_file")), m -> map(list(m.get("assessments")).get(0)).put("weighted_score", -1));
        rejects(str(repository.manifest().get("technology_profiles_file")), m -> list(m.get("entries")).remove(0));
        passed("reject-broken-review-or-technology");
        Path temp = Files.createTempDirectory("legacy-catalog-cli-");
        try {
            Path contextFile = temp.resolve("context.json");
            Files.writeString(contextFile, Json.stringify(context(obj("http_api", true), obj("kafka", tech("absent")))));
            var ok = run(knowledge, temp, "rules", "select", "--context", contextFile.toString());
            check(ok.code() == 0 && ok.stderr().isEmpty() && has(map(Json.parse(ok.stdout())), "API-01"), "CLI v2 acceptance");
            Files.writeString(contextFile, "{\"language\":\"java\"}");
            var invalid = run(knowledge, temp, "rules", "select", "--context", contextFile.toString());
            check(invalid.code() == 2 && invalid.stdout().isEmpty() && map(Json.parse(invalid.stderr())).containsKey("error"), "CLI v1 rejection");
            var validation = run(knowledge, temp, "validate");
            check(validation.code() == 0 && "valid".equals(map(Json.parse(validation.stdout())).get("status")), "CLI actual catalog validation: " + validation.stderr());
        } finally {
            try (var files = Files.walk(temp)) { for (Path file : files.sorted((a,b) -> b.getNameCount() - a.getNameCount()).toList()) Files.deleteIfExists(file); }
        }
        passed("actual-cli-subprocess");
        return obj("status", "passed", "selection_cases", selection, "full_cases", cases - selection, "total_cases", cases,
                "scope", "legacy expected values against the supplied actual catalog; no product build or host activation");
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("expected KNOWLEDGE_ROOT ASSETS_ROOT");
        Path root = Path.of(args[0]);
        var test = new LegacyCatalogContractTest(new FileKnowledgeRepository(root, new LocalJsonInput()));
        System.out.println(Json.stringify(test.verifyFull(root, Path.of(args[1]))));
    }
}
