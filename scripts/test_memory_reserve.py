"""Exercise memory pressure without allocating large buffers or starting a JVM."""
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

import memory_reserve as guard


@unittest.skipUnless(sys.platform == 'linux', 'Linux supervisor')
class MemoryReserveTest(unittest.TestCase):
    def test_peak_admission_and_unreadable_counters(self):
        with patch.object(Path, 'read_text', return_value='MemAvailable: 4194304 kB\nSReclaimable: 0 kB\n'):
            self.assertEqual(4194304, guard.require_memory_reserve(1024))
            with self.assertRaisesRegex(RuntimeError, 'low memory reserve'):
                guard.require_memory_reserve(1025)
        for broken in ('', 'MemAvailable: 99999999 kB\n', 'SReclaimable: 1 kB\nMemAvailable: unknown kB\n'):
            with patch.object(Path, 'read_text', return_value=broken), self.assertRaisesRegex(RuntimeError, 'cannot verify'):
                guard.require_memory_reserve()

    def test_cli_refuses_before_spawn_and_preserves_command_status(self):
        cmd = [sys.executable, guard.__file__, '--peak-mib']
        with tempfile.TemporaryDirectory() as root:
            out = Path(root) / 'unexpected'
            refused = subprocess.run([*cmd, '999999999', '--', sys.executable, '-c',
                                      'import pathlib,sys; pathlib.Path(sys.argv[1]).touch()', out],
                                     capture_output=True, timeout=5)
            self.assertEqual(125, refused.returncode)
            self.assertFalse(out.exists())
        result = subprocess.run([*cmd, '32', '--', sys.executable, '-c', 'exit(17)'],
                                capture_output=True, timeout=5)
        self.assertEqual(17, result.returncode, result.stderr)

    def test_pressure_stops_only_supervised_children_including_detached_worker(self):
        # Use a dedicated supervisor process so the test runner cannot adopt other children.
        worker = """
import os, signal, sys, subprocess, time
from pathlib import Path
detached = subprocess.Popen([sys.executable, '-c', 'import time; time.sleep(15)'], start_new_session=True)
os.kill(detached.pid, signal.SIGSTOP)
Path(sys.argv[1]).write_text(str(detached.pid))
time.sleep(15)
"""
        supervisor = """
import sys, time
from pathlib import Path
import memory_reserve as guard
marker = Path(sys.argv[1])
def probe(peak=0):
    if marker.exists():
        raise RuntimeError('simulated memory reserve stop')
    return 10_000_000
guard.require_memory_reserve = probe
try:
    guard.supervise([sys.executable, '-c', sys.argv[2], str(marker)], 100)
except RuntimeError as error:
    assert 'simulated memory reserve' in str(error)
    assert not Path('/proc', marker.read_text()).exists()
else:
    raise AssertionError('job survived simulated pressure')
"""
        with tempfile.TemporaryDirectory() as root:
            result = subprocess.run([sys.executable, '-c', supervisor, Path(root) / 'pid', worker],
                                    capture_output=True, timeout=8, cwd=Path(guard.__file__).parent)
            self.assertEqual(0, result.returncode, result.stderr)
