# Java Implementation Skill CLI — SOLID reference architecture

Version: 0.6.0 / schema v2 / updated 2026-12-11. Java implementation is the only runtime for skill-specific commands; Node.js is retained solely for the *repository-wide* shared plugin-manifest validator, which is a separate responsibility.

## Purpose and constraints

The implementation is intentionally compatible with Java 17 source/bytecode, compiled with an actual installed JDK and `javac --release 17`. The CLI works offline and does not compile, execute, download, or modify the *target Java project* by default. The skill's own JDK is distinct from the project's compiler JDK, Java target level, and runtime JDK. Technology-specific knowledge is selected only after explicit context evidence; an unknown condition is not converted into false.

This reference prioritizes correctness, explicit contracts, dependency direction, and deterministic tests over framework adoption or minimal class count. Core code does not import Spring, Quarkus, Kafka, Maven, Gradle, JSON bindings, or any other external product libraries.

The current CLI uses the standard JDK modules `java.base` and `java.xml`. Maven compiler-plugin observations use the JDK StAX parser, with namespace-aware root POM paths, DTD/external-resource rejection, and bounded input. No Maven execution, effective-model interpolation or third-party parser dependency is introduced. Parent/profile/pluginManagement and dynamic expressions remain unresolved observations. See [Context boundaries](../references/context.md).

## SOLID application

| Principle | Implemented contract | Verifiable property |
|---|---|---|
| **S — Single Responsibility** | `FileKnowledgeRepository` reads modules, `OntologyValidator` checks references, `ContextValidator` checks context, `TrivalentRuleConditionEvaluator` checks conditions, `ModulePlanner` selects modules, `RuleSelectionService` selects rules, `ProjectPolicyService` checks user-supplied policy, `LibraryComparisonService` compares alternatives, `EvidenceVerificationService` verifies *integrity* only, `ContextDiscoveryService` detects unconfirmed project signals, and `CliApplication` only routes commands. | Each component can be tested in isolation without executing unrelated commands. |
| **O — Open/Closed** | New technology/domain rules are JSON modules and technology catalog entries. New signal detectors implement `TechnologySignalCatalog`; version comparison strategies implement `VersionComparator`; different storage sources implement `KnowledgeRepository`. | No CLI modification is required to add a JSON technology adapter; alternate strategies are injected. |
| **L — Liskov Substitution** | `KnowledgeRepository`, `JsonInput`, `ProjectSourceCatalog`, `EvidenceFileIntegrity`, `RuleConditionEvaluator` and `RuntimeEnvironment` are contracts with in-memory test substitutes. | `SolidArchitectureTest` exercises the same planning/selection against in-memory and local file-backed implementations. |
| **I — Interface Segregation** | The knowledge reader does not expose writes. `EvidenceFileIntegrity` checks one bounded attachment only. `ProjectSourceCatalog` only observes. `VersionComparator` has one method. | A fake evidence reader never needs GitHub, a CLI parser, or an external build tool. |
| **D — Dependency Inversion** | The application services accept interfaces in constructors. `CliComposition` is the *sole composition root* where the production file adapters are constructed. | Source scanners and evidence readers can be replaced without changing application or domain logic. |

Dependencies flow from application services to ports; only the composition root depends on concrete implementations. There is no global mutable service registry, service locator, forced `static` singleton, or reflection-based business dispatch. `Cli.main` is a small process boundary that maps successful output to stdout and errors to stderr with exit codes 0 / 1 / 2.

### Component boundaries

```text
Cli (process and exit code)
  -> CliComposition (wiring only)
       -> CliApplication (command routing, never algorithmic domain decisions)
          -> OntologyValidator -> KnowledgeRepository <- FileKnowledgeRepository <- JsonInput
          -> ContextValidator -> KnowledgeRepository
          -> ModulePlanner -> RuleConditionEvaluator <- TrivalentRuleConditionEvaluator
          -> RuleSelectionService -> ModulePlanner / ProjectPolicyService / KnowledgeRepository
          -> LibraryComparisonService
          -> EvidenceVerificationService -> EvidenceFileIntegrity <- Sha256EvidenceFileIntegrity
          -> ContextDiscoveryService -> ProjectSourceCatalog <- LocalProjectSourceCatalog
                                     -> TechnologySignalCatalog <- DefaultTechnologySignalCatalog
                                     -> RuntimeEnvironment
```

### Replacing services without breaking domain logic

