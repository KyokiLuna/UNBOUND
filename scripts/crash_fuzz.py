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
import argparse, json, os, random, re, shutil, signal, subprocess, sys, tempfile, threading, time
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CP = os.pathsep.join([os.path.join(ROOT, "build/classes/java/main"), os.path.join(ROOT, "build/classes/java/test")])
JAVA = os.path.join(os.environ["JAVA_HOME"], "bin", "java") if os.environ.get("JAVA_HOME") else "java"
FLAGS = ["-Xshare:auto", "-XX:TieredStopAtLevel=1", "-Xmx256m", "-XX:+UseSerialGC"]
WORKER = "dev.kyoki.unbound.pager.crash.CrashWorker"
VERIFY = "dev.kyoki.unbound.pager.crash.CrashVerify"
OPS = 80

def observe_worker(proc, rnd, compact, directory, info):
    """Accept only acknowledged operations and observed deaths before DONE."""
    stop = rnd.randint(1, OPS * 2 + 12) if rnd.random() < 0.92 else None
    last_ack, inflight, path, floor = -1, -1, None, -1
    requested = done = False
    lines = 0
    expired = threading.Event()

    def interrupt():
        expired.set()
        proc.kill()

    deadline = threading.Timer(120, interrupt)
    deadline.daemon = True
    deadline.start()
    try:
        for raw in proc.stdout:
            line = raw.rstrip("\r\n")
            if done:
                raise ValueError("worker output after DONE")
            if compact and "identity" not in info:
                if line != "IDENTITY compact_numeric":
                    raise ValueError("missing compact writer identity")
                info["identity"] = "compact_numeric"
                continue
            if line == "DONE":
                if inflight != -1 or last_ack != OPS - 1:
                    raise ValueError("premature DONE")
                done = True
                continue
            lines += 1
            if line.startswith("B "):
                _, index, body = line.split(" ", 2)
                filename, floor_text = body.rsplit(" ", 1)
                if inflight != -1 or int(index) != last_ack + 1 or int(index) >= OPS:
                    raise ValueError("out-of-sequence write")
                inflight, floor = int(index), int(floor_text)
                if floor == -1 and filename == "-":
                    path = None
                else:
                    path = Path(filename)
                    if floor < 0 or path.suffix != ".ubr" or not path.resolve().is_relative_to(directory):
                        raise ValueError("invalid region tail target")
            elif inflight >= 0 and line == f"A {inflight}":
                last_ack, inflight, path, floor = inflight, -1, None, -1
            else:
                raise ValueError("unexpected worker transcript")
            if lines == stop:
                end = time.perf_counter() + rnd.random() * 0.004
                while time.perf_counter() < end:
                    pass
                proc.kill()
                requested = True
                break
            if inflight == -1:
                proc.stdin.write("go\n")
                proc.stdin.flush()
    except (ValueError, OSError, RuntimeError) as error:
        info["error"] = str(error)
        proc.kill()
    finally:
        try:
            proc.stdin.close()
        except OSError:
            pass
        proc.stdout.close()
        rc = proc.wait()
        deadline.cancel()
        deadline.join()
        err = proc.stderr.read()
        proc.stderr.close()
    info.update(worker_rc=rc, last_ack=last_ack, inflight=inflight)
    if expired.is_set():
        info["error"] = "worker timeout"
    elif "error" not in info:
        if requested and rc == -signal.SIGKILL:
            info["killed"] = True
        elif requested or rc != 0 or not done:
            info["error"] = f"unconfirmed worker exit rc={rc} done={done} requested={requested}: {err[-500:]}"
    return path, floor


