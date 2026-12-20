#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${PAPER_LIBS:?Set PAPER_LIBS to the Paper libraries directory}"
: "${LEGACY_JAR:?Set LEGACY_JAR to the Slimefun Legacy jar}"
cp="$LEGACY_JAR:$(find "$PAPER_LIBS" -name '*.jar' -print | paste -sd: -)"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mkdir -p build
javac -proc:none -encoding UTF-8 -cp "$cp" -d "$out" src/dev/albionmc/translation/*.java
jar cf build/SlimefunLegacyTranslation-1.0.0-dev.jar -C "$out" . plugin.yml
if [[ ${1:-} == probe ]]; then
    mkdir "$out/probe"
    javac -proc:none -encoding UTF-8 -cp "$cp" -d "$out/probe" test/StackProbe.java
    jar cf build/StackProbe.jar -C "$out/probe" . -C test plugin.yml
fi
