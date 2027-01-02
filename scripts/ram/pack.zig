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

// Preserve original words until the table is known to be smaller than the input.
// Zero in a slot denotes vacancy, zero in the record header denotes a raw section.
fn dictionary(data: []u64) usize {
    var slots: [512]u8 = @splat(0);
    var words: [223]u64 = undefined;
    var indices: [32]u64 = @splat(0);
    var count: usize = 0;
    for (data, 0..) |word, i| {
        var slot: usize = @intCast(((word ^ (word >> 32)) *% 0x9e3779b97f4a7c15) >> 55);
        while (slots[slot] != 0 and words[slots[slot] - 1] != word) slot = (slot + 1) & 511;
        if (slots[slot] == 0) {
            if (count == words.len) return 0;
            words[count] = word;
            count += 1;
            slots[slot] = @intCast(count);
        }
        indices[i / 8] |= @as(u64, slots[slot] - 1) << @intCast((i & 7) * 8);
    }
    @memcpy(data[0..32], &indices);
    @memcpy(data[32..][0..count], words[0..count]);
    return count;
}

export fn pack_dictionaries(data: [*]u64, n: usize) void {
    for (0..n) |i| {
        data[i * 257] = dictionary(data[i * 257 ..][1..257]);
    }
}

const jni = @import("jni17");

export fn Java_PackBatch_packNative(env: jni.Env, _: jni.Handle, array: jni.Handle, n: i32, use_dictionary: u8) i32 {
    if (array == null or n <= 0 or n > 256 or env.*.length(env, array) < n * 257) return -1;
    var copied: u8 = 0;
    const raw = env.*.acquire(env, array, &copied) orelse return -2;
    // No allocation, blocking or other JNI calls while the array is borrowed.
    defer env.*.release(env, array, raw, 0);
    if (@intFromPtr(raw) % @alignOf(u64) != 0) return -3;
    const data: [*]u64 = @ptrCast(@alignCast(raw));
    if (use_dictionary != 0) pack_dictionaries(data, @intCast(n)) else pack_sections(data, @intCast(n));
    return copied;
}
