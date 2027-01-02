"""Fresh isolated Gradle prerequisites for the server/clipboard replay."""
from pathlib import Path
import os
import re
import shlex
import subprocess
import xml.etree.ElementTree as ET

import gate_defs
from density_copy import digest

ROOT = Path(__file__).resolve().parents[2]
PASTE = 'dev.kyoki.unbound.spatial.CoordinatePasteTest'


def suites():
    """Use the same exact class and method selectors as P5.1 and P5.2."""
    base = ROOT/'src/test/java'
    selected = {}
    sources = {}
    for source in base.rglob('*.java'):
        sources.setdefault(source.stem, []).append(source)
    for gate, _, command in gate_defs.PHASES[5]:
        if gate not in ('P5.1', 'P5.2'):
            continue
        for item in command.split(' && '):
            _, _, action, *args = shlex.split(item)
            if action == 'junit-passed':
                for simple in args:
                    source, = sources[simple]
                    suite = '.'.join(source.relative_to(base).with_suffix('').parts)
                    selected.setdefault(suite, [])
            elif action == 'junit-methods':
                name, *methods = args
                selected[name].extend(methods)
            elif action != 'gametest-passed':
                raise ValueError(f'Unexpected prerequisite {action}')
    if not selected.get(PASTE):
        raise ValueError('Missing required copy methods')
    return selected


def allocations(text):
    # Keep the original test assertions and independently validate their measured amounts.
    writers = re.findall(r'UNBOUND_COPY_WRITERS axis/tp/inspect \[(\d+), (\d+), (\d+)\]$', text, re.M)
    passes = re.findall(r'UNBOUND_LARGE_COPY chars=(\d+) write=(\d+) paste=(\d+) nanos=(\d+)$', text, re.M)
    if (text.count('UNBOUND_COPY_WRITERS') != 1 or len(writers) != 1
            or any(not 0 < int(v) < 5*1024*1024 for v in writers[0])
            or text.count('UNBOUND_LARGE_COPY') != 3 or len(passes) != 3
            or len({p[0] for p in passes}) != 1 or int(passes[-1][0]) <= 1024*1024
            or any(int(value) <= 0 for row in passes for value in row)):
        raise ValueError('Incomplete or invalid coordinate allocation records')
    _, write, paste, _ = map(int, passes[-1])
    if write >= 8*1024*1024 or paste >= 14_000_000 or write+paste >= 32*1024*1024:
        raise ValueError('Coordinate allocation limit exceeded')


def reports(folder):
    expected = suites()
    actual = {p.relative_to(folder/'xml').as_posix(): p for p in (folder/'xml').rglob('*.xml')}
    if set(actual) != {f'TEST-{name}.xml' for name in expected}:
        raise ValueError('Missing or unexpected unit reports')
    for name, methods in expected.items():
        path = actual[f'TEST-{name}.xml']
        root = ET.parse(path).getroot()
        cases = root.findall('testcase')
        names = {case.get('name') for case in cases}
        if (root.tag != 'testsuite' or root.get('name') != name or not cases or not all(names)
                or len(names) != len(cases) or root.get('tests') != str(len(cases))
                or len(root.findall('.//testcase')) != len(cases)
                or any(case.get('classname') != name for case in cases)
                or any(root.get(field) != '0' or root.find('.//'+tag) is not None
                       for field, tag in [('skipped','skipped'),('errors','error'),('failures','failure')])
                or any((m if m.endswith(')') else m+'()') not in names for m in methods)):
            raise ValueError(f'Invalid suite or missing methods in {name}')
        if name == PASTE:
            stream, = root.findall('system-out')
            allocations(stream.text or '')
    return {key: digest(path) for key, path in actual.items()}


def manifest(work, token):
    folder = work/'units'
    identity, classpath = (folder/'execution.txt').read_text().splitlines()
    required = {str(ROOT/'build/classes/java'/source) for source in ('main', 'test')}
    if identity != token or not required <= set(classpath.split(os.pathsep)):
        raise ValueError('Wrong Gradle build or missing test classes')
    if (folder/'suites.txt').read_text().splitlines() != sorted(suites()):
        raise ValueError('Changed unit selectors')
    return dict(build=token, xml=reports(folder), log=digest(folder/'gradle.log'),
                selectors=digest(folder/'suites.txt'), launch=digest(folder/'execution.txt'))


def require(work, token):
    from clipboard_chain import read
    if read(work/'units.json') != manifest(work, token):
        raise ValueError('Changed isolated Gradle prerequisite')
    return digest(work/'units.json')


def prepare(work, token):
    from clipboard_chain import publish
    folder = work/'units'
    folder.mkdir()
    (folder/'suites.txt').write_text(''.join(name+'\n' for name in sorted(suites())))
    command = ['./gradlew','--offline','--no-daemon','--max-workers=1','--no-build-cache',
               '-Dorg.gradle.jvmargs=-Xmx768m -XX:ActiveProcessorCount=4','--console=plain',
               '-I','scripts/clipboard/units.gradle','-PunboundUnitFolder='+str(folder),
               '-PunboundUnitToken='+token,'clipboardPrerequisites']
    with (folder/'gradle.log').open('x') as log:
        subprocess.run(command, cwd=ROOT, stdout=log, stderr=subprocess.STDOUT, check=True)
    publish(work/'units.json', manifest(work, token))
