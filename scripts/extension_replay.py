"""Retain the registered patch writer's raw placement plans and writes across both servers."""
import json
import shutil
import xml.etree.ElementTree as ET

from coordinate_receipts import require_lifetimes
from density_copy import digest, distinct_fields
import extension_inventory

METHOD = 'genRegisteredExtensionPatchFull'
ARCHIVE = 'extension-restart'
INVENTORY = 'extension-inventory.json'
RECORDS = {'board-flora', 'board-fungi', 'board-mushrooms', 'board-pillars', 'board-vines',
           'ember-mushrooms', 'embers', 'fire', 'glowstone', 'patch', 'springs'}
FILES = {f'extension-{name}.txt' for name in RECORDS} | {INVENTORY}
WRITE = 'GAMETEST_JUNIT_WRITE.xml'
VERIFY = 'GAMETEST_JUNIT.xml'


def validate(folder):
    inventory = json.loads((folder / INVENTORY).read_text(encoding='utf-8'), object_pairs_hook=distinct_fields)
    extension_inventory.verify_registered(inventory)
    extension_inventory.verify_patch((folder / 'extension-patch.txt').read_text(encoding='utf-8').splitlines())


def fingerprints(folder):
    if {p.name for p in folder.glob('extension-*')} != FILES:
        raise ValueError('incomplete or unexpected extension records')
    hashes = {}
    for name in sorted(FILES):
        path = folder / name
        if path.is_symlink() or not path.is_file() or not path.stat().st_size:
            raise ValueError(f'missing or empty extension record {name}')
        hashes[name] = digest(path)
    return hashes


def snapshot(reports):
    return {'reports': str(reports.resolve()), WRITE: digest(reports / WRITE),
            'files': fingerprints(reports / ARCHIVE)}


def lifetime(world, reports, phase, writer):
    """Detect the executed case even on the unfiltered run. Freeze bytes before restarting."""
    filename = WRITE if phase == 'write' else VERIFY
    cases = [case for case in ET.parse(reports / filename).iter('testcase')
             if case.get('name', '').lower().split('.')[-1] == METHOD.lower()]
    folder = reports / ARCHIVE
    if not cases and writer is None and not folder.exists() and not any(world.glob('extension-*')):
        return None
    if len(cases) != 1:
        raise ValueError(f'{filename} requires exactly one {METHOD}')
    source = fingerprints(world)
    if phase == 'write':
        folder.mkdir()
        for name in sorted(FILES):
            shutil.copyfile(world / name, folder / name)
        writer = snapshot(reports)
        if writer['files'] != source:
            raise ValueError('extension records changed while archiving')
        validate(folder)
        return writer

    require_lifetimes(reports, METHOD)
    if writer is None or writer != snapshot(reports) or source != writer['files']:
        raise ValueError('extension writer evidence changed across restart')
    with (folder / 'verified.json').open('x', encoding='utf-8') as output:
        json.dump({**writer, VERIFY: digest(reports / VERIFY)}, output, indent=2, sort_keys=True)


def require(reports):
    require_lifetimes(reports, METHOD)
    folder = reports / ARCHIVE
    receipt = json.loads((folder / 'verified.json').read_text(encoding='utf-8'), object_pairs_hook=distinct_fields)
    if receipt != {**snapshot(reports), VERIFY: digest(reports / VERIFY)}:
        raise ValueError('registered extension archive changed after verification')
    validate(folder)
