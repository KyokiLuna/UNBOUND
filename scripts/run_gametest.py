#!/usr/bin/env python3
"""Run two server lifetimes and archive only tests that actually ran.

The shared build/gametest XML is scratch output: restart/kill drivers replace it.
Checks consume the invocation directory in UNBOUND_GAMETEST_REPORTS instead.
"""
import argparse
import os
from pathlib import Path
import re
import select
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

from gen_perf import atomic_json, freeze_java_launch, require_memory_reserve

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RUN = os.path.join(ROOT, "build", "gametest")
SKIPPED = re.compile(r"UNBOUND_GAME_TEST_SKIPPED:([A-Za-z0-9_]+)")


def gameplay_command(command):
    """Only the isolated gameplay JVM may opt into a smaller heap. Keep parity launches unchanged."""
    if os.environ.get('UNBOUND_COMPACT_GAMETEST') != '1':
        return command
    if (os.environ.get('UNBOUND_PARITY_LOW_MEMORY') != '1'
            or [arg for arg in command if arg.startswith(('-Xmx', '-XX:MaxHeapSize='))] != ['-Xmx3g']
            or not any(arg in ('-Dunbound.test.phase=write', '-Dunbound.test.phase=verify') for arg in command)):
        raise ValueError('Expected a standalone gameplay server with the standard 3 GiB heap')
    heap = os.environ.get('UNBOUND_GAMETEST_HEAP_MIB', '1920')
    if heap not in ('640', '768', '896', '1280', '1536', '1920'):
        raise ValueError('Compact gameplay heap must be 640, 768, 896, 1280, 1536 or 1920 MiB')
    return [f'-Xmx{heap}m' if arg == '-Xmx3g' else arg for arg in command]


def wait_exporter(pid):
    """The wrapper can exit before Gradle's single-use daemon releases its heap."""
    if not isinstance(pid, int) or pid <= 0 or not hasattr(os, 'pidfd_open'):
        raise ValueError('Compact GameTest requires a Linux exporter PID')
    try:
        descriptor = os.pidfd_open(pid)
    except ProcessLookupError:
        return
    try:
        poll = select.poll()
        poll.register(descriptor, select.POLLIN)
        if not any(flags & select.POLLIN for _, flags in poll.poll(30000)):
            raise RuntimeError('GameTest exporter did not exit before server admission')
    finally:
        os.close(descriptor)


def standalone(cmd, phase, runtime):
    """Retire Gradle before starting its exported GameTest JVM. Keep a log even on abort."""
    launch = runtime.parent / f'{phase}-launch.json'
    console = runtime.parent / f'{phase}-console.log'
    if launch.exists() or console.exists():
        raise RuntimeError(f'refusing to reuse a GameTest launch in {runtime.parent}')
    require_memory_reserve()
    export = subprocess.run([*cmd, f'-PunboundPerfLaunchFile={launch}'], cwd=ROOT)
    if export.returncode:
        return export.returncode, set()
    plan = freeze_java_launch(launch)
    if Path(plan['working_dir']).resolve() != runtime.resolve() or '-Xmx3g' not in plan['command']:
        raise RuntimeError(f'unexpected GameTest directory or heap in {launch}')
    runtime.mkdir(exist_ok=True)
    command = gameplay_command(plan['command'])
    if command != plan['command']:
        # Budget the smaller heap plus 1,280 MiB for native memory, classes and the launcher.
        wait_exporter(plan.get('exporter_pid'))
        heap = next(int(arg[4:-1]) for arg in command if arg.startswith('-Xmx'))
        require_memory_reserve(heap + 1280)
        atomic_json(runtime.parent / f'{phase}-gameplay-command.json', command)
        print(f'Standalone gameplay server heap capped at {heap} MiB', flush=True)
    else:
        require_memory_reserve()
    print(f'Running standalone GameTest, log at {console}', flush=True)
    with console.open('x') as log:
        proc = subprocess.Popen(command, cwd=runtime, stdout=log, stderr=subprocess.STDOUT)
        try:
            while proc.poll() is None:
                require_memory_reserve()
                try:
                    proc.wait(timeout=.1)
                except subprocess.TimeoutExpired:
                    pass
        finally:
            if proc.poll() is None:
                proc.terminate()
                try:
                    proc.wait(timeout=20)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait()
    with console.open() as log:
        return proc.returncode, {name for line in log for name in SKIPPED.findall(line)}


def gradle(phase, only, *, runtime=None, report=None):
    cmd = ["./gradlew", "runGametest", "--no-daemon", "--console=plain",
           *os.environ.get("UNBOUND_GRADLE_ARGS", "").split(), f"-PunboundPhase={phase}",
           f"-PunboundOnly={only or ''}"]
    if runtime is not None:
        cmd.extend([f"-PunboundPerfRunDir={runtime.relative_to(ROOT)}", f"-PunboundPerfReport={report}"])
    print("$", " ".join(cmd), flush=True)
    if runtime is not None and os.environ.get('UNBOUND_PARITY_LOW_MEMORY') == '1':
        try:
            return standalone(cmd, phase, runtime)
        except (OSError, ValueError, RuntimeError) as error:
            print(f'FAIL: standalone GameTest {phase}: {error}', flush=True)
            return 1, set()
    skipped = set()
    with subprocess.Popen(cmd, cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True) as proc:
        for line in proc.stdout:
            print(line, end="", flush=True)
            skipped.update(SKIPPED.findall(line))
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
    isolated = os.environ.get('UNBOUND_PARITY_LOW_MEMORY') == '1'
    if os.environ.get('UNBOUND_COMPACT_GAMETEST') == '1' and not isolated:
        parser.error('UNBOUND_COMPACT_GAMETEST requires an isolated GameTest launch')
    # checks.junit_cases scans recursively. Never expose raw skipped cases to that reader.
    runtime = reports.resolve().with_name(reports.name + '-launch') / 'runtime' if isolated else Path(RUN)
    world = runtime / 'world'
    try:
        if isolated:
            runtime.parent.mkdir()
        elif world.exists():
            shutil.rmtree(world)
        if world.exists():
            raise OSError(f'previous GameTest world still exists: {world}')
    except OSError as exc:
        print(f'FAIL: cannot prepare a fresh GameTest world: {exc}; evidence: {reports}', flush=True)
        return 1
    report = runtime / 'junit.xml'
    selected = set((args.only or '').split(','))
    restart_cases = selected & {'logicalCompactCoordinateFull', 'logicalCompactTallPresetFull', 'logicalAutomaticNoiseFull', 'logicalAutomaticParentFull',
                                'logicalAutomaticShortFull', 'logicalCheckerboardFull', 'logicalTaggedCheckerboardFull', 'logicalAutomaticFlatFull',
                                'genRegisteredExtensionPatchFull', 'genMineshaftLootContinuity'}
    for phase, filename in (('write', 'GAMETEST_JUNIT_WRITE.xml'), ('verify', 'GAMETEST_JUNIT.xml')):
        report.unlink(missing_ok=True)  # A missing report must never reuse an earlier lifetime's XML.
        kwargs = dict(runtime=runtime, report=report) if isolated else {}
        rc, skipped = gradle(phase, args.only, **kwargs)
        valid = archive_report(report, reports / filename, skipped, required=restart_cases)
        if phase == 'write' and report.exists():
            shutil.copy(report, runtime / 'junit-write.xml')
        if rc != 0 or not valid:
            print(f"FAIL: {phase}-phase run failed")
            return 1
    print("PASS: both server lifetimes green; archived executed tests only")
    return 0

if __name__ == "__main__":
    sys.exit(main())
