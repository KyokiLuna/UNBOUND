"""Join P5.1 and P5.2 to packaged, X11 and rendered P5.13 readers. Never a complete phase verdict."""
import argparse
from contextlib import contextmanager
import hashlib
import json
import re
import os
from pathlib import Path
import secrets
import subprocess
import tempfile

from clipboard import stage, units
import clipboard_receipts as native
from density_copy import digest, distinct_fields
import gate
import gen_perf
import packaged_coordinate_replay as packaged

ROOT = Path(__file__).resolve().parents[1]
GATES = ('M4', 'P5.1', 'P5.2')
TOKEN = 'UNBOUND_CLIPBOARD_BUILD'


def read(path):
    return json.loads(path.read_text(), object_pairs_hook=distinct_fields)


def publish(path, record):
    if path.exists():
        raise FileExistsError(path)
    pending = path.with_suffix('.pending')
    with pending.open('x') as out:
        json.dump(record, out, sort_keys=True, indent=2)
        out.write('\n')
    pending.rename(path)


def build():
    sources = gen_perf.source_manifest()
    for pattern in ('scripts/*.py', 'scripts/clipboard/*.*', 'scripts/fixtures/PackagedCoordinateReplay.java'):
        for path in ROOT.glob(pattern):
            if path.is_file():
                sources[str(path.relative_to(ROOT))] = digest(path)
    classes = {}
    for tree in ('classes/java', 'resources'):
        for name in ('main', 'gametest'):
            base = ROOT / 'build' / tree / name
            files = {str(p.relative_to(ROOT)): digest(p) for p in base.rglob('*') if p.is_file()}
            if not files:
                raise ValueError(f'Missing compiled {tree}/{name}')
            classes.update(files)
    review = ROOT / 'build/classes/java/review'
    for file in [*review.rglob('*.class'), stage.BASE / 'clipboard-classpath.txt']:
        classes[str(file.relative_to(ROOT))] = digest(file)
    if not (review / 'dev/kyoki/unbound/review/ClipboardSelections.class').is_file():
        raise ValueError('Compile the review helper before the server stage')
    sha = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    return dict(sha=sha, sources=sources, classes=classes, jar=digest(stage.production_jar(ROOT)))


def begin(work):
    path = work / 'build.json'
    publish(path, dict(work=str(work), build=build(), nonce=secrets.token_hex(16)))
    return digest(path)


def require_build(work, token):
    path = work / 'build.json'
    if digest(path) != token:
        raise ValueError('Different clipboard build receipt')
    record = read(path)
    if record['work'] != str(work) or record['build'] != build():
        raise ValueError('Different revision, sources, compiled classes, resources or production JAR')


def launch_files(folder, phase, frozen):
    if not frozen or any(digest(Path(name)) != expected for name, expected in frozen.items()):
        raise ValueError('Missing or changed frozen launch inputs')
    return {name: digest(folder / f'{phase}-{name}') for name in ('launch.json', 'gameplay-command.json')}


def require_classpath(plan, command):
    arg = stage.one(s[1:] for s in command if s.startswith('@'))
    expected = [str(ROOT / 'build' / kind / name) for name in ('gametest', 'main')
                for kind in ('classes/java', 'resources')]
    if (any(s in ('-cp', '-classpath', '--class-path') or s.startswith('--class-path=') for s in command)
            or arg not in plan['frozen_inputs'] or plan['classpath'][:4] != expected
            or Path(arg).read_text().splitlines() != ['-classpath', os.pathsep.join(plan['classpath'])]):
        raise ValueError('Unexpected GameTest classpath')


