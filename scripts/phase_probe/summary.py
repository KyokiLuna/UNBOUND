"""Summarize only complete ABBA BAAB runs. Report all fork medians and raw first calls separately."""
from pathlib import Path
from statistics import median
import sys


def summarize(root):
    per_fork = {}
    for i, variant in enumerate('ABBABAAB', 1):
        tag = str(i) + variant
        lines = (root / (tag + '.log')).read_text().splitlines()
        if [s for s in lines if s.startswith('checked=')] != ['checked=2000 eligible=1850', 'checked=2000 eligible=200']:
            raise ValueError('incomplete controls for ' + tag)
        if 'control checks passed' not in lines:
            raise ValueError('missing rejection checks for ' + tag)
        first, = [int(s.split('=')[1]) for s in lines if s.startswith('first-command-ns=')]
        per_fork.setdefault(('first-command', variant), []).append((first, 0))
        for label in ['mix', 'fallback', 'command']:
            data = [list(map(int, line.split(',')[1:])) for line in lines if line.startswith(label + ',')]
            if [r[0] for r in data] != list(range(-20, 15)):
                raise ValueError('incomplete batches for ' + tag)
            values = tuple(median(row[i] for row in data[20:]) / 2000 for i in [1, 2])
            per_fork.setdefault((label, variant), []).append(values)
    for key, rows in sorted(per_fork.items()):
        print(*key, 'median ns, bytes', *map(median, zip(*rows)), 'forks', rows)


if __name__ == '__main__':
    summarize(Path(sys.argv[1]))
