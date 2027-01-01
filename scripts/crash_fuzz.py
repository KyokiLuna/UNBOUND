#!/usr/bin/env python3
"""P2.3 crash fuzz: real process kills against the pager, with torn-tail damage, model-checked recovery.

For each case a worker JVM applies a seeded op sequence (activate -> deactivate, write-through + fsync) to a
fresh store. The parent SIGKILLs it at a random point (a real process death, not a simulated exception).
When the op in flight would only have appended to a region file, the parent additionally damages that file
beyond its last committed byte: truncation at a random offset, bit flips and garbage in the uncommitted
tail (what a power cut or torn sector can leave). A verifier JVM then reopens the store and requires, for
every key: the complete old value, or (for the key being written) the complete new value; no corrupt
region; recovery completes; the store accepts new writes.

Limits (stated, not hidden): SIGKILL preserves the kernel page cache, so it cannot reproduce data that was
never flushed to disk after a power loss; the synthetic tail damage stands in for that. Appended-and-fsynced
records are never damaged because fsync is the durability contract.
"""
import argparse, json, os, random, shutil, subprocess, sys, tempfile, time
from concurrent.futures import ThreadPoolExecutor

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CP = os.pathsep.join([os.path.join(ROOT, "build/classes/java/main"), os.path.join(ROOT, "build/classes/java/test")])
JAVA = os.path.join(os.environ["JAVA_HOME"], "bin", "java") if os.environ.get("JAVA_HOME") else "java"
FLAGS = ["-Xshare:auto", "-XX:TieredStopAtLevel=1", "-Xmx256m", "-XX:+UseSerialGC"]
WORKER = "dev.kyoki.unbound.pager.crash.CrashWorker"
VERIFY = "dev.kyoki.unbound.pager.crash.CrashVerify"
OPS = 80

