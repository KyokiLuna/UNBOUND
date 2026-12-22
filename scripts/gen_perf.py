#!/usr/bin/env python3
"""P4.8 near/far and P5.8 actual vanilla parity; retain raw failures and never resample."""
import argparse
import copy
import hashlib
from functools import lru_cache
import json
import math
import os
import platform
from pathlib import Path
import shutil
import signal
import secrets
import statistics
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'build' / 'gametest'
FAR_SECTOR = str((10**12 // 2**20) * 8)
PROFILES = ('normal', 'amplified', 'nether', 'end')
SETTINGS = ((8, 5), (12, 12))
SIDES = ('vanilla', 'unbound')
RELEASE_GAP_NS = 60_000_000
LOW_MEMORY_ARGS = ('-XX:+UseG1GC', '-XX:GCTimeRatio=2', '-XX:MinHeapFreeRatio=10',
                   '-XX:MaxHeapFreeRatio=20', '-XX:MaxGCPauseMillis=30',
                   '-XX:InitiatingHeapOccupancyPercent=20', '-XX:G1PeriodicGCInterval=1000')


def memory_policy(runtime):
    """Compare the options recorded by the running JVM, including inherited VM options."""
    raw = runtime.get('jvm_arguments')
    if not isinstance(raw, str) or not raw.startswith('[') or not raw.endswith(']'):
        raise ValueError('missing JVM memory policy')
    args = raw[1:-1].split(', ')
    if not any(arg.startswith('-Xmx') for arg in args):
        raise ValueError('no maximum heap in JVM memory policy')
    return tuple(arg for arg in args if arg.startswith(('-XX:', '-Xm', '-Xss')))


def validate(data, *, started_epoch_ms):
    """Derive the verdict from all 200 raw matched pairs, not a claimed summary."""
    if data.get('format') != 1 or data.get('pipeline') != 'FULL' or data.get('warmup_pairs') != 16:
        raise ValueError('expected a FULL benchmark with 16 warm-up pairs')
    pid = data.get('pid')
    if type(pid) is not int or pid <= 0:
        raise ValueError('missing fresh Minecraft JVM identity')
    start, finish = data.get('started_epoch_ms'), data.get('finished_epoch_ms')
    if type(start) is not int or type(finish) is not int or start < started_epoch_ms or finish < start:
        raise ValueError('stale or incomplete benchmark timestamps')
    if data.get('logical_dimension') != 'unbound:overworld' or data.get('near_dimension') != 'unbound:testgenperfa' or data.get('far_dimension') != 'unbound:testgenperfb':
        raise ValueError('expected independent aliases of the canonical overworld generator')
    if type(data.get('near_seed')) is not int or data.get('near_seed') != data.get('far_seed'):
        raise ValueError('near and far worlds must use the same world seed')
    if data.get('near_frame') != {'sector_x': '0', 'sector_z': '0', 'y_sector': '0'}:
        raise ValueError('near world was not generated in the zero frame')
    if data.get('far_frame') != {'sector_x': FAR_SECTOR, 'sector_z': FAR_SECTOR, 'y_sector': '0'}:
        raise ValueError('far world was not generated at the specified 10^12 atlas tile')
    pairs = data.get('pairs')
    if not isinstance(pairs, list) or len(pairs) != 200:
        raise ValueError('expected exactly 200 measured pairs')
    near, far = [], []
    for i, pair in enumerate(pairs):
        sample = i + 16
        if not isinstance(pair, dict) or pair.get('index') != i or pair.get('chunk_x') != 256 + sample % 16 * 4 or pair.get('chunk_z') != 256 + sample // 16 * 4:
            raise ValueError(f'pair {i} is not the specified fresh matched chunk')
        if pair.get('first') != ('near' if i % 2 == 0 else 'far'):
            raise ValueError(f'pair {i} does not preserve alternating order')
        for name, values in (('near_ns', near), ('far_ns', far)):
            value = pair.get(name)
            if type(value) not in (int, float) or not math.isfinite(value) or value <= 0:
                raise ValueError(f'pair {i} has an invalid {name} latency')
            values.append(value)
    near_median, far_median = statistics.median(near), statistics.median(far)
    ratio = far_median / near_median
    summary = {'samples': 200, 'near_median_ns': near_median, 'far_median_ns': far_median, 'ratio': ratio, 'pid': pid}
    if not math.isfinite(ratio) or ratio > 1.10:
        raise ValueError(f'far/near FULL-generation median ratio {ratio:.6f} exceeds 1.10 (near {near_median / 1e6:.3f} ms, far {far_median / 1e6:.3f} ms)')
    return summary


def percentile95(values):
    return sorted(values)[math.ceil(len(values) * .95) - 1]


def parity_coordinate(mode, setting, sample):
    if mode == 'contiguous' or mode.startswith('visible'):
        row, column = divmod(sample, 20)
        return 16000 + setting * 4096 + (column if row % 2 == 0 else 19 - column), 16000 + row
    return 4096 + setting * 4096 + sample % 16 * 128, 4096 + sample // 16 * 128


def positive_number(value, name):
    if type(value) not in (int, float) or not math.isfinite(value) or value <= 0:
        raise ValueError(f'invalid {name}: {value!r}')
    return value


def request_key(profile, mode, view, simulation, sample):
    return f'{profile}/{mode}/{view}/{simulation}/{sample}'


def request_plan(*, client, reload, samples, warmups, profile='', view=0, mode='', sample_start=0):
    modes = (('visible_reload',) if reload else ('visible',)) if client else (('reload',) if reload else ('cold', 'contiguous'))
    for distance, simulation in SETTINGS:
        if view and distance != view:
            continue
        for name in PROFILES:
            if profile and name != profile:
                continue
            for kind in modes:
                if mode and kind != mode and not (reload and not client):
                    continue
                for sample in range(sample_start, sample_start + samples + warmups):
                    yield name, kind, distance, simulation, sample


def validate_runtime_control(data, *, client):
    control = data.get('runtime_control', {})
    if control.get('mode') != 'isolated-two-runtime':
        raise ValueError('actual vanilla parity requires the isolated no-production-transforms native boot')
    runtimes = control.get('runtimes', {})
    pids = []
    for side in SIDES:
        runtime = runtimes.get(side, {})
        pid = runtime.get('pid')
        if type(pid) is not int or pid <= 0 or runtime.get('side') != side or runtime.get('role') != ('client' if client else 'server'):
            raise ValueError('missing actual independent parity runtime identity')
        pids.append(pid)
        if runtime.get('heap_max_bytes') != 3 << 30:
            raise ValueError('both parity runtimes must use the matched actual3GiB heap')
        expected = side == 'unbound'
        if any(runtime.get(field) is not expected for field in ('production_mod_loaded', 'production_mixins',
                                                                'production_initializers', 'production_access_widener')):
            raise ValueError('native control is contaminated or production runtime is not the actual mod')
        mods = runtime.get('loaded_mods', {})
        if ('unbound' in mods) is not expected or not {'minecraft', 'fabricloader', 'java'} <= mods.keys():
            raise ValueError('native/production loaded-mod provenance is missing or inconsistent')
    if len(set(pids)) != 2 or runtimes['vanilla'].get('java_version') != runtimes['unbound'].get('java_version'):
        raise ValueError('parity needs independent matched Java runtimes')
    if memory_policy(runtimes['vanilla']) != memory_policy(runtimes['unbound']):
        raise ValueError('parity JVM memory policy differs between peers')
    for field in ('processors',):
        if runtimes['vanilla'].get(field) != runtimes['unbound'].get(field):
            raise ValueError(f'parity runtime {field} differs')
    native_mods = {key: value for key, value in runtimes['vanilla']['loaded_mods'].items() if not key.startswith('unbound')}
    logical_mods = {key: value for key, value in runtimes['unbound']['loaded_mods'].items() if not key.startswith('unbound')}
    if native_mods != logical_mods:
        raise ValueError('native and logical runtimes use different Minecraft/Fabric dependencies')
    if data.get('heap_max_bytes') != 3 << 30:
        raise ValueError('merged parity heap provenance differs')
    requests = control.get('requests')
    if not isinstance(requests, list):
        raise ValueError('missing actual alternating grant/ack history')
    observed = iter(requests)
    for profile, mode, view, simulation, sample in request_plan(client=client, reload=data.get('lifetime') == 'reload',
                                                             samples=data.get('samples', 0), warmups=data.get('warmup_pairs', 0)):
        order = SIDES if sample % 2 == 0 else tuple(reversed(SIDES))
        for side in order:
            event = next(observed, None)
            if not event or event.get('key') != request_key(profile, mode, view, simulation, sample) or event.get('side') != side:
                raise ValueError('actual process grants did not preserve the fixed alternating request order')
            if event.get('pid') != runtimes[side]['pid'] or event.get('peer_quiescent') is not True \
                    or event.get('peer_state') not in ('stopped', 'exited'):
                raise ValueError('an idle peer JVM was not stopped during a timed request')
            if not 0 < event.get('started_monotonic_ns', 0) < event.get('finished_monotonic_ns', 0):
                raise ValueError('incomplete driver acknowledgement')
    if next(observed, None) is not None:
        raise ValueError('unexpected extra parity requests')
    return pids


@lru_cache(maxsize=32)
def native_watch_halo_columns(view):
    # ThreadedAnvilChunkStorage.isWithinDistance:224-231, including its native one-column margins.
    count = 0
    for x in range(-view - 1, view + 2):
        for z in range(-view - 1, view + 2):
            i, j = max(0, abs(x) - 1), max(0, abs(z) - 1)
            count += min(i, j) ** 2 + max(0, max(i, j) - 1) ** 2 < view ** 2
    return count


def validate_parity(data, *, client, reload, started_epoch_ms, generation_resources=False):
    """Validate every raw pair, then compute strict thresholds without trusting claimed summaries."""
    expected_suite = 'vanilla-parity-client' if client else 'vanilla-parity'
    if data.get('format') != 2 or data.get('suite') != expected_suite or data.get('complete') is not True:
        raise ValueError(f'incomplete or incorrect {expected_suite} result: {data.get("failure", "no completion marker")}')
    if data.get('lifetime') != ('reload' if reload else 'write'):
        raise ValueError('incorrect benchmark JVM lifetime')
    if data.get('samples') != 200 or data.get('warmup_pairs') != 16:
        raise ValueError('parity requires 200 measured pairs and 16 warm-up pairs per group')
    if data.get('sample_start', 0) != 0:
        raise ValueError('parity requires the original fixed sample start0; offset replays are diagnostic only')
    runtime_pids = validate_runtime_control(data, client=client)
    pid = data.get('pid')
    if type(pid) is not int or pid <= 0:
        raise ValueError('missing actual Minecraft JVM identity')
    start, finish = data.get('started_epoch_ms'), data.get('finished_epoch_ms')
    if type(start) is not int or type(finish) is not int or start < started_epoch_ms or finish < start:
        raise ValueError('stale or incomplete parity timestamps')
    positive_number(data.get('heap_max_bytes'), 'actual heap maximum')
    modes = (('visible_reload',) if reload else ('visible',)) if client else (('reload',) if reload else ('cold', 'contiguous'))
    expected = {(profile, mode, view, simulation) for profile in PROFILES for mode in modes for view, simulation in SETTINGS}
    groups = data.get('groups')
    if not isinstance(groups, list) or len(groups) != len(expected):
        raise ValueError('missing required profile/settings/mode group')
    summaries, seen, seeds = [], set(), set()
    for group in groups:
        key = (group.get('profile'), group.get('mode'), group.get('view_distance'), group.get('simulation_distance'))
        if key not in expected or key in seen:
            raise ValueError(f'unexpected or duplicate parity group: {key}')
        seen.add(key)
        profile, mode, view, simulation = key
        setting = SETTINGS.index((view, simulation))
        for side in ('vanilla', 'unbound'):
            world = group.get(side, {})
            dimension = f'unbound:perf_launch_{profile}' if side == 'unbound' else f'unbound_vanilla_perf:{profile}'
            generator = 'dev.kyoki.unbound.worldgen.LogicalChunkGenerator' if side == 'unbound' else 'net.minecraft.world.gen.chunk.NoiseChunkGenerator'
            if world.get('dimension') != dimension or world.get('generator_class') != generator:
                raise ValueError(f'{key}: {side} is not the requested production/native control')
            native_window = (-64, 384) if profile in ('normal', 'amplified') else (0, 256)
            if (world.get('min_y'), world.get('height')) != ((-2032, 4064) if side == 'unbound' else native_window):
                raise ValueError(f'{key}: {side} did not use its shipping/native window')
            if side == 'unbound' and (world.get('coordinate_identity') != 'compact_numeric'
                                      or type(world.get('slab_storage_format')) is not int
                                      or world['slab_storage_format'] != 4):
                raise ValueError(f'{key}: UNBOUND did not use the shipping compact slab owner')
            if type(world.get('seed')) is not int:
                raise ValueError(f'{key}: missing actual world seed')
        if group['vanilla']['seed'] != group['unbound']['seed']:
            raise ValueError(f'{key}: world seeds differ')
        seeds.add(group['vanilla']['seed'])
        pairs, warm = group.get('pairs'), group.get('warmup_pairs')
        if not isinstance(pairs, list) or len(pairs) != 200 or not isinstance(warm, list) or len(warm) != 16:
            raise ValueError(f'{key}: missing measured or warm-up pairs')
        timings = {'vanilla': [], 'unbound': []}
        work = {'vanilla': 0, 'unbound': 0}
        resources = {side: [] for side in SIDES}
        drains = {side: 0 for side in SIDES}
        gpu_terrain_columns = 0
        native_generation_workers = 0
        for sample, pair in enumerate(warm + pairs):
            index = sample - 16
            x, z = parity_coordinate(mode, setting, sample)
            if pair.get('index') != index or (pair.get('chunk_x'), pair.get('chunk_z')) != (x, z):
                raise ValueError(f'{key}: sample {index} is not the fixed matched target')
            if pair.get('first') != ('vanilla' if sample % 2 == 0 else 'unbound'):
                raise ValueError(f'{key}: sample {index} violates alternating order')
            for side in timings:
                measured = pair.get(side, {})
                duration = positive_number(measured.get('ns'), f'{key}/{index}/{side} latency')
                if not client and reload and ((sample + 1) % 16 == 0 or sample + 1 == len(warm) + len(pairs)):
                    drain = measured.get('reload_write_drain_ns')
                    if type(drain) is not int or drain <= 0:
                        raise ValueError(f'{key}/{index}/{side}: missing reload write drain time')
                    if index >= 0:
                        drains[side] += drain
                elif 'reload_write_drain_ns' in measured:
                    raise ValueError(f'{key}/{index}/{side}: unexpected reload write drain')
                if (measured.get('view_distance'), measured.get('simulation_distance')) != (view, simulation):
                    raise ValueError(f'{key}: actual runtime render/simulation settings differ')
                pipeline = measured.get('native_pipeline', {}) if client else measured
                stages = pipeline.get('generation_stage_calls')
                if not isinstance(stages, dict) or any(type(n) is not int or n <= 0 for n in stages.values()):
                    raise ValueError(f'{key}: missing native generation-stage observation')
                if reload and stages:
                    raise ValueError(f'{key}: saved reload unexpectedly generated chunks')
                if not client and mode == 'cold' and pipeline.get('target_noise_calls', 0) <= 0:
                    raise ValueError(f'{key}: cold target was cached or not actually generated')
                required = measured.get('required_columns')
                if type(required) is not int or required != (native_watch_halo_columns(view) if client else 1):
                    raise ValueError(f'{key}: missing actual requested native work')
                completed = 1
                if not client and measured.get('completed_columns') != required:
                    raise ValueError(f'{key}: requested native watch halo did not all reach FULL')
                if client:
                    if (measured.get('server_view_distance'), measured.get('server_simulation_distance')) != (view, simulation):
                        raise ValueError(f'{key}: integrated server settings differ from the real client')
                    if (measured.get('framebuffer_width'), measured.get('framebuffer_height')) != (data.get('framebuffer_width'), data.get('framebuffer_height')):
                        raise ValueError(f'{key}: client framebuffer resolution changed during the benchmark')
                    if measured.get('received_columns') != required:
                        raise ValueError(f'{key}: actual requested native watch halo was not received')
                    if measured.get('ready_rendered_frames', 0) < 2 or measured.get('render_candidate_sections', 0) <= 0:
                        raise ValueError(f'{key}: no actual completed native visible-render coverage')
                    if measured.get('ready_presented_frames', 0) < 2 or measured.get('gpu_completed') is not True:
                        raise ValueError(f'{key}: command submission is not GPU-completed/presented terrain')
                    if not 0 < measured.get('server_ready_ns', 0) <= duration:
                        raise ValueError(f'{key}: client timing does not include server preparation')
                if index >= 0:
                    timings[side].append(duration)
                    work[side] += completed
                    if generation_resources:
                        reading = measured.get('resources')
                        if not isinstance(reading, dict) or any(type(reading.get(field)) is not int or reading[field] < 0
                                for field in ('cpu_ns', 'rss_bytes', 'io_bytes')) or reading['rss_bytes'] == 0:
                            raise ValueError(f'{key}/{index}/{side}: incomplete process resource measurement')
                        resources[side].append(reading)
                    if side == 'unbound':
                        workers = pipeline.get('private_generation_workers', 0)
                        if type(workers) is not int or workers < 0:
                            raise ValueError(f'{key}: invalid native worker observation')
                        native_generation_workers = max(native_generation_workers, workers)
                        gpu_terrain_columns += stages.get('gpu_terrain', 0)
        stats = {}
        batch_elapsed = positive_number(group.get('measured_pair_batch_elapsed_ns'), f'{key} whole alternating batch duration')
        if batch_elapsed < sum(sum(values) for values in timings.values()):
            raise ValueError(f'{key}: recorded batch duration omits measured native work')
        if batch_elapsed < sum(sum(values) for values in timings.values()) + sum(drains.values()):
            raise ValueError(f'{key}: measured batch omits reload write drains')
        for side, values in timings.items():
            stats[side] = {'median_ns': statistics.median(values), 'p95_ns': percentile95(values),
                           'total_request_ns': sum(values), 'completed_work': work[side],
                           'throughput_per_second': work[side] * 1e9 / sum(values)}
            if reload and not client:
                stats[side]['reload_write_drain_ns'] = drains[side]
            if generation_resources:
                use = resources[side]
                stats[side]['generation_resources'] = {'cpu_ns': sum(r['cpu_ns'] for r in use),
                        'p95_rss_bytes': percentile95([r['rss_bytes'] for r in use]), 'io_bytes': sum(r['io_bytes'] for r in use)}
        passed = (stats['unbound']['median_ns'] <= stats['vanilla']['median_ns']
                  and stats['unbound']['p95_ns'] <= stats['vanilla']['p95_ns']
                  and stats['unbound']['throughput_per_second'] >= stats['vanilla']['throughput_per_second'])
        summaries.append({'profile': profile, 'mode': mode, 'view_distance': view, 'simulation_distance': simulation,
                          'samples': 200, 'passed': passed, 'gpu_terrain_columns': gpu_terrain_columns,
                          'native_generation_workers': native_generation_workers, **stats})
        summaries[-1]['measured_pair_batch_elapsed_ns'] = batch_elapsed
    if len(seeds) != 1:
        raise ValueError('benchmark profiles do not share the specified actual world seed')
    return {'passed': all(group['passed'] for group in summaries), 'pid': pid, 'runtime_pids': runtime_pids, 'heap_max_bytes': data['heap_max_bytes'],
            'seed': next(iter(seeds)), 'groups': summaries}


def parity_verdict(summaries, v1_timing_exception, release_target=False):
    strict = all(summary['passed'] for summary in summaries.values())
    verdict = {'passed': strict, 'strict_passed': strict, 'v1_timing_exception': v1_timing_exception, 'lifetimes': summaries}
    if v1_timing_exception or release_target:
        # Extension terrain is offloaded, so the End's vertical void has no GPU terrain work to count.
        expected = {(profile, view) for profile in PROFILES if profile != 'end' for view, _ in SETTINGS}
        demonstrated = {(g['profile'], g['view_distance']) for g in summaries['client-write']['groups']
                        if g['gpu_terrain_columns'] > 0 and g['native_generation_workers'] >= 3}
        missing = sorted(expected - demonstrated)
        verdict['missing_v1_hardware_evidence'] = missing
        verdict['passed'] = not missing
    if release_target:
        failures = []
        for group in summaries['server-write']['groups']:
            native, logical = group['vanilla'], group['unbound']
            timing_gaps = {field: logical[field] - native[field] for field in ('median_ns', 'p95_ns')}
            timing_gaps['mean_ns'] = (logical['total_request_ns'] / logical['completed_work']
                                      - native['total_request_ns'] / native['completed_work'])
            # D53 compares resident bytes before rounding. A tie is a failed
            # RAM comparison with a zero-byte delta, even if CPU and I/O win.
            deltas = {field: logical['generation_resources'][field] - native['generation_resources'][field]
                      for field in ('cpu_ns', 'p95_rss_bytes', 'io_bytes')}
            excess = {field: delta for field, delta in deltas.items()
                      if delta > 0 or (field == 'p95_rss_bytes' and delta == 0)}
            if max(timing_gaps.values()) > RELEASE_GAP_NS or excess:
                failures.append({'profile': group['profile'], 'mode': group['mode'], 'view_distance': group['view_distance'],
                                 'timing_gaps_ns': timing_gaps, 'resource_excess': excess})
        verdict['release_target'] = {'max_generation_gap_ns': RELEASE_GAP_NS,
                                     'p95_rss_requirement': 'strictly_below_vanilla', 'failures': failures}
        verdict['passed'] = verdict['passed'] and not failures
    return verdict


def source_manifest():
    files = [path for path in (ROOT / 'src').rglob('*') if path.is_file()]
    files += [ROOT / name for name in ('build.gradle', 'gradle.properties', 'gradlew', 'scripts/gen_perf.py', 'scripts/parity_launch.gradle')]
    files += [path for path in (ROOT / 'gradle').rglob('*') if path.is_file()]
    return {str(path.relative_to(ROOT)): hashlib.sha256(path.read_bytes()).hexdigest() for path in sorted(files)}


def archive_runtime_inputs(archive, label, client, native_control=False):
    """Keep the actual class/resource trees used by this completed Loom invocation."""
    retained = {}
    for kind in ('classes/java', 'resources'):
        source_sets = ('nativeParity', 'main', 'gametest', 'review') if native_control else ('main', 'review' if client else 'gametest')
        for source_set in source_sets:
            if native_control and kind == 'resources' and source_set != 'nativeParity':
                continue  # These descriptors/configs/datapacks were deliberately absent from its runtime.
            source = ROOT / 'build' / kind / source_set
            if not source.exists():
                continue
            destination = archive / label / kind / source_set
            shutil.copytree(source, destination)
            retained.update({str(path.relative_to(archive)): hashlib.sha256(path.read_bytes()).hexdigest()
                             for path in destination.rglob('*') if path.is_file()})
    return retained


def atomic_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix(path.suffix + '.tmp')
    temporary.write_text(json.dumps(value, indent=2) + '\n')
    temporary.replace(path)


def write_failure_receipt(path, value):
    """A failed diagnostic write must leave process cleanup and the original error intact."""
    try:
        atomic_json(path, value)
    except OSError as failure:
        try:
            print(f'Could not write {path.name}: {failure}', file=sys.stderr, flush=True)
        except OSError:
            pass


def stopped_threads(pid):
    """SIGSTOP must cover every Minecraft thread, including generation/autosave/render workers."""
    tasks = list(Path(f'/proc/{pid}/task').glob('*/status'))
    if not tasks:
        return 0
    for path in tasks:
        try:
            state = next(line for line in path.read_text().splitlines() if line.startswith('State:')).split()[1]
        except (OSError, StopIteration):
            return 0
        if state not in ('T', 't'):
            return 0
    return len(tasks)


def owns_runtime_pid(runtime, pid):
    try:
        command = Path(f'/proc/{pid}/cmdline').read_bytes().split(b'\0')
    except (FileNotFoundError, ProcessLookupError, PermissionError):
        return False
    return all(argument.encode() in command for argument in (f'-Dunbound.perf.nonce={runtime["nonce"]}',
               f'-Dunbound.perf.side={runtime["side"]}', f'-Dunbound.perf.controlDir={runtime["control"]}'))


def pause_runtime(runtime):
    pid = runtime['pid']
    # The ready file is not authority to signal an arbitrary process. Verify this launch's fresh
    # nonce, selected side and exact control directory in the actual Minecraft command line.
    if not Path(f'/proc/{pid}').exists():
        if runtime.get('owned_pid') and runtime['output'].exists() and json.loads(runtime['output'].read_text()).get('complete') is True:
            runtime['exited'] = True
            return 0
    if not owns_runtime_pid(runtime, pid):
        raise ValueError('refusing to signal a PID without this benchmark launch nonce/control/side')
    runtime['owned_pid'] = True
    os.kill(pid, signal.SIGSTOP)
    runtime['paused'] = True
    deadline = time.monotonic() + 30
    while time.monotonic() < deadline:
        count = stopped_threads(pid)
        if count:
            return count
        time.sleep(.01)
    raise TimeoutError('Minecraft peer did not become completely stopped')


def resume_runtime(runtime):
    if runtime.get('paused'):
        try:
            os.kill(runtime['pid'], signal.SIGCONT)
        except ProcessLookupError:
            runtime['exited'] = True
        runtime['paused'] = False


def terminate_runtime(runtime):
    """Also clean startup failures which occurred before the child could publish its ready PID."""
    process = runtime.get('process')
    if process is None:
        return
    pid = runtime.get('pid', process.pid)
    pids = [pid] if owns_runtime_pid(runtime, pid) else []
    for pid in pids:
        try:
            os.kill(pid, signal.SIGCONT)
            os.kill(pid, signal.SIGTERM)
        except ProcessLookupError:
            pass
    if process.poll() is None:
        try:
            os.killpg(process.pid, signal.SIGTERM)  # This Popen started its own session.
        except ProcessLookupError:
            pass
        try:
            process.wait(timeout=30)
        except subprocess.TimeoutExpired:
            for pid in pids:
                if owns_runtime_pid(runtime, pid):
                    try:
                        os.kill(pid, signal.SIGKILL)
                    except ProcessLookupError:
                        pass
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            process.wait()


def require_memory_reserve():
    if os.environ.get('UNBOUND_PARITY_LOW_MEMORY') != '1':
        return
    # Slab reported as reclaimable did not become available before OOM on the no-swap host.
    info = {line.split(':')[0]: int(line.split()[1]) for line in Path('/proc/meminfo').read_text().splitlines()
            if line.startswith(('MemAvailable:', 'SReclaimable:'))}
    if info['MemAvailable'] - info.get('SReclaimable', 0) < 320 * 1024:
        raise RuntimeError(f'low memory reserve, aborting both peers without resampling (KiB): {info}')


def await_control(runtime, path, predicate, timeout=600):
    deadline = time.monotonic() + timeout
    next_check = 0
    while time.monotonic() < deadline:
        if time.monotonic() >= next_check:
            require_memory_reserve()
            next_check = time.monotonic() + .1
        if path.exists():
            value = json.loads(path.read_text())
            if value.get('nonce') == runtime['nonce'] and value.get('side') == runtime['side'] and predicate(value):
                return value
        code = runtime['process'].poll()
        if code is not None:
            raise RuntimeError(f'{runtime["side"]} benchmark exited ({code}) before the required acknowledgement; see {runtime["log_path"]}')
        time.sleep(.02)
    raise TimeoutError(f'{runtime["side"]} timed out waiting for {path.name}; see {runtime["log_path"]}')


def merge_isolated_results(raws, requests, batches):
    """Combine only the two fixed raw sides; never relabel an in-mod world as pristine vanilla."""
    logical, native = raws['unbound'], raws['vanilla']
    for field in ('format', 'suite', 'lifetime', 'samples', 'warmup_pairs', 'sample_start', 'reload_source_mode', 'heap_max_bytes', 'java_version'):
        if logical.get(field) != native.get(field):
            raise ValueError(f'isolated runtime input/output mismatch: {field}')
    if any(raw.get('complete') is not True for raw in raws.values()):
        raise ValueError('an isolated runtime did not finish')
    result = copy.deepcopy(logical)
    result['started_epoch_ms'] = min(raw['started_epoch_ms'] for raw in raws.values())
    result['finished_epoch_ms'] = max(raw['finished_epoch_ms'] for raw in raws.values())
    result['runtime_control'] = {'mode': 'isolated-two-runtime', 'runtimes': {side: raw['runtime_control'] for side, raw in raws.items()},
                                 'requests': requests, 'quiescence': 'idle Minecraft process SIGSTOP; all task threads verified stopped; client GL drained before ack'}
    key = lambda group: (group['profile'], group['mode'], group['view_distance'], group['simulation_distance'])
    native_groups = {key(group): group for group in native['groups']}
    if len(native_groups) != len(native['groups']) or set(native_groups) != {key(group) for group in logical['groups']}:
        raise ValueError('isolated runtime groups differ or contain duplicates')
    for group in result['groups']:
        other = native_groups[key(group)]
        group['vanilla'] = copy.deepcopy(other['vanilla'])
        for kind in ('warmup_pairs', 'pairs'):
            if len(group[kind]) != len(other[kind]):
                raise ValueError('isolated sample counts differ')
            for pair, source in zip(group[kind], other[kind]):
                if any(pair.get(field) != source.get(field) for field in ('index', 'chunk_x', 'chunk_z', 'first')):
                    raise ValueError('isolated raw request identities/order differ')
                if 'vanilla' in pair or 'unbound' in source:
                    raise ValueError('isolated raw result already contains a foreign runtime measurement')
                pair['vanilla'] = copy.deepcopy(source['vanilla'])
        timing = batches[key(group)]
        group['measured_pair_batch_elapsed_ns'] = timing['finished'] - timing['started']
    if 'framebuffer_width' in result:
        for field in ('framebuffer_width', 'framebuffer_height'):
            if result[field] != native.get(field):
                raise ValueError('isolated clients rendered different framebuffer sizes')
    return result


def prepare_isolated_classes(archive, common):
    command = [*common, 'classes', 'gametestClasses', 'reviewClasses', 'nativeParityClasses']
    started = time.time_ns() // 1_000_000
    with (archive / 'prepare.log').open('w') as log:
        code = subprocess.run(command, cwd=ROOT, stdout=log, stderr=subprocess.STDOUT).returncode
    if code:
        raise RuntimeError(f'parity build failed ({code}); see {archive / "prepare.log"}')
    return {'command': command, 'exit_code': code, 'started_epoch_ms': started, 'finished_epoch_ms': time.time_ns() // 1_000_000}


def freeze_java_launch(path):
    """Loom's DLI config/remap pointer and @classpath files are mutable between run profiles."""
    plan = json.loads(path.read_text())
    if plan.get('format') != 1 or plan.get('main_class') != 'net.fabricmc.devlaunchinjector.Main':
        raise ValueError('missing actual exported Loom JavaExec launch')
    inputs = path.parent / (path.stem + '-inputs')
    inputs.mkdir(parents=True, exist_ok=True)
    retained = {}
    def copy_file(source, name):
        source = Path(source)
        destination = inputs / name
        shutil.copy2(source, destination)
        retained[str(destination)] = hashlib.sha256(destination.read_bytes()).hexdigest()
        return destination
    args, has_classpath = [], False
    for index, argument in enumerate(plan['jvm_args']):
        if argument.startswith('@'):
            frozen = copy_file(argument[1:], f'jvm-{index}.args')
            has_classpath |= any(line.strip() in ('-classpath', '-cp', '--class-path') for line in frozen.read_text().splitlines())
            args.append('@' + str(frozen))
        elif argument.startswith('-Dfabric.dli.config='):
            source = Path(argument.split('=', 1)[1])
            text = source.read_text()
            for property_name, filename in (('fabric.remapClasspathFile', 'remapClasspath.txt'), ('log4j.configurationFile', 'log4j.xml')):
                prefix = '\t' + property_name + '='
                for line in text.splitlines():
                    if line.startswith(prefix):
                        frozen = copy_file(line[len(prefix):], filename)
                        text = text.replace(line, prefix + str(frozen))
            destination = inputs / 'launch.cfg'
            destination.write_text(text)
            retained[str(destination)] = hashlib.sha256(destination.read_bytes()).hexdigest()
            args.append('-Dfabric.dli.config=' + str(destination))
        else:
            has_classpath |= argument in ('-cp', '-classpath', '--class-path')
            args.append(argument)
    if plan.get('native_control'):
        forbidden = {str((ROOT / 'build' / 'resources' / source_set).resolve()) for source_set in ('main', 'gametest', 'review')}
        if any(str(Path(entry).resolve()) in forbidden for entry in plan['classpath']):
            raise ValueError('production/test resource directory leaked into native Java classpath')
    # Apply only to the two Minecraft peers, never the build JVM or a user's installation.
    # Keep the real 3 GiB maximum. Give G1 less free space to retain between collections.
    if os.environ.get('UNBOUND_PARITY_LOW_MEMORY') == '1':
        args.extend(LOW_MEMORY_ARGS)
    command = [plan['executable'], *args]
    if not has_classpath:
        command += ['-classpath', os.pathsep.join(plan['classpath'])]
    command += [plan['main_class'], *plan['args']]
    plan.update(jvm_args=args, command=command, frozen_inputs=retained)
    atomic_json(path, plan)
    return plan


def run_isolated_lifetime(archive, label, *, client, reload, common, samples, warmups, profile='', view=0, mode='', sample_start=0):
    """The existing request loop in two persistent, matched JVMs; only the granted process runs."""
    if not Path('/proc/self/status').exists() or not hasattr(signal, 'SIGSTOP'):
        raise RuntimeError('isolated parity requires Linux process quiescence; refusing a contaminated fallback')
    invocation = {'name': label, 'strategy': 'isolated-two-runtime', 'started_epoch_ms': time.time_ns() // 1_000_000, 'runtimes': {}}
    runtimes, requests, batches = {}, [], {}
    test = 'genVanillaParityReload' if reload else 'genVanillaParityWrite'
    phase = ('client-' if client else 'perf-') + ('reload' if reload else 'write')
    excluded = [argument for task in ('compileJava', 'compileGametestJava', 'compileReviewJava', 'compileNativeParityJava',
                                     'processResources', 'processGametestResources', 'processReviewResources', 'processNativeParityResources')
                for argument in ('-x', task)]
    try:
        # Export BOTH launches sequentially before starting either JVM. Gradle/Loom run tasks hold
        # shared project locks; no Gradle process or mutable shared DLI config belongs in a measurement.
        for side in ('unbound', 'vanilla'):
            directory = archive / ('client-' if client else 'server-') / side
            directory.mkdir(parents=True, exist_ok=True)
            control = archive / label / side
            nonce = secrets.token_hex(24)
            filename = f'gen-vanilla-parity-{side}-{label}.json'
            output = archive / filename
            report = archive / f'{label}-{side}-junit.xml'
            launch_path = archive / f'{label}-{side}-launch.json'
            command = [*common, *excluded, 'runReviewClient' if client else 'runGametest',
                       f'-Punbound.perf.side={side}', f'-Punbound.perf.controlDir={control}', f'-Punbound.perf.nonce={nonce}',
                       f'-Punbound.perf.output={output}', f'-PunboundPerfLaunchFile={launch_path}']
            if sample_start:
                command.append(f'-Punbound.perf.sampleStart={sample_start}')
            if side == 'vanilla':
                command.append('-PunboundNativeParity=true')
            if client:
                command += [f'-PunboundReviewDir={directory.relative_to(ROOT)}', f'-Punbound.perf.mode={phase}']
            else:
                command += [f'-PunboundPerfRunDir={directory.relative_to(ROOT)}', f'-PunboundPerfReport={report}',
                            f'-PunboundPhase={phase}', f'-PunboundOnly={test}']
            for property_name, value in (('profile', profile), ('view', view),
                                         ('modeFilter', mode if not reload or client else ''),
                                         ('reloadSourceMode', mode if reload and not client else '')):
                if value:
                    command.append(f'-Punbound.perf.{property_name}={value}')
            log_path = archive / f'{label}-{side}.log'
            log = log_path.open('w')
            runtime = {'side': side, 'control': control, 'nonce': nonce, 'log': log, 'log_path': log_path,
                       'output': output, 'report': report, 'paused': False}
            runtimes[side] = runtime
            export_log = archive / f'{label}-{side}-prepare.log'
            with export_log.open('w') as preparation:
                code = subprocess.run(command, cwd=ROOT, stdout=preparation, stderr=subprocess.STDOUT).returncode
            if code or not launch_path.exists():
                raise RuntimeError(f'{side} JavaExec export failed; see {export_log}')
            plan = freeze_java_launch(launch_path)
            runtime['launch'] = plan
            record = {'preparation_command': command, 'launch_file': str(launch_path), 'command': plan['command']}
            invocation['runtimes'][side] = record
        # Finish each startup before booting the peer, then freeze it before the next JVM begins.
        for side in ('unbound', 'vanilla'):
            runtime = runtimes[side]
            plan, record = runtime['launch'], invocation['runtimes'][side]
            print(f'Launching prepared {label}/{side} Java17 runtime [console: {runtime["log_path"]}]', flush=True)
            record['started_epoch_ms'] = time.time_ns() // 1_000_000
            runtime['process'] = subprocess.Popen(plan['command'], cwd=plan['working_dir'], stdout=runtime['log'], stderr=subprocess.STDOUT, start_new_session=True)
            ready = await_control(runtime, runtime['control'] / 'state.json', lambda value: value.get('state') == 'waiting')
            runtime['pid'] = ready['pid']
            if runtime['pid'] != runtime['process'].pid:
                raise ValueError('ready PID differs from the directly launched Minecraft JVM')
            record['runtime_control'] = ready['runtime_control']
            if os.environ.get('UNBOUND_PARITY_LOW_MEMORY') == '1':
                policy = memory_policy(ready['runtime_control'])
                if any(flag not in policy for flag in LOW_MEMORY_ARGS) or ready['runtime_control'].get('heap_max_bytes') != 3 << 30:
                    raise ValueError(f'{side} did not start with the requested memory policy and 3 GiB maximum')
            pause_runtime(runtime)
        if len({memory_policy(record['runtime_control']) for record in invocation['runtimes'].values()}) != 1:
            raise ValueError('parity JVM memory policy differs between peers')
        serial = 0
        for name, kind, distance, simulation, sample in request_plan(client=client, reload=reload, samples=samples, warmups=warmups,
                                                                   profile=profile, view=view, mode=mode, sample_start=sample_start):
            group = (name, kind, distance, simulation)
            order = SIDES if sample % 2 == 0 else tuple(reversed(SIDES))
            if sample == sample_start + warmups:
                batches[group] = {'started': time.monotonic_ns()}
            for side in order:
                runtime, peer = runtimes[side], runtimes['unbound' if side == 'vanilla' else 'vanilla']
                count = 0 if peer.get('exited') else stopped_threads(peer['pid'])
                if not peer.get('exited') and (not count or not peer['paused']):
                    raise RuntimeError('inactive peer must be fully stopped before granting work')
                serial += 1
                key = request_key(name, kind, distance, simulation, sample)
                atomic_json(runtime['control'] / 'grant.json', {'key': key, 'serial': serial, 'nonce': runtime['nonce']})
                event = {'key': key, 'side': side, 'pid': runtime['pid'], 'peer_quiescent': True,
                         'peer_state': 'exited' if peer.get('exited') else 'stopped', 'peer_thread_count': count,
                         'serial': serial, 'started_monotonic_ns': time.monotonic_ns()}
                requests.append(event)
                resume_runtime(runtime)
                await_control(runtime, runtime['control'] / 'ack.json',
                              lambda value: value.get('key') == key and value.get('serial') == serial and value.get('pid') == runtime['pid'])
                event['finished_monotonic_ns'] = time.monotonic_ns()
                if not peer.get('exited') and not stopped_threads(peer['pid']):
                    raise RuntimeError('idle peer resumed during a timed request')
                pause_runtime(runtime)
                atomic_json(archive / label / 'requests.json', requests)
            if sample == sample_start + warmups + samples - 1:
                batches[group]['finished'] = time.monotonic_ns()
        # Saving/retirement is outside request timers and still runs one JVM at a time.
        for side in SIDES:
            runtime = runtimes[side]
            atomic_json(runtime['control'] / 'grant.json', {'key': 'finish', 'serial': serial + 1, 'nonce': runtime['nonce']})
            resume_runtime(runtime)
            deadline = time.monotonic() + 600
            while runtime['process'].poll() is None:
                require_memory_reserve()
                if time.monotonic() >= deadline:
                    raise TimeoutError(f'{label}/{side} did not exit after the finish grant')
                time.sleep(.1)
            code = runtime['process'].returncode
            record = invocation['runtimes'][side]
            record.update(exit_code=code, finished_epoch_ms=time.time_ns() // 1_000_000,
                          runtime_inputs=archive_runtime_inputs(archive, label + '-' + side, client, side == 'vanilla'))
            if code or not runtime['output'].exists():
                raise RuntimeError(f'{label}/{side} failed; raw evidence retained')
            if not client:
                cases = [case for case in ET.parse(runtime['report']).iter('testcase') if case.get('name', '').lower().endswith('.' + test.lower())]
                if len(cases) != 1 or any(cases[0].find(tag) is not None for tag in ('failure', 'error', 'skipped')):
                    raise ValueError(f'{label}/{side}: missing actual executed {test}')
        raws = {side: json.loads(runtime['output'].read_text()) for side, runtime in runtimes.items()}
        merged = merge_isolated_results(raws, requests, batches)
        invocation.update(exit_code=0, finished_epoch_ms=time.time_ns() // 1_000_000)
        return merged, invocation
    except BaseException as failure:
        invocation.update(exit_code=1, failure=str(failure), finished_epoch_ms=time.time_ns() // 1_000_000)
        write_failure_receipt(archive / f'{label}-failure.json', invocation)
        raise
    finally:
        # A stopped JVM cannot process termination. Always resume every owned stopped child first.
        for runtime in runtimes.values():
            process = runtime.get('process')
            if process is not None and process.poll() is None:
                write_failure_receipt(runtime['control'] / 'grant.json',
                                      {'key': 'abort', 'serial': len(requests) + 1, 'nonce': runtime['nonce']})
                resume_runtime(runtime)
        for runtime in runtimes.values():
            try:
                terminate_runtime(runtime)
            finally:
                runtime['log'].close()


def parity_main(argv):
    parser = argparse.ArgumentParser(description='P5.8 actual native-generation/reload and rendered-client parity')
    parser.add_argument('--vanilla-parity', action='store_true')
    policy = parser.add_mutually_exclusive_group()
    policy.add_argument('--v1-timing-exception', action='store_true', help='D36 v1 performance exception with the full measurement matrix')
    policy.add_argument('--release-target', action='store_true', help='D34 timing and resources, D53 p95 RSS below vanilla, and rendered hardware evidence')
    parser.add_argument('--validate-only', type=Path)
    parser.add_argument('--server-only', action='store_true', help='diagnostic subset; never a P5.8 pass')
    parser.add_argument('--samples', type=int, default=200, help='diagnostic runs may use fewer; P5.8 still requires200')
    parser.add_argument('--warmups', type=int, default=16)
    parser.add_argument('--sample-start', type=int, default=0, help='server-only diagnostic coordinate/request ordinal offset; never a P5.8 pass')
    parser.add_argument('--profile', choices=PROFILES, default='', help='diagnostic profile only')
    parser.add_argument('--view', type=int, choices=(8, 12), default=0, help='diagnostic settings only')
    parser.add_argument('--mode', choices=('cold', 'contiguous'), default='', help='diagnostic writer mode and its saved server-reload coordinate source')
    args = parser.parse_args(argv)
    if args.samples <= 0 or args.warmups < 0 or args.sample_start < 0:
        parser.error('sample counts must be positive/nonnegative')
    if args.sample_start and not args.server_only:
        parser.error('--sample-start requires --server-only; client/full-gate inputs remain unchanged')
    collect_resources = args.v1_timing_exception or args.release_target
    if args.validate_only:
        archive = args.validate_only.resolve()
        metadata = json.loads((archive / 'provenance.json').read_text())
    else:
        parent = ROOT / 'build' / 'gates' / 'phase5'
        parent.mkdir(parents=True, exist_ok=True)
        archive = Path(tempfile.mkdtemp(prefix='vanilla-parity-', dir=parent))
        inputs = source_manifest()
        metadata = {'format': 1, 'started_epoch_ms': time.time_ns() // 1_000_000,
                    'git_sha': subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip(),
                    'platform': platform.platform(), 'cpu_count': os.cpu_count(), 'source_manifest': inputs,
                    'samples': args.samples, 'warmups': args.warmups, 'sample_start': args.sample_start, 'commands': [], 'sourceDrift': {}}
        (archive / 'provenance.json').write_text(json.dumps(metadata, indent=2) + '\n')
        for relative in inputs:
            destination = archive / 'source' / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(ROOT / relative, destination)
            if hashlib.sha256(destination.read_bytes()).hexdigest() != inputs[relative]:
                raise ValueError(f'benchmark input changed while freezing source: {relative}')
        common = ['./gradlew', '--no-daemon', '--console=plain', *os.environ.get('UNBOUND_GRADLE_ARGS', '').split(),
                  f'-Punbound.perf.samples={args.samples}', f'-Punbound.perf.warmups={args.warmups}']
        jobs = [('server-write', False, False, 'gen-vanilla-parity-write.json'),
                ('server-reload', False, True, 'gen-vanilla-parity-reload.json')]
        if not args.server_only:
            jobs += [('client-write', True, False, 'gen-vanilla-parity-client-write.json'),
                     ('client-reload', True, True, 'gen-vanilla-parity-client-reload.json')]
        print(f'P5.8 archive: {archive}', flush=True)
        try:
            metadata['preparation'] = prepare_isolated_classes(archive, common)
        except (OSError, RuntimeError) as failure:
            write_failure_receipt(archive / 'preparation-failure.json', {'failure': str(failure)})
            print(f'FAIL: P5.8 {failure}; evidence: {archive}', flush=True)
            return 1
        for label, client, reload, filename in jobs:
            try:
                job_args = [*common, '-Punbound.perf.generationResources=true'] if collect_resources and label == 'server-write' else common
                raw, invocation = run_isolated_lifetime(archive, label, client=client, reload=reload, common=job_args,
                        samples=args.samples, warmups=args.warmups, profile=args.profile, view=args.view,
                        mode='' if client else args.mode, sample_start=args.sample_start)
            except (OSError, ValueError, RuntimeError, TimeoutError, ET.ParseError) as failure:
                write_failure_receipt(archive / 'validation-failure.json', {'failure': str(failure), 'lifetime': label})
                print(f'FAIL: P5.8 {label}: {failure}; evidence: {archive}', flush=True)
                return 1
            metadata['commands'].append(invocation)
            current = source_manifest()
            metadata['sourceDrift'] = {path: {'before': inputs.get(path), 'after': current.get(path)}
                                       for path in sorted(inputs.keys() | current.keys()) if inputs.get(path) != current.get(path)}
            atomic_json(archive / 'provenance.json', metadata)
            atomic_json(archive / filename, raw)
            if invocation['exit_code'] != 0 or metadata['sourceDrift']:
                print(f'FAIL: P5.8 {label} did not complete cleanly; evidence: {archive}', flush=True)
                return 1
            if raw.get('complete') is not True:
                print(f'FAIL: P5.8 {label}: {raw.get("failure", "incomplete raw result")}; evidence: {archive}', flush=True)
                return 1
        if args.server_only or args.samples != 200 or args.warmups != 16 or args.profile or args.view or args.mode or args.sample_start:
            (archive / 'diagnostic.json').write_text(json.dumps({'status': 'INCOMPLETE', 'reason': 'diagnostic subset/counts; not P5.8 parity evidence'}, indent=2) + '\n')
            print(f'INCOMPLETE: P5.8 diagnostic measurements retained; no parity pass; evidence: {archive}', flush=True)
            return 2
    try:
        if metadata.get('sourceDrift'):
            raise ValueError('benchmark source changed while Minecraft was running')
        commands = metadata.get('commands', [])
        if [command.get('name') for command in commands] != ['server-write', 'server-reload', 'client-write', 'client-reload']:
            raise ValueError('expected all four actual writer/restart/client invocations')
        if any(command.get('exit_code') != 0 for command in commands):
            raise ValueError('a benchmark JVM invocation failed')
        summaries, pids, seeds, policies = {}, set(), set(), set()
        for label, client, reload, filename in (
                ('server-write', False, False, 'gen-vanilla-parity-write.json'),
                ('server-reload', False, True, 'gen-vanilla-parity-reload.json'),
                ('client-write', True, False, 'gen-vanilla-parity-client-write.json'),
                ('client-reload', True, True, 'gen-vanilla-parity-client-reload.json')):
            raw = json.loads((archive / filename).read_text())
            command = next(command for command in commands if command['name'] == label)
            summary = validate_parity(raw, client=client, reload=reload, started_epoch_ms=command['started_epoch_ms'],
                                     generation_resources=collect_resources and label == 'server-write')
            policies.add(memory_policy(raw['runtime_control']['runtimes']['unbound']))
            if raw['finished_epoch_ms'] > command['finished_epoch_ms']:
                raise ValueError('raw measurements extend beyond the corresponding completed JVM invocation')
            if pids.intersection(summary['runtime_pids']):
                raise ValueError('reload/visible measurements reused a previous Minecraft JVM')
            pids.update(summary['runtime_pids']); seeds.add(summary['seed']); summaries[label] = summary
        for prefix in ('server', 'client'):
            if summaries[prefix + '-write']['heap_max_bytes'] != summaries[prefix + '-reload']['heap_max_bytes']:
                raise ValueError('writer/reload native heaps differ')
        if len(seeds) != 1:
            raise ValueError('native/client lifetimes used different seeds')
        if len(policies) != 1:
            raise ValueError('JVM memory policy changed across parity lifetimes')
        verdict = parity_verdict(summaries, args.v1_timing_exception, release_target=args.release_target)
        (archive / 'summary.json').write_text(json.dumps(verdict, indent=2) + '\n')
    except (OSError, ValueError, ET.ParseError) as failure:
        write_failure_receipt(archive / 'validation-failure.json', {'failure': str(failure)})
        print(f'FAIL: P5.8 {failure}; evidence: {archive}', flush=True)
        return 1
    policy = ('D34/D53 ≤60 ms generation gap, CPU and I/O at or below vanilla, p95 RSS strictly below vanilla, GPU terrain and multiple native workers'
              if args.release_target else 'D36 v1 performance exception with GPU terrain and multiple native workers, measurements retained'
              if args.v1_timing_exception else 'strict vanilla median/p95/throughput across all native and actual-rendered groups')
    print(('PASS' if verdict['passed'] else 'FAIL') + f': P5.8 {policy}; evidence: {archive}', flush=True)
    return 0 if verdict['passed'] else 1


def main(argv=None):
    argv = sys.argv[1:] if argv is None else argv
    if '--vanilla-parity' in argv:
        return parity_main(argv)
    parser = argparse.ArgumentParser(description='P4.8 near/far FULL generation benchmark; use --vanilla-parity for P5.8.')
    parser.add_argument('--vanilla-parity', action='store_true', help='run isolated actual-vanilla parity (has additional options)')
    parser.parse_args(argv)  # Help/unknown arguments must exit before any scratch deletion or launch.
    parent = ROOT / 'build' / 'gates'
    parent.mkdir(parents=True, exist_ok=True)
    archive = Path(tempfile.mkdtemp(prefix='genperf-', dir=parent))
    result, report = RUN / 'gen-performance.json', RUN / 'junit.xml'
    result.unlink(missing_ok=True)
    report.unlink(missing_ok=True)
    world = RUN / 'world'
    try:
        if world.exists():
            shutil.rmtree(world)
        if world.exists():
            raise OSError(f'previous benchmark world still exists: {world}')
    except OSError as exc:
        print(f'FAIL: P4.8 cannot prepare a fresh benchmark world: {exc}; evidence: {archive}', flush=True)
        return 1
    started = time.time_ns() // 1_000_000
    cmd = ['./gradlew', 'runGametest', '--no-daemon', '--console=plain',
           *os.environ.get('UNBOUND_GRADLE_ARGS', '').split(), '-PunboundPhase=single', '-PunboundOnly=genPerformance']
    print(f'P4.8 archive: {archive}\n$ ' + ' '.join(cmd), flush=True)
    rc = subprocess.run(cmd, cwd=ROOT).returncode
    for source in (result, report):
        if source.exists():
            shutil.copy(source, archive / source.name)
    try:
        if rc != 0:
            raise ValueError(f'Minecraft benchmark invocation failed with exit {rc}')
        cases = [case for case in ET.parse(archive / report.name).iter('testcase')
                 if case.get('name', '').lower().endswith('.genperformance')]
        if len(cases) != 1 or any(cases[0].find(tag) is not None for tag in ('failure', 'error', 'skipped')):
            raise ValueError('genPerformance did not complete successfully')
        data = json.loads((archive / result.name).read_text())
        summary = validate(data, started_epoch_ms=started)
        (archive / 'summary.json').write_text(json.dumps(summary, indent=2) + '\n')
    except (OSError, ValueError, ET.ParseError) as exc:
        print(f'FAIL: P4.8 {exc}; evidence: {archive}', flush=True)
        return 1
    print(f"PASS: P4.8 200 FULL pairs; far/near median={summary['ratio']:.6f}; evidence: {archive}", flush=True)
    return 0


if __name__ == '__main__':
    sys.exit(main())
