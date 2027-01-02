// Isolated freestanding probe. Retain ReleaseSafe checks and trap on bugs
// without linking a formatter or writing diagnostics inside the critical region.
pub const panic = @import("std").debug.no_panic;
comptime {
    _ = @import("group");
}
