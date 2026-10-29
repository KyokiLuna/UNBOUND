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
