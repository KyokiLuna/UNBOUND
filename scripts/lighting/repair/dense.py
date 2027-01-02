"""D170 private propagation trial. Run under memory_reserve from the repository root."""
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


def require_controls(text):
    if re.findall(r'TRANSITIONS .*$', text, re.M) != ['TRANSITIONS 256 835121']:
        raise ValueError('Missing mask controls')
    notices = re.findall(r'NOTIFY (.*)$', text, re.M)
    if notices != '10878 981 981 20 20 80 80 60 60'.split():
        raise ValueError('Missing native notification evidence')


def overlay(dest):
    from stage import change
    for src in dest.glob('*.java'):
        body=src.read_text()
        if src.name=='LightQueueMixin.java':
            body=change(body,'    @Override public LiveRepair unbound$repair()', '''    @Override public LongArrayFIFOQueue unbound$increase(){return field_44735;}
    @Override public LiveRepair unbound$repair()''')
        if src.name=='LiveRepair.java':
            body=change(body,'        LiveRepair unbound$repair();','''        LongArrayFIFOQueue unbound$increase();
        LiveRepair unbound$repair();''')
        if src.name=='ColumnProbe.java':
            body=change(body,'        if (verify) compare(pair,BASE);','''        if (verify) compare(pair,BASE);
        Dense dense=verify||arm==1 ? new Dense() : null;
        if(verify)dense.controls();''')
            body=change(body,'                long scheduled=System.nanoTime();','''                long scheduled=System.nanoTime();
                if(v==1) dense.apply(lp,inputs.get(v),BASE,SECTIONS);''')
            body=change(body,'    private static void compare(LightingProvider[] pair, int base){','''    static final java.util.List<String> leftUpdates=new java.util.ArrayList<>(), rightUpdates=new java.util.ArrayList<>();
    private static void compare(LightingProvider[] pair, int base){
        assertEquals(leftUpdates,rightUpdates,"native light notifications");
        System.out.println("NOTIFY "+leftUpdates.size());
        leftUpdates.clear();rightUpdates.clear();''')
            body=change(body,'        private final Map<Long, ProtoChunk> chunks;', '''        private final boolean candidate=LiveRepair.enabled;
        @Override public void onLightUpdate(LightType type, ChunkSectionPos section) {
            if(LiveRepair.verify)(candidate ? rightUpdates : leftUpdates).add(type+" "+section.asLong());
        }
        private final Map<Long, ProtoChunk> chunks;''')
        (dest/src.name).write_text(body)
    shutil.copy2(HERE/'Dense.java',dest/'Dense.java')


def compile_probe(out, cp):
    check = HERE.parent/'engine/Check.java'
    subprocess.run(['javac', '-J-Xmx256m', '-proc:none', '--release', '17', '-cp', cp,
                    '-d', str(out), *map(str, out.glob('*.java')), str(check)], check=True)
    env = dict(os.environ, ZIG_LOCAL_CACHE_DIR=str(out/'local'), ZIG_GLOBAL_CACHE_DIR=str(out/'global'))
    # Preserve the number of secondary increases, but send them along the wrong axis.
    from stage import change
    (out/'swapped.zig').write_text(change((HERE/'dense.zig').read_text(),
            '.south = south, .east = east', '.south = east, .east = south'))
    for key, src in [('repair', HERE/'repair.zig'), ('correct', HERE/'dense.zig'), ('swapped', out/'swapped.zig')]:
        subprocess.run(['zig', 'build-obj', '-j1', '-fPIC', '-fstrip', '-O', 'ReleaseSafe', '-fllvm',
                        '-fno-compiler-rt', '-target', 'x86_64-freestanding-none', '--dep', 'jni17',
                        '-Mroot='+str(src), '-Mjni17=scripts/jni17.zig', '-femit-bin='+str(out/(key+'.o'))],
                       env=env, check=True)
        if key != 'repair':
            subprocess.run(['ld.lld', '--threads=1', '-shared', '-z', 'defs', '-o', str(out/(key+'.so')),
                            str(out/(key+'.o')), str(out/'repair.o')], check=True)


def main():
    from column import prepare, run
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('parent', type=Path)
    parser.add_argument('classpath', type=Path)
    parser.add_argument('--exact-only', action='store_true')
    args = parser.parse_args()
    out = prepare(args.parent.resolve())
    print(out, flush=True)
    cp = args.classpath.read_text().strip()
    overlay(out)
    compile_probe(out, cp)

    def hashes():
        paths = [*out.glob('*.java'), *out.rglob('*.class'), *out.glob('*.so'), *out.glob('*.zig'),
                 *HERE.glob('*.zig'), *HERE.glob('*.py'), HERE.parent/'engine/Check.java',
                 Path('scripts/jni17.zig'), args.classpath]
        return {str(p):hashlib.sha256(p.read_bytes()).hexdigest() for p in paths}

    mark = hashes()
    (out/'sources.json').write_text(json.dumps(mark, indent=2))
    try:
        run(out, cp, out/'swapped.so', 'swapped', -1)
    except RuntimeError:
        bad = (out/'swapped.log').read_text()
        if 'AssertionError: wrong secondary direction' not in bad or not re.search(r'\[\s*1 tests failed\s*\]', bad):
            raise
        print('Rejected swapped secondary directions', flush=True)
    else:
        raise RuntimeError('Undetected direction swap')
    kernel = out/'correct.so'
    run(out, cp, kernel, 'exact', -1)
    require_controls((out/'exact.log').read_text())
    if hashes() != mark:
        raise RuntimeError('Source drift during verification')
    print('Matched direct and secondary work, publication, notifications and edits', flush=True)
    if args.exact_only:
        return
    seen = [[], []]
    for k, arm in enumerate((0, 1, 1, 0, 1, 0)):
        seen[arm].append(run(out, cp, kernel, f'run{k}-{arm}', arm))
        if hashes() != mark:
            raise RuntimeError('Source drift during measurements')
    a, b = ([median(c) for c in zip(*items)] for items in seen)
    print('prep, drain, total, cpu ns, allocated bytes, p95 ns, p95 & peak KiB')
    print(a, b, [round((y/x-1)*100, 2) for x, y in zip(a, b)])


if __name__ == '__main__':
    main()
