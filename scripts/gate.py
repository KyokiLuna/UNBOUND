#!/usr/bin/env python3
"""Gate runner.

    python3 scripts/gate.py 0              run all meta + phase-0 checks, write gates/results/phase0.json
    python3 scripts/gate.py 1 --only P1.5  run one check (no result file written)
    python3 scripts/gate.py 5 --prerelease  run the Phase 5 prerelease checks with P5.8 deferred
    python3 scripts/gate.py --list         print all definitions
    python3 scripts/gate.py --self-test    prove the runner itself behaves (check P0.6)

Exit code 0 only when every non-human check passes (machine-complete). Human gates (`*.H`) are reported
separately as ACCEPTED / PENDING and are enforced by M7 for the next phase.
Check exit codes: 0 PASS, 1 FAIL, 3 TODO.
"""
import datetime
import json
import os
import re
import shlex
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "scripts"))
import gate_defs  # noqa: E402

PASS, FAIL, TODO = "PASS", "FAIL", "TODO"


def run_check(cid, cmd, logdir, env=None):
    """Run one check command; return (status, logpath)."""
    if cmd is None:
        return TODO, None
    parts = shlex.split(cmd)
    # `python3 scripts/foo.py ...` with a missing script is simply not implemented yet.
    if parts and parts[0].startswith("python") and len(parts) > 1 and parts[1].endswith(".py"):
        if not os.path.exists(os.path.join(ROOT, parts[1])):
            return TODO, None
    os.makedirs(logdir, exist_ok=True)
    log = os.path.join(logdir, cid.replace(".", "_") + ".log")
    with open(log, "w") as fh:
        try:
            rc = subprocess.run(cmd, shell=True, cwd=ROOT, stdout=fh, stderr=subprocess.STDOUT, env=env).returncode
        except OSError as exc:  # runner must never crash on a bad check
            fh.write(f"runner error: {exc}\n")
            rc = 1
    status = PASS if rc == 0 else TODO if rc == 3 else FAIL
    return status, os.path.relpath(log, ROOT)


def git_state():
    try:
        r = subprocess.run(["git", "rev-parse", "--verify", "-q", "HEAD"], cwd=ROOT, capture_output=True, text=True)
        sha = r.stdout.strip() if r.returncode == 0 else ""
        dirty = bool(subprocess.run(["git", "status", "--porcelain"], cwd=ROOT, capture_output=True, text=True).stdout.strip())
        return (sha or "uncommitted"), dirty
    except OSError:
        return "unknown", True


def human_status(phase):
    path = os.path.join(ROOT, "acceptance", f"phase{phase}.md")
    if phase not in gate_defs.HUMAN_PHASES:
        return "n/a"
    try:
        return "ACCEPTED" if re.search(r"^STATUS: ACCEPTED\s*$", open(path).read(), re.M) else "PENDING"
    except OSError:
        return "PENDING"


def evaluate(checks, logdir, skip_build=False, extra_pre=None, stop_on_failure=False):
    """checks: list of (id, desc, cmd). Returns list of dicts."""
    results = []
    pre_done = {}
    run_env = os.environ.copy()
    # One prerequisite runs only the methods required by this invocation, including --only.
    names = []
    for _, _, command in checks:
        parts = shlex.split(command or "")
        if "gametest-passed" in parts:
            for name in parts[parts.index("gametest-passed") + 1:]:
                if name in ("&&", "||", ";"):
                    break
                if name not in names:
                    names.append(name)
    for cid, desc, cmd in checks:
        if cid == "M1" and skip_build:
            status, log = (PASS, None) if os.path.isdir(os.path.join(ROOT, "build")) else (FAIL, None)
        else:
            if cmd and "gametest-" in cmd and "gametest" not in pre_done and extra_pre is not None:
                os.makedirs(logdir, exist_ok=True)
                # Reopen and kill drivers replace the shared XML. Check only this run's archived reports.
                run_env["UNBOUND_GAMETEST_REPORTS"] = tempfile.mkdtemp(prefix="gametest-", dir=logdir)
                selected = ",".join(names) if names else "serverBootsAndRunsTests"
                prerequisite = f"{gate_defs.GAMETEST} --only {shlex.quote(selected)}"
                pre_done["gametest"] = run_check("GAMETEST_RUN", prerequisite, logdir, env=run_env)
                run_env["UNBOUND_GAMETEST_RUN_STATUS"] = pre_done["gametest"][0]
            status, log = run_check(cid, cmd, logdir, env=run_env)
        results.append({"id": cid, "desc": desc, "status": status, "log": log})
        print(f"{status:4}  {cid:5} {desc}" + (f"   [{log}]" if log and status != PASS else ""), flush=True)
        if stop_on_failure and status != PASS:
            break
    return results


