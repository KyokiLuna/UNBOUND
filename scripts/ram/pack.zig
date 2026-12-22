// Each input section holds 4096 native 4-bit indices. Keep the palette order.
// Compact each record in-place. The caller owns input, output and bounds.
inline fn pairs(word: u64) u64 {
    var x = (word | word >> 2) & 0x0f0f0f0f0f0f0f0f;
    x = (x | x >> 4) & 0x00ff00ff00ff00ff;
    x = (x | x >> 8) & 0x0000ffff0000ffff;
    return (x | x >> 16) & 0xffffffff;
}

inline fn bits(word: u64) u64 {
    var x = pairs(word);
    x = (x | x >> 1) & 0x33333333;
    x = (x | x >> 2) & 0x0f0f0f0f;
    x = (x | x >> 4) & 0x00ff00ff;
    return (x | x >> 8) & 0xffff;
}

export fn pack_sections(data: [*]u64, n: usize) void {
    for (0..n) |i| {
        const block = data[i * 257 ..][1..257];
        var mask: u64 = 0;
        for (block) |v| mask |= v;
        if (mask & 0xeeeeeeeeeeeeeeee == 0) {
            data[i * 257] = 1;
            for (0..64) |j| {
                const pos = 4 * j;
                block[j] = bits(block[pos]) | bits(block[pos + 1]) << 16 |
                    bits(block[pos + 2]) << 32 | bits(block[pos + 3]) << 48;
            }
        } else if (mask & 0xcccccccccccccccc == 0) {
            data[i * 257] = 2;
            for (0..128) |j| block[j] = pairs(block[2 * j]) | pairs(block[2 * j + 1]) << 32;
        } else {
            data[i * 257] = 4;
        }
    }
}
