"""D164 saved-light queue replay controls."""
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from lighting.repair.report import read


class RepairQueueReportTest(unittest.TestCase):
    def test_alternation_and_complete_consumer_match(self):
        with TemporaryDirectory() as folder:
            path = Path(folder) / "correct.log"
            rows = []
            for j in range(12):
                pair = [f'false {j} 10 20 30 64 32 222 53', f'true {j} 10 20 5 2 32 222 53']
                rows.extend(reversed(pair) if j % 2 else pair)
            path.write_text('\n'.join(rows))
            self.assertEqual(((32, 222, 53), [(10, 20, 30, 64), (10, 20, 5, 2)]), read(path))
            for broken in (rows[:-1], rows+rows, rows[::-1], rows[2:]+rows[:2]):
                path.write_text('\n'.join(broken))
                with self.assertRaises(ValueError):
                    read(path)
            for j in (0, 1):
                for old, new in [('222', '221'), ('53', '0'), ('10 20', '10 -1'), ('32', '34'),
                                 (' 64 ', ' 62 '), (' 2 ', ' 4 '), (' 0 ', ' 1 ')]:
                    if old not in rows[j]:
                        continue
                    broken = rows.copy()
                    broken[j] = broken[j].replace(old, new)
                    path.write_text('\n'.join(broken))
                    with self.subTest(j=j, old=old), self.assertRaises(ValueError):
                        read(path)
