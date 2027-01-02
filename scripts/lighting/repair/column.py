"""Private D167 whole-column repair. Run under memory_reserve, see lighting/README.md."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
from statistics import median
import subprocess
import time


def read(text, samples, arm):
    if (arm not in (-1, 0, 1) or re.findall(r'\[\s*(\d+) tests successful\s*\]', text) != ['1']
            or re.findall(r'\[\s*(\d+) tests failed\s*\]', text) != ['0']
            or re.findall(r'^COLUMN_VERIFIED.*$', text, re.M) != [f'COLUMN_VERIFIED {arm} 107 {2 if arm==-1 else 64}']):
        raise ValueError('Invalid provider completion')
    if (len(samples) < 21 or any(not 0 < rss <= peak for _, rss, peak in samples)
            or any(a[0] >= b[0] for a, b in zip(samples, samples[1:]))):
        raise ValueError('Incomplete RSS sampling')
    drains = re.findall('^DRAIN.*$', text, re.M)
    lines = re.findall('^COLUMN .*$', text, re.M)
    if arm == -1:
        if lines or drains != [f'DRAIN 107 {i} 0 903929' for i in range(2)]:
            raise ValueError('Unexpected provider trace')
        return
    if drains or len(lines) != 64:
        raise ValueError('Timing arm must have exactly 64 samples without trace collection')
    rows = []
    for i, line in enumerate(lines):
        v, n, pre, total, cpu, allocated, edges = map(int, line.split()[1:])
        if (v, n) != (arm, i) or not 0 < pre < total or min(allocated, cpu) <= 0 or edges != 107*4352:
            raise ValueError(line)
        rows.append((pre, total-pre, total, cpu, allocated))
    rss = sorted(x[1] for x in samples)
    return [*map(median, zip(*rows)), sorted(x[2] for x in rows)[60],
            rss[(len(rss)*95-1)//100], max(x[2] for x in samples)]


def prepare(parent):
    from stage import stage, change
    src = Path(__file__).parent
    out = stage(parent, disabled=False)
    probe = out/'RepairProbe.java'
    template = probe.read_text()
    body = template[:template.index('class RepairProbe')] + 'class ColumnProbe {\n' + (src/'ColumnProbe.inc').read_text()
    compare = change(template[template.index('    private static void compare('):], 'base+80', 'base+HEIGHT+16')
    (out/'ColumnProbe.java').write_text(body + change(compare, 'base/16+4', 'base/16+SECTIONS'))
    probe.unlink()
    (out/'LiveRepair.java').write_text(change((src/'LiveRepair.java').read_text(), '[1<<20]', '[1<<22]'))
    (out/'RepairQueue.java').write_bytes((src/'RepairQueue.java').read_bytes())
    return out


def run(out, cp, kernel, tag, arm):
    args = ['java', '-XX:ActiveProcessorCount=2', '-Xmx384m', '-XX:+UseG1GC', '-XX:+ExitOnOutOfMemoryError',
            '-XX:MaxDirectMemorySize=16m', '-XX:MaxMetaspaceSize=120m', '-XX:ReservedCodeCacheSize=48m',
            '-Drepair.verify='+str(arm==-1).lower(), '-Drepair.library='+str(kernel), '-Dcolumn.arm='+str(arm),
            '-cp', str(out)+os.pathsep+cp, 'Check', 'worldgen.ColumnProbe']
    log = out/(tag+'.log')
    (out/(tag+'.json')).write_text(json.dumps(args))
    samples = []
    with log.open('xb') as f, subprocess.Popen(args, stdout=f, stderr=subprocess.STDOUT) as p:
        while p.poll() is None:
            try:
                status = Path(f'/proc/{p.pid}/status').read_text().splitlines()
            except (ProcessLookupError, FileNotFoundError):
                break
            data = {s.split(':')[0]:int(s.split()[1]) for s in status if s.startswith(('VmRSS:', 'VmHWM:'))}
            if len(data) == 2:
                samples.append((time.monotonic_ns(), data['VmRSS'], data['VmHWM']))
            time.sleep(.02)
    (out/(tag+'.rss')).write_text(json.dumps(samples))
    if p.returncode:
        raise RuntimeError(f'Java failed, see {log}')
    result = read(log.read_text(), samples, arm)
    print(tag, result, flush=True)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('parent', type=Path)
    parser.add_argument('classpath', type=Path)
    parser.add_argument('library', type=Path)
    parser.add_argument('--exact-only', action='store_true')
    args = parser.parse_args()
    out = prepare(args.parent.resolve())
    print(out, flush=True)
    kernel = args.library.resolve()/'correct.so'
    subprocess.run(['sha256sum', '--quiet', '-c', str(kernel.parent/'sources')], check=True)
    cp = args.classpath.read_text().strip()
    check = Path(__file__).resolve().parent.parent/'engine/Check.java'
    subprocess.run(['javac', '-J-Xmx256m', '-proc:none', '--release', '17', '-cp', cp, '-d', str(out),
                    *map(str, out.glob('*.java')), str(check)], check=True)

    def hashes():
        paths = [*out.glob('*.java'), *out.rglob('*.class'), kernel, Path(__file__), args.classpath, check]
        return {str(p):hashlib.sha256(p.read_bytes()).hexdigest() for p in paths}

    mark = hashes()
    (out/'sources.json').write_text(json.dumps(mark, indent=2))
    run(out, cp, kernel, 'exact', -1)
    if hashes() != mark:
        raise RuntimeError('Source drift during verification')
    if args.exact_only:
        return
    seen = [[], []]
    for k, arm in enumerate((0, 1, 1, 0, 1, 0)):
        seen[arm].append(run(out, cp, kernel, f'run{k}-{arm}', arm))
        if hashes() != mark:
            raise RuntimeError('Source drift during measurements')
    a, b = ([median(c) for c in zip(*items)] for items in seen)
    print('columns prep, drain, total, cpu ns, caller allocated bytes, p95 ns, p95 and peak KiB')
    print(a, b, [round((y/x-1)*100, 2) for x, y in zip(a, b)])


if __name__ == '__main__':
    main()
