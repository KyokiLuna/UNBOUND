"""Split a Linux smaps snapshot by HotSpot's logged heap reservation.

Diagnostic only. Use the same JVM's gc+heap+coops debug log and maximum
heap bytes. Never infer retained objects or a D34 result from residency.
"""
import argparse
from dataclasses import dataclass
from pathlib import Path
import re


@dataclass(frozen=True)
class Residency:
    heap_kib: int
    other_kib: int
    writable_kib: int


HEADER = re.compile(r'^([0-9a-f]+)-([0-9a-f]+) ([-r][-w][-x][ps]) [0-9a-f]+ [0-9a-f]+:[0-9a-f]+ \d+(?:\s.*)?$')
HEAP = re.compile(r'Heap address: (0x[0-9a-fA-F]+), size: (\d+) MB,')


def _areas(smaps):
    active = False
    last = 0
    for line in smaps.splitlines():
        if match := HEADER.fullmatch(line):
            lo, hi = (int(x, 16) for x in match.groups()[:2])
            if active or lo < last or hi <= lo:
                raise ValueError('Incomplete, overlapping or unordered memory maps')
            active = True
            last = hi
            access = match[3]
            counters = {}
        elif not active:
            raise ValueError('Missing memory map header')
        elif line.startswith(('Size:', 'Rss:')):
            key, amount, unit = line.split()
            if key in counters or unit != 'kB' or not amount.isdecimal():
                raise ValueError('Invalid or duplicate smaps field')
            counters[key] = int(amount)
        elif line.startswith('VmFlags:'):
            if counters.get('Size:', 0) * 1024 != hi - lo or 'Rss:' not in counters:
                raise ValueError('Missing or inconsistent smaps counters')
            if counters['Rss:'] > counters['Size:']:
                raise ValueError('Resident bytes exceed mapping')
            yield lo, hi, access, counters['Rss:']
            active = False
    if active:
        raise ValueError('Truncated smaps entry')


def measure(gc_log, smaps, max_bytes):
    """Count whole mappings, including shared archive pages inside the heap."""
    bounds = HEAP.findall(gc_log)
    if len(bounds) != 1 or max_bytes <= 0 or int(bounds[0][1]) << 20 != max_bytes:
        raise ValueError('Need one heap address with matching maximum')
    start = int(bounds[0][0], 16)
    end = start + max_bytes
    cursor = start
    heap = other = writable = 0
    for lo, hi, access, rss in _areas(smaps):
        if lo >= end or hi <= start:
            other += rss
            continue
        if lo != cursor or hi > end or access not in ('rw-p', '---p'):
            raise ValueError('Cannot assign entire mapping to a contiguous private Java heap')
        heap += rss
        if access == 'rw-p':
            writable += (hi - lo) // 1024
        cursor = hi
    if cursor != end:
        raise ValueError('Incomplete heap coverage')
    return Residency(heap, other, writable)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('gc_log', type=Path)
    parser.add_argument('smaps', type=Path)
    parser.add_argument('max_bytes', type=int)
    args = parser.parse_args()
    print(measure(args.gc_log.read_text(), args.smaps.read_text(errors='surrogateescape'), args.max_bytes))


if __name__ == '__main__':
    main()
