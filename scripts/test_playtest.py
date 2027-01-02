import tempfile
import unittest
from pathlib import Path

import playtest


class PlaytestTiming(unittest.TestCase):
    def test_process_memory_includes_load_and_hidden_peaks(self):
        limit = 4 * 1024 * 1024
        def sample(rss, peak, ready):
            return dict(rss=dict(VmRSS=rss, VmHWM=peak), ready=ready)
        rows = [sample(8, limit, False), sample(5, limit, True)]
        report = playtest.process_memory(rows)
        self.assertEqual(limit * 1024, report['observed_peak_bytes'])
        self.assertTrue(report['within_4_gib_observed'])
        self.assertEqual(8 * 1024, report['p95_rss_bytes'])
        self.assertFalse(playtest.process_memory([sample(5, limit+1, False)])['within_4_gib_observed'])
        for bad in ([], [{}], [sample(0, 0, False)], [sample(12, 9, True)]):
            with self.assertRaises(ValueError):
                playtest.process_memory(bad)

    def test_replay_stage_keeps_first_interval_after_command(self):
        lines = ['UNBOUND_PLAY_STAGE SPAWN', 'UNBOUND_PLAY_FRAMES 1 0 0 32000000',
                 'UNBOUND_PLAY_STAGE BEFORE', 'UNBOUND_PLAY_FRAMES 1 0 1 16000000 15000000',
                 'UNBOUND_PLAY_STAGE TRAVEL', 'UNBOUND_PLAY_FRAMES 1 0 3 6500000000',
                 'UNBOUND_PLAY_STAGE EXPLORE', 'UNBOUND_PLAY_FRAMES 1 0 4 18000000',
                 'UNBOUND_PLAY_STAGE DONE', 'UNBOUND_PLAY_FRAMES 1 0 5 300000000']
        stages = playtest.presentation_intervals(lines, 1, 0, by_stage=True)
        self.assertEqual([6500000000], stages['TRAVEL'])
        self.assertEqual([16000000, 15000000], stages['BEFORE'])
        self.assertEqual([18000000], stages['EXPLORE'])
        self.assertEqual([300000000], stages['DONE'])
        self.assertEqual(6, len(playtest.presentation_intervals(lines, 1, 0)[0]))

    def test_frame_pacing_uses_actual_intervals_and_preserves_stalls(self):
        lines = ['UNBOUND_PLAY_FRAMES 1 0 0 800000000',
                 'UNBOUND_PLAY_FRAMES 1 2 1 ' + '16000000 ' * 99,
                 'UNBOUND_PLAY_FRAMES 1 4 100 416000000',
                 'UNBOUND_PLAY_FRAMES 2 4 0 1000000000']
        frames = playtest.presentation_intervals(lines, 1, 2)
        self.assertEqual([2, 4], list(frames))
        result = playtest.pacing(frames[2] + frames[4])
        self.assertEqual(50, result['fps'])
        self.assertEqual(16, result['p99_ms'])
        self.assertEqual(416, result['max_ms'])
        self.assertAlmostEqual(1000/416, result['one_percent_low_fps'])
        self.assertEqual(1, result['over_budget'])
        self.assertEqual(1, len(playtest.presentation_intervals(lines, 2, 0)[4]))

    def test_frame_pacing_rejects_missing_duplicate_paused_and_invalid_intervals(self):
        first = 'UNBOUND_PLAY_FRAMES 1 2 0 16000000'
        for suffix in ('2 2 1', '2 0 1', '3 1 1', '2 1 0', '2 1', '0 1 1'):
            with self.subTest(suffix=suffix), self.assertRaises(ValueError):
                playtest.presentation_intervals([first, 'UNBOUND_PLAY_FRAMES 1 ' + suffix], 1, 0)

    def test_resources_stay_in_their_own_active_window(self):
        # Include a long pause, stale FPS at resume, a partial resource
        # interval and a later server that reuses tick numbers.
        events = ['UNBOUND_PLAY_SERVER 1', 'UNBOUND_PLAY_VIEW 100 3 1 8 8',
                  'UNBOUND_REVIEW_READY: paused', 'UNBOUND_PLAY_VIEW 200 4 1 8 8',
                  'UNBOUND_PLAY_VIEW 1200 4 51 8 8', 'UNBOUND_PLAY_VIEW 1300 5 30 8 8',
                  'UNBOUND_PLAY_VIEW 9000 6 30 8 8', 'UNBOUND_PLAY_VIEW 10100 6 57 8 8',
                  'UNBOUND_PLAY_TICKS 50 4,50000000,30 -1,8000000000,10 6,900000000,25',
                  'UNBOUND_PLAY_SERVER 2', 'UNBOUND_PLAY_VIEW 10200 6 13 8 8']
        def sample(t, cpu, rss):
            return dict(ms=t, mono=t*10**6, ready=True, cpu=cpu, rss={'VmRSS': rss},
                        io={'read_bytes': cpu*10, 'write_bytes': cpu*3})
        samples = [sample(100, 1, 99), sample(200, 4, 10), sample(1201, 16, 12),
                   sample(1300, 50, 789), sample(9001, 900, 30), sample(10000, 925, 25),
                   sample(10150, 1000, 990)]
        result = playtest.periods(events, samples, 100, 1)
        self.assertEqual([4, 6], [r['epoch'] for r in result])
        self.assertEqual([51, 57], [r['median_sampled_fps'] for r in result])
        self.assertEqual([12*1024, 30*1024], [r['p95_rss_bytes'] for r in result])
        self.assertEqual([.12, .25], [r['cpu_seconds'] for r in result])
        self.assertEqual(120, result[0]['read_bytes'])
        self.assertEqual(75, result[1]['write_bytes'])
        self.assertEqual(900, result[1]['timing']['max_interval_ms'])
        self.assertEqual(52, result[1]['timing']['longest_interval_tick'])
        self.assertEqual(.000025, result[1]['timing']['work_at_longest_interval_ms'])
        self.assertEqual(1, result[0]['timing']['ticks'])
        self.assertNotIn('cpu_seconds', playtest.periods(events, samples[:2], 100, 1)[0])
        with self.assertRaises(ValueError):
            playtest.periods(events, samples[::-1], 100, 1)
        with self.assertRaises(ValueError):
            playtest.periods(events[:5] + events[6:], samples, 100, 1)

    def test_slowest_tick_work_can_differ_from_longest_dispatch_gap(self):
        data = {90: (2, 1000000000, 30000000), 91: (2, 900000000, 899000000),
                92: (-1, 7000000000, 5400000000)}
        result = playtest.summarize(data)
        self.assertEqual(90, result['longest_interval_tick'])
        self.assertEqual(30, result['work_at_longest_interval_ms'])
        self.assertEqual(899, result['p95_work_ms'])

    def test_logout_view_after_last_tick_is_not_another_play_period(self):
        events = ['UNBOUND_PLAY_SERVER 1', 'UNBOUND_PLAY_VIEW 100 1 1 8 8',
                  'UNBOUND_REVIEW_READY: paused', 'UNBOUND_PLAY_VIEW 200 2 1 8 8',
                  'UNBOUND_PLAY_VIEW 250 3 1 8 8', 'UNBOUND_PLAY_VIEW 300 4 30 8 8',
                  'UNBOUND_PLAY_TICKS 10 2,50000000,123']
        periods = playtest.periods(events, [], 100, 1)
        self.assertEqual([2], [r['epoch'] for r in periods])
        self.assertEqual(1, periods[0]['timing']['ticks'])

    def test_only_pause_boundaries_are_excluded(self):
        lines = [
            '[Server/INFO] UNBOUND_PLAY_TICKS 41 0,50000000,8000000 0,2100000000,9000000',
            'UNBOUND_PLAY_TICKS 43 -1,26000000000,17000000 2,50000000,11000000',
            'UNBOUND_PLAY_TICKS 45 -1,12000000000,10000000 4,50000000,13000000',
        ]
        batches = playtest.intervals(lines)
        self.assertEqual([41, 42, 43, 44, 45, 46], list(batches))
        summary = playtest.summarize(batches, minimum_epoch=2)
        self.assertEqual(2, summary['ticks'])
        self.assertEqual(20, summary['tps'])
        self.assertEqual(13, summary['p95_work_ms'])
        self.assertEqual(2100, playtest.summarize(batches)['max_interval_ms'])

    def test_initial_loading_pause_does_not_start_interactive_measurement(self):
        loading = ['UNBOUND_PLAY_VIEW 1000 1 30 2 5', 'UNBOUND_PLAY_VIEW 2000 2 20 2 5']
        with self.assertRaises(ValueError):
            playtest.resume_epoch(loading)
        with self.assertRaises(ValueError):
            playtest.resume_epoch(loading + ['UNBOUND_REVIEW_READY: paused'])
        play = loading + ['UNBOUND_PLAY_VIEW 3000 3 40 2 5', 'UNBOUND_REVIEW_READY: paused']
        self.assertEqual(4, playtest.resume_epoch(play))
        rows = playtest.intervals(['UNBOUND_PLAY_TICKS 1 2,9999,20 -1,500,50 4,5,3'])
        summary = playtest.summarize(rows, minimum_epoch=playtest.resume_epoch(play))
        self.assertEqual(1, summary['ticks'])
        self.assertEqual(2, summary['excluded'])

    def test_reopened_world_has_a_separate_tick_sequence(self):
        log = ['UNBOUND_PLAY_SERVER 1', 'UNBOUND_PLAY_TICKS 1 4,1,1',
               'UNBOUND_PLAY_SERVER 2', 'UNBOUND_PLAY_TICKS 1 6,2,2']
        self.assertEqual({1: (4, 1, 1)}, playtest.intervals(log))
        self.assertEqual({1: (6, 2, 2)}, playtest.intervals(log, session=2))

    def test_incomplete_or_corrupt_data_cannot_read_as_play(self):
        for rows in [[], ['10 0,1,1'], ['10 -1,1,1'], ['10 2,0,1'], ['10 2,1,0'],
                     ['10 2,1,1', '12 2,1,1'], ['10 2,1,1', '10 2,1,1']]:
            with self.subTest(rows=rows), self.assertRaises(ValueError):
                playtest.summarize(playtest.intervals('UNBOUND_PLAY_TICKS ' + r for r in rows), minimum_epoch=2)

    def test_independent_replay_checks_tick_identity_and_native_work(self):
        data = playtest.intervals(['UNBOUND_PLAY_TICKS 1 0,3,5 0,8,9 0,8,12'])
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'travel-ticks.csv'
            for second in ['2,9', '2,10', '4,9']:
                path.write_text('tick,work_ns\n1,5\n' + second + '\n')
                if second == '2,9':
                    self.assertEqual(2, playtest.verify_replay(data, path))
                else:
                    with self.assertRaises(ValueError):
                        playtest.verify_replay(data, path)

    def test_replay_headroom_uses_active_tick_work_and_keeps_dispatch_stalls(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'travel-ticks.csv'
            lines = ['stage,tick,interval_ns,work_ns']
            clock = {}
            for stage, count in (('SPAWN', 2), ('BEFORE', 200), ('TRAVEL', 1),
                                 ('AFTER', 200), ('NATIVE', 1), ('EXPLORE', 400)):
                for n in range(count):
                    tick = len(lines)
                    elapsed = 300_000_000 if stage == 'TRAVEL' else 50_000_000
                    work = 60_000_000 if stage == 'EXPLORE' and n < 21 else 10_000_000
                    clock[tick] = (-1 if tick == 1 else 2, elapsed, work)
                    # The two START observers have independent wall clocks.
                    lines.append(f'{stage},{tick},{elapsed+10},{work}')
            path.write_text('\n'.join(lines))
            report = playtest.replay_timing(clock, path)
            self.assertEqual(1, report['SPAWN']['excluded'])
            self.assertEqual(300, report['TRAVEL']['max_interval_ms'])
            self.assertEqual(10, report['TRAVEL']['work_at_longest_interval_ms'])
            self.assertEqual(20, report['BEFORE']['tps'])
            self.assertEqual(40, report['BEFORE']['p95_work_margin_ms'])
            self.assertEqual(-10, report['EXPLORE']['p95_work_margin_ms'])
            self.assertEqual(21, report['EXPLORE']['work_over_50ms'])
            for damage in (lines[:-1], lines[:30]+lines[31:], lines[:4]+lines[3:],
                           [s.replace('NATIVE', 'AFTER') for s in lines]):
                path.write_text('\n'.join(damage))
                with self.assertRaises(ValueError):
                    playtest.replay_timing(clock, path)
            path.write_text('\n'.join(lines))
            for invalid in ((2, 50_000_000, 123), (-1, 50_000_000, 10_000_000)):
                with self.assertRaises(ValueError):
                    playtest.replay_timing(clock | {203: invalid}, path)
