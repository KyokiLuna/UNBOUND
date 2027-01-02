"""D160 must independently reject the packaged route swap before the Java control."""
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import packaged_coordinate_replay as replay


class PackagedNegativeTest(unittest.TestCase):
    def test_swapped_routes_reach_both_checkers(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            jar = root / 'fixture.jar'
            jar.write_bytes(b'fixture only')
            reports = root / 'reports'
            reports.mkdir()
            for _, files in replay.board.selection_groups('board'):
                for step, name in enumerate(files):
                    (reports / name).write_bytes(replay.board.expected_selection('board', step, name.split('.')[-1]))
            manifest = {p.name: replay.digest(p) for p in reports.iterdir()}
            original = replay.board.check_selections
            original(reports, 'board')
            calls = []

            def java(command, *, cwd, stdout, **kwargs):
                if command[0] == 'javac':
                    return
                source = Path(command[-2])
                calls.append(source)
                if source == reports:
                    print(replay.SUCCESS, file=stdout)
                    return replay.subprocess.CompletedProcess(command, 0)
                self.assertEqual((source / 'board-1.nether').read_bytes(), (reports / 'board-2.nether').read_bytes())
                print('AssertionError: board-1 wrong scaled destination', file=stdout)
                return replay.subprocess.CompletedProcess(command, 1)

            with (patch.object(replay, 'ROOT', root), patch.object(replay, 'inputs', return_value=manifest),
                  patch.object(replay.receipts, 'require_signed'), patch.object(replay.board, 'require'),
                  patch.object(replay.subprocess, 'run', side_effect=java)):
                dest = replay.replay(jar, reports)
                self.assertEqual(calls, [reports, dest / 'swapped'])
                self.assertTrue(replay.json.loads((dest / 'verified.json').read_text())['independent_swap_rejected'])
                for outcome in (None, ValueError('corrupt return walk'), ValueError('board-2.nether: wrong position or noncanonical selection')):
                    calls.clear()
                    with self.subTest(outcome=outcome), patch.object(replay.board, 'check_selections', side_effect=outcome):
                        with self.assertRaisesRegex(RuntimeError, 'independent'):
                            replay.replay(jar, reports)
                    self.assertEqual(calls, [reports])
