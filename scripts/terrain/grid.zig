// D54 prototype. Only the interior of one tile, in bounded local units.
// No heap, global state, Java callbacks or retained pointers.
const Grid = extern struct {
    seed: u64,
    x: u32,
    y: u32,
    z: u32,
    reserved: u32,
    points: [48 * 9][3]f64,
};

inline fn lattice(seed: u64, x: u64, y: u64, z: u64) f64 {
    var v = seed ^ (x *% 0x632be59bd9b4e019) ^ (y *% 0x9e3779b97f4a7c15) ^ (z *% 0x85157af5d66d2797);
    v = (v ^ (v >> 30)) *% 0xbf58476d1ce4e5b9;
    v = (v ^ (v >> 27)) *% 0x94d049bb133111eb;
    return @as(f64, @floatFromInt((v ^ (v >> 31)) >> 11)) * 0x1p-52 - 1.0;
}

inline fn weight(p: u32, comptime width: u32) f64 {
    const t = @as(f64, @floatFromInt(p % width)) / width;
    return t * t * t * (10.0 + t * (-15.0 + 6.0 * t));
}

inline fn lerp(t: f64, a: f64, b: f64) f64 {
    return a + t * (b - a);
}

// For a fixed X/Z column only two new X blends are needed on each
// vertical lattice crossing. Preserve the X, Y, Z interpolation order.
fn Column(comptime width: u32) type {
    return struct {
        seed: u64,
        x: u32,
        z: u32,
        fx: f64,
        fz: f64,
        cell: u32,
        low: [2]f64 = undefined,
        high: [2]f64 = undefined,

        fn plane(self: *const @This(), cell: u32) [2]f64 {
            var v: [2]f64 = undefined;
            inline for (0..2) |i| {
                v[i] = lerp(self.fx, lattice(self.seed, self.x, cell, self.z + i), lattice(self.seed, self.x + 1, cell, self.z + i));
            }
            return v;
        }

        fn init(seed: u64, x: u32, y: u32, z: u32) @This() {
            var c = @This(){ .seed = seed, .x = x / width, .z = z / width, .fx = weight(x, width), .fz = weight(z, width), .cell = y / width };
            c.low = c.plane(c.cell);
            c.high = c.plane(c.cell + 1);
            return c;
        }

        inline fn next(self: *@This(), y: u32) f64 {
            if (y / width != self.cell) {
                self.cell += 1;
                self.low = self.high;
                self.high = self.plane(self.cell + 1);
            }
            const fy = weight(y, width);
            return 0.0 + lerp(self.fz, lerp(fy, self.low[0], self.high[0]), lerp(fy, self.low[1], self.high[1]));
        }
    };
}

fn fill(g: *Grid) void {
    @setFloatMode(.strict);
    for (0..9) |i| {
        const x = g.x + @as(u32, @intCast(i % 3)) * 8;
        const z = g.z + @as(u32, @intCast(i / 3)) * 8;
        var coarse = Column(256).init(g.seed, x, g.y, z);
        var detail = Column(64).init(g.seed ^ 0x643681d75a6e59a1, x, g.y, z);
        var a = Column(32).init(g.seed ^ 0x139dbaa3476b2c31, x, g.y, z);
        var b = Column(64).init(g.seed ^ 0x71aba7f3b45b213d, x, g.y, z);
        var material = Column(128).init(g.seed ^ 0x781a826fdc41c4ef, x, g.y, z);
        for (0..48) |row| {
            const y = g.y + @as(u32, @intCast(row)) * 8;
            const c = coarse.next(y);
            const d = detail.next(y);
            const cave = @max(@abs(a.next(y)) - 0.075, @abs(b.next(y)) - 0.10);
            g.points[row * 9 + i] = .{
                @min(0.30 + 0.72 * d + 0.42 * c, cave * 4.0),
                -0.12 + 0.95 * c + 0.50 * d,
                material.next(y),
            };
        }
    }
}

export fn grid_batch(data: [*]Grid, bytes: u64, n: u32) c_int {
    if (n == 0 or n > 256 or bytes < @sizeOf(Grid) * n) return -4;
    const max = (1 << 20) - 2048;
    for (data[0..n]) |*g| {
        if (g.x < 2048 or g.y < 2048 or g.z < 2048 or
            g.x > max - 16 or g.z > max - 16 or g.y > max - 47 * 8) return -5;
    }
    for (data[0..n]) |*g| fill(g);
    return 0;
}

const jni = @import("jni17");

export fn Java_TerrainBatch_generateNative(env: jni.Env, _: jni.Handle, buffer: jni.Handle, n: i32) i32 {
    if (buffer == null or n <= 0 or n > 256) return -1;
    const bytes = env.*.capacity(env, buffer);
    if (bytes <= 0) return -2;
    const raw = env.*.address(env, buffer) orelse return -3;
    if (@intFromPtr(raw) % @alignOf(Grid) != 0) return -3;
    return grid_batch(@ptrCast(@alignCast(raw)), @intCast(bytes), @intCast(n));
}
