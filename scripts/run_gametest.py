#!/usr/bin/env python3
"""Runs the GameTest suite for the gate: two server lifetimes against the same world.

  1. fresh world, -PunboundPhase=write   (restartKeepsEdits makes and saves its edits)
  2. same world, -PunboundPhase=verify   (a new JVM must find them)

build/gametest/junit.xml ends up being the verify run's report (that is what checks.py reads); the write run's
report is kept as junit-write.xml and must also be green. Exit 0 only if both runs succeed.
"""
import os, shutil, subprocess, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RUN = os.path.join(ROOT, "build", "gametest")

def gradle(phase):
    cmd = ["./gradlew", "runGametest", "--no-daemon", "--console=plain", *os.environ.get("UNBOUND_GRADLE_ARGS", "").split(), f"-PunboundPhase={phase}"]
    print("$", " ".join(cmd), flush=True)
    return subprocess.run(cmd, cwd=ROOT).returncode

def main():
    shutil.rmtree(os.path.join(RUN, "world"), ignore_errors=True)   # lifetime 1 starts from a fresh world
    for f in ("junit.xml", "junit-write.xml"):
        try: os.remove(os.path.join(RUN, f))
        except FileNotFoundError: pass
    rc = gradle("write")
    report = os.path.join(RUN, "junit.xml")
    if os.path.exists(report):
        shutil.copy(report, os.path.join(RUN, "junit-write.xml"))
    if rc != 0:
        print("FAIL: write-phase run failed"); return 1
    rc = gradle("verify")                                             # lifetime 2: same world, new JVM
    if rc != 0:
        print("FAIL: verify-phase run failed"); return 1
    print("PASS: both server lifetimes green")
    return 0

if __name__ == "__main__":
    sys.exit(main())
