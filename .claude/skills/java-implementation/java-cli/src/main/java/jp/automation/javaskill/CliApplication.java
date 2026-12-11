package jp.automation.javaskill;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static jp.automation.javaskill.JsonValues.*;

/**
 * CLI command orchestrator. It owns no policy, source-scan, comparison,
 * evidence-hashing or rule-selection algorithms; all services are injected.
 */
public final class CliApplication {
    public record Result(Object json, int exitCode) {}

    private final JsonInput input;
    private final OntologyValidator validator;
    private final ModulePlanner planner;
    private final RuleSelectionService rules;
    private final ProjectPolicyService policies;
    private final LibraryComparisonService libraries;
    private final EvidenceVerificationService evidence;
    private final ContextDiscoveryService contextDiscovery;
    private final RuntimeEnvironment runtime;

    public CliApplication(JsonInput input, OntologyValidator validator, ModulePlanner planner,
            RuleSelectionService rules, ProjectPolicyService policies,
            LibraryComparisonService libraries, EvidenceVerificationService evidence,
            ContextDiscoveryService contextDiscovery, RuntimeEnvironment runtime) {
        this.input = java.util.Objects.requireNonNull(input);
        this.validator = java.util.Objects.requireNonNull(validator);
        this.planner = java.util.Objects.requireNonNull(planner);
        this.rules = java.util.Objects.requireNonNull(rules);
        this.policies = java.util.Objects.requireNonNull(policies);
        this.libraries = java.util.Objects.requireNonNull(libraries);
        this.evidence = java.util.Objects.requireNonNull(evidence);
        this.contextDiscovery = java.util.Objects.requireNonNull(contextDiscovery);
        this.runtime = java.util.Objects.requireNonNull(runtime);
    }

    public Result execute(List<String> arguments) throws Exception {
        List<String> args = new ArrayList<>(arguments);
        if (args.isEmpty() || args.equals(List.of("help")) || args.equals(List.of("--help"))) {
            return success(obj("usage", List.of(
                    "validate [--policy FILE]",
                    "modules plan --context FILE [--include-experimental]",
                    "rules select --context FILE [--policy FILE] [--include-inactive] [--include-experimental]",
                    "rules show RULE-ID... [--policy FILE]",
                    "library compare --assessment FILE",
                    "evidence-verify --results FILE --root DIRECTORY",
                    "context detect --root PROJECT"),
                    "runtime", runtime.describe(), "note", "Offline Java CLI, Java 17+") );
        }
        String command = args.remove(0);
        switch (command) {
            case "validate": {
                Map<String, String> opts = CliOptions.parse(args, Set.of("--policy"), Set.of());
                Map<String, Object> outcome = validator.validate();
                int policyCount = 0;
                if (opts.containsKey("--policy")) {
                    Map<String, Object> policy = map(readUser(opts.get("--policy")));
                    policies.validate(policy);
                    policyCount = list(policy.get("rules")).size();
                }
                outcome.put("policy_rules", policyCount);
                outcome.put("runtime", runtime.describe());
                return success(outcome);
            }
            case "modules": {
                require(!args.isEmpty() && args.remove(0).equals("plan"), "expected modules plan");
                Map<String, String> opts = CliOptions.parse(args,
                        Set.of("--context"), Set.of("--include-experimental"));
                require(opts.containsKey("--context"), "missing --context");
                return success(planner.plan(readUser(opts.get("--context")),
                        opts.containsKey("--include-experimental")));
            }
            case "rules":
                return rules(args);
            case "library": {
                require(!args.isEmpty() && args.remove(0).equals("compare"),
                        "expected library compare");
                Map<String, String> opts = CliOptions.parse(args, Set.of("--assessment"), Set.of());
                require(opts.containsKey("--assessment"), "missing --assessment");
                return success(libraries.compare(readUser(opts.get("--assessment"))));
            }
            case "evidence-verify": {
                Map<String, String> opts = CliOptions.parse(args,
                        Set.of("--results", "--root"), Set.of());
                require(opts.containsKey("--results") && opts.containsKey("--root"),
                        "missing evidence-verify options");
                var result = evidence.verify(map(readUser(opts.get("--results"))),
                        Path.of(opts.get("--root")));
                return new Result(result.report(), result.exitCode());
            }
            case "context": {
                require(!args.isEmpty() && args.remove(0).equals("detect"),
                        "expected context detect");
                Map<String, String> opts = CliOptions.parse(args, Set.of("--root"), Set.of());
                require(opts.containsKey("--root"), "missing --root");
                return success(contextDiscovery.detect(Path.of(opts.get("--root"))));
            }
            default:
                throw invalid("unknown command: " + command);
        }
    }

    private Result rules(List<String> args) throws Exception {
        require(!args.isEmpty(), "rules subcommand required");
        String action = args.remove(0);
        if (action.equals("select")) {
            Map<String, String> opts = CliOptions.parse(args,
                    Set.of("--context", "--policy"),
                    Set.of("--include-inactive", "--include-experimental"));
            require(opts.containsKey("--context"), "missing --context");
            return success(rules.select(readUser(opts.get("--context")),
                    opts.containsKey("--policy") ? readUser(opts.get("--policy")) : null,
                    opts.containsKey("--include-inactive"),
                    opts.containsKey("--include-experimental")));
        }
        if (action.equals("show")) {
            List<String> ids = new ArrayList<>();
            String policy = null;
            for (int i = 0; i < args.size(); i++) {
                String value = args.get(i);
                if (value.equals("--policy")) {
                    require(policy == null && i + 1 < args.size(), "invalid --policy");
                    policy = args.get(++i);
                } else {
                    require(!value.startsWith("--"), "invalid rule ID argument");
                    ids.add(value);
                }
            }
            return success(rules.show(ids, policy == null ? null : readUser(policy)));
        }
        throw invalid("unknown rules action: " + action);
    }

    private Object readUser(String path) throws Exception {
        return input.read(Path.of(path).toAbsolutePath().normalize(), 2_097_152);
    }

    private static Result success(Object json) {
        return new Result(json, 0);
    }
}
