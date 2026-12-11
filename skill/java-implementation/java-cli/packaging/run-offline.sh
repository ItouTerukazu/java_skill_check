#!/usr/bin/env bash
# Offline end-user entry point; never invokes system Java or downloads JDKs.
set -euo pipefail
BASE=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
if (($# == 0)); then
  echo "usage: $0 17|21|25 <java-implementation CLI command>" >&2
  exit 2
fi
VERSION=$1
shift
case "$VERSION" in 17|21|25) ;; *) echo "error: invalid bundled JDK: $VERSION" >&2; exit 2;; esac
HOME_DIR="$BASE/jdks/$VERSION"
if [[ -x "$HOME_DIR/Contents/Home/bin/java" ]]; then HOME_DIR="$HOME_DIR/Contents/Home"; fi
JAVA="$HOME_DIR/bin/java"
[[ -x "$JAVA" ]] || { echo "error: missing bundled JDK $VERSION" >&2; exit 2; }
[[ -f "$BASE/java-skill.jar" && -f "$BASE/references/ontology.json" ]] || {
  echo "error: incomplete offline bundle" >&2; exit 2;
}
exec "$JAVA" -cp "$BASE/java-skill.jar" jp.automation.javaskill.Cli --knowledge-root "$BASE/references" "$@"
