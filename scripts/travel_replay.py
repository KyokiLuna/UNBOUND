#!/usr/bin/env python3
"""Run the opt-in P5.1 integrated client and retain tick data in a new disposable world."""
import csv
import json
from pathlib import Path
import subprocess
import sys
import tempfile

from gen_perf import ROOT, source_manifest


def validate(directory):
    report = (directory / 'travel-result.txt').read_text()
    if not report.startswith('PASS distance='):
        raise ValueError(report)
    with (directory / 'travel-ticks.csv').open() as stream:
        samples = list(csv.DictReader(stream))
    stages = []
    counts = {}
    previous = None
    for sample in samples:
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
    return report


def main():
    parent = ROOT / 'build' / 'gates' / 'phase5'
    parent.mkdir(parents=True, exist_ok=True)
    directory = Path(tempfile.mkdtemp(prefix='travel-replay-', dir=parent))
    print(f'Replay directory: {directory}', flush=True)
    command = ['./gradlew', '--no-daemon', '--console=plain', 'runReviewClient',
               '-Punbound.perf.travel=true', f'-PunboundReviewDir={directory.relative_to(ROOT)}']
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
        print(validate(directory))
    except (OSError, ValueError, KeyError) as error:
        print(f'FAIL: {error}')
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
