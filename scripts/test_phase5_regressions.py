"""Evidence checks for the Phase 5 restart fixtures and integrated replay."""
import contextlib
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import run_d35
import travel_replay


class RegressionReports(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)

    def test_d35_scopes_restarts_and_rejects_skipped_reopen(self):
        paths = []

        def launch(phase, only, *, runtime, report):
            paths.append((phase, only, runtime, report))
            report.write_text(f'<testsuite><testcase name="boot"/><testcase name="test.{only}"/></testsuite>')
            return 0, {only} if phase == 'verify' else set()

        with patch.object(run_d35, 'gradle', side_effect=launch), contextlib.redirect_stdout(io.StringIO()):
            for name, phases in run_d35.CASES.items():
                self.assertEqual('verify' not in phases, run_d35.run(self.root, name, phases))
                self.assertEqual(phases, tuple(p for p, n, _, _ in paths if n == name))
                self.assertEqual({self.root / name / 'runtime'}, {d for _, n, d, _ in paths if n == name})
        self.assertEqual(9, len({report for _, _, _, report in paths}))

    def test_replay_needs_unbroken_timing_each_command_and_movement(self):
        (self.root / 'travel-result.txt').write_text('PASS distance=100\n')
        (self.root / 'console.log').write_text('UNBOUND_TRAVEL_REPLAY BEFORE -> TRAVEL\n'
                                               'UNBOUND_TRAVEL_REPLAY TRAVEL -> AFTER\n'
                                               'UNBOUND_TRAVEL_REPLAY PASS distance=100\n')
        csv = self.root / 'travel-ticks.csv'
        for missing in (None, 'NATIVE', 'TRAVEL', 'BEFORE', 'AFTER', 'EXPLORE', 'gap', 'zero'):
            with self.subTest(missing=missing):
                lines = ['stage,tick,interval_ns,work_ns']
                for stage, count in [('SPAWN', 1), ('BEFORE', 200), ('TRAVEL', 1),
                                     ('AFTER', 200), ('NATIVE', 1), ('EXPLORE', 400)]:
                    for _ in range(count - int(stage == missing)):
                        lines.append(f'{stage},{len(lines)},50000000,38000000')
                if missing == 'gap':
                    del lines[2]
                if missing == 'zero':
                    lines[1] = 'SPAWN,1,50000000,0'
                if missing is None:
                    # A movement handler can block between ticks with little measured tick work.
                    lines[202] = 'TRAVEL,202,3647950000,11000000'
                    lines[1] = 'SPAWN,1,7200000000,7100000000'
                csv.write_text('\n'.join(lines))
                if missing:
                    with self.assertRaises(ValueError):
                        travel_replay.validate(self.root)
                else:
                    report = travel_replay.validate(self.root)
                    self.assertIn('TRAVEL max_interval_ms=3647.950', report)
                    with self.assertRaises(FileNotFoundError):
                        travel_replay.validate(self.root, require_map=True)
                    receipt = self.root / 'map-result.txt'
                    receipt.write_text('FAIL slider did not reopen')
                    with self.assertRaises(ValueError):
                        travel_replay.validate(self.root, require_map=True)
                    receipt.write_text('PASS held map, M, default 200, higher slider 270, reopen 270, tracking, held up, ground, reopen 200\n')
                    self.assertIn('reopen 200', travel_replay.validate(self.root, require_map=True))
                    with (self.root / 'console.log').open('a') as log:
                        log.write('Saving and pausing game...\n')
                    with self.assertRaisesRegex(ValueError, 'map'):
                        travel_replay.validate(self.root, require_map=True)

    def test_only_explicit_pause_outside_command_is_allowed(self):
        start = 'UNBOUND_TRAVEL_REPLAY BEFORE -> TRAVEL\n'
        end = 'UNBOUND_TRAVEL_REPLAY TRAVEL -> AFTER\n'
        pause = '[Server thread/INFO] (Minecraft) Saving and pausing game...\n'
        travel_replay.validate_transfer(start + end + pause)
        for invalid in (start, end, end + start, start + pause + end, start + end + start):
            with self.assertRaises(ValueError):
                travel_replay.validate_transfer(invalid)

    def test_replay_rejects_background_failures_outside_transfer(self):
        flight = 'UNBOUND_TRAVEL_REPLAY BEFORE -> TRAVEL\nUNBOUND_TRAVEL_REPLAY TRAVEL -> AFTER\n'
        for error in ('[Worker-Main-4/ERROR]: Caught exception in thread Thread[Worker-Main-4,5,main]',
                      'java.lang.OutOfMemoryError: Java heap space',
                      'Exception in thread "Worker-Main-4" java.lang.IllegalStateException'):
            with self.subTest(error=error), self.assertRaisesRegex(ValueError, 'runtime failure'):
                travel_replay.validate_transfer(flight + error)
