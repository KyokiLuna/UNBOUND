// A Java worker owns this grid for one descending group. No address escapes the call.
const jni = @import("jni17");

// Each descending column can start one downward span. A horizontal bit
// can turn on only at the lower endpoint of a strict edge. Charge each
// internal edge once and each exterior face once (two at each corner).
const max_spans = 16 * 16 + 2 * 16 * 15 + 4 * 16;

const Group = extern struct {
    heights: [18 * 18]i32,
    active: [16]u32,
    light: [2048]u8,
    events: [max_spans]u32,
};

const Borrowed = extern struct {
    heights: [18 * 18]i32,
    active: [16]u32,
    events: [max_spans]u32,
};

fn checked(comptime T: type, env: jni.Env, buffer: jni.Handle, bottom: i32, group: i32) ?*T {
    if (bottom < -2048 or bottom > 2032 or bottom & 15 != 0) return null;
    if (group > bottom or group < bottom - 240 or group & 15 != 0) return null;
    if (buffer == null or env.*.capacity(env, buffer) != @sizeOf(T)) return null;
    const raw = env.*.address(env, buffer) orelse return null;
    if (@intFromPtr(raw) % @alignOf(T) != 0) return null;
    const batch: *T = @ptrCast(@alignCast(raw));
    for (batch.active) |row| if (row > 0xffff) return null;
    return batch;
}

export fn Java_SkyGroup_scan(env: jni.Env, _: jni.Handle, buffer: jni.Handle, bottom: i32, group: i32) i32 {
    const batch = checked(Group, env, buffer, bottom, group) orelse return -1;
    return sweep(batch, &batch.light, bottom, group);
}

// Diagnostic only. All validation precedes the critical region. Return bit 16
// separately from the span count so a VM copy cannot be mistaken for pinning.
export fn Java_SkyGroup_borrow(env: jni.Env, _: jni.Handle, buffer: jni.Handle, array: jni.Handle, bottom: i32, group: i32) i32 {
    const batch = checked(Borrowed, env, buffer, bottom, group) orelse return -1;
    if (array == null or env.*.length(env, array) != 2048) return -1;
    var copied: u8 = 0;
    const raw = env.*.acquire(env, array, &copied) orelse return -2;
    defer env.*.release(env, array, raw, 0);
    // No other JNI calls, allocation or blocking while this section is borrowed.
    const count = sweep(batch, @ptrCast(raw), bottom, group);
    return count | (@as(i32, @intFromBool(copied != 0)) << 16);
}

fn sweep(batch: anytype, light: *[2048]u8, bottom: i32, group: i32) i32 {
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
                light[pos >> 1] |= mask;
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
