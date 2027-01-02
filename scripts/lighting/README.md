# Mixed SKY section experiment

This is a Linux x86-64 diagnostic for Minecraft 1.20.1 and Java 17.
It lives outside production. The Java reference follows the mixed
section loop in SkyIslandLight.propagate. It uses the named Minecraft
classes on the existing diagnostic classpath. The native implementation
and its JNI entry point are Zig. JDK 17's slots 230 and 231 supply
the direct buffer address and capacity. Keep a single private writable
buffer per test worker. No address survives the call.

## Work and buffer ownership under D54

Each Zig-enabled SkyBatch owns one 23,552-byte direct buffer. Java
allocates it once and reuses it. Its lifetime ends with the Java
owner and its integer view, so budget the whole buffer even between
calls. Both paths first copy the 2,048 previous light bytes into the
Java output. The caller keeps the lowest local cutoff while preparing
the input. When that height exceeds the top block, it returns without
touching the direct buffer. A cutoff exactly at the top still emits
light. For each remaining section Java writes 5,120 bytes of cutoff
heights and 2,048 light bytes into the buffer before calling Zig.

Zig borrows that buffer synchronously, allocates no heap storage and
visits at most 256 columns × 16 cells. It updates light in place and
writes at most 4,096 ordered four-byte events. Java copies back the
2,048 light bytes, reads only the returned event count and expands
each event into two Java longs. Unused event slots may contain old
data. On rejection Zig returns −1 before writing anything. Java
runs the reference on the original output and ignores the buffer.

## Reproduction

From the repository root, prepare the current named classpath if needed.
Use a fresh evidence directory. The script applies D55 to each job in
sequence and stops on failure.

```sh
python3 scripts/memory_reserve.py --peak-mib 4096 -- ./gradlew --offline --no-daemon --max-workers=2 -I scripts/clipboard/stage.gradle clipboardClasspath
mkdir -p build/gates/phase5/lighting
bash scripts/lighting/run.sh build/gates/phase5/lighting
```

One negative control swaps west and east. A second flips one bit in
the first unused event slot while preserving every returned result.
Require both assertions. Check a direct slice with 16 guard bytes
on each side for changes to guards, inputs and unused event bytes
at 0, 1, 17, 4,095 and 4,096 events. Rejected heights must leave
the whole buffer unchanged. These checks detect changed bytes in
the fixture. Same-value stores and transient changes can escape detection.
Compare the unmodified scan against every light byte and ordered
queue entry. Each section starts with distinct prior data. Include
a full queue, arbitrary cutoffs, signed heights, a group edge, malformed
buffers and fallback. Only bounded physical positions reach Zig.

The diagnostic compares the original Java scan with a hybrid path.
It times dispatch after cutoff discovery. The separately measured
game sweep includes cutoff collection and publication. A skipped
section measures the caller's early return, with no Zig execution.
For each 256-section batch, sample elapsed and caller CPU nanoseconds
and allocated bytes. Retain all input signatures, commands, artifact
hashes and 10 ms RSS samples. Report the median of four fork medians,
the median of four 32-batch nearest-rank p95s and each fork's whole
process RSS separately. The four scenes are mixed cutoffs, mostly open,
fully blocked and a full queue. The benchmark does not model world
lookups, layer allocation, growing a queue or draining it. The
fully open shortcut bypasses this work in the game. See the
[trial and integration criteria](../../docs/phase5-performance-priorities.md#d54-zig-sky-source-trial).
