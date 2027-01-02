"""Run a packaged regression on a fresh private X11 display."""
import argparse
import hashlib
import json
import os
import re
from pathlib import Path
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from clipboard.run import private_display
from clipboard.stage import MOD_PATTERNS, one, production_jar
from gen_perf import LOW_MEMORY_ARGS
import playtest
import travel_replay


def verify_package(work, launch):
    sha = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    if launch.get('source_sha') != sha:
        raise ValueError('Package was staged at a different commit')
    production = production_jar(ROOT)
    mods = work / 'mods'
    required = {one(mods.glob(pattern)).name for pattern in MOD_PATTERNS}
    required.update((production.name, 'unbound-review.jar'))
    actual = {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in mods.glob('*.jar')}
    if set(actual) != required or actual != launch['mods']:
        raise ValueError('Missing, unexpected or changed packaged mods')
    if actual[production.name] != hashlib.sha256(production.read_bytes()).hexdigest():
        raise ValueError('Packaged UNBOUND differs from the selected remap')


def command(work, primary=False, *, flight=False, binding=None):
    if work.parent != ROOT / 'build/gates/phase5' or not work.name.startswith('package-'):
        raise ValueError('Expected a disposable packaged review directory')
    if any((work / name).exists() for name in ('saves', 'logs', 'rendered.log', 'clipboard-result.txt',
            'primary-result.txt', 'console.log', 'travel-result.txt', 'travel-ticks.csv', 'map-result.txt', 'flight.json')):
        raise ValueError('Create a new package for each replay')
    launch = json.loads((work / 'launch.json').read_text())
    if (primary and flight) or launch.get('flight', False) is not flight:
        raise ValueError('Stage a dedicated package for the selected replay')
    args = launch['args']
    if (args[:3] != ['java', '-Xmx6g', '-cp'] or args[4] != 'net.fabricmc.loader.impl.launch.knot.KnotClient'
            or args[args.index('--gameDir') + 1] != str(work) or args[args.index('--accessToken') + 1] != '0'):
        raise ValueError('Expected the isolated offline Fabric review launch')
    verify_package(work, launch)
    if flight:
        route = ['-Xmx1024m', '-Dunbound.perf.playtest=true', '-Dunbound.perf.travel=true', '-Dunbound.perf.map=true']
    else:
        route = ['-Xmx1600m', '-Dunbound.test.primary=true' if primary else '-Dunbound.test.clipboard=true']
    if binding is not None:
        if (primary or flight or not re.fullmatch('[a-f0-9]{64}', binding)
                or hashlib.sha256((work / 'clipboard-inputs.txt').read_bytes()).hexdigest() != binding):
            raise ValueError('Expected matching clipboard inputs')
        route.append('-Dunbound.test.clipboardRun=' + binding)
    args[1:2] = [*route, '-XX:ActiveProcessorCount=4', *LOW_MEMORY_ARGS, '-Xlog:gc:file=gc.log:time,uptime:filesize=8M,filecount=2']
    return args + ['--width', '854', '--height', '540']


def valid_result(report, console, binding=None):
    line = report.strip()
    match = re.fullmatch(
        r'PASS F3\+C, F3\+I block, F3\+I server entity, Shift\+F3\+I local entity, '
        r'inspector cancellation, axis, XYZ, confirmed travel, server and HUD, '
        r'([0-9]+) characters copied back, X replacement preserved ([0-9]+)-character Z, '
        r'restart F3\+C ([0-9]+) characters, stale confirmation refused, fresh paste verified, '
        r'two corrections verified, delayed START, credit and decode rejected, End restart F3\+C ([0-9]+) characters, Overworld return verified', line)
    if not match or any(int(n) <= 65536 for n in match.groups()):
        return False
    # Both restarts must follow actual completed saves, with distinct correction and travel receipts.
    start = 'Starting integrated minecraft server version 1.20.1'
    join = 'UnboundReview joined the game'
    stop = 'Stopping server'
    saved = 'ThreadedAnvilChunkStorage: All dimensions are saved'
    result = 'UNBOUND_CLIPBOARD ' + line
    inspections = [f'UNBOUND_CLIPBOARD retired inspection {case}' for case in ('reply', 'write', 'miss', 'removed', 'reused-id', 'block', 'block-entity')]
    corrections = [f'UNBOUND_CLIPBOARD same-pose correction {n} acknowledged' for n in (1, 2)]
    delays = [f'UNBOUND_CLIPBOARD delayed {stage} rejected on new view' for stage in ('START', 'CREDIT', 'DECODE')]
    end = 'UNBOUND_CLIPBOARD exact End paste verified'
    reopened = 'UNBOUND_CLIPBOARD exact End restart verified'
    returned = 'UNBOUND_CLIPBOARD Overworld return verified'
    archive = []
    if binding is not None:
        if not re.fullmatch('[a-f0-9]{64}', binding):
            return False
        archive.append('UNBOUND_CLIPBOARD server selections 52 fields 208 run ' + binding)
    if console.count('UNBOUND_CLIPBOARD server selections ') != len(archive):
        return False
    lifecycle = [start, join, *inspections, stop, saved, start, join, *corrections, *delays, end, stop, saved,
                 start, join, reopened, returned, *archive, result, stop, saved]
    lines = console.splitlines()
    entries = iter(lines)
    return (all(console.count(marker) == 3 for marker in (start, join, stop))
            and all(sum(entry.endswith(marker) for entry in lines) == 1 for marker in inspections)
            and all(console.count(marker) == 1 for marker in (*corrections, *delays, end, reopened, returned, result))
            and all(any(entry.endswith(marker) for entry in entries) for marker in lifecycle)
            and not any(error in console for error in ('Exception in thread "', 'Caught exception in thread ',
                                                       'java.lang.OutOfMemoryError', 'UNBOUND_CLIPBOARD FAIL')))


