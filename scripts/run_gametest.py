#!/usr/bin/env python3
"""Run two server lifetimes and archive only tests that actually ran.

The shared build/gametest XML is scratch output: restart/kill drivers replace it.
Checks consume the invocation directory in UNBOUND_GAMETEST_REPORTS instead.
"""
import argparse
from contextlib import nullcontext
import os
from pathlib import Path
import re
import select
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

import checkerboard_replay
import coordinate_receipts
import extension_replay
from extension_inventory import NETHER_FILE
from gen_perf import atomic_json, freeze_java_launch
from memory_reserve import ReserveError, require_memory_reserve
from minecraft_console import runtime_failure

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RUN = os.path.join(ROOT, "build", "gametest")
SKIPPED = re.compile(r"UNBOUND_GAME_TEST_SKIPPED:([A-Za-z0-9_]+)")
GAMEPLAY_HEAPS_MIB = ('512', '640', '768', '896', '1280', '1536', '1920')
GAMEPLAY_NONHEAP_MIB = 1280
# Profile key -> heap, direct buffers, metaspace and code cache in MiB.
# Account for the same additional 544 MiB in every isolated profile.
NATIVE_PROFILES = {'1': (512, 128, 256, 96),
                   '512-tight': (512, 32, 128, 64),
                   '768': (768, 64, 192, 64),
                   '896-tight': (896, 64, 128, 64),
                   '896': (896, 128, 256, 96)}
NATIVE_OPTIONS = ('MaxDirectMemorySize', 'MaxMetaspaceSize', 'ReservedCodeCacheSize')


def native_limits():
    return NATIVE_PROFILES.get(os.environ.get('UNBOUND_GAMETEST_NATIVE_LIMITS'))


def gameplay_heap_mib():
    # Keep the original flag bound to 512. The larger restart suite must
    # select its heap and its native caps explicitly and independently.
    if profile := native_limits():
        required = str(profile[0])
        if (os.environ.get('UNBOUND_COMPACT_GAMETEST') != '1'
                or os.environ.get('UNBOUND_GAMETEST_HEAP_MIB') != required):
            raise ValueError(f'Native memory limits require the isolated {required} MiB GameTest profile')
    if os.environ.get('UNBOUND_COMPACT_GAMETEST') != '1':
        return 3072
    if os.environ.get('UNBOUND_PARITY_LOW_MEMORY') != '1':
        raise ValueError('UNBOUND_COMPACT_GAMETEST requires an isolated GameTest launch')
    heap = os.environ.get('UNBOUND_GAMETEST_HEAP_MIB', '1920')
    if heap not in GAMEPLAY_HEAPS_MIB:
        raise ValueError('Compact gameplay heap (MiB) must be one of ' + ', '.join(GAMEPLAY_HEAPS_MIB))
    return int(heap)


def gameplay_command(command, *, phase, only, report):
    """Only the isolated gameplay JVM may opt into a smaller heap. Keep parity launches unchanged."""
    heap = gameplay_heap_mib()
    if heap == 3072:
        return command
    # D35's portal fixtures choose their world at bootstrap from a single exact method.
    # A different phase or combined selector would silently select the wrong world.
    if phase not in ('single', 'write', 'verify') or (phase == 'single' and not re.fullmatch(
            r'[a-zA-Z0-9_]+', only or '')):
        raise ValueError('Expected a gameplay lifetime and one exact method for single-session tests')
    expected = {'-Dunbound.test.phase': phase, '-Dunbound.test.only': only or '',
                '-Dfabric-api.gametest.report-file': str(report)}
    if ([arg for arg in command if arg.startswith(('-Xmx', '-XX:MaxHeapSize='))] != ['-Xmx3g']
            or '-Dfabric-api.gametest' not in command
            or any(arg.startswith('-Dunbound.perf.') for arg in command)
            or any([arg for arg in command if arg.partition('=')[0] == key] != [f'{key}={value}']
                   for key, value in expected.items())):
        raise ValueError('Expected a standalone gameplay server with the standard 3 GiB heap')
    result = [f'-Xmx{heap}m' if arg == '-Xmx3g' else arg for arg in command]
    if profile := native_limits():
        keys = tuple(f'-XX:{name}' for name in NATIVE_OPTIONS)
        if any(arg.startswith(keys) for arg in command) or os.environ.get('_JAVA_OPTIONS'):
            raise ValueError('Conflicting native memory options on the isolated GameTest JVM')
        result[1:1] = [f'{key}={size}m' for key, size in zip(keys, profile[1:], strict=True)]
    return result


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


