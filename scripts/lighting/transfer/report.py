"""Summarize one complete D150 consecutive run. Times are ns per 256 sections."""
from pathlib import Path
from statistics import median
import sys


def read(folder):
    fingerprints = {}
    stats = {}
    for tag in 'A1 B1 B2 A2 B3 A3 A4 B4'.split():
        borrowed = tag[0] == 'B'
        lines = iter((folder / (tag + '.log')).read_text().splitlines())
        for scene in (0, 3, 7):
            samples = []
            for i in range(128):
                fields = next(lines, '').split()
                if len(fields) != 8 or fields[:3] != ['ROW', str(scene), str(i)]:
                    raise ValueError(f'{tag}: wrong sample order or incomplete data at {scene}/{i}')
                stamp, elapsed, cpu, allocated, copies = map(int, fields[3:])
                if stamp != fingerprints.setdefault(scene, stamp):
                    raise ValueError(f'{tag}: changed span fingerprint at {scene}/{i}')
                if min(elapsed, cpu) <= 0 or allocated < 0 or not (0 <= copies <= (256 if borrowed else 0)):
                    raise ValueError(f'{tag}: invalid counter at {scene}/{i}')
                if allocated:
                    print('allocated', tag, scene, i, allocated)
                samples.append((elapsed, cpu, allocated, copies))
            if next(lines, '') != f'VERIFIED {scene} {str(borrowed).lower()}':
                raise ValueError(f'{tag}: missing final byte and event checks')
            elapsed, cpu, allocated, copies = zip(*samples)
            # Nearest-rank p95 is the 122nd value out of 128.
            row = median(elapsed), sorted(elapsed)[121], median(cpu), sum(allocated), sum(copies)
            print(tag, scene, *row)
            stats.setdefault((scene, borrowed), []).append(row)
        if next(lines, None) is not None:
            raise ValueError(f'{tag}: unexpected trailing data')
    return stats


if __name__ == '__main__':
    stats = read(Path(sys.argv[1]))
    for scene in (0, 3, 7):
        arms = []
        for borrowed in (False, True):
            elapsed, p95, cpu, allocated, copies = zip(*stats[scene, borrowed])
            arms.append((median(elapsed), median(p95), median(cpu), sum(allocated), sum(copies)))
        a, b = arms
        print('scene', scene, a, b, 'time deltas %', [round(100 * (b[i]/a[i] - 1), 2) for i in range(3)])
