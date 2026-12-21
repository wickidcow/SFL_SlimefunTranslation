"""Exercise the read-only Quantum snapshot verifier with temporary SQLite data."""
import contextlib
from pathlib import Path
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import unittest


class QuantumTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.before = Path(temp.name) / "before.db"
        self.after = Path(temp.name) / "after.db"
        with contextlib.closing(sqlite3.connect(self.before)) as db:
            db.executescript("""
                CREATE TABLE block_record(loc TEXT, sf_id TEXT);
                CREATE TABLE block_data(loc TEXT, data_key TEXT, data_val TEXT);
                CREATE TABLE block_inventory(loc TEXT, i_slot INTEGER, i_item BLOB);
            """)
            for loc in ("target", "control"):
                db.execute("INSERT INTO block_record VALUES (?, 'NTW_QUANTUM_STORAGE_1')", (loc,))
                db.execute("INSERT INTO block_data VALUES (?, 'stored_amount', 'MTY=')", (loc,))
                db.execute("INSERT INTO block_data VALUES (?, 'void_excess', 'ZmFsc2U=')", (loc,))
                db.execute("INSERT INTO block_inventory VALUES (?, 4, ?)", (loc, loc.encode()))
                db.execute("INSERT INTO block_inventory VALUES (?, 7, ?)", (loc, b"output"))
            db.commit()
        shutil.copyfile(self.before, self.after)

    def change(self, sql):
        with contextlib.closing(sqlite3.connect(self.after)) as db:
            db.executescript(sql)

    def verify(self, error=None, doctor=False):
        command = [sys.executable, Path(__file__).with_name("check-quantum.py"), self.before, self.after]
        if doctor:
            command.extend(["--doctor", "target", "control"])
        run = subprocess.run(command, capture_output=True, text=True)
        if error is None:
            self.assertEqual(run.returncode, 0, run.stderr)
        else:
            self.assertNotEqual(run.returncode, 0)
            self.assertIn(error, run.stderr)

    def test_unchanged(self):
        self.verify()

    def test_reserve_and_void(self):
        for key, value, error in [
            ("stored_amount", "MTc=", "reserve or void setting changed"),
            ("stored_amount", "LTE=", "Invalid Quantum data"),
            ("void_excess", "dHJ1ZQ==", "reserve or void setting changed"),
            ("void_excess", "bad!", "Missing or malformed"),
        ]:
            with self.subTest(key=key, value=value):
                shutil.copyfile(self.before, self.after)
                self.change(f"UPDATE block_data SET data_val='{value}' WHERE data_key='{key}' AND loc='target'")
                self.verify(error)
        self.change("DELETE FROM block_data WHERE data_key='stored_amount'")
        self.verify("Missing or malformed")

    def test_doctor_only_allows_display_matching_control(self):
        self.change("UPDATE block_inventory SET i_item=CAST('control' AS BLOB) WHERE i_slot=4 AND loc='target'")
        self.verify("Expected changes")
        self.verify(doctor=True)
        self.change("UPDATE block_inventory SET i_item=X'01' WHERE i_slot=7 AND loc='target'")
        self.verify("Target slot 7", doctor=True)

    def test_pending_writes(self):
        Path(str(self.after) + "-wal").write_bytes(b"pending")
        self.verify("pending writes")


if __name__ == "__main__":
    unittest.main()
