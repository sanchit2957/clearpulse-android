#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
javac -d "$TMP" app/src/main/java/in/clearpulse/cleaner/JunkEngine.java app/src/main/java/in/clearpulse/cleaner/DeepScanner.java tests/JunkEngineTest.java tests/DeepScannerTest.java
java -cp "$TMP" JunkEngineTest
java -cp "$TMP" DeepScannerTest
