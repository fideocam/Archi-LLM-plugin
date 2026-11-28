#!/bin/sh
# Build the ArchiGPT plugin with external LLM provider support and package it as
# export/external/ArchiGPT-external.archiplugin (install via Help > Manage Archi Plug-ins).
#
# Usage (from anywhere): scripts/build-external.sh [--with-tests]
# Run it on the feature/external-llm branch (or any branch that contains the external provider code).
# Uses the same Archi p2 repository as scripts/mvn-with-archi.sh (ARCHI_REPO_PATH to override).
# Note: this has the same bundle id as the regular ArchiGPT plugin, so install only one of them.

set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

if [ ! -f com.archimatetool.archigpt/src/com/archimatetool/archigpt/LlmClientFactory.java ]; then
  echo "This branch has no external LLM support (LlmClientFactory.java missing). Check out feature/external-llm."
  exit 1
fi

# Find a JDK if java is not on PATH (Homebrew on macOS).
if ! command -v java >/dev/null 2>&1; then
  for d in /opt/homebrew/opt/openjdk /usr/local/opt/openjdk /opt/homebrew/opt/openjdk@25 /opt/homebrew/opt/openjdk@21 /opt/homebrew/opt/openjdk@17; do
    if [ -x "$d/bin/java" ]; then
      JAVA_HOME="$d"
      export JAVA_HOME
      PATH="$JAVA_HOME/bin:$PATH"
      export PATH
      break
    fi
  done
fi
command -v java >/dev/null 2>&1 || { echo "No Java found. Install a JDK (e.g. brew install openjdk)."; exit 1; }

if [ "$1" = "--with-tests" ]; then
  "$ROOT/scripts/mvn-with-archi.sh" clean package -o
else
  "$ROOT/scripts/mvn-with-archi.sh" clean package -DskipTests -o
fi

JAR="$ROOT/com.archimatetool.archigpt/target/com.archimatetool.archigpt-1.0.0-SNAPSHOT.jar"
OUT="$ROOT/export/external/ArchiGPT-external.archiplugin"
[ -f "$JAR" ] || { echo "Plugin JAR not found: $JAR"; exit 1; }

mkdir -p "$ROOT/export/external"
# .archiplugin = zip with magic entry "archi-plugin" + plugin JAR (see Archi DropinsPluginHandler)
python3 - "$OUT" "$JAR" << 'PY'
import zipfile, os, sys
out_path, jar_path = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(out_path, 'w', zipfile.ZIP_DEFLATED) as z:
    z.writestr('archi-plugin', '')
    z.write(jar_path, os.path.basename(jar_path))
PY
echo "Created $OUT"
