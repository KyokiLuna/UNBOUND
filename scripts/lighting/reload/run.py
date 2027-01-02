"""D172. One fresh Amplified writer and five isolated reloads. Never use for D34 timings."""
import hashlib
import json
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import sys
import tempfile
import time

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parents[1]))
import gen_perf as perf
from observe import stage
from verify import verify

COMMON = ['./gradlew', '--no-daemon', '--offline', '--max-workers=1',
          '-Dorg.gradle.jvmargs=-Xmx512m', '--console=plain',
          '-Punbound.perf.samples=200', '-Punbound.perf.warmups=16']
EXCLUDES = [arg for task in ('compileJava', 'compileGametestJava', 'compileReviewJava',
            'compileNativeParityJava', 'processResources', 'processGametestResources',
            'processReviewResources', 'processNativeParityResources') for arg in ['-x', task]]


def compile_zig(root):
    env = dict(os.environ, ZIG_LOCAL_CACHE_DIR=str(root/'local'), ZIG_GLOBAL_CACHE_DIR=str(root/'global'))
    for key in ('west', 'repair'):
        subprocess.run(['zig', 'build-obj', '-j1', '-fPIC', '-fstrip', '-O', 'ReleaseSafe', '-fllvm',
                        '-fno-compiler-rt', '-target', 'x86_64-freestanding-none', '--dep', 'jni17',
                        '-Mroot='+str(HERE.parent/'repair'/(key+'.zig')), '-Mjni17=scripts/jni17.zig',
                        '-femit-bin='+str(root/(key+'.o'))], env=env, check=True)
    subprocess.run(['ld.lld', '--threads=1', '-shared', '-z', 'defs', '-o', str(root/'west.so'),
                    str(root/'west.o'), str(root/'repair.o')], check=True)


def serve(ctrl, work, args, nonce, writing):
    runtime = dict(side='unbound', control=ctrl, nonce=nonce, log_path=ctrl/'console.log', paused=False)
    with runtime['log_path'].open('x') as log:
        proc = runtime['process'] = subprocess.Popen(args, cwd=work, stdout=log, stderr=subprocess.STDOUT,
                                                     start_new_session=True)
        try:
            ready = perf.await_control(runtime, ctrl/'state.json', lambda row: row['state'] == 'waiting')
            rt = ready['runtime_control']
            if (ready['pid'] != proc.pid or rt['heap_max_bytes'] != 896 << 20 or not rt['production_mod_loaded']
                    or not set(perf.LOW_MEMORY_ARGS) <= set(perf.memory_policy(rt))):
                raise RuntimeError('Wrong isolated runtime')
            perf.atomic_json(ctrl/'ready.json', ready)
            mode = 'contiguous' if writing else 'reload'
            with (ctrl/'events.jsonl').open('x', buffering=1) as out:
                for n in range(216):
                    key = f'amplified/{mode}/8/5/{n}'
                    start = time.time_ns()
                    perf.atomic_json(ctrl/'grant.json', dict(key=key, nonce=nonce, serial=n+1))
                    ack = perf.await_control(runtime, ctrl/'ack.json', lambda s: s['serial'] == n+1, timeout=200)
                    if ack['key'] != key or ack['pid'] != proc.pid:
                        raise RuntimeError('Unexpected server completion')
                    print(json.dumps(dict(n=n, start=start, end=time.time_ns(), ack=ack)), file=out)
            perf.atomic_json(ctrl/'grant.json', dict(key='finish', nonce=nonce, serial=217))
            if proc.wait(timeout=240) != 0:
                raise RuntimeError(f'Server failed, see {log.name}')
        finally:
            if proc.poll() is None:
                perf.terminate_runtime(runtime)


def launch(root, name):
    writing = name == 'write'
    phase = 'write' if writing else 'reload'
    work = root/'game'
    if writing:
        work.mkdir()
    else:
        work = shutil.copytree(work, root/(name+'-game'))
    ctrl = root/name
    ctrl.mkdir()
    nonce = secrets.token_hex(24)
    plan_file = ctrl/'launch.json'
    command = COMMON + EXCLUDES + ['runGametest', '-Punbound.perf.side=unbound',
        f'-Punbound.perf.controlDir={ctrl}', f'-Punbound.perf.nonce={nonce}',
        f'-Punbound.perf.output={ctrl}/result.json', f'-PunboundPerfLaunchFile={plan_file}',
        f'-PunboundPerfRunDir={work.relative_to(perf.ROOT)}', f'-PunboundPerfReport={ctrl}/junit.xml',
        f'-PunboundPhase=perf-{phase}', f'-PunboundOnly=genVanillaParity{phase.title()}',
        '-Punbound.perf.profile=amplified', '-Punbound.perf.view=8']
    if writing:
        command.extend(['-Punbound.perf.modeFilter=contiguous', '-Punbound.perf.generationResources=true'])
    else:
        command.append('-Punbound.perf.reloadSourceMode=contiguous')
    perf.atomic_json(ctrl/'export.json', command)
    with (ctrl/'export.log').open('x') as log:
        subprocess.run(command, stdout=log, stderr=subprocess.STDOUT, check=True)
    plan = perf.freeze_java_launch(plan_file)
    if Path(plan['working_dir']).resolve() != work or plan['command'].count('-Xmx3g') != 1:
        raise ValueError('Unexpected launch')
    if not writing:
        plan['command'].insert(1, '-Drepair.apply='+str(name in ('active', 'changed')).lower())
        stage(ctrl, plan, name in ('back', 'changed'))
        shutil.copy2(root/'west.so', ctrl/'west.so')
        plan['command'].insert(1, '-Drepair.library='+str(ctrl/'west.so'))
    args = plan['command'].copy()
    args[args.index('-Xmx3g')] = '-Xmx896m'
    args.insert(1, '-Xlog:gc:file='+str(ctrl/'gc.log')+':time,uptime')
    perf.atomic_json(ctrl/'command.json', args)
    serve(ctrl, work, args, nonce, writing)
    print(name, 'completed', flush=True)


def sources(root):
    data = perf.source_manifest()
    paths = [*HERE.glob('*.py'), *HERE.glob('*.inc'), HERE/'Dense.java', Path('scripts/jni17.zig'),
             HERE.parent/'repair/west.zig', HERE.parent/'repair/repair.zig', root/'west.so']
    data.update({str(p): hashlib.sha256(p.read_bytes()).hexdigest() for p in paths})
    return data


def main():
    if not __debug__ or os.environ.get('UNBOUND_PARITY_LOW_MEMORY') != '1':
        raise SystemExit('Run with normal Python assertions and the low-memory JVM settings')
    os.chdir(perf.ROOT)
    base = perf.ROOT/'build/gates/phase5'
    base.mkdir(parents=True, exist_ok=True)
    root = Path(tempfile.mkdtemp(dir=base, prefix='interior-reload-'))
    print(root, flush=True)
    compile_zig(root)
    original = sources(root)
    meta = dict(sha=subprocess.check_output(['git', 'rev-parse', 'HEAD'], text=True).strip(),
                diagnostic='isolated 896 MiB, instrumented reload, no timing verdict', sources=original,
                prepare=perf.prepare_isolated_classes(root, COMMON))
    perf.atomic_json(root/'profile.json', meta)
    for name in ['write', 'control', 'repeat', 'active', 'back', 'changed']:
        launch(root, name)
        if sources(root) != original:
            raise RuntimeError('Source or library drift')
    verify(root)


if __name__ == '__main__':
    main()
