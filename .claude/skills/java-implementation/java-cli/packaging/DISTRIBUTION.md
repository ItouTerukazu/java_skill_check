# Offline JDK 17 / 21 / 25 distribution — release gating

## Scope and pinned assets

JDK distribution is a separate release-time activity. `temurin-artifacts.lock.json` pins official Eclipse Temurin full **JDK** 17, 21, 25 assets, 15 OS/CPU-specific SHA-256 digests and three matching source archives. Pinned tags on 2026-12-10:

| JDK | Official Eclipse Temurin release | Notes |
|---|---|---|
| 17 | `jdk-17.0.21.1+2` | Long-term support |
| 21 | `jdk-21.0.13.1+2` | Long-term support |
| 25 | `jdk-25.0.5.1+2` | Long-term support |

Target matrices: Linux x86-64 and AArch64, Windows x86-64, macOS x86-64 and AArch64. Windows AArch64 is **not** included without a separately verified pinned release entry. The combined **compressed JDK** sizes by target are approximately Linux-x64 518 MiB, Linux-AArch64 514 MiB, Windows-x64 513 MiB, macOS-x64 472 MiB, macOS-AArch64 498 MiB, excluding approximately **330 MiB** of matching source archives and the application files. These are official upstream archive byte sizes, not measured final release sizes.

## License and publication gate

Official Adoptium FAQ states that Eclipse Temurin is provided under GPL version 2 with the Classpath Exception (component exceptions, Assembly Exception and third-party notices may apply). Reuse is **not** interpreted as a blanket approval of all embedded components. Full JDKs include legal files under `legal/` and must be preserved. Matching upstream source packages are staged with the binary distribution. Upstream project links:

- https://adoptium.net/docs/faq
- https://projects.eclipse.org/projects/adoptium.temurin
- https://adoptium.net/about

Before any public release, an authorized reviewer must inspect each archive's actual `legal/` contents, source obligations, OpenJDK and third-party license/notice files, trademarks, and distribution permissions for the exact 15 pinned artifacts. The current lock records `license_review=PENDING...`, and **approval is not claimed**. Publication is explicitly blocked without a target- and tag-matched `license-approval.json` passed to the packaging command. The approval record must bind the SHA-256 of the exact lock file, provide a non-placeholder reviewer, review date and evidence for the legal, source and trademark obligations. The assembler records the approval file digest, not the reviewer details.

## Staging and offline execution

Use `scripts/build.sh` or `scripts/build.ps1` for developer verification. Package assembly does not consume a previously built JAR: it compiles the staged sources with the bundled JDK 17 and creates the distribution JAR in the staging directory. Do **not** require an installed JDK from the end user. Transfer the 3 pinned full JDK archives plus the 3 matching source archives to an isolated release workspace. The transfer step may use the network at **release-build time only**, never at first run.

Example staging (requires `pwsh`, tar and pre-fetched official JDK archives):

```powershell
pwsh packaging/assemble.ps1 -Platform linux -Architecture x64 -ArchivesDir /path/to/verified-archives -OutputDir /path/to/staging -StagingOnly
```

The assembler validates the locked SHA-256 before extraction, requires `bin/java`, `bin/javac`, `bin/jar`, `release`, and license material, preserves the full JDK and includes source archives. It compiles the staged sources (`--release 17`) with **each of the three bundled JDKs**. JDK 17 creates the distribution JAR, and all three JDKs compile the test sources against that exact JAR and run all regression suites using it as their production class path. The same JAR then passes ontology validation through `java -jar`. A unique extraction directory prevents reuse of classes from an interrupted assembly. The provenance manifest records the JAR SHA-256 and compiler major. Staging mode does not publish anything, and `StagingOnly` is **not** evidence of license approval.

For an approved distribution, supply an independently reviewed, exact-target approval record and omit `-StagingOnly`:

```powershell
pwsh packaging/assemble.ps1 -Platform linux -Architecture x64 -ArchivesDir /path/to/verified-archives -OutputDir /path/to/release -LicenseApprovalFile ./license-approval.json
```

The tooling does **not** invoke `gh release`, upload to GitHub, or merge a branch. The approved tarball remains a locally produced artifact until the user separately authorizes publication. Do not bypass failed archive/license/test checks.

Offline bundle layout:

```text
java-implementation-<os>-<arch>/
├── SKILL.md
├── agents/ and assets/      # host discovery metadata and JSON examples
├── java-cli/                # referenced source, scripts and packaging documentation
├── java-skill.jar
├── references/              # 51 ontology modules and evidence records
├── jdks/17/                # full JDK with javac, java, release, legal/
├── jdks/21/
├── jdks/25/
├── sources/                # matching source tarballs for 17/21/25
├── provenance.json
├── staged-source-manifest.json
├── run-offline.sh
├── run-offline.ps1
└── temurin-artifacts.lock.json
```

Run without touching `JAVA_HOME` or the system JDK:

```sh
./run-offline.sh 17 validate
./run-offline.sh 21 modules plan --context project-context.json
./run-offline.sh 25 rules select --context project-context.json
```

Windows PowerShell:

```powershell
./run-offline.ps1 -Jdk 17 validate
```

The selected *skill* JDK is independent from `context.technologies.jdk-compiler`, `.jdk-target`, `.jdk-runtime` describing the target product. The tool never silently substitutes one for another.

## Still required before release approval

