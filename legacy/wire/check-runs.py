"""Validate native and bridged inventory, storage, Cargo or load logs from separate disposable JVM boots."""
import argparse
from decimal import Decimal
from pathlib import Path
import re

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("suite", choices=["native", "payments", "essentials", "storage", "cargo", "load"])
parser.add_argument("version", choices=["26.3", "26.4", "26.4.1"])
parser.add_argument("logs", nargs="+", type=Path)
parser.add_argument("--via", choices=["26.4", "26.4.1"], help="Client codec fixture version")
parser.add_argument("--clients", nargs=3, type=Path, help="Matching installed, removed and restored client logs")
parser.add_argument("--load-clients", nargs=2, type=Path, help="Split load client logs, removed then installed")
parser.add_argument("--open-views", action="store_true", help="Require chest, cursor and offhand transitions")
parser.add_argument("--requests", action="store_true", help="Require connected Geyser stack requests")
parser.add_argument("--balances", nargs=3, type=Path, help="Three stopped Essentials userdata directories")
parser.add_argument("--rounds", type=int, help="Exact load refresh count per client (default 3600)")
args = parser.parse_args()


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def once(regex, source=None):
    hits = re.findall(regex, data if source is None else source, re.M)
    require(len(hits) == 1, f"{log}: expected once {regex}, found {len(hits)}")
    return hits[0]


require(bool(args.via) == bool(args.clients), "Use --via and --clients together")
require(not args.load_clients or args.suite == "load", "Split clients require the load suite")
require(bool(args.balances) == (args.suite == "essentials"), "Use --balances only with essentials")
if args.balances:
    require(all(path.is_dir() for path in args.balances), "Missing stopped Essentials snapshots")
    require(len({path.resolve() for path in args.balances}) == 3, "Repeated balance snapshot")
if args.rounds is not None:
    require(args.suite == "load" and 3600 <= args.rounds <= 72000 and args.rounds % 1200 == 0,
            "Use load with a multiple of 1200 rounds between 3600 and 72000")
if args.open_views:
    require(args.suite == "native" and not args.via and not args.requests, "Expected native open views")
if args.requests:
    require(args.suite == "native" and args.version == "26.3" and not args.via, "Expected native 26.3 requests")
if args.via:
    require(args.suite == "native" and args.version == "26.3", "Expected the 26.3 inventory server")