def run_case(i, base_seed, workdir, compact=False):
    seed = base_seed + i
    rnd = random.Random(seed)
    d = os.path.join(workdir, f"case-{i}")
    shutil.rmtree(d, ignore_errors=True)
    os.makedirs(d)
    info = {"case": i, "seed": seed, "killed": False, "damaged": "none"}
    flags = [*FLAGS, "-Dunbound.crash.compact=" + str(compact).lower()]
    proc = subprocess.Popen([JAVA, *flags, "-cp", CP, WORKER, d, str(seed), str(OPS)], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, bufsize=1)
    kill_after = rnd.randint(1, OPS * 2 + 12) if rnd.random() < 0.92 else None   # None = let it finish
    lines = 0
    last_ack, inflight, inflight_path, floor = -1, -1, None, -1
    done = False
    t0 = time.time()
    for line in proc.stdout:
        parts = line.split()
        if not parts:
            continue
        if parts[0] == "IDENTITY":
            info["identity"] = parts[1]
            continue
        lines += 1
        if parts[0] == "B":
            inflight, inflight_path, floor = int(parts[1]), parts[2], int(parts[3])
        elif parts[0] == "A":
            last_ack, inflight = int(parts[1]), -1
            if not (kill_after is not None and lines >= kill_after):
                proc.stdin.write("go\n"); proc.stdin.flush()   # lock-step: the worker never runs ahead of what we have seen
        elif parts[0] == "DONE":
            done = True
        if kill_after is not None and lines >= kill_after:
            spin = rnd.random() * 0.004
            end = time.perf_counter() + spin
            while time.perf_counter() < end:
                pass
            proc.kill()                                           # SIGKILL
            info["killed"] = True
            break
        if time.time() - t0 > 120:
            proc.kill(); info["error"] = "worker timeout"; break
    try: proc.stdin.close()
    except OSError: pass
    proc.stdout.close()
    rc = proc.wait()
    err = proc.stderr.read(); proc.stderr.close()
    if not info["killed"] and rc != 0 and not done:
        info["error"] = f"worker failed rc={rc}: {err[-500:]}"
        return info
    if done:
        inflight = -1
    # The op may have finished writing before its ACK line was read; that is a legal "new" outcome.
    if inflight >= 0 and inflight_path and floor >= 0 and os.path.exists(inflight_path):
        size = os.path.getsize(inflight_path)
        if size >= floor:
            new_len = rnd.randint(floor, size)
            mode = []
            with open(inflight_path, "r+b") as f:
                if new_len < size:
                    f.truncate(new_len); mode.append("truncate")
                if new_len > floor and rnd.random() < 0.25:
                    pos = rnd.randint(floor, new_len - 1)
                    f.seek(pos); b = f.read(1)[0]; f.seek(pos); f.write(bytes([b ^ (1 << rnd.randint(0, 7))])); mode.append("bitflip")
                if rnd.random() < 0.4:
                    f.seek(0, 2); f.write(bytes(rnd.getrandbits(8) for _ in range(rnd.randint(1, 200)))); mode.append("garbage")
            info["damaged"] = "+".join(mode) or "none"
    v = subprocess.run([JAVA, *flags, "-cp", CP, VERIFY, d, str(seed), str(last_ack), str(inflight)], capture_output=True, text=True, timeout=300)
    info["verify"] = v.stdout.strip().splitlines()[0] if v.stdout.strip() else v.stderr.strip()[:300]
    info["ok"] = v.returncode == 0 and info["verify"].startswith("OK")
    if compact:
        info["ok"] = (info["ok"] and info.get("identity") == "compact_numeric"
                      and info["verify"].endswith(" identity=compact_numeric"))
    info["inflight"] = inflight
    if info["ok"]:
        shutil.rmtree(d, ignore_errors=True)
    else:
        info["kept"] = d
    return info

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cases", type=int, default=1000)
    ap.add_argument("--seed", type=int, default=20261028)
    ap.add_argument("--jobs", type=int, default=max(2, min(6, (os.cpu_count() or 2))))
    ap.add_argument("--no-build", action="store_true")
    ap.add_argument("--compact", action="store_true", help="separate compact owner and signed slab recovery run")
    a = ap.parse_args()
    if not a.no_build:
        r = subprocess.run(["./gradlew", "-q", "testClasses"], cwd=ROOT, capture_output=True, text=True)
        if r.returncode != 0:
            print(r.stdout[-2000:], r.stderr[-2000:]); print("FAIL: could not build classes"); return 1
    workdir = tempfile.mkdtemp(prefix="unbound-crashfuzz-", dir=os.path.join(ROOT, "build")) if os.path.isdir(os.path.join(ROOT, "build")) else tempfile.mkdtemp(prefix="unbound-crashfuzz-")
    t0 = time.time()
    with ThreadPoolExecutor(a.jobs) as ex:
        results = list(ex.map(lambda i: run_case(i, a.seed, workdir, a.compact), range(a.cases)))
    bad = [r for r in results if not r.get("ok")]
    killed = sum(r["killed"] for r in results)
    inflight = sum(1 for r in results if r.get("inflight", -1) >= 0)
    damaged = sum(1 for r in results if r["damaged"] != "none")
    newer = sum(1 for r in results if "newer=" in r.get("verify", "") and "newer=0" not in r.get("verify", ""))
    summary = {"cases": a.cases, "failures": len(bad), "killed": killed, "killed_mid_operation": inflight, "tail_damaged": damaged,
               "recovered_to_new_value": newer, "seconds": round(time.time() - t0, 1), "platform": sys.platform}
    os.makedirs(os.path.join(ROOT, "gates/results"), exist_ok=True)
    result_name = "crash_fuzz_compact.json" if a.compact else "crash_fuzz.json"
    if a.compact:
        summary["identity"] = "compact_numeric"
    with open(os.path.join(ROOT, "gates/results", result_name), "w") as f:
        json.dump({"summary": summary, "failures": bad[:20]}, f, indent=1)
    for r in bad[:5]:
        print("FAILED CASE", json.dumps(r))
    if not bad:
        shutil.rmtree(workdir, ignore_errors=True)
    print(("PASS" if not bad else "FAIL") + f": {json.dumps(summary)}")
    return 1 if bad else 0

if __name__ == "__main__":
    sys.exit(main())
