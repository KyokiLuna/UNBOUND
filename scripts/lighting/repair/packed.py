"""D171. Compact the direct-light prefix and retain ordinary appends from a side chunk."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
from statistics import median
import subprocess

HERE = Path(__file__).resolve().parent


def require_trace(text, external):
    count = 1248897 if external else 903929
    expected = ['NOTIFY 13076' if external else 'NOTIFY 10878', 'TRANSITIONS 256 835121']
    for i in range(2):
        expected.extend([f'DRAIN 107 {i} 0 {count}', 'NOTIFY 981'])
        if external:
            expected.append('FACE 21828 5564')
    expected.extend('NOTIFY '+str(n) for n in (20, 20, 80, 80, 60, 60))
    expected.append('COLUMN_VERIFIED -1 107 2')
    observed = re.findall(r'(?:DRAIN|NOTIFY|FACE|TRANSITIONS|COLUMN(?:_VERIFIED)?) .*$', text, re.M)
    if (observed != expected or re.findall(r'\[\s*(\d+) tests successful\s*\]', text) != ['1']
            or re.findall(r'\[\s*(\d+) tests failed\s*\]', text) != ['0']):
        raise ValueError('Incomplete packed SKY trace')


def stage_probe(parent, external):
    from stage import change
    import dense
    import column
    out = column.prepare(parent)
    print(out, flush=True)
    dense.overlay(out)

    def patch(file, *pairs):
        path = out/file
        text = path.read_text()
        for a, b in pairs:
            text = change(text, a, b)
        path.write_text(text)

    if external:
        patch('ColumnProbe.java',
          ('            inputs.put(v,columns);','''            var west=columns.get(ChunkPos.toLong(-2,0));
            for(int y=BASE;y<BASE+HEIGHT;y++) for(int z=0;z<16;z++) if((z+(y&3))%5==0)
                west.setBlockState(new BlockPos(-17,y,z),Blocks.STONE.getDefaultState(),false);
            inputs.put(v,columns);'''),
          ('                long bytes=cpu.', '''                for(int s=0;s<SECTIONS;s++) lp.enqueueSectionData(LightType.SKY,
                        ChunkSectionPos.from(-2,(BASE>>4)+s,0),new ChunkNibbleArray());
                long bytes=cpu.'''),
          ('for(int x=-16;x<32;x++)','for(int x=-32;x<32;x++)'),
          ('for(int x=-1;x<=1;x++)','for(int x=-2;x<=1;x++)'),
          ('for (int x = -1; x <= 1; x++)','for (int x = -2; x <= 1; x++)'),
          ('                compare(pair,BASE);\n                var pos=', '''                compare(pair,BASE);
                int open=0,blocked=0;
                for(int y=BASE;y<BASE+HEIGHT;y++) for(int z=0;z<16;z++) {
                    int value=pair[0].get(LightType.SKY).getLightLevel(new BlockPos(-17,y,z));
                    if((z+(y&3))%5==0){assertEquals(0,value);blocked++;}
                    else {assertEquals(14,value);open++;}
                }
                System.out.printf("FACE %d %d%n",open,blocked);
                var pos='''))
    patch('LiveRepair.java',('    private final LongArrayFIFOQueue raw;', '    final LongArrayFIFOQueue raw;'))
    patch('Dense.java',
          ('allocateDirect(2048)', 'allocateDirect(2592)'),
          ('    private static final MethodHandle SET;',
           '    private final West transfer=new West();\n    private static final MethodHandle SET;'),
          ('sky.getChunk(-2,0)!=null || ', ''))
    body = out/'Dense.java'
    original = body.read_text()
    start = original.index('        int total=0;')
    body.write_text(original[:start]+(HERE/'West.inc').read_text())
    shutil.copyfile(HERE/'West.java', out/'West.java')
    return out


def compile_probe(out, cp):
    from stage import change
    javac = ['javac', '-proc:none', '-J-Xmx256m', '--release', '17', '-cp', cp]
    subprocess.run([*javac, '-d', str(out), *map(str, out.glob('*.java')),
                    'scripts/lighting/engine/Check.java'], check=True)
    # Corrupt only the replayed flags. Keep the counts and immediate storage writes intact.
    bad = out/'bad'
    bad.mkdir()
    (bad/'West.java').write_text(change((out/'West.java').read_text(),
        'flags=FLAGS[direction];', 'flags=FLAGS[direction==2?3:direction];'))
    subprocess.run([*javac[:-1], str(out)+os.pathsep+cp, '-d', str(bad), str(bad/'West.java')], check=True)
    env = dict(os.environ, ZIG_LOCAL_CACHE_DIR=str(out/'local'), ZIG_GLOBAL_CACHE_DIR=str(out/'global'))
    for key in ['west', 'repair']:
        subprocess.run(['zig', 'build-obj', '-j1', '-fPIC', '-fstrip', '-O', 'ReleaseSafe', '-fllvm',
                        '-fno-compiler-rt', '-target', 'x86_64-freestanding-none', '--dep', 'jni17',
                        '-Mroot='+str(HERE/(key+'.zig')), '-Mjni17=scripts/jni17.zig',
                        '-femit-bin='+str(out/(key+'.o'))], env=env, check=True)
    subprocess.run(['ld.lld', '--threads=1', '-shared', '-z', 'defs', '-o', str(out/'west.so'),
                    str(out/'west.o'), str(out/'repair.o')], check=True)


def verify(out, cp, external, wrong=False):
    tag = 'negative' if wrong else 'exact'
    classes = [str(out), cp]
    if wrong:
        classes.insert(0, str(out/'bad'))
    args = ['java', '-XX:ActiveProcessorCount=2', '-Xmx384m', '-XX:+UseG1GC', '-XX:+ExitOnOutOfMemoryError',
            '-XX:MaxDirectMemorySize=16m', '-XX:MaxMetaspaceSize=120m', '-XX:ReservedCodeCacheSize=48m',
            '-Drepair.verify=true', '-Drepair.library='+str(out/'west.so'), '-Dcolumn.arm=-1',
            '-cp', os.pathsep.join(classes), 'Check', 'worldgen.ColumnProbe']
    (out/(tag+'.json')).write_text(json.dumps(args))
    log = out/(tag+'.log')
    with log.open('xb') as f:
        rc = subprocess.run(args, stdout=f, stderr=subprocess.STDOUT).returncode
    text = log.read_text()
    if wrong:
        if (rc != 1 or 'AssertionError: different SKY drain at 107 lane 1' not in text
                or not re.search(r'\[\s*1 tests failed\s*\]', text)):
            raise RuntimeError(f'Expected a rejected west direction in {log}')
    elif rc:
        raise RuntimeError(f'Java failed, see {log}')
    else:
        require_trace(text, external)


def main():
    import column
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('parent', type=Path)
    parser.add_argument('classpath', type=Path)
    parser.add_argument('--exact-only', action='store_true')
    args = parser.parse_args()
    cp = args.classpath.read_text().strip()
    for external in [False, True]:
        out = stage_probe(args.parent.resolve(), external)
        compile_probe(out, cp)

        def hashes():
            files = [*out.rglob('*.java'), *out.rglob('*.class'), out/'west.so', *HERE.glob('*.py'),
                     *HERE.glob('*.zig'), HERE/'West.inc', Path('scripts/jni17.zig'),
                     Path('scripts/lighting/engine/Check.java'), args.classpath]
            return {str(f): hashlib.sha256(f.read_bytes()).hexdigest() for f in files}

        mark = hashes()
        (out/'sources.json').write_text(json.dumps(mark, indent=2))
        if external:
            verify(out, cp, True, wrong=True)
        verify(out, cp, external)
        if hashes() != mark:
            raise RuntimeError('Source drift during verification')
        print('Verified mixed face and wrong-flag control' if external else 'Verified closed fixture', flush=True)
    if not args.exact_only:
        runs = [[], []]
        for i, arm in enumerate((0, 1, 1, 0, 1, 0)):
            runs[arm].append(column.run(out, cp, out/'west.so', f'run{i}-{arm}', arm))
            if hashes() != mark:
                raise RuntimeError('Source drift during timing')
        a, b = ([median(c) for c in zip(*items)] for items in runs)
        print('prep, drain, total, CPU ns, caller allocated bytes, p95 ns, p95 and peak KiB')
        print(a, b, [round((y/x-1)*100, 2) for x, y in zip(a, b)])


if __name__ == '__main__':
    main()
