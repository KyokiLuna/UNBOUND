"""Freeze signed server selections and compare the two native scheduler captures."""
from base64 import urlsafe_b64encode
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


def executed(report, method):
    cases = [case for case in ET.parse(report).iter('testcase')
             if case.get('name', '').lower().split('.')[-1] == method.lower()]
    if not cases:
        return False
    if len(cases) != 1 or any(cases[0].find(tag) is not None for tag in ('failure', 'error', 'skipped')):
        raise ValueError(f'{report.name} requires exactly one passing {method}')
    return True


def require_lifetimes(reports, method):
    for filename in ('GAMETEST_JUNIT_WRITE.xml', 'GAMETEST_JUNIT.xml'):
        if not executed(reports / filename, method):
            raise ValueError(f'{filename} requires exactly one passing {method}')


def _signed_bytes(value):
    bits = value.bit_length() if value >= 0 else (~value).bit_length()
    return value.to_bytes(1 + bits // 8, 'big', signed=True)


def _dense(value):
    payload = _signed_bytes(value)
    return b'\0' + len(payload).to_bytes(2, 'big') + payload


def _writer_block(value):
    """Finite P5.1 writer only. Derive radix subtrees by slicing a Python integer."""
    width = abs(value).bit_length()
    if width <= 4096:
        return _dense(value)
    seen = {}

    def span(bits, length):
        key = (length, bits)
        if key in seen:
            return b'\4' + _dense(seen[key])
        seen[key] = len(seen)
        size = _dense(length)
        if bits == 0 or bits == (1 << length) - 1:
            return (b'\1' if bits else b'\0') + size
        if length <= 256:
            page = _signed_bytes(bits)
            return b'\2' + size + bytes([len(page)]) + page
        low = 1 << ((length - 1).bit_length() - 1)
        return b'\3' + size + span(bits % (1 << low), low) + span(bits >> low, length - low)

    return (b'\1' if value > 0 else b'\2') + span(abs(value), width)


def _crc32c(data):
    crc = 0xffffffff
    for byte in data:
        crc ^= byte
        for _ in range(8):
            crc = (crc >> 1) ^ (0x82f63b78 if crc & 1 else 0)
    return (crc ^ 0xffffffff).to_bytes(4, 'big')


def _writer_axis(units):
    """The writer poses and both scaled horizontal axes are exact multiples of 1/32."""
    block, remainder = divmod(units, 32)
    if abs(block).bit_length() <= 192:
        whole, fraction = divmod(abs(units), 32)
        magnitude = f'{whole}.{fraction * 3125:05d}'.rstrip('0').rstrip('.')
        return ('-' if units < 0 else '') + magnitude
    return _compact_axis(_writer_block(block), remainder)


def _compact_axis(encoded_floor, remainder):
    # A negative coordinate has a positive residual above its floor.
    payload = bytearray(encoded_floor + b'\0' + _dense(0))
    digits = f'{remainder * 3125:05d}'
    start = 0
    while start < len(digits):
        end = start + 1
        while end < len(digits) and digits[start] == digits[end]:
            end += 1
        if digits[start] != '0':
            payload.extend(b'\1' + _dense(start + 1) + _dense(end + 1) + bytes([int(digits[start])]))
        start = end
    payload.append(0)
    return 'ub1_' + urlsafe_b64encode(payload + _crc32c(payload)).rstrip(b'=').decode('ascii')


def googolplex_axis(sign, offset_units, scaled):
    """Board poses use signed 10^(10^100) plus a local offset in thirty-seconds."""
    # (10^E)/8 = 125 * 10^(E-3). Only the local offset can supply a fraction.
    coefficient = sign * (125 if scaled else 1)
    exponent = 10 ** 100 - (3 if scaled else 0)
    floor, remainder = divmod(offset_units, 32)
    encoded = b'\4' + b''.join(_dense(n) for n in (coefficient, exponent, floor, 1))
    return _compact_axis(encoded, remainder)


def selection_bytes(space, tokens):
    axes = [f'"{token}"' for token in tokens]
    command = f'/execute in {space} run unbound tp ' + ' '.join(axes)
    return '\n'.join([command, *axes]).encode('ascii')


def expected_signed():
    """Calculate the eight signed login poses and their Nether partners without the mod."""
    records = {}
    for edge, magnitude in enumerate((1 << 63, 1 << 4096, 10 ** 4120, (1 << 65538) - 1)):
        for side, sign in enumerate((1, -1)):
            # Start one block below the signed boundary. The last writer step adds 1/4 on X.
            start = sign * magnitude - 1
            for suffix, space in SPACES.items():
                scale = 8 if suffix == 'nether' else 1
                units = ((32 * start + 8) // scale, 32 * start, 32 * start // scale)
                name = f'Crossing{2 * edge + side}.{suffix}'
                records[name] = selection_bytes(space, map(_writer_axis, units))
    return records


def signed_selections(folder):
    expected = expected_signed()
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
            if payload != expected[name]:
                raise ValueError(f'Wrong signed position or noncanonical selection at {name}')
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
    # The default invocation has no --only list. The filtered XML records what actually ran.
    writer = executed(reports / 'GAMETEST_JUNIT_WRITE.xml', SIGNED)
    if phase == 'verify' and executed(reports / 'GAMETEST_JUNIT.xml', SIGNED) != writer:
        raise ValueError(f'{SIGNED} must execute in both server lifetimes')
    if not writer:
        return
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
