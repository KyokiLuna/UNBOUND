# Palette packing diagnostic

Run `scripts/ram/compare.sh` with Linux x86_64, JDK 17, Python 3 and Zig (tested
with 0.17.1). The default 257 sections cover constant indices, single
outliers, random indices and partial batches. Pass one or more paths
to replay real captures instead.

```sh
python3 scripts/memory_reserve.py --peak-mib 2048 -- scripts/ram/compare.sh path/to/write/palettes.bin path/to/reload/palettes.bin
```

A capture contains consecutive 2,048-byte records with no header.
In a diagnostic server, on the server thread at FULL receipt, visit each
chunk section's block-state container. Select only PackedIntegerArray
storage with 4,096 elements, four bits per element and 256 backing longs.
Write those longs immediately, in index order, little endian. Each word
begins with the lowest-index nibble in its least significant bits. Use a
fresh file per lifecycle. No palette remapping, identifiers or world data
files are required. Input must fit one Java read-only mapping.

Each implementation gets its own process and a reusable staging array.
The harness compares all 4,096 decoded indices per section to the source
and checks the smallest supported width before 16 warmups and 64 timed
passes. It checks each pass against the initial checksum, then compares
counts, widths and checksums across all six runs. JVM order alternates
between input files. Results and input hashes stay in `build/ram/`.

Elapsed times include staging, packing, JNI where applicable and checksum.
CPU and physical I/O cover the entire measured loop including sampling.
RSS is process p95 sampled after each pass and includes the mapped file.
The JNI copy count includes verification and warmup. A smaller encoded
payload does not by itself reduce RSS. The scratch array still reserves
the full width. No Minecraft, GPU, network or live storage path uses this
library. Never include capture instrumentation in a parity measurement.

## Whole-word dictionary experiment

```sh
python3 scripts/memory_reserve.py --peak-mib 1024 -- scripts/ram/compare.sh --dictionary
python3 scripts/memory_reserve.py --peak-mib 1024 -- scripts/ram/compare.sh --dictionary path/to/write/palettes.bin path/to/reload/palettes.bin
```

Each section has up to 223 distinct 64-bit words in first-occurrence
order and 256 byte indices packed low byte first. At 224 distinct words
the index and table break even, so the encoder keeps all original words
and sets the count to zero. The output includes payload bytes excluding
the staging header, and the number of raw sections. The two encoders
compare the entire original word on collisions. The independent verifier
sorts the original words to count distinct values and looks up all 256
words, covering every four-bit index without changing palette order.
The 271-record fixture includes 223, 224 and 225 distinct words and
cases where every key maps to the same initial slot.

This is an offline encoder. It measures neither mutation and lookup
costs in Minecraft nor simultaneous live storage of compressed sections.

## Sparse position seed retention

With main classes compiled under JDK 17, run `scripts/ram/compare-seeds.sh`
from the checkout. The optional argument is the baseline revision, default
`d24aa7c`. Both runs use the same current compiled dependencies. Only
`GenerationAtlas` and `GenerationSeed` are recompiled separately. Check
that the baseline remains compatible with the other classes before
interpreting a later run. The two source snapshots, raw outputs and logs
are retained in a unique directory under `build/ram/`.

The script uses Linux memory admission and monitoring for each compiler
and benchmark JVM. Each process samples 1,024 seeded positions, all eight
corners, both the physical and canonical Y contexts and one coordinate
identity. It compares all 16,384 output longs byte for byte. Keep both
contexts reachable while sampling used heap after requesting collection.
The heap delta includes other reachable state and collector variation.
Treat the elapsed loop time as diagnostic. Neither measurement is a
Minecraft RSS or generation latency comparison.

## Decimal terrain sampling

With JDK 17 main classes compiled, run `scripts/ram/compare-decimal.sh`.
The optional baseline revision defaults to `5ac6866`. Only
`DecimalPowerBinary` changes between versions. All other compiled
dependencies must be compatible. Each version runs first and second in
fresh supervised JVMs for both a googolplex and an ordinary control.
After 256 warmup positions the probe writes 4,096 records per run.
Each record contains two window bounds and the raw bits of underground
density, landmass density and material. All four files for each coordinate
must agree byte for byte. The logs under `build/ram/` measure elapsed
time including output and cumulative main-thread allocation. They cannot
establish live memory usage, server tick times or vanilla parity.

## Zig bindings

Use the shared Java 17 JNI table in `scripts/jni17.zig`. Reject invalid
counts and short arrays before borrowing memory. The Zig packing loops
run synchronously with no allocation, blocking or Java calls. Release
the critical array on every exit. Zero copies in one JVM does not mean
all collectors avoid copying. Budget more for large mapped captures.