@contextmanager
def lifetime(folder, phase, token, plan):
    """Capture the actual isolated Java launch on either side of its process lifetime."""
    path = folder / f'{phase}-bound.json'
    previous = folder / 'write-bound.json'
    if phase not in ('write', 'verify') or path.exists() or (phase == 'verify') != previous.exists():
        raise ValueError('Missing, repeated or out-of-order GameTest lifetime')
    require_build(folder.parent, token)
    unit_hash = units.require(folder.parent, token)
    if phase == 'verify' and read(previous).get('units') != unit_hash:
        raise ValueError('Unit evidence changed between server lifetimes')
    frozen = plan['frozen_inputs']
    files = launch_files(folder, phase, frozen)
    writer = digest(previous) if phase == 'verify' else None
    yield
    require_build(folder.parent, token)
    if units.require(folder.parent, token) != unit_hash:
        raise ValueError('Unit evidence changed during server execution')
    if launch_files(folder, phase, frozen) != files:
        raise ValueError('GameTest launch changed during execution')
    publish(path, dict(build=token, phase=phase, units=unit_hash, files=files, frozen=frozen, writer=writer,
                       console=digest(folder / f'{phase}-console.log')))


def snapshot(work, token):
    require_build(work, token)
    reports = stage.one(p for p in work.glob('gametest-*') if p.is_dir() and not p.name.endswith('-launch'))
    folder = reports.with_name(reports.name + '-launch')
    previous = None
    lifetimes = {}
    unit_hash = units.require(work, token)
    for phase in ('write', 'verify'):
        path = folder / f'{phase}-bound.json'
        record = read(path)
        if (record['build'] != token or record['phase'] != phase or record['writer'] != previous
                or record.get('units') != unit_hash
                or record['files'] != launch_files(folder, phase, record['frozen'])
                or record['console'] != digest(folder / f'{phase}-console.log')):
            raise ValueError(f'Invalid {phase} GameTest record')
        previous = lifetimes[phase] = digest(path)
    logs = {name: digest(work / (name.replace('.', '_') + '.log')) for name in ('GAMETEST_RUN', *GATES)}
    return dict(build=token, lifetimes=lifetimes, reports=reports.name, units=unit_hash,
                inputs=packaged.inputs(reports), logs=logs)


def seal(work, token):
    publish(work / 'server.json', snapshot(work, token))


def require_server(work):
    record = read(work / 'server.json')
    if record != snapshot(work, record['build']):
        raise ValueError('Changed restart archive or gate reports')
    return work / record['reports']


def run_checks(work, token):
    checks = gate.gate_defs.meta_for(5) + gate.gate_defs.PHASES[5]
    selected = [item for item in checks if item[0] in GATES]
    if tuple(item[0] for item in selected) != GATES:
        raise ValueError('Unexpected clipboard prerequisites')
    if TOKEN in os.environ:
        raise ValueError('Unexpected inherited clipboard build')
    units.prepare(work, token)
    require_build(work, token)
    units.require(work, token)
    os.environ[TOKEN] = token
    try:
        results = gate.evaluate(selected, str(work), extra_pre=True, stop_on_failure=True)
    finally:
        del os.environ[TOKEN]
    return len(results) == len(GATES) and all(r['status'] == gate.PASS for r in results)


def server(work):
    work.mkdir(exist_ok=True)
    if any(work.iterdir()):
        raise ValueError('Expected an empty run directory')
    binding = begin(work)
    if not run_checks(work, binding):
        raise RuntimeError('Clipboard prerequisite failed')
    seal(work, binding)


def run_packaged(reports, work):
    dest = packaged.replay(stage.production_jar(ROOT), reports)
    summary = read(dest / 'verified.json')
    if (summary['jar'] != read(work / 'build.json')['build']['jar'] or summary['reports'] != str(reports)
            or read(dest / 'inputs.json') != packaged.inputs(reports)):
        raise ValueError('Unexpected parser inputs')
    return [dest / name for name in ('inputs.json', 'compile.log', 'read.log', 'negative.log', 'verified.json')]


