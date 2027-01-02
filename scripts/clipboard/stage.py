"""Prepare a fresh, offline Linux clipboard diagnostic from local Prism 1.20.1 assets."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[2]
BASE = ROOT / 'build/gates/phase5'
REVIEW = ROOT / 'src/review/resources'
MOD_PATTERNS = ('fabric-api-*.jar', 'sodium-fabric-*.jar', 'iris-*.jar')


def one(items):
    found = list(items)
    if len(found) != 1:
        raise ValueError(f'Expected one local artifact, got {found}')
    return found[0]


def production_jar(root):
    return one(p for p in (root / 'build/libs').glob('minecraft-unbound-*.jar') if 'sources' not in p.name)


def artifact(prism, lib):
    group, name, version, *classifier = lib['name'].split(':')
    return (prism / 'libraries' / group.replace('.', '/') / name / version
            / ('-'.join([name, version, *classifier]) + '.jar'))


def linux_library(lib):
    allowed = 'rules' not in lib
    for rule in lib.get('rules', []):
        if rule.get('os', {}).get('name', 'linux') == 'linux':
            allowed = rule['action'] == 'allow'
    return allowed


def build_helper(work, mods, *, flight=False):
    cache = Path(os.environ.get('GRADLE_USER_HOME', Path.home() / '.gradle')) / 'caches'
    repo = cache / 'modules-2/files-2.1'
    tools = [one(repo.glob(f'net.fabricmc/{name}/{version}/*/{name}-{version}.jar'))
             for name, version in [('tiny-remapper', '0.10.3'), ('mapping-io', '0.5.1')]]
    tools.extend(repo.glob('org.ow2.asm/*/9.6/*/*-9.6.jar'))
    mapping = one(cache.glob('fabric-loom/1.20.1/net.fabricmc.yarn*1.20.1+build.10-v2/mappings.tiny'))
    deps = (BASE / 'clipboard-classpath.txt').read_text().split(os.pathsep)
    classes = ROOT / 'build/classes/java/review'
    descriptor = json.loads((REVIEW / 'fabric.mod.json').read_text())
    # Only the flight observer needs the buffer swap endpoint. Keep the
    # instrumentation for generation and the private delay probes separate.
    name = 'unbound_perf.mixins.json' if flight else 'unbound_clipboard.mixins.json'
    descriptor['mixins'] = [name]
    endpoint = Path('dev/kyoki/unbound/perf/mixin/NativePresentationProbeMixin.class')
    with zipfile.ZipFile(work / 'named.jar', 'x') as jar:
        for f in classes.rglob('*.class'):
            relative = f.relative_to(classes)
            if 'mixin' not in relative.parts:
                jar.write(f, relative)
        if flight:
            config = json.loads((ROOT / 'src/perf/resources' / name).read_text())
            refmap = 'review-minecraft-unbound-refmap.json'
            mappings = json.loads((classes / refmap).read_text())['mappings']
            if 'swapBuffers' not in mappings.get(str(endpoint.with_suffix('')), {}):
                raise ValueError('Missing presentation endpoint mapping')
            config.update(mixins=[], client=[endpoint.stem], refmap=refmap)
            jar.write(classes / endpoint, endpoint)
            jar.write(classes / refmap, refmap)
            jar.writestr(name, json.dumps(config))
        else:
            jar.write(REVIEW / name, name)
        jar.writestr('fabric.mod.json', json.dumps(descriptor))
    subprocess.run(['java', '-XX:ActiveProcessorCount=2', '-Xmx1g', '-cp', os.pathsep.join(map(str, tools)),
                    'net.fabricmc.tinyremapper.Main', str(work / 'named.jar'), str(mods / 'unbound-review.jar'),
                    str(mapping), 'named', 'intermediary', *[p for p in deps if Path(p).exists()]], check=True)


def stage(prism, instance, *, flight=False):
    instance = prism / 'instances' / instance
    cp = []
    main = entry = index = None
    for row in json.loads((instance / 'mmc-pack.json').read_text())['components']:
        uid, version = row['uid'], row['version']
        data = json.loads((prism / 'meta' / uid / (version + '.json')).read_text())
        if uid == 'net.minecraft':
            if version != '1.20.1':
                raise ValueError('Expected Minecraft 1.20.1')
            index = data['assetIndex']['id']
            main = artifact(prism, data['mainJar'])
        if uid == 'net.fabricmc.fabric-loader':
            entry = data['mainClass']
        cp.extend(artifact(prism, lib) for lib in data['libraries'] if linux_library(lib))
    if not main or entry != 'net.fabricmc.loader.impl.launch.knot.KnotClient':
        raise ValueError('Expected a local Fabric instance')
    cp.append(main)
    assets = prism / 'assets'
    for path in [*cp, assets / 'indexes' / (index + '.json')]:
        if not path.is_file():
            raise FileNotFoundError(path)
    work = Path(tempfile.mkdtemp(prefix='package-', dir=BASE))
    print(work, flush=True)
    mods = work / 'mods'
    mods.mkdir()
    for pattern in MOD_PATTERNS:
        shutil.copy(one((instance / 'minecraft/mods').glob(pattern)), mods)
    production = production_jar(ROOT)
    shutil.copy(production, mods)
    build_helper(work, mods, flight=flight)
    hashes = {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in mods.glob('*.jar')}
    if hashes[production.name] != hashlib.sha256(production.read_bytes()).hexdigest():
        raise ValueError('Production JAR changed during staging')
    args = ['java', '-Xmx6g', '-cp', os.pathsep.join(map(str, cp)), entry, '--username', 'UnboundReview',
            '--version', '1.20.1', '--gameDir', str(work), '--assetsDir', str(assets),
            '--assetIndex', index, '--accessToken', '0', '--userType', 'legacy']
    (work / 'options.txt').write_text('renderDistance:2\nsimulationDistance:5\nguiScale:2\nfullscreen:false\n'
                                      'pauseOnLostFocus:true\nonboardAccessibility:false\n')
    sha = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    (work / 'launch.json').write_text(json.dumps(dict(args=args, mods=hashes, source_sha=sha, flight=flight), indent=2))
    return work


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--prism', type=Path, default=Path.home() / '.local/share/PrismLauncher')
    parser.add_argument('--instance', default='1.20.1')
    parser.add_argument('--flight', action='store_true', help='stage only the presentation observer for the travel replay')
    options = parser.parse_args()
    stage(options.prism.resolve(), options.instance, flight=options.flight)
