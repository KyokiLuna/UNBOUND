import tempfile
import unittest
from pathlib import Path

import playtest


class PlaytestTiming(unittest.TestCase):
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
