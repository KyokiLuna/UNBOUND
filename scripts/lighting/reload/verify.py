"""Verify the D172 Amplified lighting replay. These instrumented runs never yield a parity verdict."""
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import sys


def require_counts(values):
    if any(type(n) != int or n < 0 for n in values.values()):
        raise ValueError('Invalid counter')
    c = Counter(values)
    if c['full'] != c['air'] + c['other'] or c['air'] != c['completed']:
        raise ValueError('Missing full sections')
    if (c['observed'] != c['predicted'] or c['observed'] > 4095*c['air']
            or c['interior'] > min(2744*c['air'], c['observed'])):
        raise ValueError('Wrong appended work')
    if c['full']*4096 + c['observed'] + c['outside'] > c['skyPlus_other'] + c['skyPlus_target']:
        raise ValueError('Missing FIFO drain')


STREAMS = ('sky_sha256', 'sky_operations', 'sky_window')
EVENTS = tuple('sky_event_'+str(n) for n in range(1, 6))


def validate_row(row, enabled):
    require_counts(row['light_diag'])
    c = Counter(row['light_diag'])
    if c['eligible'] != c['air']*2744 or c['handled'] != enabled*c['eligible']:
        raise ValueError('Wrong interior dispatch')
    for i, key in enumerate(('skyPlus', 'skyMinus'), 1):
        if row['sky_event_'+str(i)] != c[key+'_other'] + c[key+'_target']:
            raise ValueError('Missing queue observation')
    if any(not re.fullmatch('[a-f0-9]{64}', row[k]) for k in STREAMS):
        raise ValueError('Missing SKY stream digest')
    if any(type(row[k]) != int or row[k] < 0 for k in EVENTS):
        raise ValueError('Invalid SKY event count')


def compare_row(control, active, enabled=True):
    validate_row(control, False)
    validate_row(active, enabled)
    for key in STREAMS + EVENTS:
        if control[key] != active[key]:
            raise ValueError('Different SKY stream '+key)
    left, right = (Counter(row['light_diag']) for row in (control, active))
    left.pop('handled', None)
    right.pop('handled', None)
    if left != right:
        raise ValueError('Different light counters')


def load(path):
    return json.loads(path.read_text())


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read(folder, mode):
    state = load(folder/'ready.json')
    raw = load(folder/'result.json')
    writing = mode == 'write'
    if (raw['complete'] is not True or raw['pid'] != state['pid'] or state['side'] != 'unbound'
            or raw['lifetime'] != ('write' if writing else 'reload')
            or raw['heap_max_bytes'] != 896 << 20 or not state['runtime_control']['production_mod_loaded']):
        raise ValueError(f'Wrong runtime {folder}')
    group, = raw['groups']
    operation = 'contiguous' if writing else 'reload'
    if ((group['profile'], group['mode'], group['view_distance'], group['simulation_distance'])
            != ('amplified', operation, 8, 5) or group['unbound']['seed'] != 0
            or len(group['warmup_pairs']) != 16 or len(group['pairs']) != 200):
        raise ValueError('Wrong benchmark settings')
    lines = (folder/'events.jsonl').read_text().splitlines()
    result = []
    for i, (row, line) in enumerate(zip(group['warmup_pairs']+group['pairs'], lines, strict=True)):
        entry = json.loads(line)
        ack = entry['ack']
        if (entry['n'] != i or ack['pid'] != raw['pid'] or ack['nonce'] != state['nonce']
                or ack['serial'] != i+1 or ack['state'] != 'completed'
                or ack['key'] != f'amplified/{operation}/8/5/{i}'):
            raise ValueError(f'Wrong acknowledgement {mode} {i}')
        r, c = divmod(231-i if mode in ('back', 'changed') and i >= 16 else i, 20)
        if (row['chunk_x'], row['chunk_z'], row['index']) != (16000+(19-c if r%2 else c), 16000+r, i-16):
            raise ValueError(f'Wrong route at {mode} {i}')
        sample = row['unbound']
        if sample['required_columns'] != 1 or sample['completed_columns'] != 1:
            raise ValueError('Incomplete FULL')
        if writing:
            if 'light_diag' in sample:
                raise ValueError('Instrumented writer')
        elif sample['generation_stage_calls'] or not 0 < sample['ns'] <= entry['end']-entry['start']+1_000_000:
            raise ValueError(f'Invalid reload at {i}')
        result.append(sample)
    if writing and not result[0]['generation_stage_calls']:
        raise ValueError('Missing fresh generation')
    return state['nonce'], result


