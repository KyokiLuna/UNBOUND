"""Private diagnostic log validation for the saved-light provider experiment."""
import unittest

from lighting.repair.live_report import read


def example(exact):
    result = ['RAM guard admitted 1280 MiB job with 5000 MiB available after slab']
    if exact:
        result.append("CLEARED 15")
    for scene, (queued, minus, plus) in enumerate(((8960, 0, 17150), (6569, 2623, 18505),
            (4754, 22480, 39645), (9472, 8192, 0), (7744, 3072, 22648), (0, 0, 0))):
        if exact:
            for i in range(2):
                result.append(f'DRAIN {scene} {i} {minus} {plus}')
        else:
            for i in range(64):
                for arm in (i%2, 1-i%2):
                    result.append(f'REPAIR {scene} {arm} {i} 300 {500+i} 480 17 {queued}')
        calls = 4 if exact else 176
        result.append(f"NATIVE_CALLS {scene} {calls if scene in (0, 1, 4) else 0}")
        result.append(f'PUBLISHED {scene} {calls if scene!=5 else 0} {calls if scene<2 else 0} {queued}')
    return '\n'.join(result + ['[   1 tests successful  ]','[  0 tests failed ]',
                                'RAM guard minimum passing sample after slab 4096 MiB'])


class RepairLogTest(unittest.TestCase):
    def test_provider_observation_is_separate(self):
        self.assertIsNone(read(example(True), exact=True))
        with self.assertRaises(ValueError):
            read(example(True))
        with self.assertRaises(ValueError):
            read(example(False), exact=True)
        result = read(example(False))
        self.assertEqual(len(result), 12)
        self.assertEqual(result[0, 0], (300, 231.5, 531.5, 560, 480, 17))

    def test_reject_broken_pairs_and_counters(self):
        for key, change in [('0 0 0 300', '0 1 0 300'), (' 300 500', ' 501 500'), ('480 17', '0 17'),
                            (' 176 176 ', ' 176 0 '), ('5 0 0 0', '5 0 0 256'), (' 63 300 ', ' 64 300 '),
                            ('1280 MiB', '512 MiB'), ('4096 MiB', '2047 MiB'), ('0 tests failed', '1 tests failed')]:
            with self.subTest(key=key), self.assertRaises(ValueError):
                read(example(False).replace(key,change,1))
        for key, change in [('CLEARED 15','CLEARED 14'), ('NATIVE_CALLS 4 4','NATIVE_CALLS 4 0'), ('17150','17149'), ('8192 0','8192 1'), ('DRAIN 2 0','DRAIN 2 1'),
                            ('0 4 4','0 4 0'), ('4096 MiB','4096 MiB\nABORT: interrupted')]:
            with self.subTest(key=key), self.assertRaises(ValueError):
                read(example(True).replace(key,change,1))