A new knowledge transport (for example, a read-only signed in-memory manifest) implements `KnowledgeRepository`; `ModulePlanner` and `RuleSelectionService` require no changes. A new version syntax (including prerelease treatment) implements `VersionComparator`; the same rule engine can be exercised using it. A different source-observation mechanism implements `ProjectSourceCatalog`, providing a finite set of `ProjectSource` records without reading a host filesystem. Each substitution is covered by the isolated service regression suite.

### Lifecycle and evidence semantics

`modules plan` reads only the manifest. `rules select` loads only modules whose activation is definitely true, and also evaluates each rule's own predicate. A selected rule always carries `validation_status=not_run`; candidate technologies are tagged `candidate_evaluation`, not treated as existing product dependencies. `evidence-verify` checks SHA-256 on existing, confined files; a matching hash never certifies the claimed test result, the product revision or business semantics. Project Policy conflicts are explicit, requiring review instead of overriding a baseline rule silently.

`ContextDiscoveryService` inspects only bounded, allowlisted project sources. Static dependency declarations are **unconfirmed** observations; no `used` assertion is produced without external confirmation, no project build executes and no network request occurs.

## JSON library decision (initial)

Java 17 itself does not provide a built-in general-purpose JSON binding standard. For this *small, offline bootstrap*, the implementation uses `Json`, a strict, bounded codec with duplicate-key and Unicode checks, plus small v2-specific contract validators. This avoids third-party runtime JARs being duplicated in every JDK/OS bundle. This is a **scoped decision**, not a recommendation to use a custom JSON parser in ordinary Java applications.

For broader payloads, streaming, schema evolution, compatibility integrations or untrusted high-volume traffic, reassess a mature library (for example Jackson) based on exact version, license, dependencies, validation properties, security fixes, and executable evidence. JSON Schema Draft 2020-12 files describe exchange formats; `OntologyValidator` does not claim to implement the entire JSON Schema specification. All correctness claims remain limited to the tested application contracts.

## Build and test commands

Use the **same observed JDK** for compilation and all tests. On Unix:

```sh
JDK_HOME=/absolute/path/to/JDK bash scripts/build.sh
```

On Windows:

```powershell
pwsh scripts/build.ps1 -JdkHome 'C:\path\to\jdk'
```

The scripts compile with `--release 17 -encoding UTF-8 -Xlint:all -Werror`, create a candidate JAR (`Main-Class: jp.automation.javaskill.Cli`), compile the tests against it and run all 16 existing suite entry points with that JAR as the production classpath. Only after the regressions succeed do they move the candidate to `build/java-skill.jar` without rebuilding. The Bash artifact-routing fixture has been executed; the Windows PowerShell change still requires native execution. Do not run concurrent builds in one build directory. They do not install a JVM, call Gradle/Maven/Node.js or fetch the network. The workspace's concrete compiler and `java -version` are recorded with the test evidence.

The initial refactor was verified on Debian OpenJDK `21.0.12.1+1-1-deb13u1-Debian`, `--release 17`, main classfile major **61**, with 20 CLI checks and 24 SOLID assertions. The later full-JDK and distributed-JAR acceptance supersedes that initial limited runtime evidence. Current commands, source hashes, suite counts and JDK17/21/25 results are in the [2026-12-11 acceptance audit](https://github.com/automationjp/agentic-plugins/blob/63fe1ecf9309306a7012b1ddb8e031bf589f7d1d/docs/research/20261211-java-skill-acceptance.md). The Maven observation change adds the standard `java.xml` module to the original `java.base` dependency.

## Known limitations and pending acceptance

- The 51 modules, 188 rules and 88 references of v0.6.0 were verified from the complete restored Java/catalog files. Full CLI selection, repository checks, Linux x64 JDK assembly and independent product lifecycles have separate evidence in the current acceptance audit; these do not imply all-host or all-platform acceptance.
- Cross-platform executable release bundles (5 OS/CPU targets × JDK 17/21/25) are pinned, but archive contents, notices, release licenses, actual offline re-runs and public release require independent approval.
- Output of `context detect` is evidence for investigation, **not** a reliable `used`/`absent` classification. Arbitrary build systems and dependency-lock formats are not yet parsed semantically.
- Policy-conflict detection is explicit for declared conflicts. It is not an automated contradiction solver over all standard clauses.
- No code generation or performance superiority is inferred without controlled product tests. This PR stays Draft.