logs = args.logs + (args.clients or args.load_clients or [])
require(len({p.resolve() for p in logs}) == len(logs), "Repeated log")
sessions = set()
modes = [False, True] if args.suite == "load" else [True, False, True]
require(len(args.logs) == len(modes), f"Required Translation states in order: {modes}")
for index, (log, enabled) in enumerate(zip(args.logs, modes)):
    data = log.read_text(encoding="utf-8", errors="replace")
    once(r"Loading Paper [^\n]+ for Minecraft " + re.escape(args.version) + r"\s*$")
    once(r"Stopping server$")
    once("All RegionFile I/O tasks to complete")
    clients = [f"SftLoad{i}" for i in range(8)] if args.suite == "load" else ["SftWireTest"]
    for client in clients:
        once("WIRE LOGIN " + client + "$")
    if enabled:
        once(r"English inventory overrides ready: [1-9]\d*, catalogs [1-9]\d*")
    peers = args.clients or args.load_clients
    client = peers[index].read_text(encoding="utf-8", errors="replace") if peers else ""
    for bad in ("WIRE FAIL", "STORAGE FAIL", "Inventory rendering disabled", "Error occurred while enabling",
                "Error occurred while disabling", "generated an exception", "OutOfMemoryError", "NoSuchMethodError"):
        require(bad not in data and bad not in client, f"{log}: {bad}")
    require(data.count("Enabling SlimefunLegacyTranslation v") == int(enabled), f"{log}: wrong activation")
    state = str(enabled).lower()
    if args.via:
        protocol = {"26.4": 778, "26.4.1": 779}[args.via]
        once(r"Enabling ViaVersion v[0-9.]+$")
        once(r"ViaVersion detected server version: 26\.3 \(777\)$")
        run = once(r"BRIDGE VERIFIED run=([0-9a-f-]{36}) protocol=" + str(protocol) + " target=777$")
        require(run not in sessions, "Repeated bridge session")
        sessions.add(run)
        once(r"Loading Paper [^\n]+ for Minecraft " + re.escape(args.via) + r"\s*$", client)
        once(r"Stopping server$", client)
        once("All RegionFile I/O tasks to complete", client)
        once("WIRE LOGIN SftWireTest$", client)
        require("Enabling SlimefunLegacyTranslation" not in client, "Unexpected client-side Translation")
        once(f"BRIDGE CLIENT PASS run={run} protocol={protocol} translation={state} resume={str(index > 0).lower()}$", client)
    else:
        require("BRIDGE READY" not in data, "Bridged tests require paired client logs")
    if args.suite == "cargo":
        if enabled:
            for language in ("fr_ca", "fr_fr", "de_de", "en_us"):
                once(f"LOCALE PASS {language} count=768$")
        if index:
            once(f"CARGO PASS readback active={state}" + r" cycles=[1-9]\d* delivered=3216$")
            print(f"{log.name} Cargo readback PASS")
            continue
        once("CARGO smart fill confirmed")
        rejected = once(r"CARGO PASS active=true cycles=[1-9]\d* attempts=[1-9]\d* rejected=(\d+) delivered=3216$")
        require(int(rejected) >= 8, "Insufficient cancellation coverage")
    ticks, p95, maximum, over = once(r"WIRE ticks=(\d+) p95ms=([\d.]+).*? maxms=([\d.]+) over50ms=(\d+)")
    if args.suite == "native":
        once("WIRE COMPLETE translation=" + state)
        tests = ["blocked recipe", "craft", "deposit", "shift craft merge", "shift to storage",
                 "left drag", "right drag", "merge", "holding before mode change", "creative holding",
                 "survival restored"]
        for i in range(3):
            tests.extend([f"creative echo {i}", f"survival {i}"])
        if index:
            tests.extend(["persisted inventory", "persisted merge", "old plus newly crafted"])
        if args.open_views:
            if enabled:
                once(r"English inventory overrides ready: [1-9]\d*, catalogs 3$")
            expected = [f"{step} total=8" for step in ("initial", "fr_ca", "creative", "survival", "en_us")]
            require(re.findall(r"OPEN VIEW (.*)$", data, re.M) == expected, f"{log}: incomplete open views")
            tests.append("open views merged")
        if args.requests:
            expected = [f"{protocol}-{index * 5 + action}"
                        for index, protocol in enumerate((2168, 2169, 2193, 2225, 2259))
                        for action in range(5)]
            require(re.findall(r"WIRE PASS Geyser (.+)$", data, re.M) == expected,
                    f"{log}: missing, repeated or out-of-order Geyser request")
            once("GEYSER COMPLETE requests=25 translation=" + state + "$")
        for test in tests:
            once("WIRE PASS " + test + "$")
    elif args.suite == "essentials":
        phase = ("buy", "sell", "verify")[index]
        versions = tuple(once(r"Enabling " + plugin + r" v(\S+)$")
                         for plugin in ("Essentials", "QuickShop-Hikari", "Vault"))
        once("Selected economy bridge: BuiltIn-Vault$")
        require("SftTestLedger" not in data and "unsupported server version" not in data.lower(),
                f"{log}: unexpected economy or unsupported server")
        require(data.count("WIRE LOGIN SftMerchant") == int(index == 0), f"{log}: seller login")
        require(data.count("STORAGE PASS buyer pickup") == int(index < 2), f"{log}: buyer pickup")
        once("STORAGE VERIFIED shop restart=" + str(index > 0).lower() + "$")
        once("STORAGE COMPLETE translation=" + state + "$")
        expected = ("buyer=7 seller=3 stock=5 received=3 decline=unfunded" if index == 0
                    else "buyer=10 seller=0 stock=8 received=0")
        require(data.count("ESSENTIALS PASS") == 1, f"{log}: expected one settlement")
        identity = once("ESSENTIALS PASS phase=" + phase + r" world=([a-f0-9-]{36}) shop=([1-9]\d*) "
                        + expected + "$")
        if index == 0:
            listing = (versions, identity)
        require(listing == (versions, identity), f"{log}: world, listing or plugin versions changed")
        for uuid, name, amount in (
                ("034c5831-a238-36ae-8fb7-0043a26ad8f9", "SftWireTest", 7 if index == 0 else 10),
                ("853a7085-e41b-3d59-be44-411edf1bb6a0", "SftMerchant", 3 if index == 0 else 0)):
            file = args.balances[index] / (uuid + ".yml")
            require(file.is_file(), f"{log}: missing saved account for {name}")
            account = file.read_text(encoding="utf-8")
            for key in ("last-account-name", "money"):
                require(len(re.findall("^" + key + ":", account, re.M)) == 1,
                        f"{log}: ambiguous {key} for {name}")
            once("^last-account-name: " + name + "$", account)
            balance = once(r"^money: '([0-9]+(?:\.[0-9]+)?)'$", account)
            require(Decimal(balance) == amount, f"{log}: wrong saved balance for {name}")
    elif args.suite in ("payments", "storage"):
        if args.suite == "storage":
            for kind in ("backpack", "cargo", "quantum"):
                once("STORAGE VERIFIED " + kind + " restart=" + str(index > 0).lower() + "$")
            for label in ("backpack", "cargo barrel", "quantum withdrawal"):
                once("STORAGE PASS " + label + "$")
            once(r"QUANTUM similar=true merged=2 buffered=\d+$")
            cache, output = once(r"QUANTUM before return cache=(\d+) output=(\d+)$")
            require(int(cache) + int(output) == 77, f"{log}: wrong Quantum total before return")
        once("STORAGE COMPLETE translation=" + state)
        once("VAULT purchase PASS buyer=7 seller=3 stock=5 received=3 decline=unfunded")
        once("VAULT sale PASS buyer=10 seller=0 stock=8")
        once("STORAGE PASS paid goods")
        once("STORAGE PASS shop inventory")
        once("STORAGE VERIFIED shop restart=" + str(index > 0).lower())
    elif args.suite == "load":
        summary = "GROUP PASS translation=" + state + r" clients=8 contested=10 snapshots=(\d+) stacks=(\d+)$"
        frames, stacks = once(summary)
        elapsed = int(once(r"WIRE ticks=.* elapsedMs=(\d+) "))
        rounds = args.rounds or 3600
        if args.load_clients:
            once("SPLIT READY$")
            once("SPLIT PASS .+$")
            once("SPLIT PASS .+$", client)
            protocol = {"26.3": 777, "26.4": 778, "26.4.1": 779}[args.version]
            result = (r" run=([0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12})"
                      rf" protocol={protocol} translation={state} rounds={rounds}$")
            run = once("SPLIT PASS role=server" + result)
            require(run not in sessions, "Repeated split session")
            sessions.add(run)
            for prefix in ("Loading Paper ", "Enabling Slimefun v", "Enabling TranslationWireTest v"):
                version = prefix + r"(.+)$"
                require(once(version) == once(version, client), f"Split versions differ for {prefix}")
            once(r"Stopping server$", client)
            once("All RegionFile I/O tasks to complete", client)
            for name in clients:
                once("WIRE LOGIN " + name + "$", client)
            require("Enabling SlimefunLegacyTranslation" not in client and "WIRE ticks=" not in client
                    and "SPLIT READY" not in client, "Expected a clean client process")
            require(once("SPLIT PASS role=client" + result, client) == run, "Split session mismatch")
            require(once(summary, client) == (frames, stacks), "Client snapshot totals differ")
        else:
            require("SPLIT READY" not in data and "SPLIT PASS" not in data, "Missing split client logs")
        for milestone in range(1200, rounds + 1, 1200):
            once(f"Measured ticks {milestone}$")
        p99 = once(r"WIRE ticks=.* p99ms=([\d.]+) ")
        print(f"{log.name} elapsed={elapsed} ms p99={p99} ms")
        require(int(frames) == 8 * rounds and int(stacks) == int(frames) * 54
                and int(ticks) >= rounds and elapsed >= rounds * 50 - 1000,
                f"{log}: incomplete sustained sample")
    print(f"{log.name} functional PASS, ticks={ticks} p95={p95} ms max={maximum} ms over50={over}")