def verdict(results):
    machine = [r for r in results if not r["id"].endswith(".H")]
    counts = {s: sum(1 for r in machine if r["status"] == s) for s in (PASS, FAIL, TODO)}
    return all(r["status"] == PASS for r in machine), counts


def self_test():
    ok = True
    fake = [("X.1", "passes", "true"), ("X.2", "fails", "false"), ("X.3", "todo", None),
            ("X.4", "todo by exit 3", "exit 3"), ("X.5", "missing script", "python3 scripts/does_not_exist.py")]
    res = evaluate(fake, os.path.join(ROOT, "build", "gates", "selftest"), skip_build=True)
    got = [r["status"] for r in res]
    want = [PASS, FAIL, TODO, TODO, TODO]
    if got != want:
        print(f"SELF-TEST FAIL: statuses {got} != {want}")
        ok = False
    good, _ = verdict(res)
    if good:
        print("SELF-TEST FAIL: failing/TODO checks produced a passing verdict")
        ok = False
    all_pass, _ = verdict([{"id": "X.1", "status": PASS}])
    if not all_pass:
        print("SELF-TEST FAIL: all-pass verdict was not pass")
        ok = False
    # every defined check must be well-formed
    for phase, checks in gate_defs.PHASES.items():
        for cid, desc, cmd in checks:
            if not cid.startswith(f"P{phase}."):
                print(f"SELF-TEST FAIL: {cid} not in phase {phase}")
                ok = False
    print("SELF-TEST", "PASS" if ok else "FAIL")
    return 0 if ok else 1


def main(argv):
    if "--self-test" in argv:
        return self_test()
    if "--list" in argv:
        for cid, desc, cmd in gate_defs.meta_for(0):
            print(f"{cid:5} {desc}")
        for phase, checks in gate_defs.PHASES.items():
            print(f"-- phase {phase}" + ("  (human gate)" if phase in gate_defs.HUMAN_PHASES else ""))
            for cid, desc, cmd in checks:
                print(f"{cid:5} {desc}")
        return 0
    nums = [a for a in argv if a.isdigit()]
    if not nums:
        print(__doc__)
        return 2
    phase = int(nums[0])
    if phase not in gate_defs.PHASES:
        print(f"unknown phase {phase}")
        return 2
    only = argv[argv.index("--only") + 1] if "--only" in argv else None
    skip_build = "--skip-build" in argv
    prerelease = "--prerelease" in argv
    if prerelease and (phase != 5 or only or skip_build):
        print("the prerelease gate requires phase 5 with its complete build and gameplay checks")
        return 2
    checks = gate_defs.meta_for(phase) + gate_defs.PHASES[phase]
    if prerelease:
        checks = [c for c in checks if c[0] != "P5.8"]
    elif only:
        checks = [c for c in checks if c[0] == only]
        if not checks:
            print(f"no such check {only} in phase {phase}")
            return 2
    parent = os.path.join(ROOT, "build", "gates", f"phase{phase}")
    os.makedirs(parent, exist_ok=True)
    logdir = tempfile.mkdtemp(prefix="run-", dir=parent)
    label = f"{phase} PRERELEASE" if prerelease else str(phase)
    print(f"== gate {label} ==", flush=True)
    results = evaluate(checks, logdir, skip_build=skip_build, extra_pre=True, stop_on_failure=prerelease)
    good, counts = verdict(results)
    human = human_status(phase)
    if prerelease:
        good = good and human == "ACCEPTED"
    deferred = " | deferred: P5.8 (D39)" if prerelease else ""
    print(f"GATE {label}: {'PASS' if good else 'FAIL'} "
          f"({counts[PASS]} pass, {counts[FAIL]} fail, {counts[TODO]} todo) | human gate: {human}{deferred}")
    if not only:
        sha, dirty = git_state()
        verdict_field = "prerelease_complete" if prerelease else "machine_complete"
        out = {"phase": phase, verdict_field: good, "counts": counts, "human": human,
               "git_sha": sha, "dirty": dirty,
               "time_utc": datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
               "checks": results}
        if prerelease:
            out["deferred"] = ["P5.8"]
            report = os.path.join(logdir, "prerelease.json")
        else:
            os.makedirs(os.path.join(ROOT, "gates", "results"), exist_ok=True)
            report = os.path.join(ROOT, "gates", "results", f"phase{phase}.json")
        with open(report, "w") as fh:
            json.dump(out, fh, indent=1)
            fh.write("\n")
    return 0 if good else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
