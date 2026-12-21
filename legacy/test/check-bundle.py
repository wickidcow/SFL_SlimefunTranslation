"""Verify one isolated full-stack catalog run after clean shutdown."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import zipfile

from synthetic_catalog import overrides

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("bundle", type=Path)
parser.add_argument("plugins", type=Path)
parser.add_argument("log", type=Path)
parser.add_argument("--sha256", required=True)
parser.add_argument("--minecraft", choices=["26.3", "26.4", "26.4.1"])
parser.add_argument("--synthetic", action="store_true", help="Require the full per-ID test catalog")
args = parser.parse_args()


def require(ok, message):
    if not ok:
        raise SystemExit(message)


require(hashlib.sha256(args.bundle.read_bytes()).hexdigest() == args.sha256, "Bundle checksum mismatch")
with zipfile.ZipFile(args.bundle) as archive:
    manifest = json.loads(archive.read("SF_ADDON_MANIFEST.json"))
log = args.log.read_text(encoding="utf-8", errors="replace")
if args.minecraft:
    require(re.findall(r"Loading Paper [^\n]+ for Minecraft ([0-9.]+)", log) == [args.minecraft],
            "Incorrect or multiple Paper versions")
require(log.count("Stopping server") == 1 and log.count("All RegionFile I/O tasks to complete") == 1,
        "Expected a single clean shutdown")
names = set()
for addon in manifest["addons"]:
    filename = addon["jar"]
    require(Path(filename).name == filename, "Invalid artifact path")
    jar = args.plugins / filename
    require(hashlib.sha256(jar.read_bytes()).hexdigest() == addon["sha256"], f"Wrong binary {filename}")
    with zipfile.ZipFile(jar) as plugin:
        descriptor = "paper-plugin.yml" if "paper-plugin.yml" in plugin.namelist() else "plugin.yml"
        match = re.search(r"^name:\s*['\"]?([\w.-]+)", plugin.read(descriptor).decode(), re.M)
    require(match, f"Cannot identify {filename}")
    name = match[1]
    require(name not in names, f"Duplicate addon {name}")
    names.add(name)
    for action in ("Enabling", "Disabling"):
        require(log.count(f"{action} {name} v") == 1, f"Expected one {action} for {name}")
require(len(names) == 45, "Expected all 45 addons")
for line in log.splitlines():
    if " ERROR]:" in line and "PaperVersionFetcher" not in line and "Cannot fetch version info" not in line:
        raise SystemExit(line)
    require("CATALOG FAIL" not in line and "generated an exception" not in line, line)
summary = re.findall(r"CATALOG PASS checked=(\d+) rendered=(\d+) failures=0", log)
require(len(summary) == 1, "Expected one successful packet audit")
count, changed = summary[0]
require(f"{count} registered entries, 0 skipped" in log and f"Current registry size: {count}" in log,
        "Registry differs from audited count")
require(f"English inventory overrides ready: {changed}," in log, "Rule count differs")
directory = args.plugins / "SlimefunLegacyTranslation"
override = directory / "en.json"
checks = re.findall(r"CATALOG preserved=(\d+) taggedUnnamed=(\d+) vanilla=(\d+)", log)
require(len(checks) == 1 and checks[0][0] == count, "Missing template preservation checks")
_, unnamed, vanilla = checks[0]
if args.synthetic:
    require(int(unnamed) > 0 and int(changed) + int(vanilla) == int(count),
            "Expected all tagged templates to render")
    reference = json.loads((directory / "reference.json").read_text(encoding="utf-8"))
    require(override.is_file() and json.loads(override.read_text(encoding="utf-8")) == overrides(reference),
            "Expected unique synthetic text for every ID")
else:
    require(not override.exists(), "Default English check requires a clean catalog")
subprocess.run([sys.executable, str(Path(__file__).resolve().parents[1] / "check-english.py"),
                str(args.plugins / "SlimefunLegacyTranslation"), count], check=True)
print(f"PASS r{manifest['bundle_revision']} addons={len(names)} templates={count} rendered={changed}")
