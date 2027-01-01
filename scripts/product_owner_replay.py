#!/usr/bin/env python3
"""Test finite product aliases on disposable normal, colliding and legacy stores under D55."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def manifest(root):
    return {str(p.relative_to(root)): digest(p) for p in root.rglob("*") if p.is_file()}


def replay(jar, parent):
    fixture = Path(__file__).resolve().parent / "fixtures/ProductOwnerReplay.java"
    inputs = {"source": fixture, "runner": Path(__file__), "jar": jar}
    before = {key: digest(p) for key, p in inputs.items()}
    parent.mkdir(parents=True, exist_ok=True)
    work = Path(tempfile.mkdtemp(dir=parent, prefix="products-")).resolve()
    print(f"Evidence {work}", flush=True)
    classes = work / "classes"
    classes.mkdir()
    root = work / "store"
    with (work / "compile.log").open("w") as log:
        subprocess.run(["javac", "-J-Xmx192m", "--release", "17", "-proc:none", "-cp", str(jar),
                        "-d", str(classes), str(fixture)], stdout=log, stderr=subprocess.STDOUT, check=True)

    def stage(name, action, negative=False):
        log = work / f"{name}.log"
        cmd = ["java", "-XX:ActiveProcessorCount=2", "-Xmx192m", "-cp", os.pathsep.join((str(classes), str(jar))),
               "dev.kyoki.unbound.pager.ProductOwnerReplay", action, str(root), str(jar)]
        with log.open("w") as output:
            result = subprocess.run(cmd, stdout=output, stderr=subprocess.STDOUT)
        lines = log.read_text().splitlines()
        if negative:
            if not result.returncode or not any("AssertionError: Unexpected payload 15" in s for s in lines):
                raise RuntimeError(f"Stale edit escaped or failed for an unrelated reason in {log}")
        elif result.returncode or lines.count(f"{action} matched 40 compact and 2 legacy records") != 1:
            raise RuntimeError(f"Incomplete replay in {log}")
        files = manifest(root)
        (work / f"{name}.json").write_text(json.dumps(files, sort_keys=True, indent=2) + "\n")
        return files

    written = stage("write", "write")
    for directory, owners, bodies in [("normal", 20, 20), ("collision", 20, 20), ("legacy", 0, 2)]:
        for suffix, count in [(".owner", owners), (".ubr", bodies)]:
            if sum(p.startswith(directory + "/") and p.endswith(suffix) for p in written) != count:
                raise RuntimeError(f"Unexpected {suffix} count under {directory}")
    if stage("stale", "verify", negative=True) != written:
        raise RuntimeError("Stale verifier changed files")
    edited = stage("edit", "edit")
    if written.keys() != edited.keys():
        raise RuntimeError("New or lost files after edit")
    changed = [p for p in written if written[p] != edited[p]]
    if len(changed) != 8:
        raise RuntimeError(f"Edits escaped their eight regions {changed}")
    for directory in ("normal", "collision"):
        if sum(p.startswith(directory + "/") and p.endswith(".ubr") for p in changed) != 4:
            raise RuntimeError(f"Unexpected changed records {changed}")
    for attempt in (1, 2):
        if stage(f"verify-{attempt}", "verify") != edited:
            raise RuntimeError("Read-only restart changed the store")
    if before != {key: digest(p) for key, p in inputs.items()}:
        raise RuntimeError("Inputs changed during replay")
    receipt = {**before, "edited_logs": len(changed), "compact": 40, "legacy": 2,
               "stale_rejected": True, "reopens_after_edit": 2}
    (work / "verified.json").write_text(json.dumps(receipt, indent=2) + "\n")
    print(json.dumps(receipt))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("evidence", type=Path)
    args = parser.parse_args()
    replay(args.jar.resolve(strict=True), args.evidence)
