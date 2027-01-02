import unittest
from lighting.repair.packed import require_trace


class PackedLightTest(unittest.TestCase):
    @staticmethod
    def receipt():
        return '\n'.join([
            'NOTIFY 13076', 'TRANSITIONS 256 835121',
            'DRAIN 107 0 0 1248897', 'NOTIFY 981', 'FACE 21828 5564',
            'DRAIN 107 1 0 1248897', 'NOTIFY 981', 'FACE 21828 5564',
            'NOTIFY 20', 'NOTIFY 20', 'NOTIFY 80', 'NOTIFY 80', 'NOTIFY 60', 'NOTIFY 60',
            'COLUMN_VERIFIED -1 107 2', '[ 1 tests successful ]', '[ 0 tests failed ]'])

    def test_rejects_substitution_truncation_and_extra_work(self):
        full = self.receipt()
        require_trace(full, True)
        for a, b in [('21828 5564', '21829 5563'), ('981', '980'), ('835121', '835120'),
                     ('1248897', '903929'), ('0 0 1248897', '0 1 1248897'),
                     ('1 tests successful', '0 tests successful'), ('0 tests failed', '1 tests failed')]:
            with self.assertRaises(ValueError):
                require_trace(full.replace(a, b, 1), True)
        for invalid in (full + '\n' + full, full.split('FACE')[0], full + '\nCOLUMN 1 0'):
            with self.assertRaises(ValueError):
                require_trace(invalid, True)
        with self.assertRaises(ValueError):
            require_trace(full, False)

    def test_closed_reference_has_no_outgoing_face(self):
        closed = self.receipt().replace('13076', '10878').replace('1248897', '903929')
        with self.assertRaises(ValueError):
            require_trace(closed, False)
        require_trace(closed.replace('FACE 21828 5564\n', ''), False)