def run_case(i, base_seed, workdir, compact=False):
    seed = base_seed + i
    rnd = random.Random(seed)
    d = os.path.join(workdir, f"case-{i}")
    os.mkdir(d)
    info = {"case": i, "seed": seed, "killed": False, "damaged": "none"}
    flags = [*FLAGS, "-Dunbound.crash.compact=" + str(compact).lower()]
    proc = subprocess.Popen([JAVA, *flags, "-cp", CP, WORKER, d, str(seed), str(OPS)], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, bufsize=1)
    inflight_path, floor = observe_worker(proc, rnd, compact, Path(d).resolve(), info)
    if "error" in info:
        info["kept"] = d
        return info
    last_ack, inflight = info["last_ack"], info["inflight"]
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
    reply = v.stdout.strip()
    info["verify"] = (reply or v.stderr.strip())[:300]
    identity = "compact_numeric" if compact else "legacy"
    receipt = re.fullmatch(r"OK newer=([01]) regions=[1-9][0-9]* identity=" + identity, reply)
    info["ok"] = (v.returncode == 0 and receipt is not None
                  and (inflight >= 0 or receipt[1] == "0"))
    if info["ok"]:
        shutil.rmtree(d, ignore_errors=True)
    else:
        info["kept"] = d
    return info


def coverage_errors(summary):
    """A short diagnostic can be clean. Both full schedules need real fault coverage."""
    if summary["cases"] < 1000:
        return []
    required = {
        "Linux process signals": summary["platform"] == "linux",
        "SIGKILL during an operation": summary["killed_mid_operation"] > 0,
        "SIGKILL after an acknowledgement": summary["killed"] > summary["killed_mid_operation"],
        "damaged tail": summary["tail_damaged"] > 0,
    }
    return [name for name, present in required.items() if not present]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cases", type=int, default=1000)
    ap.add_argument("--seed", type=int, default=20261028)
    ap.add_argument("--jobs", type=int, default=1)
    ap.add_argument("--no-build", action="store_true")
    ap.add_argument("--compact", action="store_true", help="separate compact owner and signed slab recovery run")
    a = ap.parse_args()
    if a.cases < 1 or a.jobs < 1:
        ap.error("cases and jobs must be positive")
    if not a.no_build:
        r = subprocess.run(["./gradlew", "-q", "testClasses"], cwd=ROOT, capture_output=True, text=True)
        if r.returncode != 0:
            print(r.stdout[-2000:], r.stderr[-2000:]); print("FAIL: could not build classes"); return 1
    workdir = tempfile.mkdtemp(prefix="unbound-crashfuzz-", dir=os.path.join(ROOT, "build")) if os.path.isdir(os.path.join(ROOT, "build")) else tempfile.mkdtemp(prefix="unbound-crashfuzz-")
    t0 = time.time()
    print(f"Recovery evidence {workdir}", flush=True)
    results = []
    with open(os.path.join(workdir, "cases.jsonl"), "x", buffering=1) as evidence, ThreadPoolExecutor(a.jobs) as ex:
        for record in ex.map(lambda i: run_case(i, a.seed, workdir, a.compact), range(a.cases)):
            results.append(record)
            print(json.dumps(record), file=evidence)
    bad = [r for r in results if not r.get("ok")]
    killed = sum(r["killed"] for r in results)
    inflight = sum(1 for r in results if r["killed"] and r["inflight"] >= 0)
    damaged = sum(1 for r in results if r["damaged"] != "none")
    newer = sum(1 for r in results if r.get("ok") and r["verify"].startswith("OK newer=1 "))
    summary = {"cases": a.cases, "failures": len(bad), "killed": killed, "killed_mid_operation": inflight, "tail_damaged": damaged,
               "recovered_to_new_value": newer, "seconds": round(time.time() - t0, 1), "platform": sys.platform}
    os.makedirs(os.path.join(ROOT, "gates/results"), exist_ok=True)
    result_name = "crash_fuzz_compact.json" if a.compact else "crash_fuzz.json"
    summary["seed"] = a.seed
    summary["coverage_errors"] = coverage_errors(summary)
    summary["receipts"] = os.path.relpath(os.path.join(workdir, "cases.jsonl"), ROOT)
    if a.compact:
        summary["identity"] = "compact_numeric"
    with open(os.path.join(ROOT, "gates/results", result_name), "w") as f:
        json.dump({"summary": summary, "failures": bad[:20]}, f, indent=1)
    for r in bad[:5]:
        print("FAILED CASE", json.dumps(r))
    # Keep the per-case transcript even after a complete run. Successful
    # case stores have already been removed by their verifier.
    passed = not bad and not summary["coverage_errors"]
    print(("PASS" if passed else "FAIL") + f": {json.dumps(summary)}")
    return 0 if passed else 1

if __name__ == "__main__":
    sys.exit(main())
