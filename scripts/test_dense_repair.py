import unittest

from lighting.repair.dense import require_controls


class DenseRepairTest(unittest.TestCase):
    def test_rejects_incomplete_and_misordered_controls(self):
        text = 'TRANSITIONS 256 835121\n' + ''.join(
            f'[main/INFO]: [STDOUT]: NOTIFY {n}\n' for n in (10878, 981, 981, 20, 20, 80, 80, 60, 60))
        require_controls(text)
        for wrong in (text + text, text.replace('256', '255'), text.replace('835121', '835122'),
                      text.replace('981', '980', 1), text.replace('20', '80', 1), text.splitlines()[0]):
            with self.assertRaises(ValueError):
                require_controls(wrong)
