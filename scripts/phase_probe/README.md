# TREE numerical query experiment

This Java 17 diagnostic runs outside the mod. It measures explicit
coordinate queries. No player, world or display is present. See
[the alignment ledger](../../docs/phase5-coordinate-alignment.md#d108-java-17-divisor-trial)
for the proof scope and actual dispatch checks.

Run from the repository root after building the current testClasses.
Use a fresh directory. The build, diagnostic and any live replays must
run sequentially. The two revisions must differ in the measured
production code only in GridResidues.java. Both classpaths use the
same other classes, including the same GridMath and ExactInteger.

```sh
set -eu
python3 scripts/memory_reserve.py --peak-mib 4096 -- ./gradlew --offline --no-daemon --max-workers=1 testClasses
dir=$(mktemp -d "$PWD/build/tree-trial-XXXXXXXX")
file=src/main/java/dev/kyoki/unbound/spatial/GridResidues.java
git show "0b6a863:$file" > "$dir/GridResidues.java"
python3 scripts/memory_reserve.py --peak-mib 640 -- bash scripts/phase_probe/run.sh "$dir/run" "$dir/GridResidues.java" "$file"
```

The runner compiles each source into its own overlay, verifies the
shared spatial class hashes at the end and starts eight fresh JVMs in
ABBA BAAB order. Each reports a first parser call, validates both
traces and then measures the parser in the warmed JVM. Warmup and
measured batches each contain 2,000 calls. The output retains all 20
warmups and all 15 measured batches for each of the three workloads.
`summary.py` uses a median within each JVM, then a median across four
JVMs per variant. Allocation counts are calling-thread bytes. The first
parser call includes class loading and has no allocation sample.

The expected 2^65538 − 1 is a finite analogue for the listed widths
only. It cannot witness a numerical predecessor or identify a saved
owner. The signed trial's k is a local offset outside the fraction.
The command workload reuses the three argument strings from the real
GameTest. Its time excludes dispatch, transaction setup and travel.
Reject a changed result or budget boundary even on a faster build.
