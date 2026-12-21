"""Check an isolated server's generated reference against its settled Legacy registry size."""
import argparse
import json
import re
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("directory", type=Path)
parser.add_argument("registered", type=int, help="Legacy registry size after catalog generation")
args = parser.parse_args()
source = json.loads((args.directory / "reference.json").read_text(encoding="utf-8"))
effective = json.loads((args.directory / "english.generated.json").read_text(encoding="utf-8"))
file = args.directory / "en.json"
english = json.loads(file.read_text(encoding="utf-8")) if file.exists() else {}
supreme_residue = re.compile(r"\b(Suprem[ao]|Ametista|[Bb]arries|Lapiz|IronGolen)\b|^Card de Sulfate$")
issues = 0
if source.keys() != effective.keys() or not source or len(source) != args.registered:
    print(f"Expected {args.registered} entries, found {len(source)}")
    issues += 1
for key in sorted(english.keys() - source.keys()):
    print("Unknown override", key)
    issues += 1
for key, original in source.items():
    text = effective.get(key, original)
    if key in english and any(text.get(k) != v for k, v in english[key].items()):
        print("Unapplied override", key)
        issues += 1
    if re.fullmatch("MAGIC_EXPANSION_UI_[5-9]", key) and text == {"name": "  ", "lore": []}:
        print("Preserved blank GUI slot", key)
        continue
    if not isinstance(text["lore"], list) or not isinstance(text["name"], str) or not text["name"].strip():
        print("Invalid text", key)
        issues += 1
        continue
    fields = [text["name"], *text["lore"]]
    if key in english and (len(fields) > 65 or any(len(line) > 256 for line in fields)):
        print("Oversized override", key)
        issues += 1
    for i, line in enumerate(fields):
        if key.startswith("SUPREME_") and supreme_residue.search(line):
            print(key, "name" if not i else f"lore[{i-1}]", "untranslated Supreme text", line)
            issues += 1
        if re.search(r"[\u3040-\u30ff\u3400-\u9fff\uac00-\ud7af\uf900-\ufaff\U00020000-\U000323af]", line):
            print(key, "name" if not i else f"lore[{i-1}]", line)
            issues += 1
print(f"{len(source)} entries, {issues} findings")
raise SystemExit(int(issues != 0))
