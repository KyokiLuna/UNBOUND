// Java 17 JNI slots 230 and 231, Linux x86_64. No retained Java pointers.
const Handle = ?*anyopaque;
const Env = *const *const Table;
const Table = extern struct {
    unused: [230]usize,
    address: *const fn (Env, Handle) callconv(.c) ?*anyopaque,
    capacity: *const fn (Env, Handle) callconv(.c) i64,
};

const Batch = extern struct {
    own: [256]i32,
    adjacent: [256][4]i32,
    light: [2048]u8,
    events: [4096]u32,
};

export fn Java_SkyBatch_scan(env: Env, _: Handle, buffer: Handle, bottom: i32, group: i32) i32 {
    // Only the local, bounded physical section crosses the interface.
    if (bottom < -2048 or bottom > 2032 or bottom & 15 != 0) return -1;
    if (buffer == null or env.*.capacity(env, buffer) != @sizeOf(Batch)) return -1;
    const raw = env.*.address(env, buffer) orelse return -1;
    if (@intFromPtr(raw) % @alignOf(Batch) != 0) return -1;
    const batch: *Batch = @ptrCast(@alignCast(raw));
    var count: usize = 0;
    for (0..256) |cell| {
        const floor = batch.own[cell];
        const side = batch.adjacent[cell];
        const mask: u8 = if (cell & 1 == 0) 15 else 240;
        var y = bottom + 15;
        while (y >= @max(bottom, floor)) : (y -= 1) {
            const pos = @as(usize, @intCast(y - bottom)) * 256 + cell;
            batch.light[pos >> 1] |= mask;
            // 1.20.1 class_8531.method_51578: level 15 plus direction
            // bits at ordinal + 4. UP (bit 5) is never emitted here.
            var flags: u32 = @as(u32, @intFromBool(y == floor and y > group)) << 4;
            inline for (0..4) |dir| {
                flags |= @as(u32, @intFromBool(y < side[dir])) << (dir + 6);
            }
            if (flags == 0) continue;
            batch.events[count] = @as(u32, @intCast(pos)) | ((flags | 15) << 12);
            count += 1;
        }
    }
    return @intCast(count);
}
