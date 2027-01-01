#!/usr/bin/env python3
"""Cross-JAR Phase 5 storage replay in isolated JVMs with no game installation or user saves."""
import argparse
from collections import Counter
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

from density_copy import PUBLISHED_578, copy_world, digest

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "scripts/fixtures/PackagedStorageReplay.java"
MAIN = "dev.kyoki.unbound.pager.mc.PackagedStorageReplay"
WORLDS = ("overworld", "the_nether", "the_end")
EXPECTED = Counter(f"{name}/{store} matched 4 payloads"
                   for name in WORLDS for store in ("region", "entities", "poi"))


def manifest(root):
    return {str(p.relative_to(root)): digest(p) for p in root.rglob("*") if p.is_file()}


def replay(release, candidate, classpath_file):
    artifacts = {"writer": release, "reader": candidate, "fixture": SOURCE, "classpath": classpath_file,
                 "copier": ROOT / "scripts/density_copy.py", "driver": Path(__file__)}
    hashes = {key: digest(path) for key, path in artifacts.items()}
    if hashes["writer"] != PUBLISHED_578:
        raise ValueError("Expected the published phase5.7.8 JAR")
    classpath = classpath_file.read_text().strip()
    if not classpath or any(not Path(p).is_absolute() or not Path(p).is_file()
                            for p in classpath.split(os.pathsep)):
        raise ValueError("Expected absolute intermediary game and dependency JAR paths")
    parent = ROOT / "build/gates/phase5"
    parent.mkdir(parents=True, exist_ok=True)
    work = Path(tempfile.mkdtemp(dir=parent, prefix="packaged-storage-"))
    print(f"Replay evidence {work}", flush=True)
    classes = work / "classes"
    classes.mkdir()
    options = ["-XX:ActiveProcessorCount=1", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1",
               "-XX:ReservedCodeCacheSize=12m", "-Xmx48m", "-XX:MaxMetaspaceSize=40m"]
    with (work / "compile.log").open("w") as log:
        subprocess.run(["javac", "-proc:none", *["-J" + option for option in options],
                        "-d", str(classes), "-cp", os.pathsep.join((str(candidate), classpath)), str(SOURCE)],
                       cwd=work, stdout=log, stderr=subprocess.STDOUT, check=True)

    def run(tag, jar, action, path, *, negative=False, receipts=EXPECTED):
        cp = os.pathsep.join((str(classes), str(jar), classpath))
        log = work / (tag + ".log")
        with log.open("w") as output:
            result = subprocess.run(["java", *options, "-cp", cp, MAIN, action, str(path), str(jar)],
                                    cwd=work, stderr=subprocess.STDOUT, stdout=output)
        lines = log.read_text().splitlines()
        if negative:
            if result.returncode == 0 or not any("AssertionError: Lost or aliased payload the_end/region/"
                                                 in line for line in lines):
                raise RuntimeError(f"Missing-payload control did not fail as expected in {log}")
        elif result.returncode or Counter(line for line in lines if " matched " in line) != receipts:
            raise RuntimeError(f"Failed or incomplete storage replay in {log}")

    original, copied = work / "original", work / "copy"
    run("write", release, "write", original)
    before = manifest(original)
    (work / "source.json").write_text(json.dumps(before, sort_keys=True, indent=2) + "\n")
    keys = ["unbound:" + name for name in WORLDS]
    copy_world(original, copied, release, keys)
    expected = before.copy()
    del expected["session.lock"]
    for name in WORLDS:
        marker = copied / "dimensions/unbound" / name / "unbound-storage-owner"
        if marker.read_bytes() != f"unbound:{name}\ndensity_v1 packaged_v11\n".encode("ascii"):
            raise RuntimeError(f"Wrong provenance at {marker}")
        expected[str(marker.relative_to(copied))] = digest(marker)
    if manifest(copied) != expected:
        raise RuntimeError("Copy differs beyond the lock and ownership records")
    for pass_id in (1, 2):
        run(f"read-{pass_id}", candidate, "verify", copied)
        if manifest(copied) != expected:
            raise RuntimeError(f"Unintended rewrite on restart {pass_id}")
    control = work / "control"
    copy_world(original, control, release, keys)
    region = control / "dimensions/unbound/the_end/unbound-slabs-v4/region"
    region.rename(work / "withheld-region")
    run("missing-records", candidate, "verify", control, negative=True)
    if manifest(original) != before:
        raise RuntimeError("Original storage was modified during replay")
    # Verify the other direction on separate, disposable compact stores only.
    owner_receipts = Counter(["signed owners matched 48 payloads"])
    for tag, writer, reader in (("release", release, candidate), ("candidate", candidate, release)):
        owners = work / ("owners-" + tag)
        run(tag + "-write-owners", writer, "write-owners", owners, receipts=owner_receipts)
        files = manifest(owners)
        for suffix in (".owner", ".ubr"):
            if sum(name.endswith(suffix) for name in files) != 24:
                raise RuntimeError(f"Expected 24 signed {suffix} files in {owners}")
        run(tag + "-read-owners", reader, "verify-owners", owners, receipts=owner_receipts)
        if manifest(owners) != files:
            raise RuntimeError(f"Signed owner store changed on cross-version read in {owners}")
    if any(digest(path) != hashes[key] for key, path in artifacts.items()):
        raise RuntimeError("Replay inputs changed between JVMs")
    summary = {**hashes, "original_files_unchanged": len(before), "copy_files_unchanged": len(expected),
               "records_per_restart": 4 * sum(EXPECTED.values()), "restarts": 2,
               "signed_owner_records_per_direction": 48, "signed_owner_directions": 2,
               "missing_region_detected": True, "scope": "storage only"}
    (work / "verified.json").write_text(json.dumps(summary, indent=2) + "\n")
    print(json.dumps(summary))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("release", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("classpath_file", type=Path)
    args = parser.parse_args()
    paths = [str(path.resolve(strict=True)) for path in (args.release, args.candidate, args.classpath_file)]
    # Monitor the complete child process group, including the copy and every JVM.
    os.chdir(ROOT / "scripts")
    os.execl(sys.executable, sys.executable, "memory_reserve.py", "--peak-mib", "154", "--",
             sys.executable, "-c", "import sys; from pathlib import Path; "
             "from packaged_storage_replay import replay; replay(*map(Path, sys.argv[1:]))", *paths)
