"""Freeze signed server selections and compare the two native scheduler captures."""
import xml.etree.ElementTree as ET


SIGNED = 'logicalSignedBoundaryTravel'
SPACES = {'coordinates': 'unbound_test:crossing', 'nether': 'unbound:the_nether'}


def selection(path, space):
    lines = path.read_bytes().decode('utf-8').split('\n')
    if (len(lines) != 4 or any(len(a) < 3 or a[0] != '"' or a[-1] != '"' or '"' in a[1:-1]
                              for a in lines[1:]) or
            lines[0] != f'/execute in {space} run unbound tp ' + ' '.join(lines[1:])):
        raise ValueError(f'{path}: missing or inconsistent coordinate selection')
    return lines


def require_lifetimes(reports, method):
    for filename in ('GAMETEST_JUNIT_WRITE.xml', 'GAMETEST_JUNIT.xml'):
        cases = [case for case in ET.parse(reports / filename).iter('testcase')
                 if case.get('name', '').lower().split('.')[-1] == method.lower()]
        if len(cases) != 1 or any(cases[0].find(tag) is not None for tag in ('failure', 'error', 'skipped')):
            raise ValueError(f'{filename} requires exactly one passing {method}')


def signed_selections(folder):
    receipts = {}
    for index in range(8):
        y = None
        for suffix, space in SPACES.items():
            name = f'Crossing{index}.{suffix}'
            lines = selection(folder / name, space)
            if y is not None and y != lines[2]:
                raise ValueError(f'Nether scaling changed Y at {name}')
            y = lines[2]
            payload = '\n'.join(lines).encode('utf-8')
            if payload in receipts.values():
                raise ValueError(f'Duplicate signed route at {name}')
            receipts[name] = payload
    return receipts


TICK_SUFFIXES = ('ticks', 'reopened-ticks')


def tick_record(path, route):
    data = path.read_bytes()
    rows = data.decode('ascii').split('\n')
    if len(rows) != 10 or rows[0] != route or rows[-1] != '':
        raise ValueError(f'{path}: expected {route} and eight scheduled edits')
    deadline = None
    previous = -1
    for i, priority in enumerate(('NORMAL',) * 4 + ('EXTREMELY_LOW', 'HIGH', 'EXTREMELY_HIGH', 'LOW')):
        # Native BlockPos packs signed X/Z in 26 bits each, then Y in 12.
        # The second set of four edits sits four blocks above the tied set.
        x, z = divmod(i % 4, 2)
        key = ((x - 1) << 38) | (((z - 1) & 0x3ffffff) << 12) | (5 + i)
        fields = rows[i + 1].split(' ')
        if len(fields) != 4:
            raise ValueError(f'{path}: incomplete tick {i}')
        due, order = int(fields[1]), int(fields[3])
        if deadline is None:
            deadline = due
        if (not 10_000_000 <= due < 2**63 or not previous < order < 2**63
                or rows[i + 1] != f'{key} {deadline} {priority} {order}'):
            raise ValueError(f'{path}: wrong owner, deadline, priority or order at tick {i}')
        previous = order
    return data


def check_ticks(folder, *, writer=False):
    captures = {}
    for index in range(8):
        route = f'Crossing{index}'
        saved, reopened = (folder / f'{route}.{suffix}' for suffix in TICK_SUFFIXES)
        captures[saved.name] = tick_record(saved, route)
        if writer:
            if reopened.exists():
                raise ValueError(f'{route}: premature restart ticks')
        else:
            captures[reopened.name] = tick_record(reopened, route)
            if captures[reopened.name] != captures[saved.name]:
                raise ValueError(f'{route}: restart changed the scheduled edits')
    return captures


def signed_lifetime(world, reports, phase):
    folder = world / 'dimensions/unbound_test/crossing'
    if phase not in ('write', 'verify'):
        raise ValueError(f'Unexpected signed lifetime {phase}')
    captures = signed_selections(folder)
    captures.update(check_ticks(folder, writer=phase == 'write'))
    for name, payload in captures.items():
        target = reports / name
        if phase == 'write' or name.endswith('.reopened-ticks'):
            with target.open('xb') as stream:
                stream.write(payload)
        elif target.read_bytes() != payload:
            raise ValueError(f'Signed writer record changed during restart: {name}')


def require_signed(reports):
    require_lifetimes(reports, SIGNED)
    signed_selections(reports)
    check_ticks(reports)