def valid_primary(report, console):
    line = 'PASS primary spawn, remote edit, exact restart, Nether round trip, End fight, credits and return'
    if report.strip() != line:
        return False
    start = 'Starting integrated minecraft server version 1.20.1'
    owner = 'UNBOUND enrolled minecraft:overworld with noise_v1 '
    nether = 'UNBOUND enrolled minecraft:the_nether with noise_v1 '
    end = 'UNBOUND enrolled minecraft:the_end with noise_v1 '
    join = 'UnboundReview joined the game'
    stop = 'Stopping server'
    saved = 'ThreadedAnvilChunkStorage: All dimensions are saved'
    dragons = re.findall(r'UNBOUND_PRIMARY dragon (first|restored) id=([a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}) '
                         r'ticks=([1-9][0-9]*) elapsed_us=([1-9][0-9]*) max_gap_us=([1-9][0-9]*)$', console, re.M)
    if (console.count('UNBOUND_PRIMARY dragon ') != 2 or [d[0] for d in dragons] != ['first', 'restored']
            or dragons[0][1] != dragons[1][1] or any(int(d[4]) > int(d[3]) for d in dragons)):
        return False
    first, restored = ['dragon %s id=%s ticks=%s elapsed_us=%s max_gap_us=%s' % d for d in dragons]
    receipts = ['UNBOUND_PRIMARY ' + marker for marker in ('spawn verified', 'native End detached',
                'remote edit rendered', 'remote restart verified', 'native End dormant restart verified',
                'native Nether entry verified', 'native Nether return verified', first, 'native End entry verified',
                'native credits closed', 'native End return verified', 'live dragon unloaded', restored,
                'second End return verified', line)]
    entries = iter(console.splitlines())

    def through(marker):
        return any(entry.endswith(marker) for entry in entries)

    def boot():
        if not through(start):
            return False
        # The registry can enumerate the secondary dimensions in either order.
        if not any(owner in entry and entry.endswith(' minecraft:overworld multi_overworld unbound:window_v1/minecraft/overworld')
                   for entry in entries):
            return False
        pending = {nether: ' minecraft:nether multi_nether unbound:window_v1/minecraft/the_nether',
                   end: ' minecraft:end end unbound:window_v1/minecraft/the_end'}
        for entry in entries:
            if entry.endswith(join):
                return not pending
            for marker, suffix in pending.items():
                if marker in entry and entry.endswith(suffix):
                    del pending[marker]
                    break
        return False

    return (all(console.count(marker) == 2 for marker in (start, owner, nether, end, join, stop))
            and all(console.count(marker) == 1 for marker in receipts)
            and boot() and all(through(marker) for marker in (*receipts[:3], stop, saved))
            and boot() and all(through(marker) for marker in (*receipts[3:], stop, saved))
            and not any(error in console for error in ('Exception in thread "', 'Caught exception in thread ',
                         'java.lang.OutOfMemoryError', 'UNBOUND_PRIMARY FAIL', 'UNBOUND dimension minecraft:overworld remains bounded',
                         'UNBOUND dimension minecraft:the_nether remains bounded', 'UNBOUND dimension minecraft:the_end remains bounded')))


