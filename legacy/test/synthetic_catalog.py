"""Print synthetic English overrides for an isolated, disposable registry test."""
import json
from pathlib import Path
import sys


def overrides(reference):
    if not reference:
        raise ValueError("Empty registry")
    return {key: {"name": f"Fixture {index}", "lore": [f"Item {index}", "Display only"]}
            for index, key in enumerate(sorted(reference), start=1)}


if __name__ == "__main__":
    print(json.dumps(overrides(json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))), ensure_ascii=False))
