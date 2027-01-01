"""Independent finite checks of candidate tower alignment. Never used for world ownership."""
from fractions import Fraction
import unittest


# Each entry is a positive and a negative Euclidean remainder. The last widths
# include the eightfold portal lifts of a page stride and horizontal sector.
GRIDS = {
    8: (7, 1), 16: (15, 1), 192: (63, 129), 256: (255, 1), 512: (511, 1),
    1536: (1023, 513), 2048: (2047, 1), 131072: (131071, 1),
    12288: (4095, 8193), 1048576: (1048575, 1),
}


class ConditionalGridTest(unittest.TestCase):
    def test_signed_phase_counterexamples(self):
        # A bounded search. Include both sides of each lifted cell face.
        for width in (16, 256, 512, 3 * 512, 2048, 8 * 3 * 512):
            witnesses = {}
            for d in (2, 8):
                modulus = d * width
                values = {p - n for p in range(18) for n in range(18)}
                values.update(sign * modulus + step for sign in (-1, 1) for step in (-1, 0, 1))
                for a in sorted(values, key=lambda v: (abs(v), v)):
                    for r in range(32):
                        exact = Fraction(a, d) + Fraction(r, 32)
                        cell, phase = divmod(exact, width)
                        block, tail = divmod(phase, 1)
                        local = 32 * (a % modulus) + d * r
                        carry, units = divmod(local, 32 * modulus)
                        self.assertEqual(cell, a // modulus + carry)
                        self.assertEqual((block, tail), divmod(Fraction(units, 32 * d), 1))
                        self.assertTrue(0 <= block < width and 0 <= tail < 1)
                        if width == 1536:
                            self.assertEqual(divmod(block, 512), (int(exact // 512) % 3, int(exact // 1) % 512))
                        wrong = {
                            'truncate': int(exact) % width,
                            'no lift': ((a % width) * 32 + d * r) // (32 * d) % width,
                            'no carry': a // d % width,
                        }
                        for rule, result in wrong.items():
                            if result != block:
                                witnesses.setdefault(rule, (a, d, r, block, result))
            self.assertEqual(witnesses, {
                'truncate': (-1, 2, 0, width - 1, 0),
                'no lift': (-1, 2, 0, width - 1, width // 2 - 1),
                'no carry': (-1, 2, 16, 0, width - 1),
            })

    def test_binary_height_origin_and_repeated_residues(self):
        heights = [1]
        for _ in range(5):
            heights.append(2 ** heights[-1])
        b = heights[1:]
        self.assertEqual(b[:4], [2, 4, 16, 65536])
        # b5 can be reduced directly by using the exact exponent b4.
        for modulus in range(1, 64):
            residues = [v % modulus for v in b] + [pow(2, b[4], modulus)]
            bound = modulus.bit_length() - 1
            self.assertEqual(len(set(residues[bound:])), 1, modulus)
            for j, value in enumerate(residues):
                if value in residues[:j]:
                    self.assertEqual(set(residues[j:]), {value}, (modulus, j))
        self.assertEqual([v % 31 for v in b], [2, 4, 16, 2, 2])
        self.assertNotEqual(heights[1] % 3, b[1] % 3, "one height too low")

    def test_direct_towers_and_threshold(self):
        # Materialize through b4 independently. b5 cannot be expanded this way.
        b = [2]
        for _ in range(4):
            b.append(2 ** b[-1])
        self.assertEqual(b[3], 65536)
        self.assertNotEqual((4 * b[3] - 1) % 1048576, 1048575)
        for width, (positive, negative) in GRIDS.items():
            self.assertEqual((4 * b[4] - 1) % width, positive)
            self.assertEqual((1 - 4 * b[4]) % width, negative)

    def test_power_threshold_and_odd_exponent_counterexample(self):
        # If the exponent is only known to be large, the mixed modulus is ambiguous.
        modulus = 3 * 2**20
        for exponent in (18, 19, 20, 21, 22, 100, 1001, 65538):
            value = 2 ** exponent - 1
            self.assertEqual(value % modulus == 1048575, exponent >= 20 and exponent % 2 == 0)
            self.assertEqual(value % 1536, 1023 if exponent % 2 == 0 else 511)
            self.assertEqual(value % 1, 0)

    def test_both_floor_carries_and_fractional_portal_lifts(self):
        actual = 4 * (2 ** 65536) - 1
        for width, residues in GRIDS.items():
            for value, phase in zip((actual, -actual), residues):
                cell = value // width
                self.assertNotEqual(phase, 0, 'a zero-offset chart gives a different grid')
                for edge in (-phase, width - phase):
                    steps = [-1, Fraction(-1, 8), 0, Fraction(1, 8), 1]
                    for step in steps + steps[::-1]:
                        change = edge + step
                        quotient, offset = divmod(phase + change, width)
                        self.assertEqual(divmod(value + change, width), (cell + quotient, offset))
                        if width % 8 == 0:
                            scaled = Fraction(value + change, 8)
                            self.assertEqual(divmod(scaled, width // 8), (cell + quotient, Fraction(offset, 8)))

    def test_affine_signed_owners_need_a_lifted_modulus(self):
        # Two values can have the same chunk phase and distinct portal destinations.
        self.assertEqual(15 % 16, 31 % 16)
        self.assertNotEqual(15 // 8 % 16, 31 // 8 % 16)
        for width in (1, 16, 192, 512, 1536, 131072):
            for denominator in (1, 3, 8, 125):
                modulus = width * denominator
                for anchor in (-17, -1, 0, 1, 17, 2**258 - 1, 1 - 2**258):
                    for factor in (-8, -1, 0, 1, 8):
                        base = factor * anchor
                        within = factor * (anchor % modulus)
                        for delta in (-modulus-1, -1, 0, 1, modulus+1):
                            direct = Fraction(base + delta, denominator)
                            block, fraction = divmod(direct, 1)
                            projected, numerator = divmod(within + delta, denominator)
                            self.assertEqual((block % width, fraction),
                                             (projected % width, Fraction(numerator, denominator)))
                            self.assertEqual(block // width - base // modulus,
                                             (within % modulus + delta) // modulus)

    def test_separate_player_fraction_needs_no_second_anchor_lift(self):
        # Compare an expanded anchor with its local phase. The independently
        # stored fraction can advance the final block even across a cell edge.
        anchor = 2**65538 - 1
        for width in (1, 16, 512, 1536, 2048, 131072):
            for divisor in (2, 8, 15):
                residue = anchor % (width * divisor)
                for factor in (-3, -1, 1, 3):
                    for offset in (-divisor - 1, 0, divisor + 1):
                        for denominator in (1, 3, 8, 32, 125):
                            for numerator in (0, 1, denominator - 1):
                                exact = Fraction(factor * anchor + offset, divisor) + Fraction(numerator, denominator)
                                local = (factor * residue + offset) * denominator + numerator * divisor
                                block, tail = divmod(local, divisor * denominator)
                                self.assertEqual(divmod(exact, 1)[0] % width, block % width)
                                self.assertEqual(exact % 1, Fraction(tail, divisor * denominator))
        half = Fraction(anchor, 2)
        self.assertEqual(half % 16, Fraction(31, 2))
        self.assertEqual((half + Fraction(1, 2)) % 16, 0)


if __name__ == '__main__':
    unittest.main()