def inspect_console(lines, *, echo=False):
    """Drain through shutdown, including errors after Minecraft writes its XML."""
    skipped = set()
    failed = False
    for number, line in enumerate(lines, 1):
        if echo:
            print(line, end="", flush=True)
        skipped.update(SKIPPED.findall(line))
        if not failed and runtime_failure(line):
            print(f'FAIL: Minecraft runtime failure at console line {number}: {line.strip()}', flush=True)
            failed = True
    return int(failed), skipped


def standalone(cmd, phase, runtime, *, only, report):
    """Retire Gradle before starting its exported GameTest JVM. Keep a log even on abort."""
    launch = runtime.parent / f'{phase}-launch.json'
    console = runtime.parent / f'{phase}-console.log'
    if launch.exists() or console.exists():
        raise RuntimeError(f'refusing to reuse a GameTest launch in {runtime.parent}')
    # Avoid starting even the exporter if there is no room for the selected server.
    # The outer D55 supervisor still monitors the entire build and its descendants.
    profile = native_limits()
    server_budget = gameplay_heap_mib() + (544 + sum(profile[1:]) if profile else GAMEPLAY_NONHEAP_MIB)
    require_memory_reserve(server_budget)
    export = subprocess.run([*cmd, f'-PunboundPerfLaunchFile={launch}'], cwd=ROOT)
    if export.returncode:
        return export.returncode, set()
    plan = freeze_java_launch(launch)
    if Path(plan['working_dir']).resolve() != runtime.resolve() or '-Xmx3g' not in plan['command']:
        raise RuntimeError(f'unexpected GameTest directory or heap in {launch}')
    runtime.mkdir(exist_ok=True)
    command = gameplay_command(plan['command'], phase=phase, only=only, report=report)
    if command != plan['command']:
        wait_exporter(plan.get('exporter_pid'))
    require_memory_reserve(server_budget)
    if command != plan['command']:
        atomic_json(runtime.parent / f'{phase}-gameplay-command.json', command)
        print(f'Standalone gameplay server heap capped at {gameplay_heap_mib()} MiB', flush=True)
    print(f'Running standalone GameTest, log at {console}', flush=True)
    receipt = nullcontext()
    if token := os.environ.get("UNBOUND_CLIPBOARD_BUILD"):
        from clipboard_chain import lifetime, require_classpath
        require_classpath(plan, command)
        receipt = lifetime(runtime.parent, phase, token, plan)
    with receipt, console.open("x") as log:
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
        failure, skipped = inspect_console(log)
        return proc.returncode or failure, skipped


