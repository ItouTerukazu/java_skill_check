package jp.automation.javaskill;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static jp.automation.javaskill.JsonValues.*;

/** Scores frozen labels against a real packaged CLI, without executing either product. */
public final class HoldoutCliAcceptance {
    private static final int JSON_LIMIT = 2_097_152;
    private final LocalJsonInput input = new LocalJsonInput();
    private final List<Object> commands = new ArrayList<>();
    private final Path references;
    private final Path jar;
    private final Path output;

    private HoldoutCliAcceptance(Path references, Path jar, Path output) {
        this.references = references;
        this.jar = jar;
        this.output = output;
    }

    public static void main(String[] args) {
        int status;
        try {
            require(args.length >= 4 && args.length <= 19,
                    "usage: HoldoutCliAcceptance REFERENCES CLI.jar NEW_OUTPUT_DIRECTORY ORACLE.json...");
            var runner = new HoldoutCliAcceptance(Path.of(args[0]).toRealPath(),
                    Path.of(args[1]).toRealPath(), Path.of(args[2]).toAbsolutePath().normalize());
            status = runner.run(List.of(args).subList(3, args.length));
        } catch (Exception error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            byte[] message = (Json.stringify(obj("status", "execution_error", "exit_code", 2,
                    "error", error.getClass().getSimpleName(), "message", String.valueOf(error.getMessage()))) + "\n")
                    .getBytes(StandardCharsets.UTF_8);
            System.err.write(message, 0, message.length);
            status = 2;
        }
        System.exit(status);
    }

    private int run(List<String> oraclePaths) throws Exception {
        require(Files.isRegularFile(jar), "CLI JAR must be a regular file");
        var knowledgeHashes = knowledgeHashes();
        String jarHash = hash(jar);
        var repository = new FileKnowledgeRepository(references, input);
        var manifest = repository.manifest();
        Files.createDirectory(output);
        var validation = command("validate", List.of("validate"));
        require("valid".equals(validation.get("status")), "CLI did not validate the catalog");
        require(manifest.get("version").equals(validation.get("ontology_version")), "CLI ontology version differs");
        require(number(validation.get("module_count")) == repository.descriptors().size(), "CLI module count differs");
        int rules = repository.descriptors().stream().mapToInt(d -> list(d.get("rule_ids")).size()).sum();
        require(number(validation.get("rule_count")) == rules, "CLI rule count differs");
        var reports = new ArrayList<Object>();
        int labeled = 0, mismatches = 0;
        for (int index = 0; index < oraclePaths.size(); index++) {
            String prefix = String.format(java.util.Locale.ROOT, "oracle-%02d", index + 1);
            Path original = Path.of(oraclePaths.get(index)).toRealPath();
            require(Files.size(original) <= JSON_LIMIT, "oracle exceeds size limit");
            Path snapshot = output.resolve(prefix + ".json");
            Files.copy(original, snapshot);
            var oracle = map(input.read(snapshot, JSON_LIMIT));
            keys(oracle, "schema_version", "ontology_version", "repository", "revision", "scope", "oracle_method", "context", "labels");
            require(number(oracle.get("schema_version")) == 1, "unsupported oracle schema");
            require(manifest.get("version").equals(oracle.get("ontology_version")), "oracle ontology version differs");
            for (String field : List.of("repository", "scope", "oracle_method")) str(oracle.get(field));
            require(str(oracle.get("revision")).matches("[0-9a-f]{40}"), "oracle must pin a commit SHA");
            Path context = output.resolve(prefix + ".context.json");
            writeJson(context, oracle.get("context"));
            var plan = command(prefix + ".plan", List.of("modules", "plan", "--context", context.toString()));
            var selection = command(prefix + ".selection", List.of("rules", "select", "--context", context.toString(), "--include-inactive"));
            require(plan.equals(map(selection.get("module_plan"))), "plan and selection module plans differ");
            var score = ProductRuleEvaluation.score(list(oracle.get("labels")), predictions(repository, plan, selection));
            int cases = number(score.get("labeled_rules"));
            int failures = Math.toIntExact(list(score.get("rows")).stream().map(JsonValues::map)
                    .filter(row -> !row.get("expected").equals(row.get("predicted"))).count());
            labeled += cases;
            mismatches += failures;
            reports.add(obj("repository", oracle.get("repository"), "revision", oracle.get("revision"),
                    "scope", oracle.get("scope"), "oracle_method", oracle.get("oracle_method"),
                    "oracle_file", snapshot.getFileName().toString(), "oracle_sha256", hash(snapshot),
                    "loaded_modules", selection.get("loaded_modules"), "evaluation", score));
        }
        require(knowledgeHashes.equals(knowledgeHashes()), "knowledge files changed during acceptance");
        require(jarHash.equals(hash(jar)), "CLI JAR changed during acceptance");
        int status = mismatches == 0 ? 0 : 1;
        var report = obj("status", status == 0 ? "matched" : "expectation_mismatch", "exit_code", status,
                "ontology_version", manifest.get("version"), "runtime", RuntimeEnvironment.system().describe(),
                "cli_jar_sha256", jarHash, "knowledge_json_sha256", knowledgeHashes,
                "validation", validation, "commands", commands, "labeled_rules", labeled,
                "matched", labeled - mismatches, "mismatches", mismatches, "oracles", reports,
                "notice", "Full catalog validation and actual CLI selection of reviewer-supplied contexts only. No product build, automatic context accuracy, host invocation, JDK distribution acceptance or performance claim.");
        writeJson(output.resolve("result.json"), report);
        byte[] bytes = (Json.stringify(report) + "\n").getBytes(StandardCharsets.UTF_8);
        System.out.write(bytes, 0, bytes.length);
        return status;
    }

