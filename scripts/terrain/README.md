# P5.8 Zig diagnostics

These experiments require Linux x86_64, Java 17, the project toolchain and Zig
(tested with 0.17.1). Keep builds and runs sequential under the RAM guard.
Build the library locally from this checkout. Never load a downloaded library.
Neither diagnostic belongs in the production JAR.

## Dense grid comparison

```bash
python3 scripts/memory_reserve.py --peak-mib 4608 -- ./gradlew --offline --no-daemon --max-workers=1 compileJava
python3 scripts/memory_reserve.py --peak-mib 2048 -- scripts/terrain/compare.sh
```

This tests only complete interior grids. It cannot justify replacing lazy
sampling at seams or GPU sampling. See docs/phase5-performance-priorities.md.

## Private ore placement

```bash
python3 scripts/memory_reserve.py --peak-mib 2048 -- scripts/terrain/build-veins.sh
python3 scripts/memory_reserve.py --peak-mib 4608 -- ./gradlew --offline --no-daemon --max-workers=1 \
    -I scripts/terrain/vein-check.gradle test --tests '*VeinTrialTest' --tests '*Ore*Test'
```

The extra test source is compiled only by this diagnostic. It calls the
Minecraft 1.20.1 generator against a recording world. The world records
every candidate and declines placement. Compare the exact order, height
clipping and the first subsequent random draw. Test placements separately
inside the real server, comparing FULL output, restart and resource use.

For development game runs only, the test or review runtime can take
`-Dunbound.zig.veins=/absolute/path/to/this/build/terrain/libveins.so`.
Require a first-batch log entry in a write run. With no property the
Minecraft implementation runs. A failed library load or contract error
fails the trial. Never retry a partially consumed random stream. The
control and candidate must use equal seeds, settings, memory, worker
counts, route, warmups and sample counts.

The hook admits only the stock ore feature and config on the private
extension region. It never changes public world generation or unrelated
features. The private region models a height-limited sparse block overlay
with no-op section locks. Use the native section cache to route reads and writes
through the region. The Java caller retains object identity, random
state, tag and exposure checks. Zig receives endpoints and radii
and returns a first-visit sequence synchronously, retaining no pointers.
Because placement consumes a variable number of random draws, do not
prepare the next vein until the current placement has finished.

The D133 library includes the JNI entry point in Zig for Linux x86_64.
A worker lends a direct buffer in native byte order. Keep it writable,
aligned and at full extent. The first 512 bytes hold radii. The rest
holds 16-bit local offsets. Oversized output returns the full count,
then the caller grows storage and retries with the original radii.
The diagnostic also compares ordered section writes, exposure, custom
target lists, next draws and nested failure recovery against Minecraft.
The host recorder keeps the regular generator. See the [trial record](../../docs/phase5-performance-priorities.md#d133-zig-vein-batches).

Both libraries now use the shared Java 17 JNI table in `scripts/jni17.zig`.
Use LLD as in the build scripts. Check the exported Java entry points
with `nm -D --defined-only`. Only use fresh builds. The grid binding
requires a writable full-range buffer in native order. It validates all
grid origins before writing any samples.

## Third-party ore callbacks

Run the compatibility suite separately from timing. Each test adds a
disposable Fabric mod in a fresh JVM. Nothing in `compat/` is packaged.

```bash
python3 scripts/memory_reserve.py --peak-mib 4096 -- ./gradlew --no-daemon --offline --max-workers=1 \
    -I scripts/terrain/ore-compat.gradle oreCallbacks
```

Require four passing tests. A wrapper and a redirect each intercept
the same List.iterator call, first at priority 900 and then at 1100.
Both must see each read and must be able to veto placement on private
and public paths. Keep these probes out of the stock generator suite,
which independently requires the expected UNBOUND hooks.

## Whole-chunk comparison for the vein experiment

Build the Zig library from the current checkout as above. Run from
the repository root. Use a new directory for each pair. Both arms
use the isolated 512 MiB GameTest profile. The Gradle exporter exits
before the server starts. Do not use these settings for D34.

```bash
(
set -euo pipefail
root=$(mktemp -d "$PWD/build/terrain/ore-XXXXXXXX")
echo "$root"
export UNBOUND_PARITY_LOW_MEMORY=1 UNBOUND_COMPACT_GAMETEST=1
export UNBOUND_GAMETEST_NATIVE_LIMITS=1 UNBOUND_GAMETEST_HEAP_MIB=512
export UNBOUND_GRADLE_ARGS="--offline --max-workers=1 -Dorg.gradle.jvmargs=-Xmx256m"
only=genRegisteredExtensionPatchFull,genRegisteredExtensionOreFull,genDeepOverworldFull,genDefaultUpperFull,genAmplifiedUpperFull,genUpperNetherFull,genEndVerticalVoidFull
for arm in control trial; do
    export UNBOUND_GAMETEST_REPORTS="$root/$arm"
    export JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=3 -Dunbound.test.oreSnapshots=true"
    if [[ "$arm" == trial ]]; then
        JAVA_TOOL_OPTIONS+=" -Dunbound.zig.veins=$PWD/build/terrain/libveins.so"
    fi
    python3 scripts/memory_reserve.py --peak-mib 1696 -- python3 scripts/run_gametest.py --only "$only" \
        | tee "$root/$arm.log"
done
python3 scripts/memory_reserve.py --peak-mib 512 -- python3 scripts/ore_compare.py "$root/control" "$root/trial"
)
```

The test compares the full normalized NBT already produced and
validated across two frames, including light, biomes, structures,
heightmaps and pending ticks. It also records the ordered local
positions of registered scattered ore. Check the saved extension
records after each independent restart. Only the writer PID line
is excluded from the patch marker. Keep both runtime directories.
The comparison checks JVM inputs and execution markers. Use one
unchanged build throughout. A classpath alone cannot prove that
the files it names stayed unchanged between server lifetimes.