def require_launch(folder, command, files):
    args, = (Path(arg[1:]) for arg in command if arg.startswith('@'))
    cfg = folder/'launch-inputs'/'launch.cfg'
    if (files != {str(args), str(cfg)} or args.parent != cfg.parent
            or [v for v in command if v.startswith('-Dfabric.dli.config=')] != ['-Dfabric.dli.config='+str(cfg)]
            or [v for v in command if v.startswith('-Xmx')] != ['-Xmx896m']
            or any(v in ('-cp','-classpath','--class-path') or v.startswith('--class-path=') for v in command)):
        raise ValueError('Unexpected reload command')
    flag, entries = args.read_text().splitlines()
    cp = entries.split(':')
    groups, = (line.strip().split('=',1)[1].split(':') for line in cfg.read_text().splitlines()
               if line.strip().startswith('fabric.classPathGroups='))
    first, second = (str(folder/'private'/name) for name in ('gametest','main'))
    if (flag != '-classpath' or cp[0] != first or second not in cp[1:3]
            or any(cp.count(name) != 1 or groups.count(name) != 1 for name in (first, second))):
        raise ValueError('Wrong private observer classpath')


def compiled(folder, command):
    private = folder/'private'
    files = load(private/'observed.json')['hashes']
    require_launch(folder, command, {name for name in files if Path(name).is_absolute()})
    hashes = {}
    for name, expected in files.items():
        p = Path(name)
        if p.is_absolute():
            if p.parent != folder/'launch-inputs':
                raise ValueError('Unexpected launch input')
        else:
            part = 'gametest' if 'perf' in p.parts or 'gametest' in p.parts else 'main'
            p = private/part/p
            hashes[name] = expected
        if digest(p) != expected:
            raise ValueError(f'Changed launch input {name}')
    names = {Path(n).name for n in hashes}
    if not {'Dense.class', 'GenerationLightQueue.class', 'CanonicalSkyDomainProviderMixin.class',
            'LightStorageNotificationsMixin.class', 'LightQueueMixin.class', 'NativeGenerationProbe.class'} <= names:
        raise ValueError('Missing observer classes')
    return hashes


def compare(modes, runs):
    enabled = modes[1] != 'repeat'
    total = Counter()
    failures = []
    differences = Counter()
    for i, (a, b) in enumerate(zip(*runs, strict=True)):
        # A malformed receipt must stop the comparison. Keep all mismatch positions
        # from well-formed receipts so publication and final state remain distinct.
        validate_row(a, False)
        validate_row(b, enabled)
        try:
            compare_row(a, b, enabled)
        except ValueError as error:
            failures.append((i, str(error)))
            differences.update(k for k in STREAMS+EVENTS if a[k] != b[k])
        if i < 16:
            continue
        c = Counter(b['light_diag'])
        total.update(c)
        total.update({k:b[k] for k in EVENTS})
        if c['eligible']:
            total['requests'] += 1
            total['with_decreases'] += int(c['skyMinus_other']+c['skyMinus_target'] > 0)
            total['with_exits'] += int(c['outside'] > 0)
    if not all(total[k] for k in ['eligible','with_decreases','with_exits','interior','sky_event_3','sky_event_5']):
        raise ValueError('Missing dispatch or publication evidence')
    print(modes, 'measured totals', {k:total[k] for k in ['requests','with_decreases','with_exits',
          'full','air','eligible','handled','observed','outside','interior', *EVENTS]})
    print(modes, 'differences including warmups', dict(differences), 'mismatches', failures, flush=True)
    return failures


def verify(root):
    profile = load(root/'profile.json')
    kernel = digest(root/'west.so')
    if profile['sources'][str(root/'west.so')] != kernel:
        raise ValueError('Kernel changed')
    nonce, _ = read(root/'write', 'write')
    seen = {nonce}
    failures = []
    primary = None
    for modes in [('control','repeat'), ('control','active'), ('back','changed')]:
        runs = []
        expected = None
        for mode in modes:
            path = root/mode
            command = load(path/'command.json')
            flag = '-Drepair.apply='+str(mode in ('active','changed')).lower()
            if [v for v in command if v.startswith('-Drepair.apply=')] != [flag]:
                raise ValueError('Incorrect dispatch mode')
            if (digest(path/'west.so') != kernel or
                    [v for v in command if v.startswith('-Drepair.library=')] != ['-Drepair.library='+str(path/'west.so')]):
                raise ValueError('Unrelated library')
            identity = compiled(path, command)
            common = {k:v for k,v in identity.items() if not Path(k).name.startswith('VanillaParityBenchmark')}
            if primary is not None and primary != common:
                raise ValueError('Observer changed across routes')
            primary = common
            if expected is not None and expected != identity:
                raise ValueError('Changed classes')
            expected = identity
            token, data = read(path, mode)
            if token in seen and mode != 'control':
                raise ValueError('Repeated runtime nonce')
            seen.add(token)
            runs.append(data)
        failures.extend(compare(modes, runs))
    if len(seen) != 6 or failures:
        raise ValueError(f'Incomplete or different SKY replay, {len(failures)} mismatched requests')
    print('All 216 requests matched per comparison, including publication')


if __name__ == '__main__':
    verify(Path(sys.argv[1]).resolve())
