# Mixed SKY section experiment

This is a Linux x86-64 diagnostic for Minecraft 1.20.1 and Java 17.
It lives outside production. The Java reference follows the mixed
section loop in SkyIslandLight.propagate. It uses the named Minecraft
classes on the existing diagnostic classpath. The native implementation
and its JNI entry point are Zig. JDK 17's slots 230 and 231 supply
the direct buffer address and capacity. Keep a single private writable
buffer per test worker. No address survives the call.

From the repository root, prepare the current named classpath if needed.
Use a fresh evidence directory. The script applies D55 to each job in
sequence and stops on failure.

```sh
python3 scripts/memory_reserve.py --peak-mib 4096 -- ./gradlew --offline --no-daemon --max-workers=2 -I scripts/clipboard/stage.gradle clipboardClasspath
mkdir -p build/gates/phase5/lighting
bash scripts/lighting/run.sh build/gates/phase5/lighting
```

The negative control swaps west and east. Require the resulting Java
assertion, and check the unmodified scan against every byte and ordered
queue entry. Each section starts with distinct prior data. Include
a full queue, arbitrary cutoffs, signed heights, a group edge, malformed
buffers and fallback. Only bounded physical positions reach Zig.

For each 256-section batch, sample elapsed and caller CPU nanoseconds
and allocated bytes. Retain all input signatures, commands, artifact
hashes and 10 ms RSS samples. Report the median of four fork medians,
the median of four 32-batch nearest-rank p95s and each fork's whole
process RSS separately. The four scenes are mixed cutoffs, mostly open,
fully blocked and a full queue. The benchmark does not model world
lookups, layer allocation, growing a queue or draining it. The
fully open shortcut bypasses this work in the game. See the
[trial and integration criteria](../../docs/phase5-performance-priorities.md#d54-zig-sky-source-trial).
