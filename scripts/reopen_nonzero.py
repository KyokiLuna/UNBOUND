#!/usr/bin/env python3
"""P3.4: write lifetime moves the world to a nonzero frame and saves; a new JVM on the same world must find everything where it was."""
import os, shutil, subprocess, sys
import xml.etree.ElementTree as ET
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RUN = os.path.join(ROOT, "build", "gametest")

def gradle(phase):
    return subprocess.run(["./gradlew", "runGametest", "--no-daemon", "--console=plain", *os.environ.get("UNBOUND_GRADLE_ARGS", "").split(), f"-PunboundPhase={phase}", "-PunboundOnly=reopenNonzero"], cwd=ROOT).returncode

def passed():
    try:
        tree = ET.parse(os.path.join(RUN, "junit.xml"))
    except (OSError, ET.ParseError):
        return False
    for c in tree.iter("testcase"):
        if c.get("name").lower().endswith("reopennonzero"):
            return all(c.find(tag) is None for tag in ("failure", "error", "skipped"))
    return False

def main():
    shutil.rmtree(os.path.join(RUN, "world"), ignore_errors=True)
    for phase in ("write", "verify"):
        try: os.remove(os.path.join(RUN, "junit.xml"))
        except FileNotFoundError: pass
        rc = gradle(phase)
        if rc != 0 or not passed():
            print(f"FAIL: reopenNonzero {phase} lifetime"); return 1
    print("PASS: reopenNonzero (write then verify)"); return 0

if __name__ == "__main__":
    sys.exit(main())