    private static Map<String, String> predictions(KnowledgeRepository repository,
            Map<String, Object> plan, Map<String, Object> selection) {
        var modules = new HashMap<String, Map<String, Object>>();
        for (Object raw : list(plan.get("modules"))) {
            var row = map(raw);
            require(modules.put(str(row.get("id")), row) == null, "duplicate CLI module");
        }
        require(modules.size() == repository.descriptors().size(), "missing CLI module");
        var owners = new HashMap<String, String>();
        for (var descriptor : repository.descriptors()) {
            String module = str(descriptor.get("id"));
            require(modules.containsKey(module), "missing indexed module");
            for (String id : strings(descriptor.get("rule_ids"))) require(owners.put(id, module) == null, "duplicate indexed rule");
        }
        var rows = new HashMap<String, Map<String, Object>>();
        for (Object raw : list(selection.get("rows"))) {
            var row = map(raw);
            String id = str(row.get("id"));
            require(owners.containsKey(id) && owners.get(id).equals(row.get("module_id")), "unknown or misattributed CLI rule");
            require(rows.put(id, row) == null, "duplicate CLI rule");
            require("not_run".equals(row.get("validation_status")), "selection was misreported as product verification");
        }
        var predictions = new HashMap<String, String>();
        for (var owner : owners.entrySet()) {
            var module = modules.get(owner.getValue());
            var row = rows.get(owner.getKey());
            require(row == null || "applicable".equals(module.get("status")), "CLI returned a rule from an unloaded module");
            predictions.put(owner.getKey(), ProductRuleEvaluation.prediction(module, row));
        }
        return predictions;
    }

    private Map<String, Object> command(String name, List<String> arguments) throws Exception {
        String suffix = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).startsWith("windows") ? ".exe" : "";
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java" + suffix).toString(),
                "-jar", jar.toString(), "--knowledge-root", references.toString()));
        command.addAll(arguments);
        Path stdout = output.resolve(name + ".stdout.json"), stderr = output.resolve(name + ".stderr");
        Process process = new ProcessBuilder(command).redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
        try {
            process.getOutputStream().close();
            require(process.waitFor(30, TimeUnit.SECONDS), "CLI timed out: " + name);
            commands.add(obj("argv", command, "exit_code", process.exitValue(),
                    "stdout", stdout.getFileName().toString(), "stdout_sha256", hash(stdout),
                    "stderr", stderr.getFileName().toString(), "stderr_sha256", hash(stderr)));
            require(process.exitValue() == 0, "CLI failed: " + name + "; see " + stderr);
            require(Files.size(stderr) == 0, "unexpected CLI stderr: " + name);
            return map(input.read(stdout, JSON_LIMIT));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private Map<String, Object> knowledgeHashes() throws Exception {
        var hashes = new LinkedHashMap<String, Object>();
        try (var paths = Files.walk(references)) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS), "unsafe knowledge file: " + path);
                hashes.put(references.relativize(path).toString().replace('\\', '/'), hash(path));
            }
        }
        require(!hashes.isEmpty(), "empty knowledge directory");
        return hashes;
    }

    private static String hash(Path path) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var stream = Files.newInputStream(path)) {
            byte[] buffer = new byte[8192];
            for (int read; (read = stream.read(buffer)) != -1;) digest.update(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void writeJson(Path path, Object value) throws IOException {
        Files.writeString(path, Json.stringify(value) + "\n", StandardCharsets.UTF_8);
    }
}