def flight_report(work):
    travel_replay.validate(work, require_map=True)
    lines = (work / 'console.log').read_text().splitlines()
    stages = [line.split('UNBOUND_PLAY_STAGE ', 1)[1] for line in lines if 'UNBOUND_PLAY_STAGE ' in line]
    expected = ['SPAWN', 'BEFORE', 'TRAVEL', 'AFTER', 'NATIVE', 'EXPLORE', 'DONE']
    if stages != expected or [s.split('UNBOUND_PLAY_SERVER ')[1] for s in lines if 'UNBOUND_PLAY_SERVER ' in s] != ['1']:
        raise ValueError('Expected one complete travel session')
    result = (work / 'travel-result.txt').read_text().splitlines()[0]
    if not re.fullmatch(r'PASS distance=[0-9]+(?:\.[0-9]+)?', result) or float(result.split('=')[1]) < 64:
        raise ValueError('Missing flight distance')
    markers = ['UNBOUND_PLAY_STAGE DONE', 'UNBOUND_TRAVEL_REPLAY ' + result, 'Stopping server',
               'ThreadedAnvilChunkStorage: All dimensions are saved']
    remaining = iter(lines)
    if not all(any(line.endswith(marker) for line in remaining) for marker in markers):
        raise ValueError('Missing travel result or complete shutdown')
    views = [s.split('UNBOUND_PLAY_VIEW ')[1].split()[-2:] for s in lines if 'UNBOUND_PLAY_VIEW ' in s]
    if not views or any(view != ['8', '8'] for view in views):
        raise ValueError('Flight requires 8/8 distances')
    frames = playtest.presentation_intervals(lines, 1, 0, by_stage=True)
    if not all(frames.get(stage) for stage in ('BEFORE', 'TRAVEL', 'AFTER', 'EXPLORE')):
        raise ValueError('Missing active flight presentations')
    return dict(route=result, timing_by_stage=playtest.replay_timing(playtest.intervals(lines), work / 'travel-ticks.csv'),
                presentation_by_stage={stage: playtest.pacing(batch) for stage, batch in frames.items()})


def replay(work, env, primary=False, *, flight=False, binding=None):
    manifest = (work / 'launch.json').read_bytes()
    args = command(work, primary, flight=flight, binding=binding)
    env.update(ALSOFT_DRIVERS='null', LIBGL_ALWAYS_SOFTWARE='1', LP_NUM_THREADS='3', SDL_VIDEODRIVER='x11')
    with (work / 'options.txt').open('a') as options:
        options.write('maxFps:30\nenableVsync:false\n')
    with (work / ('console.log' if flight else 'rendered.log')).open('x') as log:
        start = time.monotonic()
        peak = 0
        with subprocess.Popen(args, cwd=work, env=env, stdout=log, stderr=subprocess.STDOUT) as proc:
            try:
                while proc.poll() is None:
                    try:
                        status = Path(f'/proc/{proc.pid}/status').read_text()
                    except FileNotFoundError:
                        if proc.poll() is not None:
                            break
                        raise
                    for line in status.splitlines():
                        if line.startswith('VmHWM:'):
                            peak = max(peak, int(line.split()[1]))
                    if peak >= 4 * 1024 * 1024 or time.monotonic() - start > 540:
                        raise RuntimeError('Replay exceeded client memory or time budget')
                    time.sleep(.1)
            finally:
                if proc.poll() is None:
                    proc.terminate()
                try:
                    proc.wait(timeout=30)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait()
                print('Exit', proc.returncode, 'peak sample KiB', peak)
            if proc.returncode:
                raise RuntimeError(f'Minecraft exit {proc.returncode}')
    if (work / 'launch.json').read_bytes() != manifest:
        raise ValueError('Launch manifest changed during replay')
    verify_package(work, json.loads(manifest))
    if flight:
        if not peak:
            raise RuntimeError('Missing flight RSS observation')
        report = flight_report(work)
        report.update(sampled_peak_kib=peak, command=args, launch_sha256=hashlib.sha256(manifest).hexdigest(),
                      diagnostic='Private software renderer, 30 FPS cap, 1 GiB heap. No D34 or D57 verdict.')
        with (work / 'flight.json').open('x') as output:
            json.dump(report, output, indent=2)
        print(report['route'], 'and map replay verified')
        return
    report = (work / ('primary-result.txt' if primary else 'clipboard-result.txt')).read_text()
    console = (work / 'rendered.log').read_text()
    valid = valid_primary(report, console) if primary else valid_result(report, console, binding)
    if not valid:
        raise RuntimeError(f'Replay did not complete cleanly. See {work}')
    print(report.strip())
    return peak


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--private-display', action='store_true', help=argparse.SUPPRESS)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--primary', action='store_true')
    mode.add_argument('--flight', action='store_true')
    parser.add_argument('work', type=Path)
    args = parser.parse_args()
    if not args.private_display:
        # Single flight JVM with 1 GiB heap plus 2 GiB allowance for native
        # memory, software rendering, the private display and controller.
        os.execv(sys.executable, [sys.executable, str(ROOT / 'scripts/memory_reserve.py'), '--peak-mib',
                                 '3072' if args.flight else '4610', '--', sys.executable, __file__,
                                 '--private-display', *sys.argv[1:]])
    private_display(lambda env: replay(args.work.resolve(), env, args.primary, flight=args.flight))
