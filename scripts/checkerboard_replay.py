"""Audit saved and reopened checkerboard columns from CompactCoordinateGameTest."""
import argparse
import gzip
import hashlib
import shutil
import xml.etree.ElementTree as ET
import io
from pathlib import Path
import struct

# Both scale-zero fixtures have these three cells in this order. The player
# crosses X=10^(10^100), at Z=-10^(10^100)+one sector+8. Evaluate the
# signed phases independently without constructing either absolute address.
BIOMES = (b'minecraft:nether_wastes', b'minecraft:crimson_forest', b'minecraft:soul_sand_valley')
PERIOD = 16 * len(BIOMES)
POWER = pow(10, 10**100, PERIOD)
SECTOR = 131072
HEADER = struct.Struct('>iiii')
LENGTH = struct.Struct('>H')
BLOCK = struct.Struct('>IB')


FIXTURES = {'logicalcheckerboardfull': 'board', 'logicaltaggedcheckerboardfull': 'tagged_board'}


def selection_groups(name):
    for suffix, space in [('coordinates', 'unbound_test:valley/' + name), ('nether', 'unbound:the_nether')]:
        yield space, [f'{name}-{step}.{suffix}' for step in range(9)]


def archive_writer(world, reports):
    # Freeze writer files before the second process can change them.
    for name in FIXTURES.values():
        folder = world / 'dimensions/unbound_test/valley' / name
        source = folder / 'checkerboard-saved.gz'
        if source.is_file():
            shutil.copyfile(source, reports / f'{name}-saved.gz')
        for _, files in selection_groups(name):
            receipt = folder / files[0]
            if receipt.is_file():
                shutil.copyfile(receipt, reports / receipt.name)


def observations(world):
    for name in FIXTURES.values():
        folder = world / 'dimensions/unbound_test/valley' / name
        yield f'{name}-reopened.gz', folder / 'checkerboard-reopened.gz'
        for _, files in selection_groups(name):
            for filename in files[1:]:
                yield filename, folder / filename


def archive(world, reports):
    for filename, source in observations(world):
        if source.is_file():
            shutil.copyfile(source, reports / filename)


def check_selections(reports, name):
    # The two walks visit five poses each. This guards archive completeness
    # and order. Java and the independent clipboard reader check the values.
    for space, files in selection_groups(name):
        visits = {}
        fixed = None
        for step, filename in enumerate(files):
            path = reports / filename
            lines = path.read_text(encoding='utf-8').split('\n')
            if (len(lines) != 4 or any(len(a) < 3 or a[0] != '"' or a[-1] != '"' or '"' in a[1:-1]
                                       for a in lines[1:]) or
                    lines[0] != f'/execute in {space} run unbound tp ' + ' '.join(lines[1:])):
                raise ValueError(f'{path}: missing or inconsistent coordinate selection')
            if fixed is None:
                fixed = lines[2:]
            distance = min(step, 8 - step)
            if (fixed != lines[2:] or visits.setdefault(distance, lines[1]) != lines[1]
                    or len(set(visits.values())) != len(visits)):
                raise ValueError(f'{path}: inconsistent quarter-step return')


def require(reports, method):
    for filename in ('GAMETEST_JUNIT_WRITE.xml', 'GAMETEST_JUNIT.xml'):
        cases = [case for case in ET.parse(reports / filename).iter('testcase')
                 if case.get('name', '').lower().split('.')[-1] == method]
        if len(cases) != 1 or any(cases[0].find(tag) is not None for tag in ('failure', 'error', 'skipped')):
            raise ValueError(f'{filename} requires exactly one passing {method}')
    name = FIXTURES[method]
    check_selections(reports, name)
    reopened = reports / f'{name}-reopened.gz'
    check(reopened)
    compare(reopened, reports / f'{name}-saved.gz')


def check(path):
    with gzip.open(path, 'rb') as source, io.BufferedReader(source, 131072) as stream:
        check_columns(stream, path)


def check_columns(stream, path):
    states = cells = 0
    digest = hashlib.sha256()

    def take(size):
        data = stream.read(size)
        if len(data) != size:
            raise ValueError(f'{path}: truncated record at {stream.tell()}')
        digest.update(data)
        return data

    for x0 in (-16, 0):
        if HEADER.unpack(take(HEADER.size)) != (x0, 0, -2032, 2032):
            raise ValueError(f'{path}: unexpected chunk or window for X={x0}')
        for y in range(-2032, 2032):
            for z in range(16):
                for x in range(x0, x0 + 16):
                    state, _ = BLOCK.unpack(take(BLOCK.size))
                    if state > states:
                        raise ValueError(f'{path}: skipped palette index at {(x, y, z)}')
                    if state == states:
                        states += 1
                    if (x | y | z) & 3:
                        continue
                    index = (POWER + x) // 16 + (-POWER + SECTOR + z) // 16
                    expected = BIOMES[index % len(BIOMES)]
                    length, = LENGTH.unpack(take(LENGTH.size))
                    actual = take(length)
                    if actual != expected:
                        raise ValueError(f'{path}: biome at {(x, y, z)} is {actual!r}, expected {expected!r}')
                    cells += 1
    for _ in range(states):
        length, = LENGTH.unpack(take(LENGTH.size))
        if not take(length):
            raise ValueError(f'{path}: empty block palette entry')
    if stream.read(1):
        raise ValueError(f'{path}: trailing column data')
    print(path, 'cells', cells, 'states', states, 'bytes', stream.tell(), 'sha256', digest.hexdigest())


def compare(candidate, reference):
    offset = 0
    with gzip.open(candidate, 'rb') as current, gzip.open(reference, 'rb') as previous:
        while True:
            a, b = current.read(65536), previous.read(65536)
            if a != b:
                first = next((i for i, pair in enumerate(zip(a, b)) if pair[0] != pair[1]), min(len(a), len(b)))
                raise ValueError(f'column data differs at decompressed byte {offset + first}')
            if not a:
                break
            offset += len(a)
    print('Both column captures match exactly.')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('candidate', type=Path)
    parser.add_argument('--reference', type=Path, help='same fixture and seed, prior build')
    args = parser.parse_args()
    check(args.candidate)
    if args.reference:
        compare(args.candidate, args.reference)


if __name__ == '__main__':
    main()
