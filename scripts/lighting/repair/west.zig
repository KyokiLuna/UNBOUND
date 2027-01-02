// Freestanding private dispatch. Scatter the Y bits across 16 nibbles.
// Inside each nibble retain Minecraft order UP, SOUTH, WEST, EAST.
const jni = @import("jni17");
pub const panic = @import("std").debug.no_panic;
const Batch = extern struct {
    available: [256]u16,
    open: [16]u16,
    outgoing: [256]u64,
};

fn scatter(v: u16) u64 {
    var a: u64 = v;
    a = (a | (a << 24)) & 0x000000ff000000ff;
    a = (a | (a << 12)) & 0x000f000f000f000f;
    a = (a | (a << 6)) & 0x0303030303030303;
    return (a | (a << 3)) & 0x1111111111111111;
}

export fn Java_dev_kyoki_unbound_worldgen_Dense_wave(env: jni.Env, _: jni.Handle, buf: jni.Handle, carry: i32, next: i32) i32 {
    if (buf == null or env.*.capacity(env, buf) != @sizeOf(Batch)) return -1;
    if ((carry != 0 and carry != 1) or (next != 0 and next != 1)) return -1;
    const addr = env.*.address(env, buf) orelse return -1;
    if (@intFromPtr(addr) % @alignOf(Batch) != 0) return -1;
    const data: *Batch = @ptrCast(@alignCast(addr));
    const todo = &data.available;
    var pairs: i32 = 0;
    if (carry != 0) for (todo) |*bits| {
        bits.* &= 0xfffe;
    };
    for (0..256) |i| {
        const up = (todo[i] >> 1) | (if (next != 0) @as(u16, 0x8000) else 0);
        const south = if (i < 240) todo[i + 16] else 0;
        const west = if (i & 15 == 0) data.open[i >> 4] else 0;
        const east = if (i & 15 != 15) todo[i + 1] else 0;
        if (i < 240) todo[i + 16] = 0;
        if (i & 15 != 15) todo[i + 1] = 0;
        const mask = scatter(up) | (scatter(south) << 1) | (scatter(west) << 2) | (scatter(east) << 3);
        data.outgoing[i] = mask;
        pairs += @popCount(mask);
    }
    return pairs;
}
