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
                csv.write_text('\n'.join(lines))
                if missing:
                    with self.assertRaises(ValueError):
                        travel_replay.validate(self.root)
                else:
                    travel_replay.validate(self.root)
