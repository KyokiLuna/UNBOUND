#!/usr/bin/env python3
"""P3.5: kill the JVM (Runtime.halt, no hooks) at every rebase boundary, then reopen the same world and check it.

For each boundary B in FaultInjector.BOUNDARIES:
  1. fresh world, -PunboundPhase=killWrite -PunboundHalt=B   -> the process must die with exit 137 (not a normal failure)
  2. same world, -PunboundPhase=killVerify -PunboundHalt=B   -> killRecover must pass: all-old or all-new, player home, snapshot identical
Exit 0 only if all boundaries pass.
"""
import os, re, shutil, subprocess, sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RUN = os.path.join(ROOT, "build", "gametest")

def boundaries():
    src = open(os.path.join(ROOT, "src/main/java/dev/kyoki/unbound/frame/FaultInjector.java")).read()
    body = re.search(r"BOUNDARIES\s*=\s*\{(.*?)\}", src, re.S).group(1)
    return re.findall(r'"([^"]+)"', body)

def gradle(phase, b, only):
    # the recovery lifetime must NOT carry the halt property, or its own follow-up rebase would be killed too (the boundary is read from the marker file)
    halt = [f"-PunboundHalt={b}"] if phase == "killWrite" else []
    cmd = ["./gradlew", "runGametest", "--no-daemon", "--console=plain", *os.environ.get("UNBOUND_GRADLE_ARGS", "").split(), f"-PunboundPhase={phase}", *halt, f"-PunboundOnly={only}"]
    return subprocess.run(cmd, cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)

def main():
    bad = []
    for b in boundaries():
        shutil.rmtree(os.path.join(RUN, "world"), ignore_errors=True)
        r = gradle("killWrite", b, "killRebase")
        if "finished with non-zero exit value 137" not in r.stdout:
            open(os.path.join(RUN, f"kill-{b}-write.log"), "w").write(r.stdout)
            bad.append(f"{b}: write lifetime was not killed at the boundary"); print(f"FAIL {b}: not killed"); continue
        try: os.remove(os.path.join(RUN, "junit.xml"))
        except FileNotFoundError: pass
        r = gradle("killVerify", b, "killRecover")
        ok = r.returncode == 0
        if ok:
            t = ET.parse(os.path.join(RUN, "junit.xml"))
            cases = [c for c in t.iter("testcase") if c.get("name").lower().endswith("killrecover")]
            ok = len(cases) == 1 and cases[0].find("failure") is None and cases[0].find("skipped") is None
            if not ok and cases and cases[0].find("failure") is not None:
                r.stdout += "\nJUNIT FAILURE: " + (cases[0].find("failure").get("message") or "")
        if not ok: open(os.path.join(RUN, f"kill-{b}-verify.log"), "w").write(r.stdout)
        print(("PASS " if ok else "FAIL ") + b, flush=True)
        if not ok: bad.append(f"{b}: recovery check failed")
    if bad:
        print("FAIL:\n  " + "\n  ".join(bad)); return 1
    print(f"PASS: killed and recovered at all {len(boundaries())} boundaries"); return 0

if __name__ == "__main__":
    sys.exit(main())
