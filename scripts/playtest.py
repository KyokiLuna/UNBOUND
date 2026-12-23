#!/usr/bin/env python3
"""Read opt-in review telemetry. This diagnostic does not decide a gate."""
import argparse
import csv
import json
import math
from pathlib import Path
import statistics


def intervals(lines, session=1):
    rows = {}
    active = 1
    for line in lines:
        if 'UNBOUND_PLAY_SERVER ' in line:
            active = int(line.split('UNBOUND_PLAY_SERVER ', 1)[1])
        if active != session or 'UNBOUND_PLAY_TICKS ' not in line:
            continue
        start, *batch = line.split('UNBOUND_PLAY_TICKS ', 1)[1].split()
        if not 1 <= len(batch) <= 20:
            raise ValueError('invalid timing batch')
        for tick, sample in enumerate(batch, int(start)):
            epoch, elapsed, work = map(int, sample.split(','))
            if rows and tick != next(reversed(rows)) + 1:
                raise ValueError(f'discontinuous tick at {tick}')
            if (epoch != -1 and (epoch < 0 or epoch % 2)) or min(elapsed, work) <= 0:
                raise ValueError(f'invalid timing sample at {tick}')
            rows[tick] = epoch, elapsed, work
    return rows


def resume_epoch(lines):
    # Minecraft can briefly pause during loading, well before the actual handoff.
    epoch = None
    for line in lines:
        if 'UNBOUND_PLAY_VIEW ' in line:
            epoch = int(line.split('UNBOUND_PLAY_VIEW ', 1)[1].split()[1])
        if 'UNBOUND_REVIEW_READY:' in line:
            if epoch is None or epoch % 2 != 1:
                raise ValueError('missing observed review pause')
            return epoch + 1
    raise ValueError('review client has not confirmed readiness')


def summarize(rows, *, minimum_epoch=0):
    selected = [(elapsed, work) for epoch, elapsed, work in rows.values()
                if epoch >= minimum_epoch]
    if not selected:
        raise ValueError('no active ticks recorded in this window')
    elapsed, work = zip(*selected)
    n = len(selected)
    p95 = math.ceil(0.95 * n) - 1
    return dict(ticks=n, excluded=len(rows) - n, active_seconds=sum(elapsed) / 1e9,
                tps=n * 1e9 / sum(elapsed), median_work_ms=statistics.median(work) / 1e6,
                p95_work_ms=sorted(work)[p95] / 1e6, p95_interval_ms=sorted(elapsed)[p95] / 1e6,
                max_interval_ms=max(elapsed) / 1e6)


def verify_replay(rows, path):
    count = 0
    with path.open() as stream:
        for row in csv.DictReader(stream):
            tick = int(row['tick'])
            if tick not in rows or rows[tick][2] != int(row['work_ns']):
                raise ValueError(f'playtest observation disagrees at tick {tick}')
            count += 1
    if not count:
        raise ValueError('empty travel replay')
    return count


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('directory', type=Path)
    parser.add_argument('--session', type=int, default=1, help='integrated server number since launch')
    parser.add_argument('--replay', action='store_true', help='include setup and compare the automated travel CSV')
    args = parser.parse_args()
    with (args.directory / 'console.log').open() as stream:
        rows = intervals(stream, args.session)
    first = 0
    if not args.replay:
        with (args.directory / 'console.log').open() as stream:
            first = resume_epoch(stream)
    result = summarize(rows, minimum_epoch=first)
    if args.replay:
        result['matched_replay_ticks'] = verify_replay(rows, args.directory / 'travel-ticks.csv')
    print(json.dumps(result, indent=2))


if __name__ == '__main__':
    main()
