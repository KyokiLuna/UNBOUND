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

## Descending skylight groups

Run the D141 group trial with D143 source discovery with the same named classpath and an existing
evidence directory using `bash scripts/lighting/run.sh build/gates/phase5/lighting group`.
The group builds use a single Zig worker, ReleaseSafe and a 1 GiB
address-space limit under D55. The original section trial remains the
default. Both are diagnostics outside the production JAR.

For each synthetic 256-block group the worker starts with a fresh 18×18
grid of physical heights including the four borders. Visit the 16
sections once in descending order. Both implementations skip blocked
sections and fill fully open sections on the Java side. At the first
mixed section with multiple potential sources Java lends Zig a private direct buffer of 6,608 bytes.
The 1,296-byte grid and 64 bytes of active row masks are staged once.
Zig clears a column bit as soon as that column goes dark. No lower
section can reopen that column with the same height. Start a new group
after any change of heights, owner or direction.

Each call exchanges 2,048 light bytes in each direction. A column
can cross each of four neighboring heights once and gain a downward
flag at its own floor once. Only nonempty runs need storage.
The interface allocates 3,200 bytes for events. The tight
[section bound](../../docs/phase5-performance-priorities.md#d159-tight-skylight-span-bound)
is 800 returned runs. The D150 transfer fixture reaches it on both
signed extremes. Keep both endpoints on the same buffer layout.
One 32-bit word stores a 12-bit section index for the top cell, ten
packed light and direction bits starting at bit 12, and the number of
additional cells below it starting at bit 24. Java expands only returned
runs into the ordered position and propagation queue. No native heap
allocations or retained pointers. On rejection the worker uses the
unchanged Java inputs and rescans all columns for the rest of that group.

The exactness run compares Java and Zig to the independent unpruned
section loop. It includes arbitrary signed neighbor heights, uniform
and sparse inputs, an off-range group, invalid masks and buffers,
guard bytes, an east/west swap and a write past the returned run count.
The timed scenes are rugged heights, one open column, all blocked,
and alternating high and low columns. They use 16 groups per batch.
Both sides receive prepared heights. The fixture excludes the live
storage provider and downstream queue costs. Compare with the Java
group worker in this experiment before drawing conclusions about speed.

### Source discovery in the group trial

Both workers gather the same 256 interior and 64 border heights from
the synthetic inputs into reusable grids inside the timer. Ignore the
four unused corners. The hybrid counts interior heights at or below
the group top during this pass. With exactly one such column, it
visits that column directly in Java. Every lit cell has at least two
blocked neighbors within the group, even at a corner. Compute all
four direction flags from the actual grid. With multiple potential
sources use the D141 kernel for mixed sections. A source count for
one section cannot be reused above it.

Check each of 256 positions at a different floor and with randomized
border heights. Repeat with a second source at the top to check
native dispatch. Keep the independent unpruned oracle and negative
controls. The group script runs two separate eight-process series.
The original uses 32 warmups and 32 measured batches per scene.
The longer series uses 96 warmups on rugged and alternating input,
512 on sparse and blocked input and 128 measured batches per scene.
Preserve every sample under measurements/ and measurements-long/.
The section-only script retains its original schedule.

## D146 engine check

Use the group library from a verified group run above. Run from the repo
root with the named Java 17 test runtime classpath in TEST_CP, including
test and main outputs, Fabric Loader's JUnit support and JUnit Platform
Launcher. Set GROUP_DIR to the absolute directory containing libsky.so
and wrong.so. The diagnostic uses the default-package SkyGroup JNI name.
Keep these classes separate from the standalone SkyGroup benchmark.

The staging script prints a fresh directory. Set STAGE to that path.
The directories red, exact and trial each contain independent copies
of the probe and source sweep. Use one JVM at a time. The Java static
selector is single-threaded test state. Never put these classes into
a mod, world or shared build output.

```sh
mkdir -p build/gates/phase5/lighting
python3 scripts/memory_reserve.py --peak-mib 256 -- python3 scripts/lighting/engine/stage.py build/gates/phase5/lighting
# After setting STAGE to the path printed above
probe=scripts/lighting/engine
out="$STAGE/exact"
python3 scripts/memory_reserve.py --peak-mib 768 -- javac -J-Xmx192m --release 17 -proc:none -cp "$TEST_CP" -d "$out" "$probe/Check.java" "$probe/SkyGroup.java" "$out/SkyIslandLight.java" "$out/EngineProbe.java"
python3 scripts/memory_reserve.py --peak-mib 808 -- java -XX:ActiveProcessorCount=2 -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError -XX:TieredStopAtLevel=1 -Xmx160m -XX:MaxDirectMemorySize=8m -XX:MaxMetaspaceSize=80m -XX:ReservedCodeCacheSize=16m -Dengine.kernel="$GROUP_DIR/libsky.so" -cp "$out:$TEST_CP" Check worldgen.EngineProbe
```

Repeat exact with wrong.so. Require a light or ordered queue mismatch.
Compile the red directory instead of exact to verify that disabling
the actual JNI call fails the dispatch assertion. Use the two-processor
trial settings for red. Keep rejected jobs separate from controls.

The trial directory includes 32 warmups and 64 paired repetitions in
each of five scenes. Compile as above with out="$STAGE/trial". Use
the command below for each fresh process. RESULT contains scene,
variant (0 Java or 1 hybrid), iteration, nanoseconds through enqueue,
nanoseconds through publication, thread CPU nanoseconds and thread
allocation in bytes. The shorter exact run only checks correctness.
Do not use its two samples to estimate performance.

```sh
python3 scripts/memory_reserve.py --peak-mib 888 -- java -XX:ActiveProcessorCount=2 -Xmx168m -XX:MaxDirectMemorySize=16m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=48m -Dengine.kernel="$GROUP_DIR/libsky.so" -cp "$out:$TEST_CP" Check worldgen.EngineProbe
```

This measures repeated source sweeps on initialized providers. Profile
new chunks separately. No paired process memory conclusion follows
from two providers within one JVM.

## D149 queue timing evidence

Capture stdout and stderr of the whole supervised command in a fresh
log. Check its exit status before reading it. Analyze one JVM at a
time from the repository root.

```sh
python3 scripts/memory_reserve.py --peak-mib 320 -- python3 scripts/lighting/engine/measure.py --exact "$STAGE/exact.log"
python3 scripts/memory_reserve.py --peak-mib 320 -- python3 scripts/lighting/engine/measure.py "$STAGE/trial.log"
```

The short mode checks the five event totals, alternating order, two
sweeps per variant, comparison markers, cumulative Zig dispatch and
successful test and guard completion. It emits no timing. The full
mode requires 64 measured sweeps per variant per scene. Relative to
the short probe, each of the two mixed scenes adds 94 sweeps including
warmups, with 16 calls apiece. The final count must be 3,455. Keep
the command, input hashes, Java settings and negative controls with
the log. This reader cannot establish their provenance on its own.

For each scene and arm, scan includes the source sweep through
enqueue. Drain is the remaining time through the final light update,
calculated inside each sample. Medians of these intervals need not
sum to the median total. Report total p95 at rank 61 of 64 and median
thread CPU and allocation across the whole sweep. In these fixtures
both counters must advance. A zero delta can mean two unavailable
readings. If a future probe truly allocates nothing, provide separate
counter availability evidence before interpreting zero. No process
memory, world generation or frame performance is measured here.

## D150 borrowing the light layer

Compare the same Zig sweep with two Java 17 JNI transfers. The staged
path copies the section into direct storage and copies it back.
The borrowed path uses a critical byte array for that section.
Both use a private writable buffer for heights, masks and spans.
Rebuild Java and Zig together. The staged worker takes 6,608 bytes
and the borrowed worker 4,560. A D159 build rejects both previous
layouts. Require the 800-run fixture at both ends of each signed
group, as well as the regular 4,096-section comparison.
Never give these entry points an arbitrary or read-only buffer.
A D150 worker owns the buffer and array throughout the call and
uses no other thread. A pending JVM exception must propagate.

From the repo root on Linux x86-64 with Zig 0.17.1, LLD and JDK 17,
supply a disposable parent directory. Keep the standalone SkyGroup
off all Minecraft and D141 classpaths.

```sh
mkdir -p build/gates/phase5/lighting
bash scripts/lighting/transfer/run.sh build/gates/phase5/lighting
```

The driver supervises the entire sequential job under D55 at 512 MiB.
Each compiler, linker, Java process and reader has a 464 MiB address
space limit. It builds a freestanding ReleaseSafe probe with traps for
safety failures. Only generated compiler caches under the fresh run
are disposable. Check the exit code, run.log including the final guard
line, both negative logs, exact.log, commands.txt, sources, binaries,
paired/ and report.log together. Never reuse an interrupted series.

Each fork checks 128 batches after 96 warmups per scene. Each batch
loads 16 grids and processes all 16 sections of each. Both paths copy
the prior fixture into a working light array and consume every span
into a hash. The reader checks that the hashes agree and that each
fork verified every timed input with the voxel oracle after measurement.
Scene IDs 0, 3 and 7 mean uneven, alternating and two openings. The
report shows median elapsed, p95 elapsed and median CPU in ns per
batch, then total measured thread allocation and JVM-reported copies.
Read the first three as medians over four JVM summaries per arm.

### Check the D146 adapter

Set LIB to the absolute path of the verified check.so. Compile the
D146 exact probe as above using the current engine/SkyGroup.java.
Use the same TEST_CP and the named Minecraft classes. Compile this
test separately from the transfer benchmark's SkyGroup.

```sh
python3 scripts/memory_reserve.py --peak-mib 768 -- javac -J-Xmx192m --release 17 -proc:none -cp "$STAGE/exact:$TEST_CP" -d "$STAGE/exact" scripts/lighting/transfer/LayerCheck.java
for borrowed in false true; do
  python3 scripts/memory_reserve.py --peak-mib 808 -- java -XX:ActiveProcessorCount=2 -Xmx160m -Xcheck:jni -Dengine.borrow="$borrowed" -Dengine.kernel="$LIB" -cp "$STAGE/exact:$TEST_CP" LayerCheck || exit 1
done
```

LayerCheck stops before event publication. To check the whole engine
repeat D146 using this library and add `-Dengine.borrow=true` to each
borrowed Java command. Require `--borrowed` on the corresponding
D149 reader. The ordinary staged logs must fail this mode. Keep
the exact and timed settings independent. Neither the smaller probe
nor the transfer timings establish a full engine result.

## D155 keep Zig spans through the SKY increase queue

Use a completed D150 directory as TRANSFER and the absolute path to
fastutil 8.5.9 from the named classpath as FASTUTIL. Keep the default
package SkyGroup classes isolated from the engine probe. The following
standalone run needs an existing disposable EVIDENCE directory. Run
from the repository root, with these three environment variables exported.

```sh
python3 scripts/memory_reserve.py --peak-mib 512 -- bash -euo pipefail <<'RUN'
out=$(mktemp -d "$EVIDENCE/queue-XXXXXXXX")
echo "$out"
src=scripts/lighting/transfer
export MALLOC_ARENA_MAX=1
sha256sum --quiet -c "$TRANSFER/sources" "$TRANSFER/binaries"
sha256sum "$src"/{SkyQueue.java,SkySpanQueue.java,queue_report.py} "$FASTUTIL" \
  src/main/java/dev/kyoki/unbound/worldgen/GenerationLightQueue.java > "$out/manifest"
opts=(-XX:ActiveProcessorCount=1 -XX:+UseSerialGC -XX:ReservedCodeCacheSize=12m
      -XX:MaxMetaspaceSize=22m -Xss448k -Xshare:off -XX:-UseCompressedClassPointers
      -XX:VMThreadStackSize=512 -XX:CompilerThreadStackSize=512 -Xmx24m
      -XX:MaxDirectMemorySize=4m -XX:-UsePerfData)
cp="$out/main:$TRANSFER/main:$FASTUTIL"
javac "${opts[@]/#/-J}" -proc:none -source 17 -target 17 -cp "$cp" -d "$out/main" \
  src/main/java/dev/kyoki/unbound/worldgen/GenerationLightQueue.java "$src"/{SkyQueue,SkySpanQueue}.java
for main in SkyGroup SkyQueue; do
  java "${opts[@]}" -Xcheck:jni -cp "$cp" "$main" "$TRANSFER/check.so" > "$out/$main.log" 2>&1
  cat "$out/$main.log"
  if grep -q 'WARNING.*JNI' "$out/$main.log"; then exit 1; fi
done
for run in A1 B1 B2 A2 B3 A3 A4 B4; do
  compact=false
  if [[ $run == B* ]]; then compact=true; fi
  java "${opts[@]}" -cp "$cp" SkyQueue "$TRANSFER/check.so" "$compact" > "$out/$run.log" 2>&1
done
sha256sum --quiet -c "$out/manifest" "$TRANSFER/sources" "$TRANSFER/binaries"
python3 "$src/queue_report.py" "$out"
RUN
```

The first three reported times are median elapsed, nearest-rank p95
elapsed and median calling-thread CPU in ns per batch. The final two
values are median bytes per batch and sum of measured bytes per fork.
Take the median of each statistic across the four forks in each arm.
Use the same fork order on a repeat. Count results only from complete
runs. Reject missing or nonpositive timers, VM copies, mismatched drain
hashes, interrupted processes and any missing geometry or voxel check.

For the separate engine comparison follow D146 with these changes.

- Add `--spans` to stage.py. Compile Check.java and **all** generated
  Java files in the selected directory together. Do not include the
  ordinary engine/SkyGroup.java. Keep this output first on the test
  classpath. Only this disposable variant overrides LightQueueMixin.
- Pass `-Dengine.borrow=true` and select the verified D150 check.so
  using its absolute path. Use the same D55 budgets and run the red and
  swapped-direction controls too. Keep failed outputs separate.
- Pass both `--borrowed --spans` to measure.py. The trial must actually
  insert compact batches and match the Java source sequence when the
  provider drains its increase queue. Compare the drained prefix before
  secondary propagation adds more work. Retain the complete field and
  edit checks. This experiment assumes one writer thread, valid D150
  spans, ordinary flags in the native nonnegative range, and the 1.20.1
  pair protocol. No serialization, shared ownership or arbitrary deque
  operations are supported by the wrapper. Never install it in a mod.

## D164 saved island source repairs

This diagnostic runs outside the mod. It needs the same Java 17
test runtime classpath file as the standalone group comparison,
including the compiled GenerationLightQueue. Run from the repo root
on Linux x86-64. Use a fresh evidence directory and a local trace
from a private D163 observer for the optional third argument.

```bash
python3 scripts/memory_reserve.py --peak-mib 1280 -- \
    bash scripts/lighting/repair/run.sh "$evidence" "$classpath_file" "$trace"
```

Omitting the trace runs the negative control, JNI validation,
synthetic comparisons and FIFO interruptions only. Never time the
instrumented game or include the probe classes in production.
The synthetic set contains 4,443 sections to match the size of a
D163 pass. Its distribution is deliberately different.

The Java writer owns a single aligned, writable, little-endian
4,096-byte direct buffer. Bytes 0–1,023 contain 256 signed int
floors in Z then X order. An unavailable profile uses INT_MAX.
Bytes 1,024–3,071 contain effective published SKY nibbles, even X
first, in Y, Z, X order. Resolve repeated bottoms before capture.
For each column Zig returns two 16-bit Y masks. Increases start at
3,072 and checks at 3,584. No pointer survives the synchronous call.
The low 16 result bits count increases and the next 16 count checks.
Reject negative results. Use only trusted buffers and submit the
unaltered result and masks together before reusing the scratch.

A section with any checks or fewer than 256 increases takes the
original Java loop. The prototype FIFO stores an aligned physical
base and a negative count followed by 64 words of masks. Full
sections imply all masks and need just the two header words.
Dequeue reconstructs positions in ascending Z, X, Y order with
method_51573(15, false) flags. The ordinary path accepts complete
position/flag pairs with nonnegative flags. One thread owns each
queue. No other deque operations, sharing or serialization.

To record a section in a disposable observer, copy the current
group floors and PublishedSky.copyBytes() in repairIslandSources
after the domain check. Append one 4,112-byte little-endian record
per call containing the aligned BlockPos base (long), physical
section bottom (int), result (int) and whole scratch buffer. Check
the masks and decoded pairs against the original loop before
accepting the file. Keep the game's own queues untouched. The
local observer source and receipts are listed in the D164 evidence.

The offline replay prevalidates every mask, alternates the two
arms for 4 warmup and 12 measured pairs per JVM and compares
the ordered source and check streams. Each sample replays the
whole trace. Drain every 107 sections and at the tail. This grouping
approximates a physical column and does not reconstruct live queue
occupancy. Include copying from the resolved grids and effective
bytes to Zig, classification, fallback, enqueue and decode. Exclude
gathering the original fields, native propagation and publication.
The timing harness hashes stale checks in order instead of invoking
the live checkBlock method. Allocation counts cover the calling
thread. The sum of stored words across drains cannot establish RSS.

## D165 live provider comparison

First run D164 to build both libraries and pass the independent
oracle. Use a test runtime classpath including the JUnit launcher as
for D146. Pass the directory containing correct.so and swapped.so,
not its parent. The script supervises every job sequentially under D55.

```bash
bash scripts/lighting/repair/provider.sh "$evidence" "$classpath_file" "$library_directory"
```

This stages a separate named classpath for a single-threaded Fabric
test. Never install it in a mod. The disabled overlay must fail
when the first real kernel call is missing. The nibble swap must
fail at the uneven scene's ordered increase drain. The short run
records each SKY decrease and increase word on both providers and
checks every raw layer and every effective SKY and BLOCK level in
the fixture. The longer runs omit both recording wrappers. The
reported time includes import installation, reconciliation and
the subsequent native updates through publication. Array creation,
fixture construction, verification and edits are outside the timer.

The trial attaches a compact queue only after the first accepted
batch. Count the words already in the original queue as a prefix.
Keep further input with the compact batches until the drain starts.
During the drain, append new work to the original queue behind the
prefix. Restore that queue when the compact portion is exhausted.
This assumes a single owner, paired native appends, no queue alias
held by another component and no reentrant submission during drain.
Check owner identity on both changes. Clearing outstanding work
must restore the original empty queue even during a partial pair.
One trial writer retains at most one 4,096-byte native input buffer,
allocated lazily. The short trace arrays are diagnostic-only costs.
The helper tests 15 interruption points before touching the world.
A passing comparison does not cover concurrent server lifetimes,
other light mods, shader clients or process memory.

### D167 whole column through propagation

Run from the repository root with the D165 classpath and a verified
D164 directory holding correct.so and its source manifest. The guard
covers compilation, a tapped verification JVM and six sequential timing
JVMs. Append --exact-only to stop after verification.

```sh
python3 scripts/memory_reserve.py --peak-mib 1800 -- python3 scripts/lighting/repair/column.py "$parent" "$classpath_file" "$library_directory"
```

The 107-section fixture measures a uniform open neighbor. The Java
and trial paths use different JVMs for timing. Compare the three
medians for each arm and inspect each individual result. RSS includes
startup and warmup. See [D167](../../docs/phase5-performance-priorities.md#d167-tall-neighbor-propagation).

### D170 Direct SKY propagation

Use the same runtime classpath file and working directory as D167.
The driver compiles both Zig kernels and an intentionally faulty one
with the south and east results interchanged. A wrong direction must
fail even if its population count still matches. Use --exact-only to
stop after the negative control and instrumented JVM.

```sh
python3 scripts/memory_reserve.py --peak-mib 1800 -- python3 scripts/lighting/repair/dense.py "$parent" "$classpath_file"
```

This is a private single-writer fixture. It assumes a known dark,
open column and a closed halo. The candidate consumes the direct
queue in order, applies writes to Minecraft storage and hands queued
secondary increases back to Minecraft. Every unexpected condition
discards the process. Never attach this overlay to a live save.
See [D170](../../docs/phase5-performance-priorities.md#d170-direct-sky-propagation).

### D171 Packed secondary light updates

Use the D170 classpath. The [packed trial](../../docs/phase5-performance-priorities.md#d171-packed-secondary-light-updates)
repeats the closed-column check, rejects a corrupt direction flag and
checks the receiving chunk with a partly blocked face. Only the mixed
fixture is timed. Add --exact-only for verification without timing.

```sh
python3 scripts/memory_reserve.py --peak-mib 1800 -- python3 scripts/lighting/repair/packed.py "$parent" "$classpath_file"
```

The masks live in a single-writer disposable fixture. Every failed
precondition discards that process. The real provider consumes the
packed prefix before downstream appends. No native worker or buffer
outlives the test JVM.

### D172 Amplified reload with interior dispatch

Use the repository root and JDK 17 on the Linux x86-64 host. This
[diagnostic](../../docs/phase5-performance-priorities.md#d172-real-sky-repairs-at-the-loaded-perimeter)
builds the freestanding Zig kernel and a private observer. A fresh
896 MiB writer generates the 216 requests. Each later JVM reloads
a separate copy of its completed world. No path to an existing save
is accepted. The controls run the same preflight as the trial but
let Minecraft handle the updates.

```sh
python3 scripts/memory_reserve.py --peak-mib 4096 -- env UNBOUND_PARITY_LOW_MEMORY=1 JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=4 python3 scripts/lighting/reload/run.py
```

Compare control with repeat, control with enabled, and the reversed
pair. Every request must have the same ordered queue and write digest,
notification-inclusive digest, final 5×5 storage window digest and
event counts. Any mismatch fails the command, including a difference
between controls. A failure after observation preserves the complete
logs and comparisons. To recheck the archive on the same host, set
archive to the absolute interior-reload directory printed by the
runner and use the same guard.

```sh
python3 scripts/memory_reserve.py --peak-mib 512 -- python3 scripts/lighting/reload/verify.py "$archive"
```

Never use the measured times or RSS for release decisions. The
probe reads ahead in the live queue, checks working light at every
eligible source and hashes published data. It is strictly test-only.
