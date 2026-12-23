#!/usr/bin/env python3
"""Run the additional D35 native fixtures. Only a verifier shares a writer's save."""
from pathlib import Path
import tempfile

from memory_reserve import ReserveError
from run_gametest import ROOT, archive_report, gradle

CASES = {
    'logicalPortalWalkingAtSignedDistances': ('single',),
    'logicalPortalRetainsSubUlpResidual': ('write', 'verify'),
    'd35NormalSkyIslandBehavior': ('write', 'verify'),
    'd35AmplifiedSkyIslandBehavior': ('write', 'verify'),
    # Compact portal dimension selection requires one exact selector in a fresh single lifetime.
    'logicalPortalWalkingAtGoogolplex': ('single',),
    'logicalPortalWalkingAtColdGoogolplex': ('single',),
}


def run(parent, name, phases):
    directory = parent / name
    directory.mkdir()
    for phase in phases:
        raw = directory / f'{phase}-raw.xml'
        status, skipped = gradle(phase, name, runtime=directory / 'runtime', report=raw)
        valid = archive_report(raw, directory / f'{phase}.xml', skipped, required=[name])
        if status or not valid:
            print(f'FAIL: {name} {phase} in {directory}', flush=True)
            return False
        print(f'PASS: {name} {phase}', flush=True)
    return True


def main():
    base = Path(ROOT) / 'build' / 'gates' / 'phase5'
    base.mkdir(parents=True, exist_ok=True)
    parent = Path(tempfile.mkdtemp(prefix='d35-', dir=base))
    print(f'D35 archive: {parent}', flush=True)
    try:
        failures = [name for name, phases in CASES.items() if not run(parent, name, phases)]
    except ReserveError as error:
        print(f'ABORT: D35 stopped without starting another case: {error}', flush=True)
        return 125
    if failures:
        print(f'FAIL: {failures}')
        return 1
    print('PASS: all additional D35 portal and sky island lifetimes')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
