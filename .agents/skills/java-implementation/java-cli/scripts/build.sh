#!/usr/bin/env bash
# Offline, deterministic Java 17-source build with the selected local JDK.
set -euo pipefail
ROOT=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)
JAVA_HOME_OVERRIDE=${JDK_HOME:-${JAVA_HOME:-}}
if [[ -z "$JAVA_HOME_OVERRIDE" ]]; then
  JAVA_HOME_OVERRIDE=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
fi
JAVA="$JAVA_HOME_OVERRIDE/bin/java"
JAVAC="$JAVA_HOME_OVERRIDE/bin/javac"
JAR="$JAVA_HOME_OVERRIDE/bin/jar"
for binary in "$JAVA" "$JAVAC" "$JAR"; do
  [[ -x "$binary" ]] || { echo "ERROR: missing executable: $binary" >&2; exit 2; }
done
# Clear only outputs owned by this build; removed sources must not survive in the JAR.
rm -rf -- "$ROOT/build/classes" "$ROOT/build/test-classes"
rm -f -- "$ROOT/build/java-skill.jar" "$ROOT/build/runtime-version.txt"
mkdir -p "$ROOT/build/classes" "$ROOT/build/test-classes"
find "$ROOT/src/main/java" -name '*.java' -type f -print0 > "$ROOT/build/main-sources.nul"
find "$ROOT/src/test/java" -name '*.java' -type f -print0 > "$ROOT/build/test-sources.nul"
# NUL-delimited lists and quoted arrays preserve whitespace and literal backslashes.
MAIN=(); TESTS=()
while IFS= read -r -d '' file; do MAIN+=("$file"); done < "$ROOT/build/main-sources.nul"
while IFS= read -r -d '' file; do TESTS+=("$file"); done < "$ROOT/build/test-sources.nul"
[[ ${#MAIN[@]} -gt 0 && ${#TESTS[@]} -gt 0 ]] || { echo 'ERROR: missing Java sources or tests' >&2; exit 2; }
"$JAVAC" --release 17 -encoding UTF-8 -Xlint:all -Werror -d "$ROOT/build/classes" "${MAIN[@]}"
# Test the exact candidate artifact, not a different set of loose classes.
STAGE=$(mktemp -d "$ROOT/build/.jar-stage.XXXXXXXX")
trap 'rm -rf -- "$STAGE"' EXIT
CANDIDATE="$STAGE/java-skill.jar"
"$JAR" --create --file "$CANDIDATE" --main-class jp.automation.javaskill.Cli -C "$ROOT/build/classes" .
"$JAVAC" --release 17 -encoding UTF-8 -Xlint:all -Werror -cp "$CANDIDATE" -d "$ROOT/build/test-classes" "${TESTS[@]}"
RUNTIME_CP="$CANDIDATE:$ROOT/build/test-classes"
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.CliTest "$ROOT/../references"
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.SolidArchitectureTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.ApplicabilityScopeTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.ScopedSelectionTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.ContextDiscoveryTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.FileKnowledgeRepositoryTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.KnowledgeIndexValidatorTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.RuleHistoryValidatorTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.PolicyConflictTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.RuleShowTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.ComparisonEvidenceContractTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.LocalJsonInputTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.RuleContentHistoryTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.InputContractTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.OntologyContentIntegrationTest
"$JAVA" -cp "$RUNTIME_CP" jp.automation.javaskill.EvidenceReadBudgetTest
{ "$JAVA" -version; "$JAVAC" -version; "$JAR" --version; } > "$STAGE/runtime-version.txt" 2>&1
mv -- "$STAGE/runtime-version.txt" "$ROOT/build/runtime-version.txt"
# Promote without rebuilding only after every regression has succeeded.
mv -- "$CANDIDATE" "$ROOT/build/java-skill.jar"
echo "PASS: offline Java CLI built at $ROOT/build/java-skill.jar"
echo "JDK: $(head -1 "$ROOT/build/runtime-version.txt")"
echo "Java classfile target: 17 (--release 17)"
