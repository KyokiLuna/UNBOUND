#!/usr/bin/env python3
"""Result-validation regressions; no Gradle or Minecraft process is launched."""
import copy
import contextlib
import errno
import io
import json
from pathlib import Path
import tempfile
import signal
import unittest
from unittest.mock import patch

import gen_perf


def result(factor=1.05):
    pairs = []
    for i in range(200):
        sample = i + 16
        pairs.append({'index': i, 'chunk_x': 256 + sample % 16 * 4, 'chunk_z': 256 + sample // 16 * 4,
                      'first': 'near' if i % 2 == 0 else 'far', 'near_ns': 10_000_000 + i * 1000,
                      'far_ns': round((10_000_000 + i * 1000) * factor)})
    return {'format': 1, 'pipeline': 'FULL', 'pid': 999, 'started_epoch_ms': 2000, 'finished_epoch_ms': 5000,
            'warmup_pairs': 16, 'logical_dimension': 'unbound:overworld', 'near_seed': 17, 'far_seed': 17,
            'near_dimension': 'unbound:testgenperfa', 'far_dimension': 'unbound:testgenperfb',
            'near_frame': {'sector_x': '0', 'sector_z': '0', 'y_sector': '0'},
            'far_frame': {'sector_x': '7629392', 'sector_z': '7629392', 'y_sector': '0'}, 'pairs': pairs}


def parity_result(*, client=False, reload=False, factor=.9):
    modes = (('visible_reload',) if reload else ('visible',)) if client else (('reload',) if reload else ('cold', 'contiguous'))
    groups = []
    for profile in gen_perf.PROFILES:
        for setting, (view, simulation) in enumerate(gen_perf.SETTINGS):
            for mode in modes:
                group = {'profile': profile, 'mode': mode, 'view_distance': view, 'simulation_distance': simulation,
                         'pairs': [], 'warmup_pairs': []}
                for side in ('vanilla', 'unbound'):
                    logical = side == 'unbound'
                    bottom, height = ((-2032, 4064) if logical else ((-64, 384) if profile in ('normal', 'amplified') else (0, 256)))
                    group[side] = {'dimension': f'unbound:perf_launch_{profile}' if logical else f'unbound_vanilla_perf:{profile}',
                                   'generator_class': 'dev.kyoki.unbound.worldgen.LogicalChunkGenerator' if logical else 'net.minecraft.world.gen.chunk.NoiseChunkGenerator',
                                   'seed': 0, 'min_y': bottom, 'height': height}
                    if logical:
                        group[side].update(coordinate_identity='compact_numeric', slab_storage_format=4)
                for sample in range(216):
                    x, z = gen_perf.parity_coordinate(mode, setting, sample)
                    pair = {'index': sample - 16, 'chunk_x': x, 'chunk_z': z, 'first': 'vanilla' if sample % 2 == 0 else 'unbound'}
                    for side in ('vanilla', 'unbound'):
                        duration = round((1_000_000 + sample * 100) * (factor if side == 'unbound' else 1))
                        stages = {} if reload else {'minecraft:noise': 1}
                        pipeline = {'target_noise_calls': 0 if reload else 1, 'generation_stage_calls': stages}
                        measured = {'ns': duration, 'view_distance': view, 'simulation_distance': simulation,
                                    'required_columns': 1, 'completed_columns': 1, **pipeline}
                        if reload and not client and ((sample + 1) % 16 == 0 or sample == 215):
                            measured['reload_write_drain_ns'] = 100
                        if client:
                            measured = {'ns': duration, 'native_pipeline': pipeline, 'server_ready_ns': duration // 2,
                                        'view_distance': view, 'simulation_distance': simulation,
                                        'server_view_distance': view, 'server_simulation_distance': simulation,
                                        'framebuffer_width': 1280, 'framebuffer_height': 720,
                                        'required_columns': gen_perf.native_watch_halo_columns(view),
                                        'received_columns': gen_perf.native_watch_halo_columns(view),
                                        'ready_rendered_frames': 2, 'ready_presented_frames': 2, 'gpu_completed': True, 'render_candidate_sections': 1}
                        pair[side] = measured
                    group['warmup_pairs' if sample < 16 else 'pairs'].append(pair)
                group['measured_pair_batch_elapsed_ns'] = sum(pair[side]['ns'] for pair in group['pairs'] for side in ('vanilla', 'unbound')) * 2
                groups.append(group)
    data = {'format': 2, 'suite': 'vanilla-parity-client' if client else 'vanilla-parity',
            'lifetime': 'reload' if reload else 'write', 'complete': True, 'samples': 200, 'warmup_pairs': 16,
            'pid': 123, 'started_epoch_ms': 2000, 'finished_epoch_ms': 5000, 'heap_max_bytes': 3 << 30,
            'java_version': '17-test', 'framebuffer_width': 1280, 'framebuffer_height': 720, 'groups': groups}
    runtimes = {}
    for side, pid in (('unbound', 123), ('vanilla', 124)):
        production = side == 'unbound'
        mods = {'minecraft': '1.20.1', 'fabricloader': '0.15.11', 'java': '17', 'fabric-api': 'fixture'}
        mods['unbound' if production else 'unbound_native_perf'] = 'fixture'
        runtimes[side] = {'role': 'client' if client else 'server', 'side': side, 'pid': pid,
                          'heap_max_bytes': 3 << 30, 'java_version': '17-test', 'processors': 8, 'loaded_mods': mods,
                          'jvm_arguments': '[-Xmx3g]',
                          **{field: production for field in ('production_mod_loaded', 'production_mixins', 'production_initializers', 'production_access_widener')}}
    requests = []
    for profile, mode, view, simulation, sample in gen_perf.request_plan(client=client, reload=reload, samples=200, warmups=16):
        for side in gen_perf.SIDES if sample % 2 == 0 else tuple(reversed(gen_perf.SIDES)):
            requests.append({'key': gen_perf.request_key(profile, mode, view, simulation, sample), 'side': side,
                             'pid': runtimes[side]['pid'], 'peer_quiescent': True, 'peer_state': 'stopped',
                             'started_monotonic_ns': len(requests) * 2 + 1, 'finished_monotonic_ns': len(requests) * 2 + 2})
    data['runtime_control'] = {'mode': 'isolated-two-runtime', 'runtimes': runtimes, 'requests': requests}
    return data


