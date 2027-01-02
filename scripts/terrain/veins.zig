// A bounded list of ellipsoids for one private placement. Java supplies
// endpoints and seed-dependent radii. Preserve first-visit order and the
// original flattened index, including equal indices at chart edges.
const Sphere = extern struct { x: f64, y: f64, z: f64, radius: f64 };

inline fn square(v: f64) f64 {
    return v * v;
}

fn prune(items: []Sphere) void {
    for (items, 0..) |*s, i| {
        if (s.radius <= 0) continue;
        for (items[i + 1 ..]) |*t| {
            if (t.radius <= 0) continue;
            const gap = s.radius - t.radius;
            const length2 = square(s.x - t.x) + square(s.y - t.y) + square(s.z - t.z);
            if (square(gap) > length2) {
                if (gap > 0) t.radius = -1 else s.radius = -1;
            }
        }
    }
}

inline fn lower(c: f64, r: f64, origin: i32) i32 {
    return @max(origin, @as(i32, @intFromFloat(@floor(c - r))));
}

inline fn upper(c: f64, r: f64, first: i32) i32 {
    return @max(first, @as(i32, @intFromFloat(@floor(c + r))));
}

inline fn term(pos: i32, center: f64, radius: f64) f64 {
    return square((@as(f64, @floatFromInt(pos)) + 0.5 - center) / radius);
}

// Java 17 JNI slots 230 and 231, Linux x86_64. The Java worker retains ownership.
const Handle = ?*anyopaque;
const Env = *const *const Table;
const Table = extern struct {
    unused: [230]usize,
    address: *const fn (Env, Handle) callconv(.c) ?*anyopaque,
    capacity: *const fn (Env, Handle) callconv(.c) i64,
};

const max_size = 64;
const header = max_size * @sizeOf(f64);

inline fn interpolate(t: f64, a: f64, b: f64) f64 {
    @setFloatMode(.strict);
    return a + t * (b - a);
}

export fn Java_dev_kyoki_unbound_worldgen_VeinTrial_scan(
    env: Env,
    _: Handle,
    buffer: Handle,
    size: i32,
    ax: f64,
    bx: f64,
    az: f64,
    bz: f64,
    ay: f64,
    by: f64,
    x0: i32,
    y0: i32,
    z0: i32,
    w: i32,
    h: i32,
    bottom: i32,
    top: i32,
) i32 {
    @setFloatMode(.strict);
    if (size < 0 or size > max_size or buffer == null) return -1;
    const bytes = env.*.capacity(env, buffer);
    if (bytes < header or bytes > header + 2 * 16384 or bytes & 1 != 0) return -1;
    const raw = env.*.address(env, buffer) orelse return -1;
    if (@intFromPtr(raw) % @alignOf(f64) != 0) return -1;
    const radii: *const [max_size]f64 = @ptrCast(@alignCast(raw));
    const words: [*]u16 = @ptrCast(@alignCast(raw));
    const out = words[header / 2 .. @as(usize, @intCast(bytes)) / 2];
    var scratch: [max_size]Sphere = undefined;
    const items = scratch[0..@intCast(size)];
    for (items, 0..) |*s, i| {
        // Vanilla rounds the quotient to float before each double lerp.
        const t: f64 = @as(f32, @floatFromInt(i)) / @as(f32, @floatFromInt(size));
        s.* = .{ .x = interpolate(t, ax, bx), .y = interpolate(t, ay, by), .z = interpolate(t, az, bz), .radius = radii[i] };
    }
    return visit(items, x0, y0, z0, w, h, bottom, top, out);
}

fn visit(items: []Sphere, x0: i32, y0: i32, z0: i32, w: i32, h: i32, bottom: i32, top: i32, out: []u16) i32 {
    @setFloatMode(.strict);
    if (w < 1 or w > 26 or h < 1 or h > 14 or
        @abs(x0) > 65536 or @abs(y0) > 65536 or @abs(z0) > 65536) return -1;
    for (items) |s| {
        if (!(@abs(s.x) < 65536 and @abs(s.y) < 65536 and @abs(s.z) < 65536 and s.radius > 0 and s.radius <= 5)) return -2;
    }
    prune(items);
    // Largest possible index: 31 + 26 * (31 + 14 * 31) = 12121.
    var visited: [256]u64 = @splat(0);
    var used: u32 = 0;
    for (items) |s| {
        const r = s.radius;
        if (r < 0) continue;
        const x1 = lower(s.x, r, x0);
        const y1 = lower(s.y, r, y0);
        const z1 = lower(s.z, r, z0);
        const x2 = upper(s.x, r, x1);
        const y2 = upper(s.y, r, y1);
        const z2 = upper(s.z, r, z1);
        if (x2 - x0 > 31 or y2 - y0 > 31 or z2 - z0 > 31) return -3;
        var x = x1;
        while (x <= x2) : (x += 1) {
            const tx = term(x, s.x, r);
            if (tx >= 1) continue;
            var y = @max(y1, bottom);
            while (y <= y2 and y < top) : (y += 1) {
                const txy = tx + term(y, s.y, r);
                if (txy >= 1) continue;
                var z = z1;
                while (z <= z2) : (z += 1) {
                    if (txy + term(z, s.z, r) >= 1) continue;
                    const index: u32 = @intCast((x - x0) + w * ((y - y0) + h * (z - z0)));
                    const bit = @as(u64, 1) << @as(u6, @truncate(index));
                    const word = &visited[index >> 6];
                    if (word.* & bit != 0) continue;
                    word.* |= bit;
                    if (used < out.len) out[used] = @intCast((x - x0) | ((y - y0) << 5) | ((z - z0) << 10));
                    used += 1;
                }
            }
        }
    }
    return @intCast(used);
}