def run_native(reports, work):
    from clipboard import run
    dest = Path(tempfile.mkdtemp(prefix='native-clipboard-', dir=work))
    native.replay(reports, dest, run.private_display, run.clipboard_test)
    record = read(dest / 'inputs.json')
    if record['reports'] != str(reports) or record['inputs'] != packaged.inputs(reports):
        raise ValueError('Unexpected X11 inputs')
    return [dest / 'inputs.json', dest / 'verified.json', dest / 'gradle.log',
            dest / 'xml' / ('TEST-' + native.SUITE + '.xml'), *sorted((dest / 'server').iterdir())]


def prerequisites(work, mode):
    reports = require_server(work)
    server_hash = digest(work / 'server.json')
    package_hash = None
    if mode == 'native':
        path = work / 'package.json'
        record = read(path)
        if (record['mode'] != 'package' or record['server'] != server_hash or not record['files']
                or any(digest(Path(p)) != value for p, value in record['files'].items())):
            raise ValueError('Changed package replay or unrelated server')
        package_hash = digest(path)
    return reports, server_hash, package_hash


def reader(work, mode):
    run = {'package': run_packaged, 'native': run_native}[mode]
    out = work / (mode + '.json')
    if out.exists():
        raise FileExistsError(out)
    reports, server_hash, package_hash = prerequisites(work, mode)
    paths = run(reports, work)
    files = {str(p): digest(p) for p in paths}
    if not files or len(files) != len(paths) or prerequisites(work, mode) != (reports, server_hash, package_hash):
        raise ValueError('Empty evidence, duplicates or changed reader inputs')
    publish(out, dict(mode=mode, server=server_hash, package=package_hash, files=files))
    print('Bound', mode, 'replay to', work / 'server.json', flush=True)


def selection_bytes(reports, manifest, native_hash):
    lines = [native_hash.encode('ascii')]
    for name in native.SELECTIONS:
        raw = (reports / name).read_bytes()
        if (hashlib.sha256(raw).hexdigest() != manifest[name] or b'\r' in raw
                or len(raw.split(b'\n')) != 4 or not all(raw.split(b'\n'))):
            raise ValueError('Changed or incomplete selection ' + name)
        lines.extend((name.encode('ascii'), raw))
    return b'\n'.join(lines) + b'\n'


def require_files(record, parent, prefix, names):
    folder = stage.one({Path(name).parent for name in record['files'] if Path(name).name == 'verified.json'})
    if (folder.parent != parent or not folder.name.startswith(prefix) or folder.resolve() != folder
            or record['files'] != {str(folder / name): digest(folder / name) for name in names}):
        raise ValueError('Missing, unrelated or changed reader files')
    return folder


def bound_inputs(work):
    reports, server_hash, package_hash = prerequisites(work, 'native')
    manifest = read(work / 'server.json')['inputs']
    package = read(work / 'package.json')
    parser = require_files(package, stage.BASE, 'packaged-coordinates-',
                           ('inputs.json', 'compile.log', 'read.log', 'negative.log', 'verified.json'))
    sources = [read(work / 'build.json')['build']['jar'], digest(packaged.FIXTURE), digest(Path(packaged.__file__)),
               digest(Path(packaged.board.__file__)), digest(Path(packaged.receipts.__file__))]
    if (package['package'] is not None or read(parser / 'inputs.json') != manifest
            or read(parser / 'verified.json') != packaged.verification(sources, reports)
            or (parser / 'read.log').read_text().splitlines().count(packaged.SUCCESS) != 1
            or 'AssertionError: board-1 wrong scaled destination' not in (parser / 'negative.log').read_text()):
        raise ValueError('Wrong packaged replay or missing negative control')

    record = read(work / 'native.json')
    if (record['mode'], record['server'], record['package']) != ('native', server_hash, package_hash):
        raise ValueError('Unrelated native replay')
    xml = 'xml/TEST-' + native.SUITE + '.xml'
    folder = require_files(record, work, 'native-clipboard-',
                           ['inputs.json', 'verified.json', 'gradle.log', xml, *('server/' + n for n in manifest)])
    frozen = read(folder / 'inputs.json')
    token = digest(folder / 'inputs.json')
    native.require_xml(folder / xml, token)
    if (frozen['reports'] != str(reports) or frozen['inputs'] != manifest or frozen['sources'] != native.sources()
            or not re.fullmatch('[0-9a-f]{32}', frozen['nonce']) or packaged.inputs(folder / 'server') != manifest
            or read(folder / 'verified.json') != dict(scope='named X11 diagnostic only', selections=52,
                                                       inputs_sha256=token, xml_sha256=digest(folder / xml))):
        raise ValueError('Wrong native clipboard replay')
    return selection_bytes(reports, manifest, digest(work / 'native.json'))


