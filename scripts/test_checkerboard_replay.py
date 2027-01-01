import gzip
import io
import tempfile
import unittest
from pathlib import Path

import checkerboard_replay as board


class CheckerboardReplayTest(unittest.TestCase):
    def test_rejects_truncated_unknown_and_wrong_biome_records(self):
        header = board.HEADER.pack(-16, 0, -2032, 2032)
        block = board.BLOCK.pack(0, 15)
        wrong = b'minecraft:soul_sand_valley'
        for record, reason in [
            (header + block[:-1], 'truncated'),
            (header + board.BLOCK.pack(1, 15), 'palette index'),
            (header + block + board.LENGTH.pack(len(wrong)) + wrong, 'minecraft:crimson_forest'),
            (board.HEADER.pack(0, 0, -2032, 2032), 'unexpected chunk'),
        ]:
            with self.subTest(reason=reason), self.assertRaisesRegex(ValueError, reason):
                board.check_columns(io.BytesIO(record), 'west')

    def test_exact_comparison_checks_both_sides_of_the_buffer_edge(self):
        with tempfile.TemporaryDirectory() as directory:
            old = Path(directory) / 'old.gz'
            new = Path(directory) / 'new.gz'
            data = bytes(65537)
            old.write_bytes(gzip.compress(data))
            for offset in (0, 65535, 65536, 65537):
                new.write_bytes(gzip.compress(data[:offset] + b'x' + data[offset + 1:]))
                with self.subTest(offset=offset), self.assertRaisesRegex(ValueError, f'byte {offset}$'):
                    board.compare(new, old)
