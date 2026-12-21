"""Compare closed, disposable Legacy SQLite fixtures before and after a test."""
import argparse
import base64
import binascii
import contextlib
from pathlib import Path
import sqlite3


def snapshot(path):
    path = path.resolve(strict=True)
    for suffix in ("-wal", "-journal"):
        sidecar = Path(str(path) + suffix)
        if sidecar.exists() and sidecar.stat().st_size:
            raise SystemExit(f"Use a cleanly stopped database without pending writes: {path}")
    with contextlib.closing(sqlite3.connect(path.as_uri() + "?mode=ro&immutable=1", uri=True)) as db:
        if db.execute("PRAGMA integrity_check").fetchall() != [("ok",)]:
            raise SystemExit(f"Integrity check failed: {path}")
        rows = db.execute("""
            SELECT loc, sf_id, i_slot, i_item
            FROM block_record LEFT JOIN block_inventory USING (loc)
            WHERE sf_id GLOB 'NTW_QUANTUM_STORAGE_*'
        """)
        inventory = {(loc, item, slot): data for loc, item, slot, data in rows}
        if not inventory or any(not isinstance(v, bytes) or not v for v in inventory.values()):
            raise SystemExit(f"Missing Quantum inventory data: {path}")
        # The reserve is separate from both display lore and the physical output stack.
        rows = db.execute("""
            SELECT loc, data_key, data_val
            FROM block_record JOIN block_data USING (loc)
            WHERE sf_id GLOB 'NTW_QUANTUM_STORAGE_*'
              AND data_key IN ('stored_amount', 'void_excess')
        """)
        settings = {(loc, key): value for loc, key, value in rows}
        for loc in {key[0] for key in inventory}:
            try:
                amount = base64.b64decode(settings[loc, "stored_amount"], validate=True)
                void = base64.b64decode(settings[loc, "void_excess"], validate=True)
            except (KeyError, ValueError, binascii.Error) as exc:
                raise SystemExit(f"Missing or malformed Quantum data at {loc}: {path}") from exc
            if not amount.isdigit() or void not in (b"true", b"false"):
                raise SystemExit(f"Invalid Quantum data at {loc}: {path}")
        return inventory, settings


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("before", type=Path)
    parser.add_argument("after", type=Path)
    parser.add_argument("--doctor", nargs=2, metavar=("TARGET", "FRESH_CONTROL"),
                        help="Only for the separate Doctor repair trial with matching 16+64 stores")
    args = parser.parse_args()
    if args.before.samefile(args.after):
        parser.error("Use independent snapshots")
    before, original = snapshot(args.before)
    after, current = snapshot(args.after)
    if before.keys() != after.keys():
        raise SystemExit("Quantum location, type or slot set changed")
    if original != current:
        raise SystemExit("Quantum reserve or void setting changed")
    changed = {key for key in before if before[key] != after[key]}
    expected = set()
    if args.doctor:
        target, control = args.doctor
        if target == control:
            parser.error("Target and control must be distinct")
        for slot in (4, 7):
            key = (target, "NTW_QUANTUM_STORAGE_1", slot)
            other = (control, "NTW_QUANTUM_STORAGE_1", slot)
            if key not in after or other not in before or after[key] != before[other]:
                raise SystemExit(f"Target slot {slot} does not match the fresh control")
            if slot == 4:
                expected.add(key)
    if changed != expected:
        raise SystemExit(f"Expected changes {expected}, found {changed}")
    print(f"PASS {len(before)} stored Quantum slots, {len(changed)} expected changes")


if __name__ == "__main__":
    main()
