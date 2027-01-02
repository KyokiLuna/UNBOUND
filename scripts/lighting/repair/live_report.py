"""Read guarded private provider runs. Exact drains and uninstrumented timings are separate."""
from pathlib import Path
import re
from statistics import median
import sys

# The native Java arm is pinned to 1.20.1 and the fixtures in RepairProbe.inc.
# Per reconciliation: queued edges, actual SKY decreases and increases consumed.
SCENES = ((8960, 0, 17150), (6569, 2623, 18505), (4754, 22480, 39645),
          (9472, 8192, 0), (7744, 3072, 22648), (0, 0, 0))


def read(text, *, exact=False):
    lines = text.strip().splitlines()
    if not lines or 'ABORT:' in text:
        raise ValueError('missing or interrupted run')
    start = re.fullmatch(r'RAM guard admitted (\d+) MiB job with (\d+) MiB available after slab', lines[0])
    end = re.fullmatch(r'RAM guard minimum passing sample after slab (\d+) MiB', lines[-1])
    if (not start or int(start[1]) < 1280 or int(start[2]) < 3072 + int(start[1])
            or not end or int(end[1]) < 3072):
        raise ValueError('missing or insufficient D55 profile')
    if (re.findall(r'\[\s*(\d+) tests successful\s*\]', text) != ['1']
            or re.findall(r'\[\s*(\d+) tests failed\s*\]', text) != ['0']):
        raise ValueError('expected one successful repair test')

    rows = iter(re.findall(r'\b(?:DRAIN|PUBLISHED|REPAIR|NATIVE_CALLS|CLEARED)\b[^\n]*', text))
    samples = {}
    if exact and next(rows, None) != "CLEARED 15":
        raise ValueError("missing interrupted drain controls")
    for scene, (queued, minus, plus) in enumerate(SCENES):
        if exact:
            for i in range(2):
                if next(rows, None) != f'DRAIN {scene} {i} {minus} {plus}':
                    raise ValueError('wrong SKY drain')
        else:
            for i in range(64):
                for arm in (i % 2, 1 - i % 2):
                    row = next(rows, '').split()
                    if len(row) != 9 or row[:4] != ['REPAIR', str(scene), str(arm), str(i)]:
                        raise ValueError('missing pair or wrong order')
                    pre, total, cpu, allocated, edges = map(int, row[4:])
                    if not 0 < pre <= total or min(cpu, allocated) <= 0 or edges != queued:
                        raise ValueError('invalid timer, counter or repair work')
                    samples.setdefault((scene, arm), []).append((pre, total - pre, total, cpu, allocated))
        count = 4 if exact else 176
        calls = count if scene != 5 else 0
        offers = count if scene < 2 else 0
        native = count if scene in (0, 1, 4) else 0
        if next(rows, None) != f"NATIVE_CALLS {scene} {native}":
            raise ValueError("unexpected Zig calls")
        if next(rows, None) != f'PUBLISHED {scene} {calls} {offers} {queued}':
            raise ValueError('missing publication, wrong scene or compact dispatch')
    if next(rows, None) is not None:
        raise ValueError('extra probe rows')
    if exact:
        return None

    def summary(values):
        pre, drain, total, cpu, allocated = zip(*values, strict=True)
        return median(pre), median(drain), median(total), sorted(total)[60], median(cpu), median(allocated)

    return {key: summary(values) for key, values in samples.items()}


if __name__ == '__main__':
    paths = [Path(p).resolve() for p in sys.argv[1:]]
    if len(paths) != 4 or len(set(paths)) != 4:
        raise SystemExit('expected exact log and three distinct timing logs')
    read(paths[0].read_text(), exact=True)
    forks = [read(path.read_text()) for path in paths[1:]]
    print('scene arm prepare_ns drain_ns total_ns p95_ns cpu_ns caller_bytes')
    for scene in range(len(SCENES)):
        rows = [list(map(median, zip(*(fork[scene, arm] for fork in forks), strict=True))) for arm in (0, 1)]
        print(scene, 'java', *rows[0])
        print(scene, 'trial', *rows[1])
        print(scene, 'delta_pct', *(round(100*(b-a)/a, 2) if a else 'n/a' for a, b in zip(*rows, strict=True)))
