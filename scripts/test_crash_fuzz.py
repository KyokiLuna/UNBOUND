"""Exercise the crash protocol with controlled worker transcripts and exit statuses."""
import io
from pathlib import Path
import random
import signal
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

import crash_fuzz as fuzz


def seed_for(line):
    for seed in range(10000):
        rnd = random.Random(seed)
        stop = rnd.randint(1, 14) if rnd.random() < .92 else None
        if stop == line:
            return seed
    raise AssertionError("Missing control seed")


class Worker:
    def __init__(self, output, rc):
        self.stdout = io.StringIO(output)
        self.stderr = io.StringIO("")
        self.stdin = io.StringIO()
        self.rc = rc
        self.kills = 0

    def kill(self):
        self.kills += 1

    def wait(self):
        return self.rc


class CrashFuzzTest(unittest.TestCase):
    full = "B 0 - -1\nA 0\nDONE\n"

    def replay(self, transcript, rc, stop=None, compact=False, result=None):
        self.worker = Worker(transcript, rc)
        self.verifications = []
        def verify(command, **kwargs):
            self.verifications.append(command)
            receipt = result or "OK newer=0 regions=1 identity=legacy"
            return subprocess.CompletedProcess(command, 0, receipt + "\n", "")
        with tempfile.TemporaryDirectory(prefix="fuzz with spaces ") as root, \
                patch.object(fuzz, "OPS", 1), patch.object(fuzz.subprocess, "Popen", return_value=self.worker), \
                patch.object(fuzz.subprocess, "run", side_effect=verify):
            return fuzz.run_case(0, seed_for(stop), root, compact)

    def test_done_never_counts_as_a_kill(self):
        record = self.replay(self.full, 0, 3)
        self.assertTrue(record["ok"])
        self.assertFalse(record["killed"])
        self.assertEqual(self.worker.kills, 0)

    def test_only_confirmed_signal_death_counts(self):
        for rc in [0, 1, -signal.SIGTERM]:
            record = self.replay("B 0 - -1\n", rc, 1)
            self.assertFalse(record.get("ok"))
            self.assertFalse(record["killed"])
            self.assertFalse(self.verifications)
        for stop in (1, 2):
            record = self.replay(self.full, -signal.SIGKILL, stop)
            self.assertTrue(record["ok"])
            self.assertTrue(record["killed"])
            self.assertEqual(record["worker_rc"], -signal.SIGKILL)
            self.assertEqual(record["inflight"], 0 if stop == 1 else -1)

    def test_broken_protocol_never_reaches_verifier(self):
        for text, rc in [("", 0), ("DONE\n", 0), (self.full, 17), ("A 0\nDONE\n", 0),
                         ("B 0 - -1\nA 1\nDONE\n", 0), ("B 0 - -1\n", 0),
                         ("B 0 - -1\nB 0 - -1\nA 0\nDONE\n", 0),
                         ("B 0 - -1\nA 0\n", 0), (self.full + "DONE\n", 0)]:
            with self.subTest(text=text, rc=rc):
                self.assertFalse(self.replay(text, rc).get("ok"))
                self.assertFalse(self.verifications)

    def test_compact_requires_both_identities_and_a_complete_verifier_receipt(self):
        identity = "IDENTITY compact_numeric\n"
        ok = "OK newer=0 regions=1 identity=compact_numeric"
        self.assertTrue(self.replay(identity + self.full, 0, compact=True, result=ok)["ok"])
        for prefix in ["", identity * 2, "IDENTITY legacy\n"]:
            self.assertFalse(self.replay(prefix + self.full, 0, compact=True, result=ok).get("ok"))
        for malformed in ["OK", "OK identity=compact_numeric", ok.replace("regions=1", "regions=0"),
                          ok.replace("newer=0", "newer=1"), ok.replace("compact_numeric", "legacy")]:
            self.assertFalse(self.replay(identity + self.full, 0, compact=True, result=malformed).get("ok"))

    def test_rejects_tail_target_outside_case(self):
        with tempfile.TemporaryDirectory() as parent:
            other = Path(parent, "other.ubr")
            other.write_bytes(b"foreign bytes")
            record = self.replay(f"B 0 {other} 0\n", -signal.SIGKILL, 1)
            self.assertFalse(record.get("ok"))
            self.assertEqual(other.read_bytes(), b"foreign bytes")

    def test_extra_verifier_output_is_not_a_success(self):
        self.assertFalse(self.replay(self.full, 0, result="OK newer=0 regions=1 identity=legacy\nFAIL")["ok"])

    def test_full_run_needs_real_crashes_and_tail_damage(self):
        summary = dict(cases=1000, platform="linux", killed=800, killed_mid_operation=400, tail_damaged=100)
        self.assertFalse(fuzz.coverage_errors(summary))
        for key, value in (("platform", "other"), ("killed", 0), ("killed_mid_operation", 0),
                           ("killed_mid_operation", 800), ("tail_damaged", 0)):
            with self.subTest(key=key, value=value):
                self.assertTrue(fuzz.coverage_errors({**summary, key: value}))
        self.assertFalse(fuzz.coverage_errors({**summary, "cases": 1, "killed": 0}))

    @unittest.skipUnless(sys.platform == "linux", "Linux SIGKILL protocol")
    def test_real_process_exit_and_space_in_disposable_tail_path(self):
        # Exercise the Python driver independently of the actual storage JVM.
        with tempfile.TemporaryDirectory(prefix="recovery protocol ") as root:
            child = Path(root, "worker.sh")
            child.write_text(r'''
set -eu
file="$5/test region.ubr"
case "$4" in
    *.CrashWorker)
        printf 'prefix-unpublished' > "$file"
        printf 'IDENTITY compact_numeric\nB 0 %s 6\nA 0\n' "$file"
        read -r reply
        test "$reply" = go
        printf 'DONE\n'
        ;;
    *.CrashVerify)
        case "$(cat "$file")" in prefix*) ;; *) exit 2 ;; esac
        printf 'OK newer=0 regions=1 identity=compact_numeric\n'
        ;;
    *) exit 3 ;;
esac
''')
            with patch.object(fuzz, "OPS", 1), patch.object(fuzz, "JAVA", "/bin/sh"), \
                    patch.object(fuzz, "FLAGS", [str(child)]):
                for line in (1, 2, 3, None):
                    record = fuzz.run_case(0, seed_for(line), root, compact=True)
                    self.assertTrue(record.get("ok"), record)
                    self.assertEqual(record["killed"], line in (1, 2))
                    self.assertEqual(record["worker_rc"], -signal.SIGKILL if line in (1, 2) else 0)
                    self.assertEqual(record["last_ack"], -1 if line == 1 else 0)
                    self.assertFalse(Path(root, "case-0").exists())