def rendered_record(work, folder, peak):
    from clipboard import rendered
    if (folder.parent != stage.BASE or not folder.name.startswith('package-') or folder.resolve() != folder
            or type(peak) is not int or not 0 < peak < 4 * 1024 * 1024):
        raise ValueError('Invalid rendered client directory or peak RSS')
    binding = hashlib.sha256(bound_inputs(work)).hexdigest()
    rendered.verify_package(folder, read(folder / 'launch.json'))
    files = {name: digest(folder / name) for name in
             ('launch.json', 'clipboard-inputs.txt', 'clipboard-result.txt', 'rendered.log')}
    if (files['clipboard-inputs.txt'] != binding or not rendered.valid_result(
            (folder / 'clipboard-result.txt').read_text(), (folder / 'rendered.log').read_text(), binding)):
        raise ValueError('Rendered client did not replay the frozen server selections')
    return dict(folder=str(folder), files=files, sampled_peak_kib=peak, native=digest(work / 'native.json'))


def render(work):
    from clipboard import rendered, run
    output = work / 'rendered.json'
    if output.exists():
        raise FileExistsError(output)
    frozen = bound_inputs(work)
    folder = stage.stage((Path.home() / '.local/share/PrismLauncher').resolve(), '1.20.1')
    launch = digest(folder / 'launch.json')
    with (folder / 'clipboard-inputs.txt').open('xb') as stream:
        stream.write(frozen)
    if bound_inputs(work) != frozen:
        raise ValueError('Reader inputs changed during staging')
    peak = None

    def client(env):
        nonlocal peak
        peak = rendered.replay(folder, env, binding=hashlib.sha256(frozen).hexdigest())

    run.private_display(client)
    record = rendered_record(work, folder, peak)
    if record['files']['launch.json'] != launch or record['files']['clipboard-inputs.txt'] != hashlib.sha256(frozen).hexdigest():
        raise ValueError('Rendered inputs changed during replay')
    publish(output, record)
    print('Bound rendered selections to', work / 'native.json')


def verify(work):
    record = read(work / 'rendered.json')
    if record != rendered_record(work, Path(record['folder']), record['sampled_peak_kib']):
        raise ValueError('Changed rendered evidence')
    print('Verified 52 server selections through the packaged, X11 and rendered readers')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('mode', choices=['server', 'package', 'native', 'rendered', 'verify'])
    parser.add_argument('work', type=Path, nargs='?')
    args = parser.parse_args()
    os.chdir(ROOT)
    if args.mode == 'server':
        if args.work or os.environ.get('UNBOUND_PARITY_LOW_MEMORY') != '1' or os.environ.get('UNBOUND_COMPACT_GAMETEST') != '1':
            parser.error('Server needs the isolated compact GameTest profile and a fresh directory')
        stage.BASE.mkdir(parents=True, exist_ok=True)
        work = Path(tempfile.mkdtemp(prefix='coordinate-chain-', dir=stage.BASE))
        print('Evidence', work, flush=True)
        server(work)
        print('Bound both server lifetimes to', work / 'build.json')
    else:
        if not args.work:
            parser.error('Expected the new server run directory')
        work = args.work.resolve(strict=True)
        if args.mode in ('rendered', 'verify'):
            (render if args.mode == 'rendered' else verify)(work)
        else:
            reader(work, args.mode)


if __name__ == '__main__':
    main()
