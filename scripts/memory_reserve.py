#!/usr/bin/env python3
"""Linux admission and runtime guard for disposable UNBOUND build and test jobs."""
import argparse
import ctypes
import os
from pathlib import Path
import signal
import subprocess
import sys
import time

RESERVE_KIB = 2048 * 1024
HEADROOM_KIB = 1024 * 1024


class ReserveError(RuntimeError):
    """A batch must stop, even if its next case would normally run after a failure."""


def require_memory_reserve(peak_mib=0):
    # Reclaimable slab failed to become available before OOM on the no-swap host.
    try:
        info = {line.split(':')[0]: int(line.split()[1])
                for line in Path('/proc/meminfo').read_text().splitlines()
                if line.startswith(('MemAvailable:', 'SReclaimable:')) and line.endswith(' kB')}
        usable = info['MemAvailable'] - info['SReclaimable']
        if min(info.values()) < 0:
            raise ValueError('negative memory reading')
    except (OSError, KeyError, IndexError, ValueError) as error:
        raise ReserveError('cannot verify Linux memory reserve') from error
    threshold = RESERVE_KIB + HEADROOM_KIB + peak_mib * 1024
    if usable < threshold:
        raise ReserveError(f'low memory reserve, stopping without resampling (KiB): {info}, required {threshold}')
    return usable


def stop_children():
    # This single-threaded supervisor is a subreaper. Even detached Gradle
    # workers and stopped Minecraft peers become our direct children as their
    # parents exit. Only signal our own unreaped children, never other jobs.
    children = Path('/proc/thread-self/children')
    while True:
        try:
            pid, _ = os.waitpid(-1, os.WNOHANG)
        except ChildProcessError:
            return
        if pid:
            continue
        for child in children.read_text().split():
            try:
                os.kill(int(child), signal.SIGKILL)
            except ProcessLookupError:
                pass
        time.sleep(.01)


def supervise(command, peak_mib):
    if sys.platform != 'linux' or peak_mib <= 0:
        raise RuntimeError('requires Linux and a positive estimated peak in MiB')
    minimum = require_memory_reserve(peak_mib)
    # PR_SET_CHILD_SUBREAPER. The supervisor is a separate CLI process.
    if ctypes.CDLL(None, use_errno=True).prctl(36, 1, 0, 0, 0) != 0:
        raise OSError(ctypes.get_errno(), 'cannot supervise detached workers')
    Path('/proc/thread-self/children').read_text()
    print(f'RAM guard admitted {peak_mib} MiB job with {minimum // 1024} MiB available after slab', flush=True)
    process = subprocess.Popen(command, start_new_session=True)
    try:
        while True:
            minimum = min(minimum, require_memory_reserve())
            try:
                return process.wait(timeout=.05)
            except subprocess.TimeoutExpired:
                pass
    finally:
        stop_children()
        print(f'RAM guard minimum passing sample after slab {minimum // 1024} MiB', flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--peak-mib', type=int, required=True)
    parser.add_argument('command', nargs=argparse.REMAINDER)
    args = parser.parse_args()
    cmd = args.command
    if cmd[:1] == ['--']:
        cmd = cmd[1:]
    if not cmd:
        parser.error('supply a command')
    def interrupted(signum, frame):
        raise KeyboardInterrupt
    for sig in (signal.SIGTERM, signal.SIGHUP):
        signal.signal(sig, interrupted)
    try:
        result = supervise(cmd, args.peak_mib)
        return result if result >= 0 else 128 - result
    except (OSError, RuntimeError) as error:
        print(f'ABORT: {error}', file=sys.stderr)
        return 125
    except KeyboardInterrupt:
        return 130


if __name__ == '__main__':
    sys.exit(main())
