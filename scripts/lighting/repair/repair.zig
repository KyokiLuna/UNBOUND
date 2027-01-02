// Disposable saved-light classifier, little-endian x86-64. No VM pointers survive the call.
const jni = @import("jni17");
pub const panic = @import("std").debug.no_panic;

const Batch = extern struct {
    floors: [256]i32,
    field: [2048]u8,
    increase: [256]u16,
    check: [256]u16,
};

export fn Java_dev_kyoki_unbound_worldgen_RepairQueue_classify(env: jni.Env, _: jni.Handle, buffer: jni.Handle, bottom: i32) i32 {
    if (bottom < -2048 or bottom > 2032 or bottom & 15 != 0) return -1;
    if (buffer == null or env.*.capacity(env, buffer) != @sizeOf(Batch)) return -1;
    const raw = env.*.address(env, buffer) orelse return -1;
    if (@intFromPtr(raw) % @alignOf(Batch) != 0) return -1;
    const data: *Batch = @ptrCast(@alignCast(raw));
    var plus: i32 = 0;
    var minus: i32 = 0;
    for (0..128) |pair| {
        var bright = [2]u16{ 0, 0 };
        for (0..16) |y| {
            const v = data.field[y * 128 + pair];
            const bit = @as(u16, 1) << @intCast(y);
            if ((v & 15) == 15) bright[0] |= bit;
            if ((v >> 4) == 15) bright[1] |= bit;
        }
        inline for (0..2) |half| {
            const i = pair * 2 + half;
            const floor = data.floors[i];
            // Unknown geometry authorizes neither a new source nor removal of a stale one.
            const direct: u16 = if (floor == 0x7fffffff) bright[half] else if (floor <= bottom) 0xffff else if (floor > bottom + 15) 0 else @as(u16, 0xffff) << @intCast(floor - bottom);
            data.increase[i] = direct & ~bright[half];
            data.check[i] = bright[half] & ~direct;
            plus += @popCount(data.increase[i]);
            minus += @popCount(data.check[i]);
        }
    }
    return (minus << 16) | plus;
}
