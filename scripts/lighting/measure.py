"""One supervised sequential series of Java 17 and Zig lighting diagnostics."""
import hashlib
import json
from pathlib import Path
import statistics
import subprocess
import sys
import time

out = Path(sys.argv[1]).resolve()
longer = sys.argv[2:] == ["group-long"]
entry = "SkyGroup" if longer or sys.argv[2:] == ["group"] else "SkyBatch"
if sys.argv[2:] and entry != "SkyGroup":
    raise ValueError("unknown lighting experiment")
cp = (out / 'cp').read_text()
jar = out / 'libsky.so'
command = ['java', '-XX:ActiveProcessorCount=2', '-Xmx128m', '-XX:+UseSerialGC', '-cp', f'{out}:{cp}', entry]
if longer:
    command.insert(1, '-Dsky.longRun=true')
data = out / ('measurements-long' if longer else 'measurements')
warmups = [96, 512, 512, 96] if longer else [32] * 4
iterations = 128 if longer else 32
data.mkdir()
inputs = [out / 'SkyBatch.class', out / 'SkyBatch$Section.class', jar, out / 'cp']
if entry == 'SkyGroup':
    inputs.extend([out / 'SkyGroup.class', out / 'SkyGroup$Input.class'])


def hashes():
    return {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in inputs}


before = hashes()
results = {'java': [], 'zig': []}
oracle = None
for index, variant in enumerate(('java', 'zig', 'zig', 'java', 'zig', 'java', 'java', 'zig')):
    prefix = data / f'{index}-{variant}'
    log = prefix.with_suffix('.log')
    rss = []
    args = [*command, variant, str(jar)]
    with log.open('x') as dest, subprocess.Popen(args, stdout=dest, stderr=subprocess.STDOUT) as proc:
        while proc.poll() is None:
            try:
                for line in Path(f'/proc/{proc.pid}/status').read_text().splitlines():
                    if line.startswith('VmRSS:'):
                        rss.append(int(line.split()[1]) * 1024)
            except (FileNotFoundError, ProcessLookupError):
                pass
            time.sleep(.01)
        if proc.returncode:
            raise RuntimeError(f'See {log}')
    prefix.with_suffix('.json').write_text(json.dumps(dict(hashes=before, command=args, rss=rss)))
    rows = [list(map(int, s.split()[1:])) for s in log.read_text().splitlines() if s.startswith('sample ')]
    if [(r[0], r[1]) for r in rows] != [(i, j) for i in range(4) for j in range(-warmups[i], iterations)]:
        raise ValueError(f'incomplete samples {log}')
    signatures = [r[5] for r in rows]
    if oracle is not None and signatures != oracle:
        raise ValueError(f'wrong lighting signature {log}')
    oracle = signatures
    if len(rss) < 10 or hashes() != before:
        raise ValueError('too few RSS samples or different build')
    summaries = {}
    for scene in range(4):
        wall, cpu, alloc = zip(*(r[2:5] for r in rows if r[0] == scene and r[1] >= 0))
        summaries[scene] = [statistics.median(wall), sorted(wall)[(iterations * 95 - 1) // 100], statistics.median(cpu), statistics.median(alloc)]
    summaries['rss'] = [sorted(rss)[(len(rss) * 95 - 1) // 100], max(rss)]
    results[variant].append(summaries)
    print(prefix.name, summaries, flush=True)

for scene in (0, 1, 2, 3, 'rss'):
    for variant, samples in results.items():
        print('median', scene, variant, *map(statistics.median, zip(*(s[scene] for s in samples))))