def gradle(phase, only, *, runtime=None, report=None):
    # run_d35 calls this entry point directly, bypassing main's argument checks.
    if (native_limits() or os.environ.get('UNBOUND_COMPACT_GAMETEST') == '1') and (
            os.environ.get('UNBOUND_PARITY_LOW_MEMORY') != '1' or runtime is None or report is None):
        print('FAIL: compact gameplay requires an isolated runtime and report', flush=True)
        return 1, set()
    cmd = ["./gradlew", "runGametest", "--no-daemon", "--console=plain",
           *os.environ.get("UNBOUND_GRADLE_ARGS", "").split(), f"-PunboundPhase={phase}",
           f"-PunboundOnly={only or ''}"]
    if runtime is not None:
        cmd.extend([f"-PunboundPerfRunDir={runtime.relative_to(ROOT)}", f"-PunboundPerfReport={report}"])
    print("$", " ".join(cmd), flush=True)
    if runtime is not None and os.environ.get('UNBOUND_PARITY_LOW_MEMORY') == '1':
        try:
            return standalone(cmd, phase, runtime, only=only, report=report)
        except ReserveError:
            raise  # Stop the whole batch, including D35's remaining independent saves.
        except (OSError, ValueError, RuntimeError) as error:
            print(f'FAIL: standalone GameTest {phase}: {error}', flush=True)
            return 1, set()
    with subprocess.Popen(cmd, cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True) as proc:
        failure, skipped = inspect_console(proc.stdout, echo=True)
        return proc.wait() or failure, skipped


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
    if ((reports / extension_replay.ARCHIVE).exists() or list(reports.glob('*.xml'))
            or list(reports.glob('*-reopened.gz')) or (reports / NETHER_FILE).exists()
            or any(reports.glob('Crossing*.coordinates')) or any(reports.glob('Crossing*.nether'))
            or any(reports.glob('Crossing*.*ticks')) or any(reports.glob('*board-saved.gz'))
            or any(reports.glob('*board-*.coordinates')) or any(reports.glob('*board-*.nether'))):
        print(f"FAIL: refusing to reuse a GameTest archive: {reports}")
        return 1
    print(f"GameTest archive: {reports}", flush=True)
    isolated = os.environ.get('UNBOUND_PARITY_LOW_MEMORY') == '1'
    if (native_limits() or os.environ.get('UNBOUND_COMPACT_GAMETEST') == '1') and not isolated:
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
    restart_cases = selected & {'logicalSignedBoundaryTravel', 'logicalCompactCoordinateFull', 'logicalCompactTallPresetFull', 'logicalAutomaticNoiseFull', 'logicalAutomaticParentFull',
                                'logicalAutomaticShortFull', 'logicalCheckerboardFull', 'logicalTaggedCheckerboardFull', 'logicalAutomaticFlatFull',
                                extension_replay.METHOD, 'genMineshaftLootContinuity',
                                'pristineTerrainRegeneratesBesideEdits', 'pristineVoidElisionKeepsEdits'}
    extension_writer = None
    for phase, filename in (('write', 'GAMETEST_JUNIT_WRITE.xml'), ('verify', 'GAMETEST_JUNIT.xml')):
        report.unlink(missing_ok=True)  # A missing report must never reuse an earlier lifetime's XML.
        kwargs = dict(runtime=runtime, report=report) if isolated else {}
        try:
            rc, skipped = gradle(phase, args.only, **kwargs)
        except ReserveError as error:
            print(f'ABORT: {phase} GameTest: {error}', flush=True)
            return 125
        valid = archive_report(report, reports / filename, skipped, required=restart_cases)
        if phase == 'write' and report.exists():
            shutil.copy(report, runtime / 'junit-write.xml')
        if rc != 0 or not valid:
            print(f"FAIL: {phase}-phase run failed")
            return 1
        try:
            extension_writer = extension_replay.lifetime(world, reports, phase, extension_writer)
        except (OSError, ValueError, KeyError, TypeError, ET.ParseError) as error:
            print(f'FAIL: {phase} extension evidence: {error}')
            return 1
        if coordinate_receipts.SIGNED in restart_cases:
            try:
                coordinate_receipts.signed_lifetime(world, reports, phase)
            except (OSError, ValueError) as error:
                print(f'FAIL: {phase} signed evidence: {error}')
                return 1
        if phase == 'write' and (world / NETHER_FILE).exists():
            print('FAIL: translated Nether inventory present before verification')
            return 1
        if phase == 'write' and any(path.exists() for _, path in checkerboard_replay.observations(world)):
            print('FAIL: checkerboard reader evidence already exists before verification')
            return 1
        if phase == 'write':
            checkerboard_replay.archive_writer(world, reports)
    checkerboard_replay.archive(world, reports)
    # The world is scratch space. Keep the raw plans with the same invocation as the XML.
    if (world / NETHER_FILE).is_file():
        shutil.copyfile(world / NETHER_FILE, reports / NETHER_FILE)
    print("PASS: both server lifetimes green; archived executed tests only")
    return 0

if __name__ == "__main__":
    sys.exit(main())
