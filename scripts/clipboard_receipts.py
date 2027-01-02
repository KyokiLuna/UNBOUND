"""Bind one named-code X11 diagnostic to a frozen P5.1 restart archive."""
import json
from pathlib import Path
import secrets
import shutil
import xml.etree.ElementTree as ET

import checkerboard_replay as board
import coordinate_receipts as signed
from density_copy import digest
import packaged_coordinate_replay as packaged

ROOT = Path(__file__).resolve().parents[1]
SUITE = 'dev.kyoki.unbound.client.IsolatedClipboardTest'
METHOD = 'exactSelectionSurvivesNativeClipboardAndIndependentReader(Path)'
VARIABLES = ('UNBOUND_SIGNED_RECEIPTS', 'UNBOUND_BOARD_RECEIPTS', 'UNBOUND_TAGGED_BOARD_RECEIPTS')
ROUTES = ([f'Crossing{i}' for i in range(8)] +
          [f'{board_name}-{step}' for board_name in ('board', 'tagged_board') for step in range(9)])
SELECTIONS = [f'{route}.{space}' for route in ROUTES for space in ('coordinates', 'nether')]
MARKERS = [f'Independent X11 {name} XYZ and axes, server receipts true' for name in SELECTIONS]
REQUIRED = (
    'Independent X11 non-ASCII mutations rejected 6',
    'Independent X11 product positions 12, readbacks 48, owners 4',
    'Independent X11 signed diagonal traces 8, positions 272, readbacks 1088',
    'Independent X11 scaled chart positions 64, readbacks 256',
    'Independent X11 signed owner positions 48',
    'Reopened X11 edits 48 across 24 signed owners',
    'Independent X11 End board positions 60, readbacks 240',
    'Independent X11 End center positions 96, readbacks 384',
    'Independent X11 chunk and page edge selections 80',
    'Independent X11 command and parser round trip at 65535 bytes',
    'Independent X11 command and parser round trip at 65536 bytes',
    'Independent X11 command and parser round trip at 65537 bytes',
    # Pinned fixture lengths. A change here requires checking the exact wire
    # text and the independent readbacks on both sides of each threshold.
    'Independent X11 large selection axis 2 characters 279304',
    'Independent X11 large selection axis -1 characters 279408',
    'Independent X11 large selection axis 2 characters 1217185',
    'Independent X11 large selection axis -1 characters 1217289',
    'Independent X11 clipboard unchanged after a missed inspection',
    'Independent X11 skipped retired formatter and verified exact replacement',
    'Independent X11 stale placement and superseded block rejected, entity inspection characters 70325',
    'Independent X11 inspection with control characters and literal escapes 186',
    'Independent X11 inspection with control characters and literal escapes 70365',
)


def require_xml(path, token):
    root = ET.parse(path).getroot()
    cases = root.findall('testcase')
    if (root.tag != 'testsuite' or root.get('name') != SUITE or root.get('tests') != '1'
            or len(root.findall('.//testcase')) != 1
            or any(root.get(key) != '0' for key in ('skipped', 'errors', 'failures'))
            or any(root.find('.//' + key) is not None for key in ('skipped', 'error', 'failure'))
            or len(cases) != 1 or cases[0].get('classname') != SUITE or cases[0].get('name') != METHOD
            or len(root.findall('system-out')) != 1):
        raise ValueError('Expected exactly one successful private clipboard test')
    lines = root.findtext('system-out').splitlines()
    if [line for line in lines if line.startswith('Independent X11 run ')] != ['Independent X11 run ' + token]:
        raise ValueError('Missing or stale X11 run identifier')
    if [line for line in lines if 'server receipts' in line] != MARKERS:
        raise ValueError('Expected all 52 real server selections in order')
    for marker in REQUIRED:
        if lines.count(marker) != 1:
            raise ValueError('Missing or repeated X11 check ' + marker)


def sources():
    paths = [ROOT / name for name in (
        'build.gradle', 'gradle.properties', 'scripts/clipboard/run.py', 'scripts/clipboard/isolated.gradle',
        'scripts/clipboard/IsolatedClipboardTest.java', 'scripts/clipboard_receipts.py', 'scripts/density_copy.py',
        'scripts/checkerboard_replay.py', 'scripts/coordinate_receipts.py', 'scripts/packaged_coordinate_replay.py')]
    for tree in ('src/main', 'src/test', 'src/perf'):
        paths.extend(path for path in (ROOT / tree).rglob('*') if path.is_file())
    return {str(path.relative_to(ROOT)): digest(path) for path in sorted(paths)}


def replay(reports, work, display, launch):
    frozen = work / 'server'
    frozen.mkdir()
    manifest = packaged.inputs(reports)
    for name in manifest:
        shutil.copyfile(reports / name, frozen / name)
    if packaged.inputs(frozen) != manifest:
        raise RuntimeError('Archive changed during capture')
    before = sources()
    record = dict(reports=str(reports), inputs=manifest, sources=before, nonce=secrets.token_hex(16))
    evidence = work / 'inputs.json'
    evidence.write_text(json.dumps(record, sort_keys=True, indent=2) + '\n')
    token = digest(evidence)
    signed.require_signed(frozen)
    for method in board.FIXTURES:
        board.require(frozen, method)

    xml = work / 'xml'

    def run(env):
        env.update({key: str(frozen) for key in VARIABLES})
        env['UNBOUND_CLIPBOARD_RUN'] = token
        with (work / 'gradle.log').open('x') as log:
            launch(env, xml, log)

    display(run)
    report = xml / ('TEST-' + SUITE + '.xml')
    require_xml(report, token)
    if (digest(evidence) != token or packaged.inputs(reports) != manifest
            or packaged.inputs(frozen) != manifest or sources() != before):
        raise RuntimeError('X11 replay inputs changed')
    summary = dict(scope='named X11 diagnostic only', selections=len(SELECTIONS),
                   inputs_sha256=token, xml_sha256=digest(report))
    pending = work / 'verified.json.tmp'
    with pending.open('x') as stream:
        stream.write(json.dumps(summary, indent=2) + '\n')
    pending.rename(work / 'verified.json')
