#!/usr/bin/env python3
"""Run two server lifetimes and archive only tests that actually ran.

The shared build/gametest XML is scratch output: restart/kill drivers replace it.
Checks consume the invocation directory in UNBOUND_GAMETEST_REPORTS instead.
"""
import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RUN = os.path.join(ROOT, "build", "gametest")


def gradle(phase, only, *, runtime=None, report=None):
    cmd = ["./gradlew", "runGametest", "--no-daemon", "--console=plain",
           *os.environ.get("UNBOUND_GRADLE_ARGS", "").split(), f"-PunboundPhase={phase}",
           f"-PunboundOnly={only or ''}"]
    if runtime is not None:
        cmd.extend([f"-PunboundPerfRunDir={runtime.relative_to(ROOT)}", f"-PunboundPerfReport={report}"])
    print("$", " ".join(cmd), flush=True)
    skipped = set()
    with subprocess.Popen(cmd, cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True) as proc:
        for line in proc.stdout:
            print(line, end="", flush=True)
            match = re.search(r"UNBOUND_GAME_TEST_SKIPPED:([A-Za-z0-9_]+)", line)
            if match:
                skipped.add(match.group(1))
        return proc.wait(), skipped


def archive_report(source, destination, skipped, *, required=()):
    """Keep an immutable report without the harness's filtered-out complete() entries."""
    destination = Path(destination)
    destination.unlink(missing_ok=True)
    try:
        tree = ET.parse(source)
    except (OSError, ET.ParseError) as exc:
        print(f"FAIL: missing or invalid GameTest report: {exc}")
        return False
    skipped = {name.lower() for name in skipped}
    for parent in tree.iter():
        for case in list(parent):
            if case.tag == 'testcase' and case.get('name', '').lower().split('.')[-1] in skipped:
                parent.remove(case)
    cases = list(tree.iter('testcase'))
    if not cases:
        print("FAIL: GameTest report contains no executed tests")
        return False
    destination.parent.mkdir(parents=True, exist_ok=True)
    tree.write(destination, encoding='utf-8', xml_declaration=True)
    executed = {case.get('name', '').lower().split('.')[-1] for case in cases}
    missing = [name for name in required if name.lower() not in executed]
    if missing:
        print(f"FAIL: required tests absent in {destination}: {missing}")
        return False
    return all(not any(case.find(tag) is not None for tag in ('failure', 'error', 'skipped')) for case in cases)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--only', help='Comma-separated method names; excluded tests cannot supply gate evidence')
    args = parser.parse_args(argv)
    reports = os.environ.get('UNBOUND_GAMETEST_REPORTS')
    if reports is None:
        parent = Path(ROOT) / 'build' / 'gates'
        parent.mkdir(parents=True, exist_ok=True)
        reports = tempfile.mkdtemp(prefix='gametest-', dir=parent)
    reports = Path(reports)
    reports.mkdir(parents=True, exist_ok=True)
    if list(reports.glob('*.xml')):
        print(f"FAIL: refusing to reuse a GameTest archive: {reports}")
        return 1
    print(f"GameTest archive: {reports}", flush=True)
    world = Path(RUN) / 'world'
    try:
        if world.exists():
            shutil.rmtree(world)
        if world.exists():
            raise OSError(f'previous GameTest world still exists: {world}')
    except OSError as exc:
        print(f'FAIL: cannot prepare a fresh GameTest world: {exc}; evidence: {reports}', flush=True)
        return 1
    report = Path(RUN) / 'junit.xml'
    selected = set((args.only or '').split(','))
    restart_cases = selected & {'logicalCompactCoordinateFull', 'logicalCompactTallPresetFull'}
    for phase, filename in (('write', 'GAMETEST_JUNIT_WRITE.xml'), ('verify', 'GAMETEST_JUNIT.xml')):
        report.unlink(missing_ok=True)  # A missing report must never reuse an earlier lifetime's XML.
        rc, skipped = gradle(phase, args.only)
        valid = archive_report(report, reports / filename, skipped, required=restart_cases)
        if phase == 'write' and report.exists():
            shutil.copy(report, Path(RUN) / 'junit-write.xml')
        if rc != 0 or not valid:
            print(f"FAIL: {phase}-phase run failed")
            return 1
    print("PASS: both server lifetimes green; archived executed tests only")
    return 0

if __name__ == "__main__":
    sys.exit(main())
