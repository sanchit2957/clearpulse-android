#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
javac -d "$TMP" app/src/main/java/in/clearpulse/cleaner/JunkEngine.java tests/JunkEngineTest.java
java -cp "$TMP" JunkEngineTest
