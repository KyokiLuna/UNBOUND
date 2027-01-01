"""Freeze the signed server writer's selections for the independent X11 reader."""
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


def signed_lifetime(world, reports, phase):
    folder = world / 'dimensions/unbound_test/crossing'
    for name, payload in signed_selections(folder).items():
        target = reports / name
        if phase == 'write':
            with target.open('xb') as stream:
                stream.write(payload)
        elif target.read_bytes() != payload:
            raise ValueError(f'Signed writer selection changed during restart: {name}')


def require_signed(reports):
    require_lifetimes(reports, SIGNED)
    signed_selections(reports)
