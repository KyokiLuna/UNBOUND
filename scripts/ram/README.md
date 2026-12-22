# Palette packing diagnostic

Run `scripts/ram/compare.sh` with Linux, JDK 17, Python 3 and Zig (tested
with 0.17.1). The default 257 sections cover constant indices, single
outliers, random indices and partial batches. Pass one or more paths
to replay real captures instead.

```sh
scripts/ram/compare.sh path/to/write/palettes.bin path/to/reload/palettes.bin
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
