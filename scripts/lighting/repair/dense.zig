// Private experiment. One bounded air column, initialized dark imports,
// direct 15 sources in section/z/x/y order. An atmosphere has 16 sections.
const jni = @import("jni17");
pub const panic = @import("std").debug.no_panic;

// For a run of direct sources each neighbor first reached below 14 gets
// a single increase to 14, then reaches 15 on its own source. All secondary
// increases drain after the direct sources and are stale at that point.
// Each bit denotes a source Y with an actual write to the given neighbor.
const Directions = extern struct { up: u16, south: u16, east: u16 };
const size = 256;
const Batch = extern struct {
    // Eligible destination cells, below 14, in x + 16*z column order.
    available: [size]u16,
    outgoing: [size]Directions,
};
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
    for (0..size) |i| {
        // Decreasing directions already point at 15. Vertical transfer
        // to the next section requires a dark destination in the same group.
        const up = (todo[i] >> 1) | (if (next != 0) @as(u16, 0x8000) else 0);
        const south = if (i < 240) todo[i + 16] else 0;
        const east = if (i & 15 != 15) todo[i + 1] else 0;
        if (i < 240) todo[i + 16] = 0;
        if (i & 15 != 15) todo[i + 1] = 0;
        data.outgoing[i] = .{ .up = up, .south = south, .east = east };
        pairs += @as(i32, @popCount(up)) + @popCount(south) + @popCount(east);
    }
    return pairs;
}
