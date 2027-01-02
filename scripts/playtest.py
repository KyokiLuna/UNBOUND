#!/usr/bin/env python3
"""Read opt-in review telemetry. This diagnostic does not decide a gate."""
import argparse
from bisect import bisect_left
from collections import defaultdict
import csv
import json
import math
from pathlib import Path
import statistics

from travel_replay import stage_samples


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
    selected = [(tick, elapsed, work) for tick, (epoch, elapsed, work) in rows.items()
                if epoch >= minimum_epoch]
    if not selected:
        raise ValueError('no active ticks recorded in this window')
    ticks, elapsed, work = zip(*selected)
    longest = elapsed.index(max(elapsed))
    n = len(selected)
    p95 = math.ceil(0.95 * n) - 1
    p95_work = sorted(work)[p95]
    return dict(ticks=n, excluded=len(rows) - n, active_seconds=sum(elapsed) / 1e9,
                tps=n * 1e9 / sum(elapsed), median_work_ms=statistics.median(work) / 1e6,
                p95_work_ms=p95_work / 1e6, p95_interval_ms=sorted(elapsed)[p95] / 1e6,
                p95_work_margin_ms=(50_000_000 - p95_work) / 1e6,
                work_over_50ms=sum(t > 50_000_000 for t in work),
                max_interval_ms=elapsed[longest] / 1e6, longest_interval_tick=ticks[longest],
                work_at_longest_interval_ms=work[longest] / 1e6)


def observed_tick(rows, sample):
    tick = int(sample['tick'])
    if tick not in rows or rows[tick][2] != int(sample['work_ns']):
        raise ValueError(f'playtest observation disagrees at tick {tick}')
    return tick


def verify_replay(rows, path):
    count = 0
    with path.open() as stream:
        for row in csv.DictReader(stream):
            observed_tick(rows, row)
            count += 1
    if not count:
        raise ValueError('empty travel replay')
    return count


def replay_timing(rows, path):
    """Join the route to the independent server clock. Never charge map controls to flight."""
    stages = defaultdict(dict)
    active_epoch = None
    for sample in stage_samples(path):
        tick = observed_tick(rows, sample)
        stage = sample['stage']
        epoch = rows[tick][0]
        if stage != 'SPAWN':
            if active_epoch is None:
                active_epoch = epoch
            if epoch < 0 or epoch != active_epoch:
                raise ValueError(f'pause crossed active replay at tick {tick}')
        stages[stage][tick] = rows[tick]
    return {stage: summarize(ticks) for stage, ticks in stages.items()}


def presentation_intervals(lines, session, minimum_epoch, *, by_stage=False):
    frames = defaultdict(list)
    expected = previous = 0
    stage = 'BOOT'
    for line in lines:
        if 'UNBOUND_PLAY_STAGE ' in line:
            stage = line.split('UNBOUND_PLAY_STAGE ', 1)[1].strip()
        if 'UNBOUND_PLAY_FRAMES ' not in line:
            continue
        server, epoch, index, *durations = map(int, line.split('UNBOUND_PLAY_FRAMES ', 1)[1].split())
        if server != session:
            continue
        if (index != expected or epoch < previous or epoch % 2 or
                not 1 <= len(durations) <= 120 or min(durations) <= 0):
            raise ValueError(f'invalid presentation batch at {index}')
        expected += len(durations)
        previous = epoch
        if epoch >= minimum_epoch:
            frames[stage if by_stage else epoch].extend(durations)
    return frames


def process_memory(samples):
    """VmHWM includes transient resident peaks between observations, including setup."""
    resident = []
    observed_peak = 0
    for row in samples:
        rss = row.get('rss', {})
        current, high = rss.get('VmRSS'), rss.get('VmHWM')
        if type(current) is not int or type(high) is not int or not 0 < current <= high:
            raise ValueError('missing or inconsistent Linux RSS counters')
        resident.append(current * 1024)
        observed_peak = max(observed_peak, high * 1024)
    if not resident:
        raise ValueError('no process memory samples')
    return dict(samples=len(resident), observed_peak_bytes=observed_peak,
                p95_rss_bytes=sorted(resident)[math.ceil(.95 * len(resident)) - 1],
                within_4_gib_observed=observed_peak <= 4 * 1024**3)


def pacing(ns):
    if not ns:
        raise ValueError('no active buffer presentations')
    values = sorted(ns)
    n = len(values)
    # Mean duration of the slowest 1% converted to FPS.
    tail = values[-math.ceil(n / 100):]
    return dict(intervals=n, seconds=sum(values) / 1e9, fps=n * 1e9 / sum(values),
                median_ms=statistics.median(values) / 1e6,
                p95_ms=values[math.ceil(.95*n)-1] / 1e6, p99_ms=values[math.ceil(.99*n)-1] / 1e6,
                max_ms=values[-1] / 1e6, one_percent_low_fps=len(tail) * 1e9 / sum(tail),
                over_budget=sum(t * 60 > 1_000_000_000 for t in values))


