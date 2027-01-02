"""Signed writer fixtures, independent of a local game install or archived world."""
import hashlib
from pathlib import Path
import tempfile
import unittest

import coordinate_receipts as receipts


class SignedCoordinatesTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.folder = Path(scratch.name)
        self.files = receipts.expected_signed()
        for name, payload in self.files.items():
            (self.folder / name).write_bytes(payload)

    def test_independent_writer_matches_server_captures(self):
        # d12eb46 P5.1 writer. Route order 0..7, crossing then Nether, no separators.
        self.assertEqual(16, len(self.files))
        ordered = b''.join(self.files[f'Crossing{i}.{suffix}'] for i in range(8)
                           for suffix in ('coordinates', 'nether'))
        self.assertEqual('61950b0acc2da58e25f70514e23d767e6e94b365eccd326057b0209877030485',
                         hashlib.sha256(ordered).hexdigest())
        self.assertEqual(self.files, receipts.signed_selections(self.folder))

    def test_consistent_alterations_do_not_pass(self):
        for name, old, new in [('Crossing0.coordinates', b'.25"', b'.75"'),
                               ('Crossing1.nether', b'.09375"', b'.09376"'),
                               ('Crossing1.coordinates', b'.75"', b'.750"'),
                               ('Crossing4.nether', self.files['Crossing4.nether'].splitlines()[1],
                                self.files['Crossing4.nether'].splitlines()[3])]:
            with self.subTest(name=name, new=new[:14]):
                original = self.files[name]
                self.assertEqual(2, original.count(old))
                (self.folder / name).write_bytes(original.replace(old, new))
                with self.assertRaisesRegex(ValueError, 'position'):
                    receipts.signed_selections(self.folder)
                (self.folder / name).write_bytes(original)

    def test_clipped_or_padded_compact_axis_in_both_copies(self):
        name = 'Crossing6.coordinates'
        payload = self.files[name]
        x = payload.splitlines()[1]
        for malformed in (x[:-2] + b'"', x[:-1] + b'="'):
            (self.folder / name).write_bytes(payload.replace(x, malformed))
            with self.assertRaisesRegex(ValueError, 'position'):
                receipts.signed_selections(self.folder)

    def test_swapping_complete_sign_pairs_preserves_scaling_but_changes_owner(self):
        for suffix in receipts.SPACES:
            a, b = f'Crossing2.{suffix}', f'Crossing3.{suffix}'
            (self.folder / a).write_bytes(self.files[b])
            (self.folder / b).write_bytes(self.files[a])
        with self.assertRaisesRegex(ValueError, 'position'):
            receipts.signed_selections(self.folder)


class CheckerboardCoordinatesTest(unittest.TestCase):
    def test_independent_writer_matches_both_reopened_boards(self):
        import checkerboard_replay as board
        payload = b''.join(board.expected_selection(name, step, suffix)
                           for name in ('board', 'tagged_board') for step in range(9)
                           for suffix in ('coordinates', 'nether'))
        self.assertEqual('a4c6ca77fb2816b80d6063e960f504050678b033f5321f73cad33eb3d73863c2',
                         hashlib.sha256(payload).hexdigest())

    def test_outward_and_return_swaps_preserve_shape_but_change_owner(self):
        import checkerboard_replay as board
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder)
            for name in board.FIXTURES.values():
                for suffix in ('coordinates', 'nether'):
                    for step in range(9):
                        wrong = {1: 2, 2: 1, 6: 7, 7: 6}.get(step, step) if suffix == 'nether' else step
                        (path / f'{name}-{step}.{suffix}').write_bytes(
                            board.expected_selection(name, wrong, suffix))
                with self.assertRaisesRegex(ValueError, 'position'):
                    board.check_selections(path, name)
