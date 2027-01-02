// A Java worker owns this grid for one descending group. No address escapes the call.
const jni = @import("jni17");

const Group = extern struct {
    heights: [18 * 18]i32,
    active: [16]u32,
    light: [2048]u8,
    events: [256 * 6]u32,
};

export fn Java_SkyGroup_scan(env: jni.Env, _: jni.Handle, buffer: jni.Handle, bottom: i32, group: i32) i32 {
    if (bottom < -2048 or bottom > 2032 or bottom & 15 != 0) return -1;
    if (group > bottom or group < bottom - 240 or group & 15 != 0) return -1;
    if (buffer == null or env.*.capacity(env, buffer) != @sizeOf(Group)) return -1;
    const raw = env.*.address(env, buffer) orelse return -1;
    if (@intFromPtr(raw) % @alignOf(Group) != 0) return -1;
    const batch: *Group = @ptrCast(@alignCast(raw));
    // Validate every row before making any change, even to earlier rows.
    for (batch.active) |row| if (row > 0xffff) return -1;
    var count: usize = 0;
    for (0..16) |z| {
        var bits = batch.active[z];
        while (bits != 0) : (bits &= bits - 1) {
            const x: usize = @ctz(bits);
            const k = (z + 1) * 18 + x + 1;
            const floor = batch.heights[k];
            if (floor > bottom + 15) {
                batch.active[z] &= ~(@as(u32, 1) << @intCast(x));
                continue;
            }
            const side = [4]i32{ batch.heights[k - 18], batch.heights[k + 18], batch.heights[k - 1], batch.heights[k + 1] };
            const mask: u8 = if (x & 1 == 0) 15 else 240;
            const low = @max(bottom, floor);
            var y = bottom + 15;
            while (y >= low) : (y -= 1) {
                const pos = @as(usize, @intCast(y - bottom)) * 256 + z * 16 + x;
                batch.light[pos >> 1] |= mask;
            }
            // A descending column changes direction flags at most five times:
            // one threshold per neighbor and a downward event at the source.
            y = bottom + 15;
            while (y >= low) {
                var last = low;
                var flags: u32 = 0;
                if (floor > group and floor >= bottom) {
                    if (y == floor) flags |= 1 << 4 else last = floor + 1;
                }
                inline for (0..4) |dir| {
                    const height = side[dir];
                    if (y < height) flags |= 1 << (dir + 6) else last = @max(last, height);
                }
                if (flags != 0) {
                    const pos = @as(usize, @intCast(y - bottom)) * 256 + z * 16 + x;
                    const span: u32 = @intCast(y - last);
                    batch.events[count] = @as(u32, @intCast(pos)) | ((flags | 15) << 12) | (span << 24);
                    count += 1;
                }
                y = last - 1;
            }
        }
    }
    return @intCast(count);
}
