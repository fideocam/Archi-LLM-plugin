#!/bin/sh
# Build the local-only ArchiGPT plugin (Ollama only, no cloud code) into export/latest/ArchiGPT.archiplugin.
# Usage (from anywhere): scripts/build-local.sh [--with-tests]
# The external-provider build is scripts/build-external.sh (export/external).

set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
. "$ROOT/scripts/find-java.sh"

# Only the core module is built; the antrun step in its pom writes export/latest/ArchiGPT.archiplugin.
if [ "$1" = "--with-tests" ]; then
  "$ROOT/scripts/mvn-with-archi.sh" clean package -o
else
  "$ROOT/scripts/mvn-with-archi.sh" clean package -DskipTests -o -pl com.archimatetool.archigpt
fi
echo "Local-only plugin: $ROOT/export/latest/ArchiGPT.archiplugin"
