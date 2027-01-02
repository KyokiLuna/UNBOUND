"""D155 diagnostic. Check every fork, scene, result hash and counter before comparison."""
from pathlib import Path
from statistics import median
import sys


SCENES = (0, 3, 7, 2)


def compare(directory):
    hashes, arms = {}, {}
    for run in 'A1 B1 B2 A2 B3 A3 A4 B4'.split():
        lines = (directory / (run + '.log')).read_text().splitlines()
        if lines and lines[0].startswith('RAM guard admitted '):
            if not (lines[-1].startswith('RAM guard minimum passing sample after slab ')
                    and lines[-2].startswith('VM max KiB ')):
                raise ValueError('Interrupted run ' + run)
            lines = lines[1:-2]
        lines = iter(lines)
        compact = run.startswith('B')
        for scene in SCENES:
            rows = []
            for i in range(128):
                fields = next(lines, '').split()
                if len(fields) != 8 or fields[:3] != [str(compact).lower(), str(scene), str(i)]:
                    raise ValueError(f'{run} missing or out of order at {scene}/{i}')
                wall, cpu, allocated, copies, stamp = map(int, fields[3:])
                if min(wall, cpu) <= 0 or allocated < 0 or copies != 0:
                    raise ValueError(f'{run} invalid counter or VM copy at {scene}/{i}')
                if hashes.setdefault(scene, stamp) != stamp:
                    raise ValueError(f'{run} different drain result at {scene}/{i}')
                rows.append((wall, cpu, allocated))
            wall, cpu, allocation = zip(*rows)
            arms.setdefault((scene, compact), []).append(
                (median(wall), sorted(wall)[121], median(cpu), median(allocation), sum(allocation)))
        if next(lines, None) is not None:
            raise ValueError('Unexpected output ' + run)
    for scene in SCENES:
        before, after = [tuple(map(median, zip(*arms[scene, k]))) for k in (False, True)]
        print(scene, before, after, 'time deltas %', [round((after[i] / before[i] - 1) * 100, 2) for i in range(3)])


if __name__ == '__main__':
    compare(Path(sys.argv[1]))
