"""Deterministic 4-bit section fixtures including a one-record final batch."""
import random
import struct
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
    if sys.argv[1:] == ['--dictionary']:
        # The 224th distinct word breaks even. Also exercise long probe chains.
        for count in (1, 2, 222, 223, 224, 225, 256):
            values = [i % count for i in range(256)]
            sys.stdout.buffer.write(struct.pack('<256Q', *values))
            # Equal halves make the low 32 bits of the folded key zero.
            # Search for distinct inputs with the same initial slot.
            collisions = []
            for x in range(1 << 20):
                if ((x << 32) * 0x9e3779b97f4a7c15 >> 55) & 511 == 0:
                    collisions.append((x << 32) | x)
                    if len(collisions) == count:
                        break
            sys.stdout.buffer.write(struct.pack('<256Q', *(collisions[i] for i in values)))
