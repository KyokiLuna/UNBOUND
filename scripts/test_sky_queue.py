"""D155 chronological queue diagnostic controls."""
from contextlib import redirect_stdout
import io
from pathlib import Path
import tempfile
import unittest

from lighting.transfer.queue_report import compare


class SkyQueueTest(unittest.TestCase):
    def test_require_complete_matched_nonzero_series(self):
        with tempfile.TemporaryDirectory() as temp, redirect_stdout(io.StringIO()) as out:
            root = Path(temp)
            for arm in ('true', 'false'):
                content = ''.join(f'{arm} {scene} {i} 100 120 240 0 {scene + 17}\n'
                                  for scene in (0, 3, 7, 2) for i in range(128))
                for run in range(1, 5):
                    (root / (('B' if arm == 'true' else 'A') + str(run) + '.log')).write_text(content)
            compare(root)
            self.assertEqual(4, len(out.getvalue().splitlines()))
            path = root / 'B1.log'
            values = path.read_text()
            for old, bad in [('120 240', '0 240'), ('0 17\n', '0 200\n'), ('7 91', '7 90'),
                             ('240 0', '240 1'), ('true', 'false'), ('100 120', '-1 120')]:
                with self.subTest(bad=bad), self.assertRaises(ValueError):
                    path.write_text(values.replace(old, bad, 1))
                    compare(root)
            for bad in (values.rsplit('\n', 2)[0], values + values, 'RAM guard admitted 160 MiB\n' + values):
                with self.assertRaises(ValueError):
                    path.write_text(bad)
                    compare(root)
