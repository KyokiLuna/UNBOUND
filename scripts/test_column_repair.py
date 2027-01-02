"""Acceptance of complete separate-process measurements only."""
import unittest

from lighting.repair.column import read


def example(arm):
    data = (['DRAIN 107 0 0 903929', 'DRAIN 107 1 0 903929'] if arm == -1 else
            [f'COLUMN {arm} {i} 123 {300+i} 351 290 465664' for i in range(64)])
    return '\n'.join(data + [f'COLUMN_VERIFIED {arm} 107 {2 if arm==-1 else 64}',
                             '[ 1 tests successful ]', '[ 0 tests failed ]'])


class ColumnRepairTest(unittest.TestCase):
    def test_arms_and_tails(self):
        samples = [(i, 300+i, 999) for i in range(40)]
        self.assertIsNone(read(example(-1), samples, -1))
        for arm in (0, 1):
            self.assertEqual(read(example(arm), samples, arm), [123,208.5,331.5,351,290,360,337,999])
            with self.assertRaises(ValueError):
                read(example(arm), samples, 1-arm)

    def test_incomplete_runs(self):
        samples = [(i, 300+i, 999) for i in range(40)]
        for arm, old, new in [(-1,'903929','0'), (-1,'107 1','107 0'), (0,' 63 ',' 62 '),
                              (0,' 351 ',' -1 '), (1,'465664','465660'), (1,'0 tests failed','1 tests failed'),
                              (1,'123 300','300 123'), (1,'VERIFIED','INCOMPLETE')]:
            with self.subTest(old=old), self.assertRaises(ValueError):
                read(example(arm).replace(old,new,1), samples, arm)
        for bad in [samples[:3], samples[::-1], samples+[(40,1000,900)]]:
            with self.assertRaises(ValueError):
                read(example(0), bad, 0)
