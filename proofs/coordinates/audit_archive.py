"""Check the v1 TREE source distribution as data. This does not verify proof terms."""
import argparse
import csv
import hashlib
import io
import json
from pathlib import Path
import re
import zipfile

OUTER = '98c4356f588fc19410d8c2b7b73f00662cb8d592b4a86d3055f067ecbd73a8b1'
INNER = '7a8d4ee88b2e283c991f480ce075fff0fd23c32e06f92b641927198b43bf142a'
DRIVER = 'c1cd93dedf3c678a6fd6138063ad2b7f50a22ee5a78d0844a6887ac91accf7ff'
ROOT = 'Uppercase-TREE-1.0.0-rc1/'
MATHLIB = 'c44e0c8ee63ca166450922a373c7409c5d26b00b'


def check(condition, context):
    if not condition:
        raise ValueError(context)


def verify(data, digest):
    check(hashlib.sha256(data).hexdigest() == digest, 'digest mismatch')
    return data


def table(data):
    return list(csv.DictReader(io.StringIO(data.decode()), delimiter='\t', quoting=csv.QUOTE_NONE))


def audit(archive, stage):
    check(archive.stat().st_size < 1024 * 1024, 'unexpected archive size')
    with zipfile.ZipFile(io.BytesIO(verify(archive.read_bytes(), OUTER))) as outer:
        inner = verify(outer.read('Uppercase-TREE-proof.zip'), INNER)
        claims = table(outer.read('claim-map.tsv'))
    with zipfile.ZipFile(io.BytesIO(inner)) as source:
        files = {f[len(ROOT):]: source.read(f) for f in source.namelist() if f.startswith(ROOT)}
    check(files['lean-toolchain'].decode().strip() == 'leanprover/lean4:v4.19.0', 'toolchain')
    packages = json.loads(files['lake-manifest.json'])['packages']
    check([p['rev'] for p in packages if p['name'] == 'mathlib'] == [MATHLIB], 'Mathlib revision')
    sources = {'src/TreeResults.lean': verify(files['src/TreeResults.lean'], DRIVER)}
    for row in table(files['evidence/PROOF-SOURCES.tsv']):
        path = 'src/' + row['module'].replace('.', '/') + '.lean'
        check(path not in sources, path)
        sources[path] = verify(files[path], row['sha256'])
    check(len(sources) == 169 and sources.keys() == {path for path in files if
          path.startswith('src/') and path.endswith('.lean')}, 'incomplete manifest')
    check(len(claims) == 147, 'claim count')
    for row in claims:
        lines = sources[row['source']].decode().splitlines()
        first, last = int(row['first_line']), int(row['last_line'])
        check(1 <= first <= last <= len(lines), row['source'])
        excerpt = ' '.join(' '.join(lines[first - 1:last]).split())
        check(excerpt == row['lean_source'], row['declaration'])
    print('Verified both archive hashes, 168 modules, inspection driver and 147 claim excerpts')
    if stage:
        stage.mkdir()
        for path in [*sources, 'controls/ChangedBoundary.lean', 'lake-manifest.json', 'lakefile.toml', 'lean-toolchain']:
            check(re.fullmatch(r'[a-zA-Z0-9_/.-]+', path) and '..' not in path and not path.startswith('/'), path)
            target = stage / path
            target.parent.mkdir(exist_ok=True, parents=True)
            with target.open('xb') as stream:
                stream.write(files[path])
    print('Source integrity only. No game theorem verified.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('archive', type=Path)
    parser.add_argument('--stage', type=Path, help='new directory for a local replay')
    args = parser.parse_args()
    audit(args.archive, args.stage)
