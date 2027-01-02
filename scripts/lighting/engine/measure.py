"""Read one D146 paired lighting JVM log captured by the Linux RAM guard."""
import argparse
from pathlib import Path
import re
from statistics import median


def read_probe(text, short=False, borrowed=False, spans=False):
    """Validate one alternating sweep. Correctness runs return no statistics."""
    rows = text.strip().splitlines()
    if not rows or 'ABORT:' in text:
        raise ValueError('missing or interrupted run')
    start = re.fullmatch(r'RAM guard admitted (\d+) MiB job with (\d+) MiB available after slab', rows[0])
    end = re.fullmatch(r'RAM guard minimum passing sample after slab (\d+) MiB', rows[-1])
    peak = 808 if short else 888
    if (not start or int(start[1]) < peak or int(start[2]) < 3072 + int(start[1])
            or not end or int(end[1]) < 3072):
        raise ValueError('missing or insufficient D55 profile')
    if (re.findall(r'\[\s*(\d+) tests successful\s*\]', text) != ['1']
            or re.findall(r'\[\s*(\d+) tests failed\s*\]', text) != ['0']):
        raise ValueError('expected one successful engine test')

    markers = re.findall(r'\bBORROWED\b[^\n]*', text)
    if markers != (['BORROWED scratch=7504'] if borrowed else []):
        raise ValueError('wrong transfer mode or scratch capacity')
    if spans and not borrowed:
        raise ValueError('expected borrowed layers with the compressed queue')
    records = iter(re.findall(r'\b(?:SPANS|EVENTS|RESULT|COMPARED)\b[^\n]*', text))
    samples = {}
    # Each additional warmup or measurement adds 16 calls in each mixed
    # scene. The fixture setup, single event capture and edits stay fixed.
    extra = 0 if short else (32 + 64 - 2) * 16
    calls = 0
    for scene, (events, base_calls) in enumerate(zip((20394, 256, 0, 32768, 0), (207, 16, 0, 208, 16))):
        if spans and scene in (0, 3) and next(records, None) != f'SPANS drained={events}':
            raise ValueError(f'missing compressed queue drain in scene {scene}')
        if next(records, None) != f'EVENTS {scene} {events}':
            raise ValueError(f'wrong ordered event count or scene {scene}')
        for i in range(2 if short else 64):
            for variant in (i % 2, 1 - i % 2):
                fields = next(records, '').split()
                if len(fields) != 8 or fields[:4] != ['RESULT', str(scene), str(variant), str(i)]:
                    raise ValueError(f'incomplete pair or wrong order at scene {scene}, iteration {i}')
                scan, total, cpu, allocated = map(int, fields[4:])
                if not 0 < scan <= total or cpu <= 0 or allocated <= 0:
                    raise ValueError('invalid timing or unavailable counter')
                samples.setdefault((scene, variant), []).append((scan, total - scan, total, cpu, allocated))
        calls += base_calls + (extra if scene in (0, 3) else 0)
        if next(records, None) != f'COMPARED {scene} cumulative calls={calls}':
            raise ValueError(f'incomplete light comparison or wrong Zig dispatch count at scene {scene}')
    if next(records, None) is not None:
        raise ValueError('extra engine records')
    if short:
        return None

    def summarize(batch):
        scan, drain, total, cpu, allocated = zip(*batch)
        # Nearest rank p95 of 64 complete sweeps.
        return median(scan), median(drain), median(total), sorted(total)[60], median(cpu), median(allocated)

    return {key: summarize(batch) for key, batch in samples.items()}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('log', type=Path)
    parser.add_argument('--exact', action='store_true', help='check the short correctness run only')
    parser.add_argument('--borrowed', action='store_true', help='require the D150 borrowed layer probe')
    parser.add_argument('--spans', action='store_true', help='require D155 compressed queue reads')
    args = parser.parse_args()
    try:
        report = read_probe(args.log.read_text(), short=args.exact, borrowed=args.borrowed, spans=args.spans)
    except ValueError as error:
        parser.error(str(error))
    if report is None:
        print('Checked five scenes, 53,418 ordered events and 447 Zig calls. Timing excluded.')
    else:
        print('scene variant scan_ns drain_ns total_ns total_p95_ns cpu_ns thread_bytes')
        for (scene, variant), stats in report.items():
            print(scene, 'hybrid' if variant else 'java', *stats)
