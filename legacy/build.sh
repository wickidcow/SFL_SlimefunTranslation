#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${PAPER_LIBS:?Set PAPER_LIBS to the Paper libraries directory}"
: "${LEGACY_JAR:?Set LEGACY_JAR to the Slimefun Legacy jar}"
: "${PAPER_JAR:?Set PAPER_JAR to the patched Paper 26.3 server jar}"
cp="$PAPER_JAR:$LEGACY_JAR:$(find "$PAPER_LIBS" -name '*.jar' -print | LC_ALL=C sort | paste -sd: -)"
out=$(mktemp -d)
trap 'rm -rf "$out" "$out.mf"' EXIT
mkdir -p build
javac -proc:none -encoding UTF-8 -cp "$cp" -d "$out" src/dev/albionmc/translation/*.java
printf "paperweight-mappings-namespace: mojang\n" > "$out.mf"
jar --create --date=2026-01-01T00:00:00Z --file build/SlimefunLegacyTranslation-1.0.0-dev.jar --manifest "$out.mf" -C "$out" . plugin.yml
if [[ ${1:-} == probe ]]; then
    mkdir "$out/probe"
    javac -proc:none -encoding UTF-8 -cp "$cp" -d "$out/probe" test/*.java
    jar cfm build/StackProbe.jar "$out.mf" -C "$out/probe" . -C test plugin.yml
fi
