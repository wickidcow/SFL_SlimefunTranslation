"""Offline replay using the matching local unmodified Java client and its own libraries."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

# Protocol and SHA-256 of the official version JSON, which supplies the library paths and hashes.
VERSIONS = {
    "26.3": (777, "3d134ee4b2fcf6d85eb5703c1c896774cc3d5f8ee8df42f9597911f1d32aeaf4"),
    "26.4": (778, "40094a2308b6fc4892738357fc4acac032f64f4cbca28634eb3bb777ce299e89"),
    "26.4.1": (779, "357e97fcea9159ae972397c8dcc6936b54725a203f9058f92cff145f87b4fcf2"),
}
HERE = Path(__file__).resolve().parent


def require(condition, detail):
    if not condition:
        raise SystemExit(detail)


def checked(path, artifact):
    require(path.is_file() and path.stat().st_size == artifact["size"], f"Missing or wrong size: {path}")
    with path.open("rb") as stream:
        require(hashlib.file_digest(stream, "sha1").hexdigest() == artifact["sha1"], f"Wrong client input: {path}")
    return str(path.resolve())


def classpath(args):
    data = args.manifest.read_bytes()
    require(hashlib.sha256(data).hexdigest() == VERSIONS[args.version][1], "Unexpected version manifest")
    manifest = json.loads(data)
    require(manifest["id"] == args.version, "Wrong version")
    entries = [checked(args.jar, manifest["downloads"]["client"])]
    for library in manifest["libraries"]:
        # The headless code paths need no OS-specific native classifiers.
        if len(library["name"].split(":")) != 3:
            continue
        artifact = library["downloads"]["artifact"]
        entries.append(checked(args.libraries / artifact["path"], artifact))
    return os.pathsep.join(entries)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version", choices=VERSIONS)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("jar", type=Path)
    parser.add_argument("libraries", type=Path)
    parser.add_argument("frames", type=Path, help="The stopped test server's TranslationWireTest data folder")
    parser.add_argument("logs", nargs=3, type=Path, help="Installed, removed, restored")
    parser.add_argument("--negative", action="store_true", help="Check stale views in disposable frame copies")
    args = parser.parse_args()
    protocol = VERSIONS[args.version][0]
    subprocess.run([sys.executable, HERE.parent / "wire/check-runs.py", "native", args.version, *args.logs],
                   check=True)
    for path, phase, count in zip(args.logs, ("installed", "removed", "restored"), (10, 4, 12)):
        log = path.read_text(encoding="utf-8", errors="replace")
        require(log.count("JAVA CAPTURE ") == 1 and f"JAVA CAPTURE {phase} frames={count}\n" in log,
                f"Wrong capture in {path}")
        directory = args.frames / f"java-{protocol}" / phase
        require(directory.is_dir() and len(list(directory.glob("*.bin"))) == count, f"Wrong frame count: {phase}")
    command = ["java", "-XX:ActiveProcessorCount=3", "-Xmx980m", "-Djava.awt.headless=true",
               "-cp", classpath(args), HERE / "InventoryReplay.java", args.version]
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run([*command, args.frames.resolve()], cwd=tmp, check=True)
        if not args.negative:
            return
        for source, target, reason in (
            ("installed/merged", "installed/creative0", "Wrong tooltip"),
            ("removed/fresh", "restored/fresh", "Wrong tooltip"),
            ("installed/merged", "installed/holding", "Unexpected slot"),
        ):
            with tempfile.TemporaryDirectory(dir=tmp) as copy:
                root = Path(copy) / f"java-{protocol}"
                shutil.copytree(args.frames / root.name, root)
                shutil.copyfile(root / (source + ".bin"), root / (target + ".bin"))
                result = subprocess.run([*command, copy], cwd=tmp, capture_output=True, text=True)
                message = f"IllegalStateException: {reason}"
                require(result.returncode != 0 and message in result.stdout + result.stderr,
                        f"Expected {reason} rejection at {target}")
                print(f"Rejected stale frame at {target}")


if __name__ == "__main__":
    main()