Historical Linux x64 staging of the fixed source snapshot was executed on 2026-12-11 with PowerShell 7.7.1 and the three pinned full Temurin JDKs. All archive hashes matched the lock, all three JDKs compiled with `--release 17`, and each ran the full regressions against the same staged JAR. Its SHA-256 matched the provenance record. Launching each bundled JDK also succeeded with no system Java in `PATH` and with `JAVA_HOME`/`JDK_HOME` unset. Missing license approval was rejected before output creation. This validates that historical Linux staging path; it is not a clean-machine or OS-level network isolation test. The subsequent Context changes require a fresh assembly and full regression on the new artifact. The recorded JAR SHA-256 is 97896559749288ff0c2781b27348973ecc98e6ebaf3c898dd0b92cbb0f1ed9ca, with the [historical source manifest](https://github.com/automationjp/agentic-plugins/blob/63fe1ecf9309306a7012b1ddb8e031bf589f7d1d/plugins/java-implementation/evals/full-products/20261211/final-context-packaging/source-snapshot-before.json) and [summary](https://github.com/automationjp/agentic-plugins/blob/63fe1ecf9309306a7012b1ddb8e031bf589f7d1d/plugins/java-implementation/evals/full-products/20261211/final-context-packaging/summary.json). These external historical links are optional and not runtime dependencies.

Remaining gates include substantive review of extracted `legal/` and source obligations, source/license approval, native Windows/macOS/AArch64 execution, offline clean-machine acceptance, final approved release sizes, native macOS code-signing/notarization needs, and OpenAI/Codex/Claude/Cursor skill activation. A successful `StagingOnly` run does not authorize publication or satisfy those gates.

Install the staged standalone skill under the directory name `java-implementation` (the staging directory includes the OS/CPU suffix solely to distinguish build outputs). Use the bundled launcher at the skill root. The repository's generic Git-archive ZIP is source-only and **does not satisfy** the three-JDK requirement; it must not be published as a complete Java skill until the release pipeline is integrated and platform acceptance is recorded.

The generic `scripts/package-release.mjs` now fails before creating output whenever the selected snapshot contains the Java skill or its Temurin lock marker. This also prevents an incomplete marketplace ZIP. Ordinary source-only skills and historical snapshots without such a requirement remain eligible. This fail-closed guard intentionally blocks combined releases containing Java until a verified platform-bundle integration is implemented; it does not assemble or certify any JDK distribution.

Each bundled JDK runs the full real-catalog coverage entry through CliTest (actual staged references, all rule IDs and direct source references, isolated adapter states), plus the independent policy-conflict suite. The same-runtime subprocess test cannot silently skip Windows java.exe. The historical Linux x64 staged execution is recorded above; re-accept the latest artifact on Linux x64 as well as the other platforms.

### Staged-source identity (R-01)

The assembler now records a manifest of the actual copied skill inputs (relative path, byte length, SHA-256), including source/test code, references, assets, agent metadata, build/packaging scripts, and root launcher/lock copies. The original selected source files must match the staged copy before compilation. The same original and staged manifests must remain unchanged after all tests. The JDK 17-built JAR SHA-256 must match before and after each JDK regression. The source manifest digest and verified regression JAR digest are included in provenance. Any mismatch aborts before provenance or release archive creation. JDK archives retain their independent existing lock/approval checks; file permissions and concurrent hostile filesystem modifications are not certified by these hashes.

For acceptance, independently bind the manifest to the intended Git revision/tree using a fixed authorized checkout and exact file identities. The assembler records `source_revision_verified=false` because copying bytes alone does not authenticate a Git revision or signed source history. Do not infer revision verification from a successful assembly. This change requires fresh PowerShell staging and actual JDK 17/21/25 execution; the historical JAR remains historical.

#### Independent committed-source verification

After assembly, from an authorized local checkout with the intended full commit available, run the existing repository release gate's additional read-only command:

```sh
node scripts/release-runtime-gate.mjs verify-java-source /path/to/repository <full-commit> /path/to/staged-bundle
```

The command derives the assembler's source inventory from the Git tree at that commit, verifies the staged file bytes against each Git blob and its manifest SHA-256, checks the three root aliases, lock and manifest digests, and checks the JAR digest against the recorded regression artifact. It rejects missing/extra files in the selected source scope, links, inconsistent records and mutable ref names. It reports commit/tree and byte identities without writing to the bundle or granting publication. Its limits are 2,000 committed source files, 16 MiB per source, 2 MiB per metadata file and 64 MiB for the JAR. It ignores local Git replacement refs when resolving the specified commit/tree. Use a byte-preserving checkout (do not apply line-ending/filter conversions to the staged inputs). It requires Node and Git only in the developer/release environment. A trusted local Git object database and stable staged directory are required. The command does not independently authenticate the supplied commit, verify JDK archives/extracted JDK files, execute tests, validate file permissions, establish source-to-JAR compilation, inspect the final tarball or authorize redistribution. The existing source-only release refusal is unchanged. Store its output alongside actual assembly, regression and approval evidence for that exact revision.

The normal developer build now follows the same candidate-artifact ordering: compile, create a candidate JAR, compile and run tests against it, then promote without rebuilding. Its Unix integration fixture checks the actual JAR code-source digest on all 16 suite entry names across successful/rebuild/failure scenarios; the fixture does not run the production test implementations. Windows normal-build execution and full staged release reacceptance remain separate gates.
