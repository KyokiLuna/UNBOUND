#!/usr/bin/env python3
"""Describe completed P5.8 write groups by UNBOUND noise call counts.

Run on validated generation reports or isolated UNBOUND diagnostics.
No acceptance verdict. Subgroups share the same process and cache history.
Margins are permitted minus observed. A negative value is the required
reduction. Strict RSS allows at most vanilla p95 minus one byte.
Individual overruns describe clusters in request order, not frame stalls.
"""
import argparse
import collections
import csv
import json
import statistics
import sys
from pathlib import Path

from gen_perf import RELEASE_GAP_NS, percentile95


def summarize(pairs):
    if len(pairs) != 200 or any(row['index'] != i for i, row in enumerate(pairs)):
        raise ValueError('Expected 200 measured requests in ordinal order')
    paired = 'vanilla' in pairs[0]
    sides = ('unbound', 'vanilla') if paired else ('unbound',)
    groups = collections.defaultdict(list)
    for row in pairs:
        if ('vanilla' in row) != paired:
            raise ValueError('Incomplete baseline')
        for side in sides:
            counters = row[side].get('resources')
            if (not isinstance(counters, dict) or any(type(counters.get(k)) is not int or counters[k] < 0
                    for k in ('cpu_ns', 'rss_bytes', 'io_bytes')) or counters['rss_bytes'] == 0):
                raise ValueError(f"Invalid {side} resource reading at request {row['index']}")
        u = row['unbound']
        key = (sum(u['private_noise_chunk_calls'].values()), sum(u['public_noise_chunk_calls'].values()))
        groups[key].append(row)

    # Break ties by ordinal. The ten slowest are separate from the p95 order statistic.
    slow = {r['index'] for r in sorted(pairs, key=lambda r: (-r['unbound']['ns'], r['index']))[:10]}

    def metrics(key, rows):
        times = [r['unbound']['ns'] for r in rows]
        resources = [r['unbound']['resources'] for r in rows]
        cpu = sum(r['cpu_ns'] for r in resources)
        rss = percentile95([r['rss_bytes'] for r in resources])
        io = sum(r['io_bytes'] for r in resources)
        excess_ms = excess_cpu_s = None
        above = longest = margin = None
        median_margin = mean_margin = cpu_margin = rss_margin = io_margin = None
        if paired:
            # Keep negative deltas when UNBOUND was faster.
            baseline = [r['vanilla']['ns'] for r in rows]
            excess_ms = (sum(times) - sum(baseline)) / 1e6
            reference_use = [r['vanilla']['resources'] for r in rows]
            cpu_margin = sum(r['cpu_ns'] for r in reference_use) - cpu
            excess_cpu_s = -cpu_margin / 1e9
            io_margin = sum(r['io_bytes'] for r in reference_use) - io
            rss_margin = percentile95([r['rss_bytes'] for r in reference_use]) - 1 - rss
            median_margin = (statistics.median(baseline) + RELEASE_GAP_NS - statistics.median(times)) / 1e6
            mean_margin = (sum(baseline) + len(rows) * RELEASE_GAP_NS - sum(times)) / (len(rows) * 1e6)
            margin = (percentile95(baseline) + RELEASE_GAP_NS - percentile95(times)) / 1e6
            above = longest = run = 0
            previous = -2
            for row, elapsed, reference in zip(rows, times, baseline):
                if elapsed - reference > RELEASE_GAP_NS:
                    above += 1
                    # A subgroup can omit intervening ordinals.
                    run = run + 1 if row['index'] == previous + 1 else 1
                    previous = row['index']
                    longest = max(longest, run)
        return dict(private_calls=key[0], public_calls=key[1], count=len(rows),
                    slowest_5pct_count=sum(r['index'] in slow for r in rows),
                    median_ms=statistics.median(times) / 1e6, p95_ms=percentile95(times) / 1e6,
                    mean_ms=statistics.mean(times) / 1e6, cpu_s=cpu / 1e9,
                    rss_p95_mib=rss / 2**20, io_mib=io / 2**20,
                    excess_ms=excess_ms, excess_cpu_s=excess_cpu_s,
                    above_gap_count=above, longest_above_gap_run=longest, p95_margin_ms=margin,
                    median_margin_ms=median_margin, mean_margin_ms=mean_margin,
                    cpu_margin_ns=cpu_margin, rss_p95_margin_bytes=rss_margin, io_margin_bytes=io_margin)

    totals = [metrics(('all', 'all'), pairs)]
    return totals + [metrics(key, groups[key]) for key in sorted(groups)]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('report', type=Path)
    parser.add_argument('--output', type=Path, help='Write a new CSV separately from supervisor logs')
    args = parser.parse_args()
    data = json.loads(args.report.read_text())
    if not data['complete'] or data['lifetime'] != 'write' or not data['groups']:
        parser.error('Expected a completed generation report')
    output = []
    for group in data['groups']:
        label = {k: group[k] for k in ('profile', 'mode', 'view_distance', 'simulation_distance')}
        output.extend(label | metrics for metrics in summarize(group['pairs']))

    def write_csv(stream):
        writer = csv.DictWriter(stream, fieldnames=list(output[0]))
        writer.writeheader()
        writer.writerows(output)

    if args.output:
        with args.output.open('x', newline='') as stream:
            write_csv(stream)
    else:
        write_csv(sys.stdout)


if __name__ == '__main__':
    main()
