"""Audit the complete offline queue replays, including both controls' drain identities."""
from pathlib import Path
from statistics import median
import sys


def read(path):
    lines = [line.split() for line in Path(path).read_text().splitlines()]
    if len(lines) != 24:
        raise ValueError("expected 12 alternating pairs")
    by_arm = {'true': [], 'false': []}
    signatures = set()
    for i, fields in enumerate(lines):
        arm, index, *values = fields
        if arm != ('false', 'true', 'true', 'false')[i % 4] or int(index) != i // 2:
            raise ValueError("wrong pair order")
        elapsed, cpu, allocated, words, events, digest, checks = map(int, values)
        if min(elapsed, cpu, words, events) <= 0 or allocated < 0 or words > events * 2:
            raise ValueError("invalid measurements")
        if arm == 'false' and words != 2 * events:
            raise ValueError("bad reference queue size")
        signatures.add((events, digest, checks))
        by_arm[arm].append((elapsed, cpu, allocated, words))
    signature, = signatures
    summary = []
    for arm in ('false', 'true'):
        columns = list(zip(*by_arm[arm], strict=True))
        if len(set(columns[-1])) != 1:
            raise ValueError("queue shape changed")
        summary.append(tuple(median(column) for column in columns))
    return signature, summary


if __name__ == '__main__':
    if len(sys.argv) != 4 or len({Path(p).resolve() for p in sys.argv[1:]}) != 3:
        raise SystemExit("three fresh JVM logs required")
    results = [read(path) for path in sys.argv[1:]]
    signature, = {s for s, _ in results}
    print("events and signatures", signature)
    for _, trial in results:
        print("Java followed by hybrid", trial)
    for col, metric in enumerate(('ns', 'cpu_ns', 'allocated_bytes', 'stored_words')):
        a, b = [median(trial[arm][col] for _, trial in results) for arm in range(2)]
        print(metric, a, b, round((b - a) * 100 / a, 2) if a else 'undefined')
