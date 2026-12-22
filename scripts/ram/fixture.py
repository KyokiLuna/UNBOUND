"""Deterministic 4-bit section fixtures including a one-record final batch."""
import random
import sys


def records():
    for value in range(16):
        yield bytes([value * 17]) * 2048
    # Put a single width-changing index on word, half-word and record edges.
    for index in (0, 1, 15, 16, 31, 32, 63, 64, 4094, 4095):
        for value in (1, 2, 3, 4, 8, 15):
            row = bytearray(2048)
            row[index // 2] = value << (4 * (index % 2))
            yield row
    rng = random.Random(578)
    for i in range(181):
        mask = (0x11, 0x33, 0xff)[i % 3]
        yield bytes(x & mask for x in rng.randbytes(2048))


if __name__ == "__main__":
    for record in records():
        sys.stdout.buffer.write(record)
