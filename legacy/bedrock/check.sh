#!/usr/bin/env bash
set -euo pipefail
if [[ $# -ne 3 ]]; then
    echo "Usage: bash check.sh <StackProbe/bedrock> <dependency directory> <wire frames>" >&2
    echo "   or: bash check.sh --requests <dependency directory> <disposable server directory>" >&2
    exit 2
fi
deps=$(realpath "$2")
frames=$(realpath "$3")
if [[ $1 == --requests ]]; then
    exchange="$frames/plugins/TranslationWireTest/requests"
    test -d "$frames/plugins"
    if [[ -e "$exchange" ]]; then
        echo "Move the previous request capture before starting a new test" >&2
        exit 1
    fi
else
    fixtures=$(realpath "$1")
    test -f "$fixtures/protocol"
fi
(
    cd "$deps"
    sha256sum -c <<'HASHES'
162c4484cc3b76119138645ea9eea2b74fa651c9d61d78f85a07c29bde19b4bb  Geyser-Standalone.jar
7415cb935b7079719688797e1e1a0c0f39aac3c6018cd730f3cc8bf52554c3c9  SlimefunLegacyRP_Geyser.zip
a3d4e40f7fe66016fe42c00de4e343777d74132afc85018e0f03ac6334a60f29  mockito-core-5.18.0.jar
02dfd0b0439a5591e35b708ed2f5474eb0948f53abf74637e959b8e4ef69bfeb  objenesis-3.3.jar
c5b9334ad82e632f6af60df22bbbdbbb62cee04877f4f43c38ba04aed9bd9901  byte-buddy-agent-1.17.5.jar
71568c9f8396677219f650268fbf6493ded484edcdbdf2dae6129ca5be81e8db  byte-buddy-1.17.5.jar
HASHES
)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/classes" "$work/plain" "$work/mapped/custom_mappings"
unzip -jq "$deps/SlimefunLegacyRP_Geyser.zip" 'Geyser-Spigot/custom_mappings/*.json' \
    -x 'Geyser-Spigot/custom_mappings/SlimefunLegacy-Skulls.json' -d "$work/mapped/custom_mappings"
mockito="$deps/mockito-core-5.18.0.jar"
cp="$deps/Geyser-Standalone.jar:$mockito:$deps/objenesis-3.3.jar:$deps/byte-buddy-1.17.5.jar:$deps/byte-buddy-agent-1.17.5.jar"
javac -proc:none -encoding UTF-8 -cp "$cp" -d "$work/classes" "$(dirname "$0")/BedrockProbe.java"
if [[ $1 == --requests ]]; then
    javac -proc:none -encoding UTF-8 -cp "$work/classes:$cp" -d "$work/classes" "$(dirname "$0")/RequestProbe.java"
    cd "$work/mapped"
    java "-javaagent:$mockito" -Djava.awt.headless=true -Xmx1G -cp "$work/classes:$cp" RequestProbe "$exchange"
    exit 0
fi
run() (
    cd "$work/$1"
    java "-javaagent:$mockito" -Djava.awt.headless=true -Dsft.mapped="$2" -Xmx1G \
        -cp "$work/classes:$cp" BedrockProbe "$3" "$frames"
)
echo "Checking vanilla mappings"
run plain false "$fixtures"
echo "Checking Legacy item mappings"
run mapped true "$fixtures"
# A stale creative inventory after returning to survival must fail the merge check.
mkdir "$work/control" "$work/stale"
cp "$fixtures"/*.bin "$fixtures/protocol" "$work/stale/"
cp "$fixtures/bypass.bin" "$work/stale/restored.bin"
if run control false "$work/stale" >"$work/control.log" 2>&1; then
    echo "Stale survival inventory was accepted" >&2
    exit 1
fi
grep -q 'java.lang.AssertionError: Geyser stacking restored' "$work/control.log" || {
    cat "$work/control.log" >&2
    exit 1
}
echo "PASS stale creative inventory rejected"
