"""Check a packaged coordinate reader against a complete signed and checkerboard restart archive."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile

import checkerboard_replay as board
import coordinate_receipts as receipts
from density_copy import digest

ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT / 'scripts/fixtures/PackagedCoordinateReplay.java'
SUCCESS = 'Matched 52 selections and rejected 208 clipped fields and 156 clipped arguments'


def inputs(reports):
    names = {'GAMETEST_JUNIT_WRITE.xml', 'GAMETEST_JUNIT.xml'}
    names.update(f'Crossing{i}.{suffix}' for i in range(8) for suffix in (*receipts.SPACES, *receipts.TICK_SUFFIXES))
    for name in board.FIXTURES.values():
        names.update([f'{name}-saved.gz', f'{name}-reopened.gz'])
        for _, files in board.selection_groups(name):
            names.update(files)
    return {name: digest(reports / name) for name in sorted(names)}


def verification(before, reports):
    return dict(scope='packaged parser and scaling only', jar=before[0], fixture=before[1],
                driver=before[2], checkerboard=before[3], signed=before[4], selections=52,
                clipped_rejected=208, clipped_arguments_rejected=156, swapped_rejected=True,
                independent_swap_rejected=True, reports=str(reports))


def replay(jar, reports):
    if not jar.is_file():
        raise ValueError('Expected a packaged JAR')
    parent = ROOT / 'build/gates/phase5'
    parent.mkdir(parents=True, exist_ok=True)
    work = Path(tempfile.mkdtemp(prefix='packaged-coordinates-', dir=parent))
    print('Replay evidence', work, flush=True)
    sources = [jar, FIXTURE, Path(__file__), Path(board.__file__), Path(receipts.__file__)]
    before = [digest(p) for p in sources]
    manifest = inputs(reports)
    (work / 'inputs.json').write_text(json.dumps(manifest, indent=2) + '\n')
    receipts.require_signed(reports)
    for method in board.FIXTURES:
        board.require(reports, method)
    classes = work / 'classes'
    classes.mkdir()
    with (work / 'compile.log').open('w') as log:
        subprocess.run(['javac', '-proc:none', '-J-Xmx192m', '--release', '17', '-d', str(classes),
                        '-cp', str(jar), str(FIXTURE)], cwd=work, stdout=log, stderr=subprocess.STDOUT, check=True)

    def run(name, source, negative=False):
        with (work / (name + '.log')).open('w') as log:
            result = subprocess.run(['java', '-XX:ActiveProcessorCount=2', '-Xmx288m', '-cp',
                                     os.pathsep.join(map(str, (classes, jar))), FIXTURE.stem, str(source), str(jar)],
                                    cwd=work, stdout=log, stderr=subprocess.STDOUT)
        lines = (work / (name + '.log')).read_text().splitlines()
        if negative:
            if not result.returncode or not any('AssertionError: board-1 wrong scaled destination' in s for s in lines):
                raise RuntimeError('Swapped routes did not fail at the expected scale comparison')
        elif result.returncode or lines.count(SUCCESS) != 1:
            raise RuntimeError('Missing or failed coordinate reader in ' + str(work))

    run('read', reports)
    # Keep the return walk, fixed Y/Z and all quoted commands internally consistent.
    # Only the correspondence with the independently archived source is wrong.
    control = work / 'swapped'
    control.mkdir()
    swaps = {1: 2, 2: 1, 6: 7, 7: 6}
    replacements = {f'board-{i}.nether': f'board-{j}.nether' for i, j in swaps.items()}
    for name in manifest:
        if name.endswith(('.nether', '.coordinates')):
            (control / name).write_bytes((reports / replacements.get(name, name)).read_bytes())
    # D160 validates the absolute position after validating the entire walk.
    # Require this specific rejection, then challenge the packaged reader too.
    try:
        board.check_selections(control, 'board')
    except ValueError as error:
        if str(error) != 'board-1.nether: wrong position or noncanonical selection':
            raise RuntimeError('Unexpected independent route failure') from error
    else:
        raise RuntimeError('Swapped routes passed the independent position check')
    run('negative', control, negative=True)
    if inputs(reports) != manifest or [digest(p) for p in sources] != before:
        raise RuntimeError('Coordinate replay inputs changed')
    summary = verification(before, reports)
    (work / 'verified.json').write_text(json.dumps(summary, indent=2) + '\n')
    print(SUCCESS, flush=True)
    return work


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('jar', type=Path)
    parser.add_argument('reports', type=Path)
    arguments = parser.parse_args()
    replay(arguments.jar.resolve(strict=True), arguments.reports.resolve(strict=True))
