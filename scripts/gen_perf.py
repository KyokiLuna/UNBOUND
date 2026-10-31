#!/usr/bin/env python3
"""P4.8: one fresh live FULL-chunk benchmark; never retry or resample a failing ratio."""
import json
import math
import os
from pathlib import Path
import shutil
import statistics
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'build' / 'gametest'
FAR_SECTOR = str((10**12 // 2**20) * 8)


def validate(data, *, started_epoch_ms):
    """Derive the verdict from all 200 raw matched pairs, not a claimed summary."""
    if data.get('format') != 1 or data.get('pipeline') != 'FULL' or data.get('warmup_pairs') != 16:
        raise ValueError('expected a FULL benchmark with 16 warm-up pairs')
    pid = data.get('pid')
    if type(pid) is not int or pid <= 0:
        raise ValueError('missing fresh Minecraft JVM identity')
    start, finish = data.get('started_epoch_ms'), data.get('finished_epoch_ms')
    if type(start) is not int or type(finish) is not int or start < started_epoch_ms or finish < start:
        raise ValueError('stale or incomplete benchmark timestamps')
    if data.get('logical_dimension') != 'unbound:overworld' or data.get('near_dimension') != 'unbound:testgenperfa' or data.get('far_dimension') != 'unbound:testgenperfb':
        raise ValueError('expected independent aliases of the canonical overworld generator')
    if type(data.get('near_seed')) is not int or data.get('near_seed') != data.get('far_seed'):
        raise ValueError('near and far worlds must use the same world seed')
    if data.get('near_frame') != {'sector_x': '0', 'sector_z': '0', 'y_sector': '0'}:
        raise ValueError('near world was not generated in the zero frame')
    if data.get('far_frame') != {'sector_x': FAR_SECTOR, 'sector_z': FAR_SECTOR, 'y_sector': '0'}:
        raise ValueError('far world was not generated at the specified 10^12 atlas tile')
    pairs = data.get('pairs')
    if not isinstance(pairs, list) or len(pairs) != 200:
        raise ValueError('expected exactly 200 measured pairs')
    near, far = [], []
    for i, pair in enumerate(pairs):
        sample = i + 16
        if not isinstance(pair, dict) or pair.get('index') != i or pair.get('chunk_x') != 256 + sample % 16 * 4 or pair.get('chunk_z') != 256 + sample // 16 * 4:
            raise ValueError(f'pair {i} is not the specified fresh matched chunk')
        if pair.get('first') != ('near' if i % 2 == 0 else 'far'):
            raise ValueError(f'pair {i} does not preserve alternating order')
        for name, values in (('near_ns', near), ('far_ns', far)):
            value = pair.get(name)
            if type(value) not in (int, float) or not math.isfinite(value) or value <= 0:
                raise ValueError(f'pair {i} has an invalid {name} latency')
            values.append(value)
    near_median, far_median = statistics.median(near), statistics.median(far)
    ratio = far_median / near_median
    summary = {'samples': 200, 'near_median_ns': near_median, 'far_median_ns': far_median, 'ratio': ratio, 'pid': pid}
    if not math.isfinite(ratio) or ratio > 1.10:
        raise ValueError(f'far/near FULL-generation median ratio {ratio:.6f} exceeds 1.10 (near {near_median / 1e6:.3f} ms, far {far_median / 1e6:.3f} ms)')
    return summary


def main():
    if '--vanilla-parity' in sys.argv[1:]:
        print('TODO: P5.8 matched vanilla generation and client wait benchmark is not implemented', flush=True)
        return 3
    parent = ROOT / 'build' / 'gates'
    parent.mkdir(parents=True, exist_ok=True)
    archive = Path(tempfile.mkdtemp(prefix='genperf-', dir=parent))
    result, report = RUN / 'gen-performance.json', RUN / 'junit.xml'
    result.unlink(missing_ok=True)
    report.unlink(missing_ok=True)
    world = RUN / 'world'
    try:
        if world.exists():
            shutil.rmtree(world)
        if world.exists():
            raise OSError(f'previous benchmark world still exists: {world}')
    except OSError as exc:
        print(f'FAIL: P4.8 cannot prepare a fresh benchmark world: {exc}; evidence: {archive}', flush=True)
        return 1
    started = time.time_ns() // 1_000_000
    cmd = ['./gradlew', 'runGametest', '--no-daemon', '--console=plain',
           *os.environ.get('UNBOUND_GRADLE_ARGS', '').split(), '-PunboundPhase=single', '-PunboundOnly=genPerformance']
    print(f'P4.8 archive: {archive}\n$ ' + ' '.join(cmd), flush=True)
    rc = subprocess.run(cmd, cwd=ROOT).returncode
    for source in (result, report):
        if source.exists():
            shutil.copy(source, archive / source.name)
    try:
        if rc != 0:
            raise ValueError(f'Minecraft benchmark invocation failed with exit {rc}')
        cases = [case for case in ET.parse(archive / report.name).iter('testcase')
                 if case.get('name', '').lower().endswith('.genperformance')]
        if len(cases) != 1 or any(cases[0].find(tag) is not None for tag in ('failure', 'error', 'skipped')):
            raise ValueError('genPerformance did not complete successfully')
        data = json.loads((archive / result.name).read_text())
        summary = validate(data, started_epoch_ms=started)
        (archive / 'summary.json').write_text(json.dumps(summary, indent=2) + '\n')
    except (OSError, ValueError, ET.ParseError) as exc:
        print(f'FAIL: P4.8 {exc}; evidence: {archive}', flush=True)
        return 1
    print(f"PASS: P4.8 200 FULL pairs; far/near median={summary['ratio']:.6f}; evidence: {archive}", flush=True)
    return 0


if __name__ == '__main__':
    sys.exit(main())
