"""Negative controls for inventory, payment and sustained-load logs. No server required."""
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


class RunChecks(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.logs = [self.root / f"{i}.log" for i in range(3)]
        self.balances = [self.root / f"accounts{i}" for i in range(3)]

    def check(self, suite, error=None, rounds=12000, peers=None):
        command = [sys.executable, Path(__file__).with_name("check-runs.py"), suite, "26.4.1"]
        if suite == "native":
            command.extend([*self.logs, "--open-views"])
        elif suite == "essentials":
            command.extend([*self.logs, "--balances", *self.balances])
        else:
            command.extend([*self.logs[:2], "--rounds", str(rounds)])
        if peers:
            command.extend(["--load-clients", *peers])
        result = subprocess.run(command, capture_output=True, text=True)
        if error is None:
            self.assertEqual(result.returncode, 0, result.stderr)
        else:
            self.assertNotEqual(result.returncode, 0)
            self.assertIn(error, result.stderr)

    def write(self, index, enabled, body):
        common = ["Loading Paper fixture for Minecraft 26.4.1"]
        if enabled:
            common.extend(["Enabling SlimefunLegacyTranslation vfixture",
                           "English inventory overrides ready: 3, catalogs 1"])
        self.logs[index].write_text("\n".join([*common, *body, "Stopping server",
                                               "All RegionFile I/O tasks to complete"]), encoding="utf-8")

    def test_open_views(self):
        steps = ["initial", "fr_ca", "creative", "survival", "en_us"]
        for index in range(3):
            checks = ["blocked recipe", "craft", "deposit", "shift craft merge", "shift to storage",
                      "left drag", "right drag", "merge", "holding before mode change", "creative holding",
                      "survival restored"]
            for number in range(3):
                checks.extend([f"creative echo {number}", f"survival {number}"])
            if index:
                checks += ["persisted inventory", "persisted merge", "old plus newly crafted"]
            body = ["WIRE LOGIN SftWireTest", *(f"WIRE PASS {name}" for name in checks),
                    "WIRE ticks=84 p95ms=2 p99ms=3 elapsedMs=4200 maxms=3 over50ms=0",
                    *(f"OPEN VIEW {step} total=8" for step in steps), "WIRE PASS open views merged",
                    f"WIRE COMPLETE translation={str(index != 1).lower()}"]
            self.write(index, index != 1, body)
            path = self.logs[index]
            path.write_text(path.read_text().replace("catalogs 1", "catalogs 3"))
        self.check("native")
        original = self.logs[2].read_text()
        for old, new, error in [
            ("catalogs 3", "catalogs 1", "catalogs 3"),
            ("OPEN VIEW creative total=8", "", "incomplete open views"),
            ("fr_ca total=8", "fr_ca total=7", "incomplete open views"),
            ("initial total=8", "initial total=8\nOPEN VIEW initial total=8", "incomplete open views"),
            ("survival total=8", "creative total=8", "incomplete open views"),
            ("open views merged", "not merged", "open views merged"),
        ]:
            with self.subTest(old=old):
                self.logs[2].write_text(original.replace(old, new))
                self.check("native", error)

    def test_settlement(self):
        for i, phase in enumerate(("buy", "sell", "verify")):
            self.balances[i].mkdir()
            for uuid, name, value in (("034c5831-a238-36ae-8fb7-0043a26ad8f9", "SftWireTest", 7 if not i else 10),
                                      ("853a7085-e41b-3d59-be44-411edf1bb6a0", "SftMerchant", 3 if not i else 0)):
                account = self.balances[i] / (uuid + ".yml")
                account.write_text(f"last-account-name: {name}\nmoney: '{value}.0'\n", encoding="utf-8")
            body = ["WIRE LOGIN SftWireTest", "Enabling Essentials vfixture", "Enabling Vault vfixture",
                    "Enabling QuickShop-Hikari vfixture", "Selected economy bridge: BuiltIn-Vault",
                    f"STORAGE VERIFIED shop restart={str(i > 0).lower()}",
                    f"STORAGE COMPLETE translation={str(i != 1).lower()}",
                    "WIRE ticks=16 p95ms=2 p99ms=3 elapsedMs=800 maxms=3 over50ms=0"]
            if i == 0:
                body.append("WIRE LOGIN SftMerchant")
            if i < 2:
                body.append("STORAGE PASS buyer pickup")
            end = ("buyer=7 seller=3 stock=5 received=3 decline=unfunded" if not i
                   else "buyer=10 seller=0 stock=8 received=0")
            body.append(f"ESSENTIALS PASS phase={phase} world=00000000-0000-0000-0000-000000000001 shop=1 {end}")
            self.write(i, i != 1, body)
        self.check("essentials")
        original = self.logs[1].read_text()
        for old, new, error in [
            ("shop=1", "shop=2", "world, listing"),
            ("phase=sell", "phase=verify", "expected once"),
            ("STORAGE PASS buyer pickup", "", "buyer pickup"),
            ("stock=8", "stock=9", "expected once"),
            ("vfixture", "vchanged", "plugin versions"),
            ("Enabling Vault", "SftTestLedger\nEnabling Vault", "unexpected economy"),
        ]:
            with self.subTest(old=old):
                self.logs[1].write_text(original.replace(old, new))
                self.check("essentials", error)
        self.logs[1].write_text(original)
        seller = next(self.balances[0].glob("853*.yml"))
        seller.write_text(seller.read_text().replace("'3.0'", "'3.01'"))
        self.check("essentials", "wrong saved balance")
        self.balances[2] = self.balances[1]
        self.check("essentials", "Repeated balance snapshot")

    def load_logs(self):
        for i in range(2):
            self.write(i, bool(i), [
                *(f"WIRE LOGIN SftLoad{n}" for n in range(8)),
                *(f"Measured ticks {n}" for n in range(1200, 12001, 1200)),
                "WIRE ticks=12007 p95ms=3 p99ms=4 elapsedMs=600300 maxms=12 over50ms=0",
                f"GROUP PASS translation={str(bool(i)).lower()} clients=8 contested=10 snapshots=96000 stacks=5184000"])

    def test_split_load(self):
        self.load_logs()
        peers = [self.root / f"client{i}.log" for i in range(2)]
        for i, path in enumerate(self.logs[:2]):
            raw = path.read_text()
            result = f" run=00000000-0000-4000-8000-{i:012d} protocol=779 translation={str(bool(i)).lower()} rounds=12000\n"
            versions = "Enabling Slimefun v4.1.85\nEnabling TranslationWireTest v1\n"
            path.write_text(versions + raw + "SPLIT READY\nSPLIT PASS role=server" + result)
            peers[i].write_text(versions + "".join(line for line in raw.splitlines(True)
                                        if not line.startswith(("WIRE ticks", "Measured", "Enabling", "English")))
                                + "SPLIT PASS role=client" + result)
        self.check("load", peers=peers)
        self.check("load", "Missing split client logs")
        self.check("load", "Repeated log", peers=self.logs[:2])
        original = peers[1].read_text()
        for old, new, error in [
            ("-000000000001", "-000000000002", "session mismatch"),
            ("Paper fixture", "Paper different-build", "versions differ"),
            ("v4.1.85", "v4.1.83", "versions differ"),
            ("SPLIT PASS", "SPLIT PASS stale\nSPLIT PASS", "expected once"),
            ("protocol=779", "protocol=778", "expected once"),
            ("rounds=12000", "rounds=3600", "expected once"),
            ("snapshots=96000", "snapshots=95999", "totals differ"),
            ("WIRE LOGIN SftLoad6", "WIRE FAIL", "WIRE FAIL"),
            ("Stopping server", "Enabling SlimefunLegacyTranslation\nStopping server", "clean client"),
        ]:
            with self.subTest(old=old):
                peers[1].write_text(original.replace(old, new))
                self.check("load", error, peers=peers)

    def test_load(self):
        self.load_logs()
        self.check("load")
        self.check("load", "incomplete sustained sample", rounds=3600)
        original = self.logs[1].read_text()
        for old, new in [("600300", "180000"), ("96000", "95999"), ("5184000", "5184001"), ("12007", "3600")]:
            with self.subTest(old=old):
                self.logs[1].write_text(original.replace(old, new))
                self.check("load", "incomplete sustained sample")
        self.logs[1].write_text(original.replace("Measured ticks 9600", ""))
        self.check("load", "Measured ticks 9600")


if __name__ == "__main__":
    unittest.main()
