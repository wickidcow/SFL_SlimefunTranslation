#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
sources=(WirePlugin.java Group.java Wire.java CargoFlow.java)
if [[ ${1:-} == storage ]]; then
    : "${NETWORKS_JAR:?}" "${QUICKSHOP_JAR:?}"
    sources+=(Storage.java)
fi
javac -proc:none -cp "${NETWORKS_JAR:-}:${QUICKSHOP_JAR:-}:$PAPER_JAR:$LEGACY_JAR:$(find "$PAPER_LIBS" -name '*.jar' | paste -sd: -)" -d "$out" "${sources[@]}"
printf 'paperweight-mappings-namespace: mojang\n' > "$out/manifest"
mkdir -p ../build
jar cfm ../build/TranslationWireTest.jar "$out/manifest" -C "$out" test plugin.yml