class VanillaParityValidationTest(unittest.TestCase):
    def test_low_memory_launch_is_identical_for_both_sides_and_retains_heap(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for native in (True, False):
                for enabled in ('0', '1'):
                    path = root / f'{native}-{enabled}.json'
                    gen_perf.atomic_json(path, {'format': 1, 'executable': '/java17', 'jvm_args': ['-Xmx3g'],
                        'classpath': [], 'main_class': 'net.fabricmc.devlaunchinjector.Main',
                        'args': [], 'working_dir': directory, 'native_control': native})
                    with patch.dict(gen_perf.os.environ, UNBOUND_PARITY_LOW_MEMORY=enabled):
                        plan = gen_perf.freeze_java_launch(path)
                    expected = ['-Xmx3g']
                    if enabled == '1':
                        expected.extend(['-XX:+UseG1GC', '-XX:GCTimeRatio=2', '-XX:MinHeapFreeRatio=10',
                                         '-XX:MaxHeapFreeRatio=20', '-XX:MaxGCPauseMillis=30',
                                         '-XX:InitiatingHeapOccupancyPercent=20', '-XX:G1PeriodicGCInterval=1000'])
                    self.assertEqual(expected, plan['jvm_args'])
                    self.assertEqual(expected, plan['command'][1:1 + len(expected)])
                    self.assertEqual(plan, json.loads(path.read_text()))

    def test_mismatched_collector_and_soft_limits_fail_validation(self):
        data = parity_result()
        runtimes = data['runtime_control']['runtimes']
        for runtime in runtimes.values():
            runtime['jvm_arguments'] = '[-Xmx3g, -XX:+UseShenandoahGC, -XX:SoftMaxHeapSize=1536m]'
        gen_perf.validate_runtime_control(data, client=False)
        for args in ('[-Xmx3g]', '[-Xmx3g, -XX:+UseShenandoahGC, -XX:SoftMaxHeapSize=2048m]'):
            runtimes['vanilla']['jvm_arguments'] = args
            with self.assertRaisesRegex(ValueError, 'memory policy'):
                gen_perf.validate_runtime_control(data, client=False)
        for runtime in runtimes.values():
            del runtime['jvm_arguments']
        with self.assertRaisesRegex(ValueError, 'memory policy'):
            gen_perf.validate_runtime_control(data, client=False)

    def test_linux_system_reserve_is_independent_of_gc_tuning(self):
        for low_memory in ('0', '1'):
            with self.subTest(low_memory=low_memory), patch.dict(gen_perf.os.environ, UNBOUND_PARITY_LOW_MEMORY=low_memory):
                # Stop before reaching the 2 GiB floor. Discount reclaimable slab.
                for kib in (2 * 1024**2 - 1, 2 * 1024**2, 3 * 1024**2 - 1):
                    with patch.object(Path, 'read_text', return_value=f'MemAvailable: {kib + 512} kB\nSReclaimable: 512 kB\n'):
                        with self.assertRaisesRegex(RuntimeError, 'memory reserve'):
                            gen_perf.require_memory_reserve()
                with patch.object(Path, 'read_text', return_value='MemAvailable: 3146240 kB\nSReclaimable: 512 kB\n'):
                    gen_perf.require_memory_reserve()

    def test_constrained_peer_wait_aborts_cleanly_before_oom(self):
        class Running:
            def poll(self): return None
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'ack.json'
            with patch.dict(gen_perf.os.environ, UNBOUND_PARITY_LOW_MEMORY='1'), \
                    patch.object(Path, 'read_text', return_value='MemAvailable: 795020 kB\nSReclaimable: 798980 kB\n'):
                with self.assertRaisesRegex(RuntimeError, 'memory reserve'):
                    gen_perf.await_control({'process': Running(), 'side': 'unbound', 'log_path': path}, path, lambda _: True, timeout=.1)

    def test_release_target_requires_resource_receipts_and_enforces_timing_and_resources(self):
        data = parity_result()
        args = dict(client=False, reload=False, started_epoch_ms=1000, generation_resources=True)
        with self.assertRaisesRegex(ValueError, 'incomplete process resource measurement'):
            gen_perf.validate_parity(data, **args)
        for group in data['groups']:
            for pair in group['pairs']:
                for side in gen_perf.SIDES:
                    pair[side]['resources'] = {'cpu_ns': 3, 'rss_bytes': 150_000_000, 'io_bytes': 2048}
                pair['unbound']['resources']['rss_bytes'] -= 1
        generation = gen_perf.validate_parity(data, **args)
        clients = {'groups': [{'profile': p, 'view_distance': view, 'gpu_terrain_columns': 8,
                              'native_generation_workers': 3} for p in gen_perf.PROFILES if p != 'end'
                             for view, _ in gen_perf.SETTINGS], 'passed': True}
        summaries = {'server-write': generation, 'client-write': clients}
        verdict = lambda: gen_perf.parity_verdict(summaries, v1_timing_exception=False, release_target=True)
        self.assertTrue(verdict()['passed'])
        group = generation['groups'][0]
        group['unbound']['median_ns'] = group['vanilla']['median_ns'] + 60_000_000
        self.assertTrue(verdict()['passed'])
        group['unbound']['median_ns'] += 1
        self.assertFalse(verdict()['passed'])
        group['unbound']['median_ns'] -= 1
        group['unbound']['generation_resources']['cpu_ns'] += 1
        self.assertIn('cpu_ns', verdict()['release_target']['failures'][0]['resource_excess'])
        self.assertFalse(verdict()['passed'])
        group['unbound']['generation_resources']['cpu_ns'] -= 1
        group['unbound']['generation_resources']['io_bytes'] += 1
        self.assertFalse(verdict()['passed'])

    def test_release_target_requires_strictly_lower_p95_resident_bytes_in_each_group(self):
        data = parity_result()
        for group in data['groups']:
            for i, pair in enumerate(group['pairs']):
                for side in gen_perf.SIDES:
                    pair[side]['resources'] = {'cpu_ns': 3, 'rss_bytes': 150_000_000, 'io_bytes': 2048}
                # Ten high samples leave the 190th of 200 below vanilla.
                pair['unbound']['resources']['rss_bytes'] += 1 if i < 10 else -1
        clients = {'groups': [{'profile': p, 'view_distance': view, 'gpu_terrain_columns': 8,
                               'native_generation_workers': 3} for p in gen_perf.PROFILES if p != 'end'
                              for view, _ in gen_perf.SETTINGS], 'passed': True}

        def verdict():
            generation = gen_perf.validate_parity(data, client=False, reload=False,
                                                  started_epoch_ms=1000, generation_resources=True)
            return gen_perf.parity_verdict({'server-write': generation, 'client-write': clients},
                                           v1_timing_exception=False, release_target=True)

        self.assertTrue(verdict()['passed'])
        for group in data['groups']:
            group['pairs'][10]['unbound']['resources']['rss_bytes'] += 1
        tied = verdict()
        self.assertFalse(tied['passed'])
        failures = tied['release_target']['failures']
        self.assertEqual(len(data['groups']), len(failures))
        for failure in failures:
            self.assertEqual({'p95_rss_bytes': 0}, failure['resource_excess'])
        for group in data['groups']:
            group['pairs'][10]['unbound']['resources']['rss_bytes'] -= 1
        data['groups'][-1]['pairs'][10]['unbound']['resources']['rss_bytes'] += 2
        result = verdict()
        self.assertFalse(result['passed'])
        self.assertEqual([{'p95_rss_bytes': 1}],
                         [f['resource_excess'] for f in result['release_target']['failures']])

    def test_v1_exception_keeps_strict_results_and_requires_actual_terrain_compute_and_workers(self):
        data = parity_result(client=True, factor=2)
        for group in data['groups']:
            if group['profile'] != 'end':
                probe = group['pairs'][0]['unbound']['native_pipeline']
                probe['generation_stage_calls']['gpu_terrain'] = 4
                probe['private_generation_workers'] = 3
        summarize = lambda: {'client-write': gen_perf.validate_parity(data, client=True, reload=False, started_epoch_ms=1000)}
        verdict = gen_perf.parity_verdict(summarize(), v1_timing_exception=True)
        self.assertTrue(verdict['passed'])
        self.assertFalse(verdict['strict_passed'])
        self.assertFalse(gen_perf.parity_verdict(summarize(), v1_timing_exception=False)['passed'])

        normal = next(group for group in data['groups'] if group['profile'] == 'normal')
        probe = normal['pairs'][0]['unbound']['native_pipeline']
        probe['generation_stage_calls'].pop('gpu_terrain')
        self.assertFalse(gen_perf.parity_verdict(summarize(), v1_timing_exception=True)['passed'],
                         'GPU-completed rendered frames are not terrain generation evidence')
        probe['generation_stage_calls']['gpu_terrain'] = 4
        probe['private_generation_workers'] = 2
        self.assertFalse(gen_perf.parity_verdict(summarize(), v1_timing_exception=True)['passed'])
        normal['pairs'].pop()
        with self.assertRaisesRegex(ValueError, 'missing measured or warm-up pairs'):
            summarize()

    def test_server_offset_replays_original_coordinate_order_but_cannot_pass_full_gate(self):
        request, = gen_perf.request_plan(client=False, reload=False, samples=1, warmups=0,
                                        profile='normal', view=8, mode='cold', sample_start=19)
        self.assertEqual(('normal', 'cold', 8, 5, 19), request)
        self.assertEqual((4480, 4224), gen_perf.parity_coordinate(request[1], 0, request[-1]))
        self.assertEqual(('unbound', 'vanilla'), tuple(reversed(gen_perf.SIDES)) if request[-1] % 2 else gen_perf.SIDES)
        data = parity_result()
        data['sample_start'] = 19
        with self.assertRaisesRegex(ValueError, 'sample start0'):
            gen_perf.validate_parity(data, client=False, reload=False, started_epoch_ms=1000)

    def test_server_reload_targets_are_selected_from_the_actual_writer_subset(self):
        for mode in ('', 'cold', 'contiguous'):
            for profile in ('', 'normal', 'end'):
                for view in (0, 8, 12):
                    for start in (0, 19):
                        options = dict(client=False, samples=6, warmups=16, profile=profile,
                                       view=view, mode=mode, sample_start=start)
                        written = set()
                        for name, kind, distance, simulation, sample in gen_perf.request_plan(reload=False, **options):
                            setting = gen_perf.SETTINGS.index((distance, simulation))
                            written.add((name, distance, simulation, *gen_perf.parity_coordinate(kind, setting, sample)))
                        reloaded = list(gen_perf.request_plan(reload=True, **options))
                        with self.subTest(mode=mode, profile=profile, view=view, start=start):
                            self.assertTrue(reloaded, 'a writer mode filter must not discard every reload request')
                            groups = {}
                            for name, kind, distance, simulation, sample in reloaded:
                                setting = gen_perf.SETTINGS.index((distance, simulation))
                                coordinate = gen_perf.parity_coordinate(mode or 'cold', setting, sample)
                                self.assertIn((name, distance, simulation, *coordinate), written,
                                              'saved reload must not generate a different cold/contiguous grid')
                                groups.setdefault((name, distance, simulation), []).append(sample)
                            for samples in groups.values():
                                self.assertEqual(list(range(start, start + 22)), samples)
                                self.assertEqual(list(range(start + 16, start + 22)), samples[16:],
                                                 'six measured requests follow sixteen separate warmups')

    def test_contiguous_filter_reaches_reload_coordinate_selection_without_filtering_reload_status(self):
        class PreparedOnly(Exception): pass
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); archive = root / 'archive'; archive.mkdir()
            with patch.object(gen_perf, 'ROOT', root), \
                    patch.object(gen_perf.subprocess, 'run', side_effect=PreparedOnly) as prepare, \
                    patch.object(gen_perf.subprocess, 'Popen') as launch:
                with self.assertRaises(PreparedOnly):
                    gen_perf.run_isolated_lifetime(archive, 'server-reload', client=False, reload=True,
                            common=[], samples=6, warmups=16, profile='normal', view=8, mode='contiguous', sample_start=19)
            command = prepare.call_args.args[0]
            self.assertIn('-Punbound.perf.reloadSourceMode=contiguous', command)
            self.assertNotIn('-Punbound.perf.modeFilter=contiguous', command)
            self.assertIn('-Punbound.perf.sampleStart=19', command)
            launch.assert_not_called()

        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with patch.object(gen_perf, 'ROOT', root), patch.object(gen_perf, 'source_manifest', return_value={}), \
                    patch.object(gen_perf, 'prepare_isolated_classes', return_value={}), \
                    patch.object(gen_perf.subprocess, 'check_output', return_value='fixture-sha'), \
                    patch.object(gen_perf, 'run_isolated_lifetime', side_effect=lambda archive, label, **kw:
                            ({'complete': True}, {'name': label, 'exit_code': 0})) as run, \
                    contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(2, gen_perf.parity_main(['--vanilla-parity', '--server-only', '--samples', '6',
                        '--warmups', '16', '--sample-start', '19', '--profile', 'normal', '--view', '8', '--mode', 'contiguous']))
            self.assertEqual(['server-write', 'server-reload'], [call.args[1] for call in run.call_args_list])
            self.assertEqual(['contiguous', 'contiguous'], [call.kwargs['mode'] for call in run.call_args_list])

    def test_in_mod_or_contaminated_native_controls_fail_closed(self):
        for mutate in (lambda d: d.pop('runtime_control'),
                       lambda d: d['runtime_control']['runtimes']['vanilla'].update(production_mixins=True),
                       lambda d: d['runtime_control']['runtimes']['vanilla'].update(production_access_widener=True),
                       lambda d: d['runtime_control']['runtimes']['vanilla']['loaded_mods'].update(unbound='leaked'),
                       lambda d: d['runtime_control']['runtimes']['vanilla'].update(heap_max_bytes=6 << 30),
                       lambda d: d['runtime_control']['runtimes']['vanilla'].update(pid=123)):
            data = parity_result()
            mutate(data)
            with self.assertRaises(ValueError):
                gen_perf.validate_parity(data, client=False, reload=False, started_epoch_ms=1000)

    def test_actual_grant_order_and_peer_quiescence_are_required(self):
        for mutate in (lambda d: d['runtime_control']['requests'].pop(),
                       lambda d: d['runtime_control']['requests'][0].update(side='unbound'),
                       lambda d: d['runtime_control']['requests'][0].update(peer_quiescent=False),
                       lambda d: d['runtime_control']['requests'][0].update(finished_monotonic_ns=0)):
            data = parity_result()
            mutate(data)
            with self.assertRaises(ValueError):
                gen_perf.validate_parity(data, client=False, reload=False, started_epoch_ms=1000)

    def test_isolated_raw_sides_merge_only_when_every_request_identity_matches(self):
        original = parity_result()
        raws = {}
        batches = {}
        for group in original['groups']:
            key = (group['profile'], group['mode'], group['view_distance'], group['simulation_distance'])
            batches[key] = {'started': 100, 'finished': 100 + group['measured_pair_batch_elapsed_ns']}
        for side in gen_perf.SIDES:
            raw = copy.deepcopy(original)
            raw['runtime_control'] = original['runtime_control']['runtimes'][side]
            raw['pid'] = raw['runtime_control']['pid']
            other = 'unbound' if side == 'vanilla' else 'vanilla'
            for group in raw['groups']:
                group.pop(other)
                for pair in group['warmup_pairs'] + group['pairs']:
                    pair.pop(other)
            raws[side] = raw
        merged = gen_perf.merge_isolated_results(raws, original['runtime_control']['requests'], batches)
        self.assertTrue(gen_perf.validate_parity(merged, client=False, reload=False, started_epoch_ms=1000)['passed'])
        self.assertEqual(original['groups'][0]['pairs'][0], merged['groups'][0]['pairs'][0])
        raws['vanilla']['groups'][0]['pairs'][0]['chunk_x'] += 1
        with self.assertRaises(ValueError):
            gen_perf.merge_isolated_results(raws, original['runtime_control']['requests'], batches)

    def test_driver_never_signals_an_unverified_pid(self):
        runtime = {'pid': 123456, 'nonce': 'fresh', 'side': 'vanilla', 'control': Path('/fixture/control')}
        with patch.object(Path, 'read_bytes', return_value=b'java\0-Dunbound.perf.nonce=another-run\0'), \
                patch.object(gen_perf.os, 'kill') as signal_pid:
            with self.assertRaises(ValueError):
                gen_perf.pause_runtime(runtime)
            signal_pid.assert_not_called()
        self.assertNotIn('owned_pid', runtime)

    def test_direct_java_launch_freezes_all_mutable_loom_pointer_files(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            original = root / 'mutable'; original.mkdir()
            remap = original / 'remapClasspath.txt'; remap.write_text('native-original')
            log4j = original / 'log4j.xml'; log4j.write_text('<original/>')
            config = original / 'launch.cfg'
            config.write_text(f'commonProperties\n\tfabric.remapClasspathFile={remap}\n\tlog4j.configurationFile={log4j}\n')
            argfile = original / 'classpath.args'; argfile.write_text('-classpath\n/fixed/native.jar')
            path = root / 'launch.json'
            gen_perf.atomic_json(path, {'format': 1, 'executable': '/java17', 'jvm_args': ['@' + str(argfile), '-Dfabric.dli.config=' + str(config), '-Xmx3g'],
                                       'classpath': ['/fixed/native.jar'], 'main_class': 'net.fabricmc.devlaunchinjector.Main',
                                       'args': [], 'working_dir': str(root), 'native_control': True})
            with patch.object(gen_perf, 'ROOT', root):
                plan = gen_perf.freeze_java_launch(path)
            for source in (remap, log4j, config, argfile): source.write_text('overwritten by peer preparation')
            inputs = root / 'launch-inputs'
            self.assertEqual('native-original', (inputs / 'remapClasspath.txt').read_text())
            self.assertEqual('<original/>', (inputs / 'log4j.xml').read_text())
            self.assertIn(str(inputs / 'remapClasspath.txt'), (inputs / 'launch.cfg').read_text())
            self.assertEqual('-classpath\n/fixed/native.jar', (inputs / 'jvm-0.args').read_text())
            self.assertEqual('/java17', plan['command'][0])
            self.assertEqual('net.fabricmc.devlaunchinjector.Main', plan['command'][-1])
            self.assertNotIn('-classpath', plan['command'], 'Loom argfile already supplies the complete actual classpath')

    def test_native_java_launch_rejects_production_resources_before_boot(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); path = root / 'launch.json'
            gen_perf.atomic_json(path, {'format': 1, 'executable': '/java17', 'jvm_args': [],
                                       'classpath': [str(root / 'build/resources/main')], 'main_class': 'net.fabricmc.devlaunchinjector.Main',
                                       'args': [], 'working_dir': str(root), 'native_control': True})
            with patch.object(gen_perf, 'ROOT', root), self.assertRaisesRegex(ValueError, 'resource directory leaked'):
                gen_perf.freeze_java_launch(path)

    def test_failed_second_boot_resumes_stopped_peer_before_termination(self):
        self.check_failed_second_boot(disk_full=False)

    def test_unwritable_failure_receipt_still_retires_both_peers(self):
        self.check_failed_second_boot(disk_full=True)

    def check_failed_second_boot(self, *, disk_full):
        class Launcher:
            count = 0
            def __init__(self):
                self.done = False; Launcher.count += 1; self.pid = 1000 + Launcher.count
            def poll(self): return 0 if self.done else None
            def terminate(self): self.done = True
            def wait(self, timeout=None): self.done = True; return 0
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); archive = root / 'archive'; archive.mkdir()
            control = {'heap_max_bytes': 3 << 30, 'jvm_arguments': '[-Xmx3g, ' + ', '.join(gen_perf.LOW_MEMORY_ARGS) + ']'}
            states = [{'pid': 1001, 'runtime_control': control}, RuntimeError('second boot failed')]
            order = []
            def pause(runtime):
                runtime.update(paused=True, owned_pid=True)
            def export(command, **kwargs):
                order.append('prepare')
                path = Path(next(value.split('=', 1)[1] for value in command if value.startswith('-PunboundPerfLaunchFile=')))
                path.write_text('{}')
                return type('Completed', (), {'returncode': 0})()
            def launch(*args, **kwargs):
                order.append('launch')
                self.assertEqual(['java'], args[0], 'measurements launch prepared Java, never Gradle')
                return Launcher()
            write_json = gen_perf.atomic_json
            def write_receipt(path, value):
                if disk_full:
                    raise OSError(errno.ENOSPC, 'benchmark volume is full')
                write_json(path, value)
            errors = io.StringIO()
            with patch.object(gen_perf, 'ROOT', root), patch.object(gen_perf.subprocess, 'Popen', side_effect=launch), \
                    patch.object(gen_perf, 'await_control', side_effect=states), patch.object(gen_perf, 'pause_runtime', side_effect=pause), \
                    patch.object(gen_perf.subprocess, 'run', side_effect=export), \
                    patch.object(gen_perf, 'freeze_java_launch', return_value={'command': ['java'], 'working_dir': str(root)}), \
                    patch.object(gen_perf, 'atomic_json', side_effect=write_receipt), \
                    patch.object(gen_perf, 'owns_runtime_pid', side_effect=lambda runtime, pid: runtime.get('pid') == pid), \
                    patch.object(gen_perf.os, 'killpg') as signal_session, patch.object(gen_perf.os, 'kill') as signal_pid, \
                    contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(errors):
                with self.assertRaisesRegex(RuntimeError, 'second boot failed'):
                    gen_perf.run_isolated_lifetime(archive, 'server-write', client=False, reload=False, common=[], samples=1, warmups=0)
            self.assertEqual((1001, signal.SIGCONT), signal_pid.call_args_list[0].args)
            self.assertIn((1001, signal.SIGTERM), [call.args for call in signal_pid.call_args_list[1:]])
            self.assertIn((1002, signal.SIGTERM), [call.args for call in signal_session.call_args_list])
            self.assertEqual(not disk_full, (archive / 'server-write-failure.json').exists())
            if disk_full:
                self.assertIn('benchmark volume is full', errors.getvalue())
            self.assertEqual(['prepare', 'prepare'], order[:2], 'both launch plans are frozen before either JVM starts')

    def test_all_required_native_and_client_groups_are_validated(self):
        for client in (False, True):
            for reload in (False, True):
                with self.subTest(client=client, reload=reload):
                    summary = gen_perf.validate_parity(parity_result(client=client, reload=reload),
                                                       client=client, reload=reload, started_epoch_ms=1000)
                    self.assertTrue(summary['passed'])
                    self.assertEqual(8 if client or reload else 16, len(summary['groups']))

    def test_strict_median_threshold_has_no_old_ten_percent_tolerance(self):
        summary = gen_perf.validate_parity(parity_result(factor=1.0001), client=False, reload=False, started_epoch_ms=1000)
        self.assertFalse(summary['passed'])

    def test_p95_and_throughput_each_fail_independently_of_the_median(self):
        for changed, multiplier in ((range(189, 200), 2), (range(199, 200), 2000)):
            with self.subTest(changed=changed):
                data = parity_result(factor=.9)
                for index in changed:
                    data['groups'][0]['pairs'][index]['unbound']['ns'] *= multiplier
                data['groups'][0]['measured_pair_batch_elapsed_ns'] = sum(pair[side]['ns'] for pair in data['groups'][0]['pairs']
                                                                          for side in ('vanilla', 'unbound')) * 2
                summary = gen_perf.validate_parity(data, client=False, reload=False, started_epoch_ms=1000)
                self.assertFalse(summary['passed'])
                self.assertLess(summary['groups'][0]['unbound']['median_ns'], summary['groups'][0]['vanilla']['median_ns'])

    def test_batch_duration_cannot_omit_native_dependency_work(self):
        data = parity_result()
        data['groups'][0]['measured_pair_batch_elapsed_ns'] = 1
        with self.assertRaises(ValueError):
            gen_perf.validate_parity(data, client=False, reload=False, started_epoch_ms=1000)

    def test_nonshipping_profile_or_logical_generator_as_native_control_is_rejected(self):
        for side, field, wrong in (('unbound', 'height', 384), ('unbound', 'height', 1536),
                                   ('unbound', 'dimension', 'unbound:perf_normal'),
                                   ('unbound', 'coordinate_identity', 'legacy'),
                                   ('unbound', 'slab_storage_format', 3),
                                   ('vanilla', 'generator_class', 'dev.kyoki.unbound.worldgen.LogicalChunkGenerator')):
            data = parity_result()
            data['groups'][0][side][field] = wrong
            with self.subTest(side=side, field=field, wrong=wrong), self.assertRaises(ValueError):
                gen_perf.validate_parity(data, client=False, reload=False, started_epoch_ms=1000)

    def test_server_reload_drain_is_symmetric_and_included_in_batch(self):
        for side in ('vanilla', 'unbound'):
            for sample, value in ((15, None), (31, 0), (215, None), (32, 10), (31, 10**12)):
                with self.subTest(side=side, sample=sample, value=value):
                    data = parity_result(reload=True)
                    group = data['groups'][0]
                    row = (group['warmup_pairs'] + group['pairs'])[sample][side]
                    if value is None:
                        del row['reload_write_drain_ns']
                    else:
                        row['reload_write_drain_ns'] = value
                    with self.assertRaisesRegex(ValueError, 'drain'):
                        gen_perf.validate_parity(data, client=False, reload=True, started_epoch_ms=1000)

    def test_saved_reload_cannot_pass_after_silent_regeneration(self):
        for client in (False, True):
            data = parity_result(client=client, reload=True)
            measured = data['groups'][0]['pairs'][0]['unbound']
            (measured['native_pipeline'] if client else measured)['generation_stage_calls'] = {'minecraft:noise': 1}
            with self.subTest(client=client), self.assertRaises(ValueError):
                gen_perf.validate_parity(data, client=client, reload=True, started_epoch_ms=1000)

    def test_server_future_or_partial_halo_cannot_stand_in_for_rendered_client(self):
        for field, wrong in (('required_columns', 1), ('received_columns', 1), ('ready_rendered_frames', 0),
                             ('ready_presented_frames', 0), ('gpu_completed', False), ('render_candidate_sections', 0), ('server_ready_ns', 10**12)):
            data = parity_result(client=True)
            data['groups'][0]['pairs'][0]['unbound'][field] = wrong
            with self.subTest(field=field), self.assertRaises(ValueError):
                gen_perf.validate_parity(data, client=True, reload=False, started_epoch_ms=1000)

    def test_counts_order_coordinates_and_freshness_fail_closed(self):
        for mutate in (lambda d: d['groups'].pop(), lambda d: d['groups'][0]['pairs'].pop(),
                       lambda d: d['groups'][0]['pairs'][0].update(first='unbound'),
                       lambda d: d['groups'][0]['pairs'][0].update(chunk_x=0),
                       lambda d: d.update(samples=1), lambda d: d.update(complete=False),
                       lambda d: d.update(started_epoch_ms=0)):
            data = parity_result()
            mutate(data)
            with self.assertRaises(ValueError):
                gen_perf.validate_parity(data, client=False, reload=False, started_epoch_ms=1000)

    def test_full_runner_keeps_slow_raw_evidence_and_never_resamples(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            run = root / 'build' / 'gametest'
            run.mkdir(parents=True)
            now = [1000]
            launched = []

            def clock():
                now[0] += 10
                return now[0] * 1_000_000

            def minecraft(archive, label, *, client, reload, **kwargs):
                raw = parity_result(client=client, reload=reload, factor=1.1)
                offset = len(launched) * 2
                raw['runtime_control']['runtimes']['unbound']['pid'] += offset
                raw['runtime_control']['runtimes']['vanilla']['pid'] += offset
                for event in raw['runtime_control']['requests']:
                    event['pid'] += offset
                raw.update(pid=123 + offset, started_epoch_ms=now[0] + 1, finished_epoch_ms=now[0] + 2)
                now[0] += 3
                launched.append((client, reload))
                return raw, {'name': label, 'exit_code': 0, 'started_epoch_ms': raw['started_epoch_ms'] - 1,
                              'finished_epoch_ms': raw['finished_epoch_ms'] + 1}

            with patch.object(gen_perf, 'ROOT', root), patch.object(gen_perf, 'RUN', run), \
                    patch.object(gen_perf, 'source_manifest', return_value={}), \
                    patch.object(gen_perf, 'prepare_isolated_classes', return_value={}), \
                    patch.object(gen_perf.subprocess, 'check_output', return_value='fixture-sha'), \
                    patch.object(gen_perf, 'run_isolated_lifetime', side_effect=minecraft), \
                    patch.object(gen_perf.time, 'time_ns', side_effect=clock), contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(1, gen_perf.parity_main(['--vanilla-parity']))
            self.assertEqual([(False, False), (False, True), (True, False), (True, True)], launched)
            archive = next((root / 'build' / 'gates' / 'phase5').glob('vanilla-parity-*'))
            self.assertEqual(4, len(list(archive.glob('gen-vanilla-parity-*.json'))))
            self.assertFalse(json.loads((archive / 'summary.json').read_text())['passed'])


class GenerationPerformanceValidationTest(unittest.TestCase):
    def test_legacy_help_and_unknown_arguments_never_delete_scratch_or_launch(self):
        for args, code in ((['--help'], 0), (['--not-a-benchmark-option'], 2)):
            with self.subTest(args=args), patch.object(gen_perf.shutil, 'rmtree') as remove, \
                    patch.object(gen_perf.subprocess, 'run') as launch, \
                    contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
                with self.assertRaises(SystemExit) as stopped:
                    gen_perf.main(args)
                self.assertEqual(code, stopped.exception.code)
                remove.assert_not_called()
                launch.assert_not_called()

    def test_valid_raw_samples_determine_the_median(self):
        summary = gen_perf.validate(result(), started_epoch_ms=1000)
        self.assertAlmostEqual(1.05, summary['ratio'], places=7)
        self.assertEqual(200, summary['samples'])

    def test_slow_generation_fails_even_with_a_claimed_passing_ratio(self):
        sample = result(1.101)
        sample['ratio'] = .5
        with self.assertRaises(ValueError):
            gen_perf.validate(sample, started_epoch_ms=1000)

    def test_incomplete_run_fails(self):
        sample = result()
        sample['pairs'].pop()
        with self.assertRaises(ValueError):
            gen_perf.validate(sample, started_epoch_ms=1000)

    def test_invalid_timings_fail(self):
        for timing in (0, -1, float('nan'), float('inf'), True):
            sample = result()
            sample['pairs'][17]['near_ns'] = timing
            with self.assertRaises(ValueError):
                gen_perf.validate(sample, started_epoch_ms=1000)

    def test_stale_result_and_invalid_process_identity_fail(self):
        sample = result()
        with self.assertRaises(ValueError):
            gen_perf.validate(sample, started_epoch_ms=3000)
        sample['pid'] = 0
        with self.assertRaises(ValueError):
            gen_perf.validate(sample, started_epoch_ms=1000)

    def test_cached_coordinates_or_unbalanced_order_fail(self):
        for field, wrong in (('chunk_x', 256), ('first', 'near')):
            sample = result()
            sample['pairs'][3][field] = wrong
            with self.assertRaises(ValueError):
                gen_perf.validate(sample, started_epoch_ms=1000)

    def test_partial_pipeline_or_wrong_frame_fail(self):
        for change in ({'pipeline': 'NOISE'}, {'warmup_pairs': 0}, {'far_frame': result()['near_frame']}):
            sample = copy.deepcopy(result())
            sample.update(change)
            with self.assertRaises(ValueError):
                gen_perf.validate(sample, started_epoch_ms=1000)

    def test_failed_ratio_keeps_raw_evidence_without_a_second_attempt(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            run = root / 'build' / 'gametest'
            run.mkdir(parents=True)

            def minecraft(*args, **kwargs):
                (run / 'gen-performance.json').write_text(json.dumps(result(1.2)))
                (run / 'junit.xml').write_text('<testsuite><testcase name="generationperformancegametest.genperformance"/></testsuite>')
                return type('Completed', (), {'returncode': 0})()

            with patch.object(gen_perf, 'ROOT', root), patch.object(gen_perf, 'RUN', run):
                with patch.object(gen_perf.subprocess, 'run', side_effect=minecraft) as launch, patch.object(gen_perf.time, 'time_ns', return_value=1_000_000_000):
                    with contextlib.redirect_stdout(io.StringIO()):
                        self.assertEqual(1, gen_perf.main([]))
                    self.assertEqual(1, launch.call_count)
            evidence = list((root / 'build' / 'gates').glob('genperf-*/gen-performance.json'))
            self.assertEqual(1, len(evidence))
            self.assertEqual(200, len(json.loads(evidence[0].read_text())['pairs']))

    def test_world_removal_failure_prevents_benchmark_launch(self):
        for failure in (PermissionError('world removal denied'), None):
            with self.subTest(failure=failure), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                run = root / 'build' / 'gametest'
                world = run / 'world'
                world.mkdir(parents=True)
                (world / 'old-chunk').write_text('previous benchmark terrain')
                with patch.object(gen_perf, 'ROOT', root), patch.object(gen_perf, 'RUN', run):
                    with patch.object(gen_perf.shutil, 'rmtree', side_effect=failure), patch.object(gen_perf.subprocess, 'run') as launch:
                        with contextlib.redirect_stdout(io.StringIO()):
                            self.assertEqual(1, gen_perf.main([]))
                        launch.assert_not_called()
                self.assertEqual('previous benchmark terrain', (world / 'old-chunk').read_text())


if __name__ == '__main__':
    unittest.main()
