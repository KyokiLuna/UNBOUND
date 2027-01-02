#!/usr/bin/env python3
"""Run the opt-in P5.1 integrated client and retain tick data in a new disposable world."""
import argparse
import csv
import json
from pathlib import Path
import subprocess
import sys
import tempfile

from gen_perf import ROOT, source_manifest
from minecraft_console import runtime_failure


def validate_transfer(console):
    # A failed lighting worker can leave the client running and the flight CSV complete.
    if marker := runtime_failure(console):
        raise ValueError(f'Minecraft runtime failure during replay: {marker}')
    start = 'UNBOUND_TRAVEL_REPLAY BEFORE -> TRAVEL'
    end = 'UNBOUND_TRAVEL_REPLAY TRAVEL -> AFTER'
    if console.count(start) != 1 or console.count(end) != 1 or console.index(start) >= console.index(end):
        raise ValueError('missing or repeated transfer boundaries')
    pauses = console[console.index(start):console.index(end)].count('Saving and pausing game...')
    if pauses:
        raise ValueError(f'integrated server paused {pauses} times during automatic travel')


def stage_samples(path):
    """One complete flight, including both command dispatches."""
    with path.open() as stream:
        reader = csv.DictReader(stream)
        if reader.fieldnames != ['stage', 'tick', 'interval_ns', 'work_ns']:
            raise ValueError('unexpected travel timing columns')
        samples = list(reader)
    stages = []
    counts = {}
    previous = None
    for sample in samples:
        if None in sample or None in sample.values():
            raise ValueError('malformed travel timing row')
        tick = int(sample['tick'])
        if previous is not None and tick != previous + 1:
            raise ValueError(f'missing tick between {previous} and {tick}')
        previous = tick
        if min(int(sample[key]) for key in ('interval_ns', 'work_ns')) <= 0:
            raise ValueError(f'invalid tick timing at {tick}')
        stage = sample['stage']
        if not stages or stages[-1] != stage:
            stages.append(stage)
        counts[stage] = counts.get(stage, 0) + 1
    if stages != ['SPAWN', 'BEFORE', 'TRAVEL', 'AFTER', 'NATIVE', 'EXPLORE']:
        raise ValueError(f'incomplete stage sequence {stages}')
    for stage, size in [('BEFORE', 200), ('AFTER', 200), ('EXPLORE', 400)]:
        if counts[stage] < size:
            raise ValueError(f'insufficient {stage} samples')
    return samples


def validate(directory, *, require_map=False):
    report = (directory / 'travel-result.txt').read_text()
    if not report.startswith('PASS distance='):
        raise ValueError(report)
    console = (directory / 'console.log').read_text()
    validate_transfer(console)
    max_interval = {}
    for sample in stage_samples(directory / 'travel-ticks.csv'):
        stage = sample['stage']
        max_interval[stage] = max(max_interval.get(stage, 0), int(sample['interval_ns']))
    if require_map:
        _, boundary, controls = console.partition('UNBOUND_TRAVEL_REPLAY PASS distance=')
        if not boundary or 'Saving and pausing game...' in controls:
            raise ValueError('missing flight boundary or unexpected pause during map replay')
        receipt = (directory / 'map-result.txt').read_text()
        if receipt.strip() != ('PASS held map, M, default 200, higher slider 270, reopen 270, '
                               'tracking, held up, ground, reopen 200'):
            raise ValueError(f'Incomplete held-map replay: {receipt}')
        report += receipt
    # Tick work alone misses stalls during network dispatch between server ticks.
    return report.rstrip() + '\n' + ''.join(
        f'{stage} max_interval_ms={elapsed / 1e6:.3f}\n' for stage, elapsed in max_interval.items())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--map', action='store_true', help='exercise held map controls after flight')
    args = parser.parse_args()
    parent = ROOT / 'build' / 'gates' / 'phase5'
    parent.mkdir(parents=True, exist_ok=True)
    directory = Path(tempfile.mkdtemp(prefix='travel-replay-', dir=parent))
    print(f'Replay directory: {directory}', flush=True)
    command = ['./gradlew', '--no-daemon', '--console=plain', 'runReviewClient',
               '-Punbound.perf.travel=true', f'-PunboundReviewDir={directory.relative_to(ROOT)}']
    if args.map:
        command.append('-Punbound.perf.map=true')
    inputs = source_manifest()
    commit = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    provenance = {'command': command, 'git_sha': commit, 'source_manifest': inputs}
    (directory / 'inputs.json').write_text(json.dumps(provenance, indent=2))
    with (directory / 'console.log').open('w') as log:
        result = subprocess.run(command, cwd=ROOT, stdout=log, stderr=subprocess.STDOUT)
    if result.returncode or inputs != source_manifest():
        print(f'FAIL: client exit {result.returncode} or changed inputs. See {directory}')
        return 1
    try:
        print(validate(directory, require_map=args.map))
    except (OSError, ValueError, KeyError) as error:
        print(f'FAIL: {error}')
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
