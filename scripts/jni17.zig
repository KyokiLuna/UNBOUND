// JDK 17 JNINativeInterface_ slots, Linux x86_64 diagnostics only.
// Java owns all references and memory. Never retain handles or data pointers.
pub const Handle = ?*anyopaque;
pub const Env = *const *const Table;
const Table = extern struct {
    prefix: [171]usize,
    length: *const fn (Env, Handle) callconv(.c) i32,
    before_critical: [50]usize,
    acquire: *const fn (Env, Handle, *u8) callconv(.c) ?*anyopaque,
    release: *const fn (Env, Handle, *anyopaque, i32) callconv(.c) void,
    before_direct: [6]usize,
    address: *const fn (Env, Handle) callconv(.c) ?*anyopaque,
    capacity: *const fn (Env, Handle) callconv(.c) i64,
};
