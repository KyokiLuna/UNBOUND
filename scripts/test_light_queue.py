"""Check the D146 evidence reader against synthetic engine logs."""
import unittest

from lighting.engine.measure import read_probe


def fixture(short=False):
    rows = [f'RAM guard admitted {808 if short else 888} MiB job with 4000 MiB available after slab']
    counts = (207, 223, 223, 431, 447) if short else (1711, 1727, 1727, 3439, 3455)
    for scene, events in enumerate((20394, 256, 0, 32768, 0)):
        rows.append(f'[main/INFO]: [STDOUT]: EVENTS {scene} {events}')
        for i in range(2 if short else 64):
            for v in (i % 2, 1 - i % 2):
                # The drain median differs from subtracting the two medians.
                scan, total = ((10, 100), (70, 100), (100, 150))[i % 3]
                rows.append(f'RESULT {scene} {v} {i} {scan} {total+v} 91 32')
        rows.append(f'COMPARED {scene} cumulative calls={counts[scene]}')
    rows.extend(['[ 1 tests successful ]', '[ 0 tests failed ]',
                 'RAM guard minimum passing sample after slab 3610 MiB'])
    return '\n'.join(rows)


class LightQueueTest(unittest.TestCase):
    def test_split_inside_each_sample(self):
        result = read_probe(fixture())
        self.assertEqual(10, len(result))
        self.assertEqual((70, 50, 100, 150, 91, 32), result[0, 0])
        self.assertEqual((70, 51, 101, 151, 91, 32), result[4, 1])

    def test_exact_never_reports_time(self):
        self.assertIsNone(read_probe(fixture(True), short=True))
        with self.assertRaises(ValueError):
            read_probe(fixture(True))
        with self.assertRaises(ValueError):
            read_probe(fixture(True).replace('808 MiB job', '888 MiB job'))

    def test_borrowed_log_needs_explicit_mode_and_matching_scratch(self):
        data = fixture(True)
        direct = data.replace("EVENTS 0", "BORROWED scratch=4560\nEVENTS 0")
        self.assertIsNone(read_probe(direct, short=True, borrowed=True))
        with self.assertRaises(ValueError):
            read_probe(direct, short=True)
        for invalid in (data, direct.replace("4560", "7504"), direct.replace("4560", "6608"), direct.replace(
                "BORROWED", "BORROWED scratch=4560\nBORROWED")):
            with self.assertRaises(ValueError):
                read_probe(invalid, short=True, borrowed=True)

    def test_span_queue_cannot_borrow_an_old_engine_log(self):
        data = fixture(True).replace('EVENTS 0', 'BORROWED scratch=4560\nEVENTS 0')
        good = data.replace('EVENTS 0', 'SPANS drained=20394\nEVENTS 0').replace(
            'EVENTS 3', 'SPANS drained=32768\nEVENTS 3')
        self.assertIsNone(read_probe(good, short=True, borrowed=True, spans=True))
        with self.assertRaises(ValueError):
            read_probe(good, short=True, borrowed=True)
        for bad in (data, good.replace('drained=20394', 'drained=0'), good.replace(
                'SPANS drained=32768', 'SPANS drained=32768\nSPANS drained=32768')):
            with self.assertRaises(ValueError):
                read_probe(bad, short=True, borrowed=True, spans=True)

    def test_incomplete_or_mispaired_evidence(self):
        data = fixture()
        for old, bad in (
                ('EVENTS 3 32768', 'EVENTS 3 32767'),
                ('COMPARED 4 cumulative calls=3455', 'COMPARED 4 cumulative calls=447'),
                ('RESULT 4 0 63', 'RESULT 4 1 63'),
                ('RESULT 0 0 0 10 100', 'RESULT 0 0 0 120 100'),
                ('RESULT 1 0 2', 'MISSING 1 0 2'),
                ('91 32', '-1 32'),
                ('91 32', '0 32'),
                ('91 32', '91 0'),
                ('1 tests successful', '0 tests successful'),
                ('0 tests failed', '1 tests failed'),
                ('RAM guard minimum passing', 'ABORT: stopped'),
                ('after slab 3610', 'after slab 3000'),
                ('888 MiB job', '808 MiB job')):
            with self.subTest(old=old, bad=bad), self.assertRaises(ValueError):
                read_probe(data.replace(old, bad, 1))
        with self.assertRaises(ValueError):
            read_probe(data + '\n' + data)
