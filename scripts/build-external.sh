#!/bin/sh
# Build the ArchiGPT plugin WITH external LLM provider support (OpenAI, Azure OpenAI, Anthropic, Gemini,
# OpenAI-compatible) and package it as export/external/ArchiGPT-external.archiplugin.
#
# The .archiplugin holds two jars: the core plugin (com.archimatetool.archigpt) and the optional fragment
# (com.archimatetool.archigpt.external). The local-only build (scripts/build-local.sh -> export/latest) holds just
# the core jar and contains no cloud code.
#
# Usage (from anywhere): scripts/build-external.sh [--with-tests]
# Uses the same Archi p2 repository as scripts/mvn-with-archi.sh (ARCHI_REPO_PATH to override).

set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
. "$ROOT/scripts/find-java.sh"

if [ "$1" = "--with-tests" ]; then
  "$ROOT/scripts/mvn-with-archi.sh" clean package -o
else
  "$ROOT/scripts/mvn-with-archi.sh" clean package -DskipTests -o
fi

CORE="$ROOT/com.archimatetool.archigpt/target/com.archimatetool.archigpt-1.0.0-SNAPSHOT.jar"
EXT="$ROOT/com.archimatetool.archigpt.external/target/com.archimatetool.archigpt.external-1.0.0-SNAPSHOT.jar"
OUT="$ROOT/export/external/ArchiGPT-external.archiplugin"
[ -f "$CORE" ] || { echo "Core plugin JAR not found: $CORE"; exit 1; }
[ -f "$EXT" ] || { echo "External fragment JAR not found: $EXT"; exit 1; }

mkdir -p "$ROOT/export/external"
# .archiplugin = zip with magic entry "archi-plugin" + plugin jars (see Archi DropinsPluginHandler)
python3 - "$OUT" "$CORE" "$EXT" << 'PY'
import zipfile, os, sys
out_path, jars = sys.argv[1], sys.argv[2:]
with zipfile.ZipFile(out_path, 'w', zipfile.ZIP_DEFLATED) as z:
    z.writestr('archi-plugin', '')
    for j in jars:
        z.write(j, os.path.basename(j))
PY
echo "Created $OUT"
