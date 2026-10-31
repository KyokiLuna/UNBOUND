#!/usr/bin/env python3
"""Result-validation regressions; no Gradle or Minecraft process is launched."""
import copy
import contextlib
import io
import json
from pathlib import Path
import tempfile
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
                    bottom, height = ((-768, 1536) if logical else ((-64, 384) if profile in ('normal', 'amplified') else (0, 256)))
                    group[side] = {'dimension': f'unbound:perf_{profile}' if logical else f'unbound_vanilla_perf:{profile}',
                                   'generator_class': 'dev.kyoki.unbound.worldgen.LogicalChunkGenerator' if logical else 'net.minecraft.world.gen.chunk.NoiseChunkGenerator',
                                   'seed': 0, 'min_y': bottom, 'height': height}
                for sample in range(216):
                    x, z = gen_perf.parity_coordinate(mode, setting, sample)
                    pair = {'index': sample - 16, 'chunk_x': x, 'chunk_z': z, 'first': 'vanilla' if sample % 2 == 0 else 'unbound'}
                    for side in ('vanilla', 'unbound'):
                        duration = round((1_000_000 + sample * 100) * (factor if side == 'unbound' else 1))
                        stages = {} if reload else {'minecraft:noise': 1}
                        pipeline = {'target_noise_calls': 0 if reload else 1, 'generation_stage_calls': stages}
                        measured = {'ns': duration, 'view_distance': view, 'simulation_distance': simulation,
                                    'required_columns': 1, 'completed_columns': 1, **pipeline}
                        if client:
                            measured = {'ns': duration, 'native_pipeline': pipeline, 'server_ready_ns': duration // 2,
                                        'view_distance': view, 'simulation_distance': simulation,
                                        'server_view_distance': view, 'server_simulation_distance': simulation,
                                        'framebuffer_width': 1280, 'framebuffer_height': 720,
                                        'required_columns': gen_perf.native_watch_halo_columns(view),
                                        'received_columns': gen_perf.native_watch_halo_columns(view),
                                        'ready_rendered_frames': 2, 'render_candidate_sections': 1}
                        pair[side] = measured
                    group['warmup_pairs' if sample < 16 else 'pairs'].append(pair)
                group['measured_pair_batch_elapsed_ns'] = sum(pair[side]['ns'] for pair in group['pairs'] for side in ('vanilla', 'unbound')) * 2
                groups.append(group)
    return {'format': 2, 'suite': 'vanilla-parity-client' if client else 'vanilla-parity',
            'lifetime': 'reload' if reload else 'write', 'complete': True, 'samples': 200, 'warmup_pairs': 16,
            'pid': 123, 'started_epoch_ms': 2000, 'finished_epoch_ms': 5000, 'heap_max_bytes': 3 << 30,
            'framebuffer_width': 1280, 'framebuffer_height': 720, 'groups': groups}


class VanillaParityValidationTest(unittest.TestCase):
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

    def test_old_reduced_window_or_logical_generator_as_native_control_is_rejected(self):
        for side, field, wrong in (('unbound', 'height', 384), ('unbound', 'height', 4064),
                                   ('vanilla', 'generator_class', 'dev.kyoki.unbound.worldgen.LogicalChunkGenerator')):
            data = parity_result()
            data['groups'][0][side][field] = wrong
            with self.subTest(side=side, field=field, wrong=wrong), self.assertRaises(ValueError):
                gen_perf.validate_parity(data, client=False, reload=False, started_epoch_ms=1000)

    def test_saved_reload_cannot_pass_after_silent_regeneration(self):
        for client in (False, True):
            data = parity_result(client=client, reload=True)
            measured = data['groups'][0]['pairs'][0]['unbound']
            (measured['native_pipeline'] if client else measured)['generation_stage_calls'] = {'minecraft:noise': 1}
            with self.subTest(client=client), self.assertRaises(ValueError):
                gen_perf.validate_parity(data, client=client, reload=True, started_epoch_ms=1000)

    def test_server_future_or_partial_halo_cannot_stand_in_for_rendered_client(self):
        for field, wrong in (('required_columns', 1), ('received_columns', 1), ('ready_rendered_frames', 0),
                             ('render_candidate_sections', 0), ('server_ready_ns', 10**12)):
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

            def minecraft(command, **kwargs):
                client = 'runReviewClient' in command
                reload = any(argument.endswith('=client-reload') or argument.endswith('=perf-reload') for argument in command)
                raw = parity_result(client=client, reload=reload, factor=1.1)
                raw.update(pid=100 + len(launched), started_epoch_ms=now[0] + 1, finished_epoch_ms=now[0] + 2)
                now[0] += 3
                launched.append((client, reload))
                if client:
                    relative = Path(next(argument.split('=', 1)[1] for argument in command if argument.startswith('-PunboundReviewDir=')))
                    self.assertFalse(relative.is_absolute(), 'Loom runDir must be project-relative, as in the native review launch')
                    target = Path(kwargs['cwd']) / relative
                    filename = f'gen-vanilla-parity-client-{"reload" if reload else "write"}.json'
                else:
                    target = run
                    filename = f'gen-vanilla-parity-{"reload" if reload else "write"}.json'
                    name = 'genvanillaparityreload' if reload else 'genvanillaparitywrite'
                    (run / 'junit.xml').write_text(f'<testsuite><testcase name="generationperformancegametest.{name}"/></testsuite>')
                target.mkdir(parents=True, exist_ok=True)
                (target / filename).write_text(json.dumps(raw))
                return type('Completed', (), {'returncode': 0})()

            with patch.object(gen_perf, 'ROOT', root), patch.object(gen_perf, 'RUN', run), \
                    patch.object(gen_perf, 'source_manifest', return_value={}), \
                    patch.object(gen_perf, 'archive_runtime_inputs', return_value={}), \
                    patch.object(gen_perf.subprocess, 'check_output', return_value='fixture-sha'), \
                    patch.object(gen_perf.subprocess, 'run', side_effect=minecraft), \
                    patch.object(gen_perf.time, 'time_ns', side_effect=clock), contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(1, gen_perf.parity_main(['--vanilla-parity']))
            self.assertEqual([(False, False), (False, True), (True, False), (True, True)], launched)
            archive = next((root / 'build' / 'gates' / 'phase5').glob('vanilla-parity-*'))
            self.assertEqual(4, len(list(archive.glob('gen-vanilla-parity-*.json'))))
            self.assertFalse(json.loads((archive / 'summary.json').read_text())['passed'])


class GenerationPerformanceValidationTest(unittest.TestCase):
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
                        self.assertEqual(1, gen_perf.main())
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
                            self.assertEqual(1, gen_perf.main())
                        launch.assert_not_called()
                self.assertEqual('previous benchmark terrain', (world / 'old-chunk').read_text())


if __name__ == '__main__':
    unittest.main()