def periods(lines, samples, hz, session):
    """Join ticks and half-second process samples without charging pauses to play."""
    first = resume_epoch(lines)
    ticks = defaultdict(dict)
    for tick, row in intervals(lines, session).items():
        if row[0] >= first:
            ticks[row[0]][tick] = row

    views = defaultdict(list)
    current = 0
    previous = None
    for line in lines:
        if 'UNBOUND_PLAY_SERVER ' in line:
            current = int(line.split('UNBOUND_PLAY_SERVER ', 1)[1])
        if current != session or 'UNBOUND_PLAY_VIEW ' not in line:
            continue
        stamp, epoch, fps, view, simulation = map(int, line.split('UNBOUND_PLAY_VIEW ', 1)[1].split())
        if previous and (stamp < previous[0] or epoch not in (previous[1], previous[1]+1)):
            raise ValueError('missing pause transition or clock moved backwards')
        previous = stamp, epoch
        views[epoch].append((stamp, fps, view, simulation))

    if hz <= 0:
        raise ValueError('missing process clock rate')
    samples = [s for s in samples if s['ready']]
    times = [s['ms'] for s in samples]
    for a, b in zip(samples, samples[1:]):
        if b['ms'] <= a['ms'] or b['mono'] <= a['mono'] or b['cpu'] < a['cpu']:
            raise ValueError('invalid process sample order')
    result = []
    for epoch, frames in views.items():
        if epoch not in ticks:  # The menu can unpause after the last server tick.
            continue
        # End an open period at its last known view. A server restart or
        # logout may leave a long gap without further observations.
        start = frames[0][0]
        end = views[epoch+1][0][0] if epoch+1 in views else frames[-1][0]
        window = samples[bisect_left(times, start):bisect_left(times, end)]
        report = dict(epoch=epoch, start_ms=start, end_ms=end,
                      distances=sorted(set(f[2:] for f in frames)), samples=len(window))
        report['timing'] = summarize(ticks[epoch])
        # The FPS counter at the instant of resume still reflects the menu.
        fps = [f[1] for f in frames if f[0] - start >= 1000]
        if fps:
            report['median_sampled_fps'] = statistics.median(fps)
        if len(window) >= 2:
            lo, hi = window[0], window[-1]
            rss = sorted(r['rss']['VmRSS'] * 1024 for r in window)
            report.update(resource_seconds=(hi['mono']-lo['mono']) / 1e9,
                          cpu_seconds=(hi['cpu']-lo['cpu']) / hz,
                          p95_rss_bytes=rss[math.ceil(.95*len(rss))-1], peak_sampled_rss_bytes=rss[-1])
            for key in ('read_bytes', 'write_bytes'):
                report[key] = hi['io'][key] - lo['io'][key]
                if report[key] < 0:
                    raise ValueError('decreasing process I/O counter')
        result.append(report)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('directory', type=Path)
    parser.add_argument('--session', type=int, default=1, help='integrated server number since launch')
    parser.add_argument('--memory', action='store_true', help='include observed whole-process RSS from play.jsonl')
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--replay', action='store_true', help='include setup and compare the automated travel CSV')
    mode.add_argument('--periods', action='store_true', help='join human play intervals with play.jsonl samples')
    args = parser.parse_args()
    with (args.directory / 'console.log').open() as stream:
        lines = [line for line in stream if line.endswith('\n') and
                 ('UNBOUND_PLAY_' in line or 'UNBOUND_REVIEW_READY:' in line)]
    rows = intervals(lines, args.session)
    first = 0 if args.replay else resume_epoch(lines)
    result = summarize(rows, minimum_epoch=first)
    frames = presentation_intervals(lines, args.session, first)
    if frames:
        result['presentation'] = pacing([ns for batch in frames.values() for ns in batch])
        result['presentation_by_epoch'] = {epoch: pacing(batch) for epoch, batch in frames.items()}
    if args.memory:
        with (args.directory / 'play.jsonl').open() as stream:
            result['process_memory'] = process_memory(json.loads(line) for line in stream if line.endswith('\n'))
    if args.periods:
        hz = json.loads((args.directory / 'inputs.json').read_text())['tick_hz']
        with (args.directory / 'play.jsonl').open() as stream:
            samples = (json.loads(line) for line in stream if line.endswith('\n'))
            result['periods'] = periods(lines, samples, hz, args.session)
    if args.replay:
        if frames and any('UNBOUND_PLAY_STAGE ' in line for line in lines):
            stages = presentation_intervals(lines, args.session, first, by_stage=True)
            result['presentation_by_stage'] = {name: pacing(batch) for name, batch in stages.items()}
        timing = replay_timing(rows, args.directory / 'travel-ticks.csv')
        result['timing_by_stage'] = timing
        result['matched_replay_ticks'] = sum(s['ticks'] + s['excluded'] for s in timing.values())
    print(json.dumps(result, indent=2))


if __name__ == '__main__':
    main()
