#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
javac -proc:none -cp "$PAPER_JAR:$LEGACY_JAR:$(find "$PAPER_LIBS" -name '*.jar' | paste -sd: -)" -d "$out" Wire.java
printf 'paperweight-mappings-namespace: mojang\n' > "$out/manifest"
mkdir -p ../build
jar cfm ../build/TranslationWireTest.jar "$out/manifest" -C "$out" test plugin.yml
