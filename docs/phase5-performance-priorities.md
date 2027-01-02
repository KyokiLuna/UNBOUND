# P5.8 performance priorities

Production reference `452b5c6`. The gate is open. The goal is lower
process p95 RSS than vanilla in every group, CPU and disk I/O at or
below vanilla, and at most 60 ms excess for median, p95 and mean
generation. The current evidence covers server generation and restart.
Steady play, rendering and the complete matched matrix still need testing.

## Ranked experiments

1. **Retained RAM.** Measure packed block data separately in private
   snapshots, live chunks and queued saves. Test a local word dictionary
   on immutable data first. Preserve palette order, raw array access,
   resize, mutable copy isolation, lighting and unload behavior.
   Check total JVM RSS including scratch and native allocations.
2. **Generation CPU and allocation.** Trace which ore height reads
   require private neighbors, including work that a later public request
   actually reuses. Compare the cost of computing the requested column
   with materializing the neighbor. Keep native random draw order and
   feature writes. A repeated address alone proves no duplicate work.
3. **Reload and gameplay lighting.** Count section invalidations and
   propagation per imported column and per subsequent edit. Check
   unchanged interiors separately from exposed edges. Preserve native
   update order, cross-edge relighting and independent atmospheres.
   Test restart under both arrival orders and with edited roofs.
4. **GPU and disk.** Keep counters on every run. No headless evidence
   here justifies replacing the GPU path before the first three tests.
   Repeat with real rendering before drawing a client conclusion.

Use byte-exact FULL streams, settled lighting, persistence and cancellation
tests before comparing each candidate with an unchanged control. Isolate
each change. Recheck timings, CPU, disk I/O and p95 RSS with the matched
driver. A smaller representation can increase working memory or CPU.

## Generation cost by request

The [previous paired diagnostic](phase5-resume.md#p58-palette-guards)
at `9a4affe` used Amplified contiguous 8/5, 16 warmups and 200 measured
requests per peer. Group by UNBOUND noise calls and subtract **the same
coordinates** on vanilla. Excess times are summed across each row.

| Private / public calls | Requests | Slowest ten | UNBOUND median ms | Excess time ms | Excess CPU s |
|---|---:|---:|---:|---:|---:|
| 1 / 1 | 142 | 0 | 98.34 | 6636.28 | 16.71 |
| 2 / 1 | 18 | 0 | 134.63 | 1346.29 | 1.57 |
| 3 / 1 | 26 | 0 | 167.79 | 2994.43 | 3.68 |
| 7 / 3 | 14 | 10 | 317.20 | 2665.79 | 11.78 |

The largest group accounts for 48.6% of total excess time. The 14
heaviest requests account for 34.9% of excess CPU. All ten slowest
requests also had 7 / 3 calls in the four unmodified controls below
and in the instrumented UNBOUND run. These replay the same route.
The prior 3,200-pair archive `vanilla-parity-8f7uc293/` shows limits to
generalization. This group accounted for 8 of 10 and 6 of 10 slowest
Amplified contiguous requests at the two distances. End and cold
requests have different distributions.

Run the read-only breakdown on a validated write report. Use
`write/result.json` for single-side UNBOUND diagnostics. The baseline
columns stay empty for those. Each subgroup's RSS is the whole process
at those samples. RSS percentiles cannot be added across subgroups.

```sh
python3 scripts/memory_reserve.py --peak-mib 256 -- python3 scripts/perf_costs.py \
  build/gates/phase5/vanilla-parity-113btreq/gen-vanilla-parity-write.json --output costs.csv
```

## Profile evidence

Local evidence paths below start at `build/gates/phase5/`. Sequential
fresh JVMs used the same source manifest, Amplified contiguous 8/5,
16 warmups and 200 measured FULL requests each, then a separate reload
JVM per world. JFR profile and native memory tracking were enabled in
`cost-vanilla-9kx2p_b3/` and `cost-unbound-5s2x312d/`. The measured
window ends before the forced collection and class histogram.
Instrumentation affects these timings, RSS and especially disk writes.
These runs cannot replace the alternating gate.

| Metric | Vanilla generation | UNBOUND generation | Vanilla reload | UNBOUND reload |
|---|---:|---:|---:|---:|
| FULL p95 ms | 107.00 | 313.59 | 1.76 | 219.97 |
| Post-collection live MiB | 281.27 | 423.93 | 256.85 | 385.64 |
| Long arrays MiB | 17.01 | 111.26 | 15.40 | 90.61 |
| Chunk sections | 87,096 | 197,891 | 84,552 | 187,948 |
| JFR sampled allocation weight MiB | 3899.6 | 10796.7 | 1330.6 | 2954.8 |
| GC phase pauses ms | 268.0 | 912.8 | 85.7 | 216.0 |

Allocation weights estimate churn. For each stack, count a matching class
once. Stack categories overlap. Execution and native method sample counts
include waits and harness work and do not measure elapsed CPU seconds.
The ten slowest requests are ranked by FULL time, with stack samples
assigned by the wider grant-to-ack windows in `times.json`.

- Generation stacks containing OreFeature account for 5,834.2 MiB
  and 1,474 of 3,242 execution samples versus 43.3 MiB and 19 of
  1,519 for vanilla. Of the UNBOUND samples, 597 include both the
  ore height bridge and GenerationRawSource, with 1,602.5 MiB of
  allocation weight. ExtensionOreGeneration appears in 1,077 samples,
  VerticalTerrainGeneration in 676. These totals include downstream
  calls. Across 353 private noise calls there were 294 unique chunk
  addresses, 188 also seen among the 228 public addresses.
- Neither reload recorded generation stages. GenerationLightBatch
  appears in 890 of 1,070 UNBOUND execution samples and 244 of 258
  in the ten slowest windows. ChunkSkyLightProvider appears in 659
  samples and NbtPayload in 40. The 13 separate write barriers total
  6.01 ms. GenerationLightBatch has 1,287.6 MiB of allocation weight.
- The AMD graphics engine time delta was 2.29% of the 37.02 s
  generation observation window for this client ID. Resident VRAM
  and GTT reported 296 and 3,664 KiB. The earlier uninstrumented
  paired diagnostic measured 5.37 MiB physical I/O versus 10.84 MiB
  vanilla. Neither observation covers the full matrix.

## Retained memory by first reference

An independent diagnostic server overlay called a Zig and JVMTI array
counter after the last FULL request in each lifetime. The walk forces
collection and tags each byte or long array on first reference. The
reported class is an immediate referrer. The walk cannot identify
exclusive ownership or how much can safely be freed. Logs are in
`owner-vanilla-oyo8tbd3/` and `owner-unbound-gc2fops0/`, under
`write/console.log` and `reload/console.log`. Both profiles completed
with unchanged production sources. The lowest observed guard reading
was 7,376 MiB after slab.

| First reference and array type | Vanilla generation MiB | UNBOUND generation MiB | Vanilla reload MiB | UNBOUND reload MiB |
|---|---:|---:|---:|---:|
| PackedIntegerArray, 256 longs | 6.35 | 66.79 | 6.62 | 61.40 |
| PackedIntegerArray, other lengths observed | 3.15 | 5.46 | 3.55 | 4.00 |
| ChunkNibbleArray, 2048 bytes | 4.68 | 10.74 | 4.69 | 21.79 |
| Long2ObjectLinkedOpenHashMap, 33 longs | 0.73 | 8.10 | 0.73 | 8.10 |
| PendingUpdateQueue subclass, 33 longs | 0.49 | 5.43 | 0.49 | 5.43 |

The first row is 3,225 versus 33,933 arrays after generation and 3,361
versus 31,191 after reload. That puts the respective gaps at 60.45 and
54.78 MiB. The 2,642 feature change arrays on generation accounted for
13.18 MiB in UNBOUND. The experiments below show why that smaller
opportunity is a lower priority.

## Rejected feature change formats

Each row is a fresh uninstrumented UNBOUND process, 16 warmups followed
by 200 measured contiguous Amplified 8/5 requests. IDs below have the
prefix `ram-solo-`. Both candidates used a compact encoding for local
writes with a wide fallback. The first used a primitive ordered buffer.
The second kept the original map and changed how its output was frozen.

| ID | Format | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---|---:|---:|---:|---:|---:|---:|
| ry84z6rf | Control | 108.63 | 313.04 | 135.49 | 64.37 | 925.02 | 5.23 |
| bf7wv__l | Primitive | 107.78 | 271.21 | 135.28 | 66.33 | 1069.05 | 5.08 |
| a3p4ghgc | Control | 107.64 | 293.13 | 133.68 | 63.51 | 1034.75 | 5.18 |
| 3p5hnmzn | Primitive | 109.30 | 281.04 | 135.83 | 65.76 | 1214.51 | 5.10 |
| ueemqvy2 | Map | 112.48 | 272.44 | 140.02 | 69.66 | 1221.29 | 5.08 |
| mptj48ym | Control | 108.56 | 294.05 | 137.53 | 67.84 | 1257.77 | 5.19 |
| ce42bzi4 | Control | 114.68 | 317.85 | 140.56 | 72.87 | 1025.89 | 5.20 |
| 0yrphg87 | Map | 110.13 | 278.11 | 135.46 | 66.40 | 1365.38 | 5.12 |

Both passed 53 focused tests. The primitive version matched the control
on all 216 decoded FULL streams in each lifetime in `intent-voxel-6ficv1oy/`.
Comparing generation against restart within the run still showed 195
first-arrival light differences. Block and biome bytes agreed.
The primitive run `retained-memory-3gay6hs6/` had 429,709,168 live bytes,
down 12.95 MiB from `retained-memory-nivjpt2r/`. Neither series established
a repeatable process RSS improvement. Both changes were reverted.
The 34 focused tests passed again and the rebuilt JAR matched SHA-256
`c5f6ef058faec4e77d9fc74cdc6910792ca17e60cc7f70ce7dd641dabccb8894`.
Local patches, red and green test reports and restore evidence are in
`restart/time-focus/resources/zig/`.

## Whole-word dictionary trial

Use the [standalone Java and Zig replay](../scripts/ram/README.md#whole-word-dictionary-experiment).
The existing captures from `layer-probe-1yrp0o01/` and `pinned-layers-fq3blap6/`
contain native four-bit block indices at FULL. The two reload files
are byte-identical. They count as repeat runs. These are separate
captures from the JVMTI walk, so the sizes cannot be subtracted from
the live heap gap.

| Index storage candidate | Generation MiB saved | Reload MiB saved |
|---|---:|---:|
| Narrow 1, 2 or 4 bits | 9.90 | 9.93 |
| Zero words omitted, 256-bit mask | 20.12 | 19.60 |
| Most common word omitted, mask and literal | 24.50 | 24.50 |
| Dictionary of distinct words, byte index per word | 31.48 | 31.49 |
| Smallest of all four per section | 31.97 | 31.98 |

These are payload estimates with raw fallback, excluding headers,
allocator overhead, ownership and scratch. Only the width and dictionary
encodings have been replayed. The dictionary leaves less than 0.5 MiB
additional opportunity for the mixed design in these captures.

The original width fixture passed six configurations in
`build/ram/compare-BcuWFc1Q/`. The 271-section dictionary fixture
including collision chains and the raw threshold passed all six in
`build/ram/compare-ZBJVTnk1/`. All 24 real capture runs in
`build/ram/compare-3rCBNJRu/` passed independent distinct-count,
word-by-word and checksum checks. Only one section per file fell
back to raw. The 23,678-section write payload shrank to 15,480,360
bytes and the 23,693-section reload payload to 15,502,712 bytes.

Medians across four files at batch size 16, after 16 warmups per JVM,
with staging, JNI where applicable and checksum included in pass times.

| Encoder | Median pass ms | p95 pass ms | CPU for 64 passes ms | Process p95 RSS KiB |
|---|---:|---:|---:|---:|
| Java 17 | 37.372 | 38.567 | 2460 | 99938 |
| Zig 0.17.1 | 26.915 | 28.596 | 1805 | 99802 |

No observed JNI copies or physical I/O in the warmed trials. The
dictionary takes more encoding time than the [earlier width-only
trial](phase5-resume.md#p58-zig-batch-comparison). It still stages
full-width input. No production or storage format changed. Measure the
eligible immutable subset, actual allocation and lookup costs, and the
lifetime of raw copies before choosing where to integrate it.

## In-game section dictionary

The first production experiment uses the Java encoder. It keeps the
same word order as the Zig trial. Direct integration can consume the
existing JVM arrays and share immutable output between private copies
without crossing JNI or staging each section. The native trial remains
outside the JAR until an in-game comparison establishes a benefit.

Only exact four-bit, 4,096-element native block storage with the vanilla
array palette and block registry qualifies. Encode when completing
owned extension sections after decoration, consuming private CARVERS
builders, copying stage palettes or decoding a new block palette. Never
replace storage on an already published palette. A dictionary stores
32 index words plus one literal per distinct word. At 224 distinct words
keep native storage. Each encoder thread reuses fixed primitive scratch.
The first actual change or mutable array request detaches an independent
256-word array. Raw packet input uses this same writable buffer. Packet
size queries read the native array length, output expands temporary
words, and lighting, counts and save codecs read through the dictionary.
Cache admission still charges for full-width native packets.

The original two-word codec fixture failed with full-width storage.
It now holds 34 words, including after packet output. All 39 focused
tests passed in `restart/time-focus/resources/zig/words-green-junit/`.
Coverage includes collisions at the fallback threshold, packet replacement,
codec round trips, private copies, widening to global IDs, light masks,
counts, raw aliasing, bounds and simultaneous first array requests.

The same 216 FULL streams in `words-voxel-v8j8hi_e/` and
`metadata-voxel-ttj1pfih/` were identical between builds after decoding,
both on generation and on restart, with no reload generation calls.
Comparing first arrival against restart within a build still gives 195
differences. The previous lighting limitation remains open.

Separate Amplified contiguous 8/5 server runs used the same 3 GiB
maximum, all 77 worlds and forced collections at the same request
counts on generation. The local archives are `retained-memory-nivjpt2r/`
and `words-heap-cdiutz2c/`. The after-build reload is a fresh JVM.

| Live heap MiB | Startup | 16 | 116 | 216 | Long arrays at 216 MiB |
|---|---:|---:|---:|---:|---:|
| Previous generation | 242.34 | 293.42 | 363.24 | 422.75 | 111.18 |
| Dictionary generation | 242.40 | 287.32 | 344.49 | 392.36 | 81.45 |
| Dictionary reload | 239.83 | — | — | 342.16 | 49.14 |

Generation retained 411,419,920 bytes versus 443,285,696 before,
saving 30.39 MiB. The two lifetimes had 22,021 and 31,190 dictionary
storage instances respectively. The older reload JFR run used different
instrumentation. There is no matched reload saving claimed here.
The lowest sampled available memory after slab for the two dictionary
comparisons was 7,411 MiB. Revalidate actual process RAM, throughput,
client rendering and third-party access to native palette internals.

## Test dimension overhead

The standard dedicated-server launch has 77 ServerWorld instances in
UNBOUND and 7 in vanilla. The test resources contain 69 definitions beyond
the four shipping profiles. In a separate disposable copy, keep the four
profiles and the required test overworld. Omit only the other 68 dimension
definitions from that copy. Production resources, Java classes and GameTest
registration remain unchanged. The preset still supplies the logical
Nether and End. The actual delta was 66 worlds. The remaining 11 included
both trios of dimensions, limbo and the four measured launch profiles.

The following forced-GC comparison at `a183f95` uses the same seed,
3 GiB heap and 216 Amplified contiguous requests per lifetime in
`words-heap-cdiutz2c/` and `isolated-worlds-ag8792xz/`. Both reloads had
zero generation calls. The exclusion list is in the second archive's
`diagnostic-only.json`. The ordinary parity driver still uses all fixtures.

| Live heap MiB | Before generation | After generation | Before reload | After reload |
|---|---:|---:|---:|---:|
| Standard, 77 worlds | 242.40 | 392.36 | 239.83 | 342.16 |
| Diagnostic, 11 worlds | 219.76 | 369.85 | 217.07 | 319.43 |

The extra worlds explain about 22.5 MiB at the end of generation
and 22.7 MiB after reload. The server started with 10,164 lighting
queue sets in the standard run versus 1,452 in the reduced fixture.
Avoid targeting those counts as representative of a single-player save.
Do not subtract this difference from RSS or adjust any gate threshold.

## Standard paired Amplified replay at a183f95

`vanilla-parity-jzfyo8e8/` used the stock server-only driver, low-memory
G1 settings for both 3 GiB heaps, 16 warmups plus 200 measured requests
in each JVM, then fresh JVMs for restart. SHA and frozen sources match.
Both stages completed. All 432 grants in each lifetime matched the
single-group plan, ordered timestamps, process IDs and quiescent peer
checks. Reload ran zero generation stages. Generation recorded 228
GPU terrain columns and up to three private generation workers.
The driver correctly exited 2 for this incomplete matrix. The release
validator expects all groups and rejects the subset at the first grant.
No acceptance rules changed.

| Amplified contiguous 8/5 | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---:|---:|---:|---:|---:|---:|
| Vanilla | 55.71 | 118.27 | 63.95 | 31.73 | 735.51 | 10.84 |
| UNBOUND | 112.74 | 277.68 | 135.05 | 64.13 | 1113.59 | 5.14 |
| Vanilla reload | 1.02 | 2.81 | 2.04 | — | — | — |
| UNBOUND reload | 29.16 | 236.01 | 65.24 | — | — | — |

Generation median and physical I/O met their limits in this group.
Mean was 71.10 ms over vanilla and p95 was 159.41 ms over.
CPU exceeded vanilla by 32.40 seconds and p95 RSS by 378.08 MiB.
P5.8 remains open. The earlier paired run used a different build.
The controlled retained-heap improvement has yet to demonstrate a
process memory improvement. The four largest adjacent RSS increases
were 29.8, 40.0, 40.0 and 26.0 MiB at zero-based indices 106–109,
each with one private and one public noise call. The ten slowest
requests again all had seven private calls and three public calls.
Correlate heap expansion, collections and allocation by stack in
a separate diagnostic before attributing the RSS jumps to any one class.

For this single-group diagnostic, the D55 supervisor budgeted 5,632 MiB
based on the previous single-group observation (2,022 MiB change in
available memory after slab). Each JVM kept its original limits. The
host started at 9,003 MiB available after slab and reached a sampled
minimum of 6,760 MiB. Do not extrapolate the diagnostic peak to the
multi-group or visible-client workload.

The regular Gradle suite completed 917 tests in 190 XML reports with
zero skips, errors or failures. The separate slow and physical-GPU
test tags are outside this count. The boundary comparison covered
10,000 distinct boundaries, including 628 corners, with zero field or
reconstructed-surface disagreement. The 69 Python tests and checks
for documentation, status length, JAR contents and coordinate narrowing
passed. The guard recorded a 6,035 MiB minimum after slab during the
regular suite. See `restart/time-focus/resources/zig/words-full-junit/`,
`words-full.log` and `words-python.log`. The remapped candidate JAR's
SHA-256 was `6d39b20a7aa39dfc8e56ed4a092f997af7b0115603388991d7c195c6b474fd36`.
The regular suite exercises compiled classes, and the diagnostic
Minecraft runs use Loom classpaths. Packaged client testing remains open.

## Repeated private work and transient allocations

Revisit the 200 measured requests of `vanilla-parity-jzfyo8e8/`.
Count each private noise address seen earlier in this lifetime, including
warmups. The same address need not imply an interchangeable source.

| Private calls per request | Requests | Repeat calls | Total excess ms | Total excess CPU s |
|---:|---:|---:|---:|---:|
| 1 | 143 | 0 | 7149.83 | 14.41 |
| 2 | 15 | 15 | 1271.07 | 2.84 |
| 3 | 28 | 56 | 3163.18 | 3.57 |
| 7 | 14 | 0 | 2635.46 | 11.58 |

Of 355 private noise calls, 71 revisited an address after 35–40
requests. There were 112 repeats among 424 private biome calls.
A perfect hit on these repeated addresses alone would leave the ten
slowest requests untouched. Test this hypothesis without changing the
production cache or its byte limits. A disposable classpath overlay
in `entry-probe-462mtpfe/` doubled both entry ceilings for private raw
and biome data. Both diagnostics used the standard worlds, native memory
tracking and forced collection at 0, 16, 116 and 216 completed requests.

| Archive | Entries per cache | Noise repeats / calls | Biome repeats / calls | Final live MiB | Mean ms | p95 ms | CPU s |
|---|---:|---:|---:|---:|---:|---:|---:|
| words-heap-cdiutz2c | 64 | 70 / 354 | 113 / 425 | 392.36 | 135.20 | 284.01 | 61.27 |
| entry-probe-462mtpfe | 128 | 71 / 355 | 144 / 456 | 394.16 | 140.33 | 297.34 | 69.68 |

The larger cache retained 64 more snapshots and 64 more biome entries.
It did not reduce calls on this route. Reject this variant. A single
instrumented pair cannot establish the effect on CPU or process RSS.
No voxel comparison or production change was made for this variant.

In `motion-unbound-79z3dwva/write/`, assign JFR events to the interval
ending at each measured acknowledgement, including intervening overhead.
The largest RSS increase was 12.6 MiB at index 85, coinciding with the
only observed committed heap growth of 18 MiB. Index 84 had seven
private and three public calls and an estimated 286.6 MiB of allocations.
The RSS steps at 106–109 in the alternating replay did not recur.
The profile cannot establish the cause of those steps.

Stacks containing OreFeature accounted for 5,655.19 of 10,819.11 MiB
of sampled allocation weight. Split these stacks by caller and by
height query or vein placement. Count the height bridge first. These
figures estimate cumulative allocations across the run, including
downstream calls. They do not measure retained memory.

| Stack | Prior profile MiB | Current MiB | Prior execution samples | Current execution samples |
|---|---:|---:|---:|---:|
| Extension vein placement | 2727.64 | 2621.11 | 675 | 654 |
| Isolated feature height query | 1769.00 | 1647.34 | 615 | 591 |
| Extension height query | 557.26 | 558.20 | 92 | 100 |

The comparison profile was `cost-unbound-5s2x312d/write/`. In the
current extension vein samples, native callbacks and singleton list
iterators accounted for about 508 and 433 MiB. Growing the private
OreWrites buffers and hash table accounted for about 520 MiB. Test
bounded scratch reuse first on that mod-owned path. Check original
state, write order, cache isolation, exceptional returns and server
shutdown. Separately test whether an exact ore height witness can
avoid materializing private terrain. Keep reload lighting as its own
target. See `restart/time-focus/resources/zig/` for `ore-split.py`,
`heap-motion.py`, `replay-summary.py`, `entry-limit.py` and
`entry-analysis.py`.

## Packaged playtest at 930e3a2

The previous remapped JAR crashed in `package-tapbyo_s/` while creating
a world. Loom mapped the constructor wildcard to a single overload.
The palette guard still requires all three sites. Naming their exact
descriptors restored the default and named-to-intermediary mappings.
Run `python3 scripts/checks.py palette-refmap` on the remapped build
before a packaged replay. Pass a JAR path to check an archived copy.
The check catches the original failure. Actual launch remains necessary.

The fixed production JAR has SHA-256
`3c21aa75c0c99aed9e95cfbdfa28b47157d8e986d1f219dc7edd415c2bc9d0d8`.
The separate review mod recorded timing with the opt-in flag below.
In `package-i193j4ju/`, Minecraft 1.20.1, Fabric Loader 0.20.1,
Fabric API 0.92.12, Sodium 0.5.13 and Iris 1.7.6 ran without a
shader pack. The fresh integrated server used the normal preset at
8/8 with the 3 GiB low-memory G1 settings. The D55 supervisor admitted
one 5,376 MiB job, allowing 2,304 MiB beyond the Java heap. Its lowest
sample after slab was 6,465 MiB. Single-player ran with a local test
identity. Authentication and narrator library warnings remain in the
console. This does not test online services or narration.

| Step | Wall time ms | Server work p95 ms | Longest tick interval ms |
|---|---:|---:|---:|
| World creation to airborne player | 35058 | 72.35 | 687.70 |
| Before teleport | 10045 | 60.76 | 140.02 |
| Logical teleport to Y 60000 | 6517 | 63.83 | 208.89 |
| After arrival | 10030 | 50.35 | 63.16 |
| Vanilla relative teleport | 50 | 8.67 | 50.06 |
| Flight | 20055 | 42.39 | 70.29 |

Wall times use client stage transitions. The tick columns cover only
observed integrated server ticks. The relative teleport spanned one
sample. Flight covered 212.27 blocks and 400 ticks in 20.000 seconds
of server intervals. The held map passed default altitude, adjustment
to 270, reopen, tracking, held input and reset. The gameplay report
and independent timing observer agreed on the tick numbers and native
work durations for all 1,458 replay ticks.

The half-second process series in `play.jsonl` contains 221 samples.
Across startup, play, map checks and shutdown, sampled p95 RSS was
2,159.97 MiB and peak RSS was 2,259.83 MiB. Process CPU advanced
555.82 seconds over 111.36 wall seconds. Physical reads and writes
advanced 5.46 and 67.58 MiB. These include launch and logging.
For the 18.17 seconds of flight strictly inside the second-resolution
log boundaries, p95 RSS was 2,171.57 MiB and the median sampled client
frame rate was 58 FPS. Across 5.58 seconds inside the long teleport,
the median was 25 FPS. These are samples of the game's FPS counter.
They cannot establish frame-time percentiles, steady-state memory
growth or parity. No paired vanilla client ran in this experiment.

### Measuring a human playtest

The review-only JVM flag `-Dunbound.perf.playtest=true` enables
timing and sets the initial view and simulation distances to 8.
Use a separate fresh game directory and capture the console in
`console.log`. The D34 benchmark path bypasses this observer. It also
stays out of the production JAR. The client logs its FPS counter and
distances approximately once per second and when pause state changes.
The integrated server publishes batches of up to 20 completed intervals
and flushes on shutdown. Each sample records pause state, elapsed time
between tick starts and native work in nanoseconds. A long interval
without an observed pause still counts. An interrupted run can lose
its final partial batch.

```sh
python3 scripts/memory_reserve.py --peak-mib 128 -- python3 scripts/playtest.py "$RUN"
python3 scripts/memory_reserve.py --peak-mib 128 -- python3 scripts/playtest.py "$REPLAY" --replay
```

The first command starts after the confirmed review pause, excluding
an earlier transient pause during loading. Use `--session 2` for the
second integrated server after reopening. The replay mode checks
the independent native work readings against `travel-ticks.csv`.
Keep `travel_replay.validate` for command, flight and map outcomes.
Neither diagnostic records acceptance.

The regular Java rerun on the repaired production code passed 917 tests
in 190 XML files with no skips, errors or failures. This excludes the
separate slow and physical-GPU tags. The production JAR checksum matched
the successful packaged flight replay. The D55 minimum passing sample
was 5,826 MiB after slab. The 74 Python tests and checks for documentation,
status length, coordinate narrowing, both palette mappings and JAR contents
passed. See `restart/playtest/regular-junit/`, `regular.log`,
`combined-python.log`, `ticks.log` and `retry.log`. The full Phase 5
gate, strict performance matrix and D43 human review remain outstanding.

### Interactive performance review on December 22

`package-9kdf6y1f/` used the identical production JAR, a fresh 8/8
survival world and the review-only change to prepare on a later server
tick once all nine nearby FULL chunks are present. The launcher recorded
`9473189` as the base plus the review change in its source manifest.
The first attempt in `package-jy36u7_1/` never reached readiness.
See WALL_OF_SHAME.md and `restart/playtest/human-stalled.txt`.

The new client confirmed the destination, rendered platform, native
portal ignition and pause at 19:34:38 CST, 85.7 seconds after launch.
The logical position was `1000000000037.5 75 -1000000000018.5`.
Before readiness a 25,764.62 ms tick interval included the initial
synchronous save. The snapshot in `restart/playtest/human2-startup.txt`
showed save waiting on chunk futures while terrain workers were active.
Keep this visible as a setup cost. A single snapshot cannot attribute
the whole delay. The first post-handoff active period is epoch 4.
See the fresh run's `READY.txt`, `console.log` and `play.jsonl`.
This was a timing and resource playtest. D43 remains pending.

### Active play at 8/8

The client saved and exited normally after 349.25 seconds. Production
JAR SHA-256 was `3c21aa75c0c99aed9e95cfbdfa28b47157d8e986d1f219dc7edd415c2bc9d0d8`.
Run `python3 scripts/playtest.py --periods build/gates/phase5/package-9kdf6y1f`
under the memory guard. See `restart/playtest/periods-final.json`,
`active-final.log`, `resource-final.log` and `human3.log`.

After excluding setup and pause transitions, 2,823 ticks in 141.77 seconds
gave 19.91 TPS, p95 work 63.05 ms and p95 interval 67.88 ms. Tick 698
accounted for 831.36 ms of the longest 834.56 ms interval. The largest
individual GC pause in that play period was 33.2 ms. Attribution remains open.
Peak process RSS was 2,910.96 MiB across the run. Compare the two longest
periods with CPU deltas restricted to samples within each period.

| Epoch | Active seconds | Median sampled FPS | p95 work ms | p95 RSS MiB | Mean cores |
|---|---:|---:|---:|---:|---:|
| 14 | 51.70 | 48.5 | 47.70 | 2205.92 | 2.12 |
| 20 | 42.59 | 49 | 64.36 | 2901.14 | 5.94 |

Both sustained 20 TPS. Sampled FPS misses the D57 target and cannot
measure frame pacing. No matched vanilla comparison was made in this run.
The new unmodified server reference `words-solo-3gaj2mbr/` completed write
and reload. Keep it separate from the interactive measurements.

### D54 dense terrain grids

The [FastNoise2 design](https://github.com/Auburn/FastNoise2) combines
noise operations before writing intermediate arrays. For UNBOUND the
experiment in `scripts/terrain/` keeps five fields together, reuses the
upper X-interpolated plane as the lower plane at each Y crossing and
retains the exact X, Y, Z order. Java splits each signed logical axis,
selects the tile seed and supplies only bounded local offsets. This
preserves the existing coordinate model. It adds no new magnitude claims.

After compiling main classes, run
`python3 scripts/memory_reserve.py --peak-mib 1536 -- scripts/terrain/compare.sh`.
The diagnostic uses Java 17, Zig 0.17.1, a reusable direct buffer and
a synchronous JNI call. Reject invalid capacity, invalid batch counts
and any request outside the single-contributor tile interior. Each trial
computes all 432 points in a continuous 48-row grid for 256 contexts.
Time input preparation, the native call and reconstruction of Java
samples. Rotate order for 12 warmups and 24 timed rounds per mode.
Compare raw bits of all 331,776 doubles per mode against Context.sample.

First run in `build/terrain/compare-M5PO51gT/` passed equality at 1,
16 and 256 grids per call. Medians were 12.691 ms for the existing Java
implementation and 3.467, 3.423 and 3.462 ms for the three Zig modes.
These timings combine the algorithm change with the language change.
The test omits seams, skipped native rows and sparse access. Dense
grids already run on the GPU in the Amplified replay. Just 70 of 3,147
execution samples in `motion-unbound-79z3dwva/write/samples` included
the Java Context.sample method. No end-to-end gain follows from this
microbenchmark. Keep this prototype outside the shipping JAR.

### D54 private ore vein trial

[Entity Culling](https://github.com/tr7zw/EntityCulling) focuses on
visibility. Sodium already had entity, fog and block face culling
enabled in the 8/8 client. Collect frame evidence before adding another
visibility layer. [FerriteCore](https://github.com/malte0811/FerriteCore/blob/26.1/summary.md)
shares equivalent immutable data. [Lithium](https://github.com/CaffeineMC/lithium)
targets repeated game work while preserving behavior. The local Prism
1.20.1 Entity Culling and FerriteCore jars stayed disabled. The first
attempt to share reusable storage for ore work is recorded in
WALL_OF_SHAME.md under private ore buffer reuse. It was removed.

The second experiment changes the private extension region only in an
opt-in test runtime. It uses one native call for an entire vein and
batched primitive results. A partial height intersection, rejected
target or exposure test can affect which random numbers get consumed.
Leave target eligibility, exposure and random draws in the original
order. One large simultaneous batch across multiple placements would
need proof that those draws remain identical. See
[scripts/terrain](../scripts/terrain/README.md) for the reproduction.

The recording-world oracle exercised 65 sizes with 128 cases each
against Minecraft's OreFeature.generateVeinPart. It checked ordered
candidates and the next random draw. The library SHA-256 was
`c8f3d4a87961617dd713e8c1ccdaf15ced2ec6ccbf238777aa956e282496957a`.
The solo Amplified 8/5 diagnostic used 16 warmups and 200 measured
requests at the same coordinates. All seven workers used Zig on write.

| Archive | Generation median / p95 / mean ms | CPU s | p95 RSS MiB | I/O MiB | Reload median / p95 / mean ms |
|---|---|---:|---:|---:|---|
| words-solo-3gaj2mbr | 113.79 / 288.73 / 136.67 | 67.65 | 999.63 | 5.30 | 29.11 / 215.20 / 65.41 |
| words-solo-bs8c8_gy | 115.05 / 301.04 / 140.80 | 68.85 | 956.71 | 5.21 | 27.47 / 214.24 / 61.50 |

The 42.92 MiB p95 RSS reduction coincided with higher generation
latencies and CPU time. One run per build cannot separate normal
variation from an effect. This does not qualify the experiment for
production. Both are UNBOUND runs. Neither substitutes for D34.

In `veins-voxel-1zzf28su/`, all 216 fresh and 216 reload FULL streams
matched their respective references in `words-voxel-v8j8hi_e/`. The same
195 fresh versus reload differences remained. This neither repairs nor
excuses the first-arrival lighting issue. Native geometry remains a
test-only experiment. The production visibility change permits the
test harness to recognize the exact private region in the same package.

The review observer uses the existing post-swap callback with bounded
batches of 120 intervals. Record each active session and pause epoch
separately. Flush on a replay stage transition and assign a crossing
interval to the stage in which it ends. Measure 1% lows as the reciprocal
of mean duration in the slowest 1% of intervals. These are application
buffer swaps. Physical display scan-out is outside this measurement.

### D57 packaged frame comparison at 99e8015

Both automated runs used fresh Sodium/Iris 8/8 worlds, matching settings,
VSync, the same 3 GiB maximum heap and the same production JAR SHA-256
`51488fe50039b1d3299787465ea17cd79ec6878b9d68513d42966f841d320d90`.
Both completed both teleport commands, 212.27 blocks of flight and the
map slider, reopen, hold and tracking checks. The Zig probe was disabled.
The first JVM used LOW_MEMORY_ARGS. The second used an experimental G1
profile with GCTimeRatio 9, MinHeapFreeRatio 20, MaxHeapFreeRatio 30,
MaxGCPauseMillis 30, InitiatingHeapOccupancyPercent 35, region size
2 MiB and no periodic GC request. Do not change the gate driver or
installed JVM settings based on one pass. Repeat both ways.

| Stage | Baseline FPS | Trial FPS | Baseline p95 ms | Trial p95 ms | Baseline 1% low FPS | Trial 1% low FPS |
|---|---:|---:|---:|---:|---:|---:|
| Spawn | 29.20 | 29.57 | 69.47 | 58.14 | 7.00 | 4.14 |
| Before teleport | 48.83 | 51.72 | 33.84 | 32.45 | 12.18 | 13.10 |
| Teleport | 23.21 | 24.27 | 113.07 | 97.24 | 3.27 | 3.09 |
| After teleport | 54.49 | 54.30 | 29.97 | 32.14 | 13.57 | 15.04 |
| Flight | 58.25 | 58.70 | 22.19 | 19.16 | 26.76 | 26.78 |

Flight held 20 TPS both times. Its p95 tick work fell from 46.09 to
31.66 ms, but the worst frame increased from 43.85 to 50.31 ms.
Teleport through visible arrival took 7.422 and 6.508 seconds. Whole
process observed peak RSS rose from 2,182.55 to 2,490.09 MiB. Logged
GC pauses totaled 4.490 and 2.556 seconds. The longest individual GC
pause increased from 32.69 to 43.34 ms. Both runs missed stable 60 FPS.
The second run also had more disk reads and a 630 ms spawn frame.

Reproduce the report for `package-4qo_8gjx` and `package-u0nior32`
using `python3 scripts/playtest.py --replay --memory <directory>` under
the memory guard. See `restart/time-focus/resources/flight60/` for
`g1-report.log`, both replay logs and process samples in each package.
VmHWM covers the life of the process up to the last successful reading.
Neither that observation nor client-level p95 substitutes for a paired
vanilla resource comparison.

In a separate headless Amplified 8/5 run, `words-solo-e6yeoxz0` used
the experimental G1 profile with the standard generator. Relative to
`words-solo-3gaj2mbr`, median fell 113.79 to 109.50 ms, p95 fell
288.73 to 279.66 ms and mean rose 136.67 to 136.74 ms. CPU time
was 67.55 versus 67.65 seconds. Sampled process p95 RSS increased
999.63 to 1,082.59 MiB and disk traffic increased 5.30 to 5.81 MiB.
Reload median/p95/mean was 28.94/198.76/61.19 ms. This single group
missed the D57 target. Keep the original memory policy as the default.

Validation in `restart/time-focus/resources/flight60/` includes
`native-junit/` (11 focused Java tests including the native oracle),
`memory-tests.log` (81 Python tests), `balanced-results.log` and
the three `*-final.json` reports. The process memory option reads
all available samples, including setup and inactive periods. The
regular 917-test result above predates this instrumentation. P5.8,
the full phase rerun and the separate D43 acceptance remain open.

### Private sky ore heights

In the Amplified 8/5 diagnostic `ore-trace-9pka0gzp`, 662 upper source
band builds requested 10,929,282 heights. The central and eight adjacent
columns of chunks recorded 634,965 source height evaluations. Queries
can extend farther, so the difference only bounds the number of hits
from above. The 2,212 lower builds made 1,204,613 height requests and
26,186,722 base block reads. The trace includes warmup.

Test a lazy 48 by 48 array for the private sky ocean floor. Preserve
the general map for wider reads and other height types. The trial left
the native feature loop, random draws and wrapper chain intact. All 25
focused tests passed. In `floor-voxel-bl7r1nnm` all 216 FULL streams in
each lifetime matched the corresponding `words-voxel-v8j8hi_e` reference.
The same 195 fresh versus reload differences remain.

Separate solo Amplified 8/5 measurements used the same 16 warmups and
200 measured coordinates. No reload request ran a generation stage.

| Archive | Generation median / p95 / mean ms | CPU s | p95 RSS MiB | I/O MiB | Reload median / p95 / mean ms |
|---|---|---:|---:|---:|---|
| words-solo-3gaj2mbr | 113.79 / 288.73 / 136.67 | 67.65 | 999.63 | 5.30 | 29.11 / 215.20 / 65.41 |
| words-solo-q4221w4x | 114.84 / 305.32 / 141.12 | 74.16 | 1003.33 | 5.06 | 27.22 / 210.70 / 60.36 |

Remove the trial. Generation missed all three D57 targets. A single
UNBOUND run per build cannot establish causation or vanilla parity.
Keep the trial sources, trace and comparisons in
`restart/time-focus/resources/ore-geometry/`. Prioritize the cost of
lower-band block reads and repeated geometry evaluation over the count
of cheap height lookups. Measure CPU and allocation weight separately.

### Terrain tile blending at 70c04e1

The prior Amplified recording `motion-unbound-79z3dwva` attributed
812.66 MiB of sampled allocation to stacks through VerticalTerrain.Context.
Axis records, arrays of axes, seed offsets and the seed lookup closure
accounted for about 718 MiB. Test a compact description of each tile
overlap, indexed nearby seeds with an exact fallback, and a direct
two-tile Y blend. Skip lattice faces only when their weight is zero.

The new TerrainBlendTest captures the prior density, material and device
seed bits for both coordinate identity formats. It covers 4,374 signed
samples and 810 device seed slots, plus a separate check for nonlocal
offsets out to both integer limits. The original fingerprint came from
the unmodified class in `ore-geometry/lattice/baseline.xml`. It checks
compatibility with this generator version, not mathematical alignment
of unrelated symbolic representations.

The candidate passed the physical AMD GPU component comparison. The
separate Zig interior diagnostic matched 331,776 doubles at each batch
size (1, 16 and 256). On a 32 by 32 area of columns starting near
256,000, each warmed sweep of 516,096 full density and material samples
allocated 40 instead of 320 bytes per sample. Material-only queries
allocated zero instead of 280 bytes. Across the tile corner near zero,
full sample allocation fell from 624 to 136 bytes but one candidate
sweep took 1,046 ns per call against 926 and 934 ns for the controls.
All four areas, including unaligned offsets, matched the control checksums.

In `blend-voxel-1st38cd0`, all 216 fresh and 216 reload FULL streams
matched their corresponding `words-voxel-v8j8hi_e` references. The 195
first-arrival lighting differences remain. The separate server timings
below use Amplified contiguous 8/5, a 3 GiB heap and 16 warmups followed
by 200 measured coordinates. Rows are in execution order. Both controls
use archived 70c04e1 classes and resources in the same harness. Only
VerticalTerrain and its nested classes differed in the production bytecode.

| Archive | Build | Generation median / p95 / mean ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---|---|---:|---:|---:|
| words-solo-jj9u_v59 | Trial | 126.70 / 337.12 / 152.86 | 75.56 | 988.48 | 5.23 |
| blend-control-v_daxs9t | Original | 113.01 / 281.62 / 138.29 | 67.72 | 943.76 | 5.38 |
| blend-repeat-tnkh2dh1 | Original | 109.27 / 292.27 / 132.68 | 56.32 | 1216.93 | 5.34 |
| blend-repeat-rbs_ctwm | Trial | 128.43 / 324.25 / 155.81 | 75.97 | 1159.01 | 5.28 |

Only the first two runs included a second JVM for reload. Reload
median/p95/mean was 26.88/200.78/61.30 ms for the trial versus
30.54/210.40/63.40 ms for the original. Neither ran generation stages
on reload. In separate instrumented runs the trial
(`motion-unbound-jow_dxlj`) reduced estimated cumulative allocations
through VerticalTerrain.Context to 282.27 MiB. Total sampled allocation
went from 10,819.11 to 10,227.45 MiB. The RSS result varied by run.
Both timing comparisons missed generation and CPU targets. Removed the
runtime change and retained the regression tests. The restored JAR matches
the packaged flight build by SHA-256.

Local evidence under `restart/time-focus/resources/ore-geometry/lattice/`
includes `blend.patch`, `wide.log`, `zig.log`, `voxel.log`, `both.log`,
`repeat-both.log`, `explain.log` and `restored-960.log`. None of the
solo UNBOUND runs can establish the matched vanilla gate.

### Dungeon compilation during generation

The first 50 requests in the reversed tile comparison used 19.20 s
of CPU on the original versus 35.65 s on the trial. The 150 following
requests used 37.12 and 40.32 s respectively. In separate instrumented
runs, the largest recorded compilation overlapping the first 50 requests
was DungeonFeature.generate. The JFR profiles cannot assign compiler
CPU time to the uninstrumented runs. Event durations measure elapsed
time, including work concurrent with other threads.

Replay the same Amplified 8/5 coordinates with JFR and native memory
tracking on the restored build. Both runs loaded a disposable resource
copy. Omit only DungeonTerrainReadMixin from the first copy. That hook
lets the first native validation read reuse a completed snapshot if
the owner has yet to open the chunk. Check for actual wrapper frames.
There were zero among 1,656 recorded dungeon stacks without the hook
and 2,015 among 2,092 with the hook. Both runs used the same 3 GiB
heap, seed zero, 16 warmups, 200 measured coordinates and 4,064 height.

| Archive | Hook | Dungeon compilation overlapping first 50 (ms) | Median / p95 / mean ms | CPU s | p95 RSS MiB |
|---|---|---:|---|---:|---:|
| dungeon-without-rfr_0ocu | Removed | 1910.7 | 119.92 / 287.53 / 141.82 | 62.70 | 1264.93 |
| dungeon-stock-zy1ss4gp | Present | 3661.7 | 119.17 / 310.68 / 146.43 | 68.16 | 1076.00 |

The longest recorded on-stack replacement compilation with the hook
took 7,603 ms and started 4,192 ms before measurement. These times
are sensitive to JVM compilation decisions. Removing the hook did
not eliminate compilation, and p95 RSS rose 188.93 MiB. Keep the hook.
This single instrumented pair did not test output equivalence or reload.
The diagnostic budget was 4,352 MiB, including 1,280 MiB outside the
maximum heap. The previous standalone recording measured 1,274 MiB
total resident before the final histogram. Both probes kept the separate
3 GiB stop and at least 6,076 MiB remained available after slab.
See `restart/time-focus/resources/ore-geometry/compiler/` for the
overlay, event extraction, timings and compiler receipts.

### Aquifer barrier noise allocation

Two Amplified server profiles recorded 698 and 739 execution samples in
private noise population reached from feature isolation. The aquifer
path created a MutableDouble for each block that reached the fluid-pair
comparisons. The three comparisons can share a barrier noise sample,
but only for that block. In the guarded interpolation path, reuse one
holder per neighborhood and reset it to NaN before the first comparison.
The existing busy guard sends nested calls through native apply.
Unguarded calls still allocate privately. The holder fits within the
existing 3,328-byte allowance. No changes to center ordering, fluid
level lookup, noise sampling, random draws or fluid tick decisions.

The new test initially failed on reuse. It covers a callback that writes
a value and throws, the next sample, three density comparisons, and a
second owner. All 115 focused tests passed. The signed Normal and
Amplified native controls compare all block states, fluid tick counts,
postprocessing lists and random center arrays. The callback oracle
also covers signed zero, NaNs, ties and native callback order.

In `barrier-voxel-lkha02xm`, all 216 fresh and 216 restart FULL exports
matched their respective `words-voxel-v8j8hi_e` reference streams. No
generation stages ran during reload. The existing 195 first-arrival
lighting differences between lifetimes remain open.

The server comparisons used the same 16 warmups and 200 measured
Amplified contiguous 8/5 requests with 3 GiB heaps. Rows are in
execution order. Only AquiferNeighborhood.class differed in the main
classes between the archived control and candidate.

| Archive | Build | Median / p95 / mean ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---|---|---:|---:|---:|
| barrier-solo-hj5tkctb | Reuse | 111.03 / 284.63 / 134.86 | 66.67 | 1021.91 | 5.21 |
| barrier-solo-m2td64fw | Original | 112.70 / 290.59 / 138.17 | 66.88 | 1089.36 | 5.18 |
| barrier-solo-efxpn1u5 | Original | 109.93 / 286.55 / 135.20 | 65.59 | 1179.82 | 5.30 |
| barrier-solo-5io7sp9k | Reuse | 109.76 / 292.31 / 138.82 | 66.32 | 1082.27 | 5.21 |

Sampled p95 process RSS fell by 67.45 and 97.55 MiB. The controls
themselves differed by 90.46 MiB. These repetitions cannot establish
the magnitude of a resident saving. Tail timing, CPU and I/O moved
in opposite directions in the two comparisons. The D57 generation
target is still open. All four runs used UNBOUND.

Separate JFR profiles recorded 143 and 157 allocation samples at the
old holder site, with estimated weights of 192.69 and 196.02 MiB in
`motion-unbound-79z3dwva` and `motion-unbound-jow_dxlj`. The latter
also had the since-removed tile blend trial. In `motion-unbound-vlnzayzv`
the guarded site had zero samples. The unchanged native path still had
22 samples (28.96 MiB). Against the first recording, observed GC pause
time rose from 479.77 to 498.66 ms. Keep the localized allocation
reduction and recheck the entire performance matrix.

Local receipts in `restart/time-focus/resources/private-cost/` include
`red.xml`, `validation-classes.log`, `validation.log`, `voxel.log`,
`order`, `times-new-2.log`, `holder.log` and `profile.log`.

The regular Java suite passed 925 tests across 193 suites with the GPU
required, zero skips and no failures or errors. See `regular-junit/`
and `regular.log`. The slow suite and complete matrix remain open.
The isolated P5.6 gate passed in `run-wpx7q_7a/`. The filtered reports
under `gametest-pwz071l3/` contain 2 cases on write and 24 on
verification. Both include the boot harness. The registration count
of 119 includes filtered tests. Nether and End each completed 1,000
fresh FULL pairs and matched the occupied 32×32 checks in both
directions. The guard's minimum after subtracting reclaimable slab
was 5,490 MiB during P5.6.

There were 11 server lag warnings across both lifetimes. The largest
was 21,585 ms (431 ticks) during synthetic Nether pair generation.
Gameplay TPS needs a separate replay. The candidate JAR in
`private-cost/tested/` has SHA-256
`7ac2e26ea3f0da1048ec5f0e65264535d623dd66a9f460334239bd4915b049cd`.
The client staged for the performance check still uses the earlier
flight-tested 99e8015 build. No interactive result applies to this change yet.

### Light notification callbacks

The 1.20.1 LightStorage.set method writes the nibble, then passes
notifySections::add to the native iterator. The existing redirect can
use one equivalent consumer per storage. This lets the JVM eliminate
the temporary captured reference. The consumer reads the same final
set and never escapes its owner. The native write, copy on first edit,
last covered cuboid and invalidation at the actual set clear are unchanged.

A standalone warmed test reported zero allocation even on 13af015.
Flight Recorder on a real Amplified server still found the callback
in all four quarters of reload. The next table uses the measured
windows only. Allocation weights estimate temporary churn in MiB,
not retained bytes. Pause times are summed in ms.

| Profile | Write callback samples / MiB | Reload callback samples / MiB | Total allocated MiB write / reload | GC pause ms write / reload |
|---|---:|---:|---:|---:|
| light-control-jfr-bn5tnt3e | 62 / 106.23 | 1,029 / 570.82 | 10,250.93 / 2,927.32 | 401.67 / 424.06 |
| light-new-jfr-j_hfag9h | 0 / 0 | 0 / 0 | 10,475.25 / 2,331.17 | 282.71 / 357.61 |

Both builds used 2,304 MiB heaps for these standalone diagnostics
under D55. Each process took 16 warmups and 200 measurements at the
same Amplified 8/5 contiguous coordinates. Reload ran after server
restart and reported no generation calls in the measured rows.
The uninstrumented control took its main classes and resources from
`barrier-voxel-lkha02xm/fresh/` at 13af015. Only the light notification
mixin differed from the retained candidate in the main output.
The other runs used the compiled checkout. Both tables below include
the rejected intermediate trial. CPU, RSS and I/O refer to generation.

| Standalone archive | Build | Generation median / p95 / mean ms | Reload median / p95 / mean ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---|---:|---:|---:|---:|---:|
| light-new-solo-hs_cp82i | Callback and union | 114.17 / 309.08 / 137.61 | 27.23 / 200.64 / 58.81 | 64.76 | 893.46 | 5.16 |
| light-control-solo-ba5l7od9 | 13af015 | 109.37 / 293.57 / 134.69 | 29.15 / 223.98 / 63.03 | 65.47 | 1292.76 | 5.25 |
| light-new-solo-l4ww3avd | Callback only | 108.40 / 280.48 / 133.78 | 29.29 / 214.51 / 64.29 | 59.89 | 1102.90 | 5.15 |

| Instrumented archive | Build | Generation median / p95 / mean ms | Reload median / p95 / mean ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---|---:|---:|---:|---:|---:|
| light-control-jfr-bn5tnt3e | 13af015 | 116.24 / 283.58 / 139.14 | 30.02 / 233.63 / 67.55 | 65.65 | 1159.82 | 10.64 |
| light-new-jfr-cpslpk4b | Callback and union | 125.81 / 338.69 / 151.65 | 32.05 / 236.56 / 67.86 | 73.10 | 944.67 | 14.52 |
| light-new-jfr-j_hfag9h | Callback only | 108.76 / 298.58 / 136.45 | 31.11 / 218.18 / 64.41 | 60.68 | 1207.36 | 9.40 |

The union trial tracked 27 neighbors around the most recently written
section. It avoided 1,296 repeat insertions in a synthetic sweep but
lost all three generation timings in both comparisons. Reverted that
part. Callback reuse alone eliminated the sampled site and reduced
sampled reload allocation weight by 20.4%. Total generation allocation
weight rose, reload median rose slightly and RSS changed direction
under instrumentation. No conclusion about vanilla parity, stable
FPS or the 8/8 generation target follows. D34, D53 and D57 remain open.

The 66 focused tests include reentrant BLOCK publication that writes
SKY in a different store. In `light-voxel-cdn8mgfr/` all 216 fresh
and 216 restart exports matched their respective 13af015 references.
The 195 fresh versus restart first-arrival differences persist.
`light-native-xt3alaxt/` passed the selected write case and ten
verification cases plus the boot harness in each lifetime. These
included neighbor emission and sky repair, serialization, edited
window overlap and canonical fresh light after restart. The synthetic
verification logged a 36,483 ms lag warning. Do not infer gameplay TPS.
See `restart/time-focus/resources/light-reload/` for logs, class
comparisons and the remapped JAR under `tested/` with SHA-256
`2dc20cd7184c1c420f9fb0dd2b757e8a9c236582c9a6e2e3ac07f742ef812c9b`.
This candidate has no client measurement yet.

## Sparse position seed retention

On 2026-12-23 the full regular suite at `d24aa7c` exhausted a 320 MiB
worker during `BiomeJitterSeedsTest.allFractionalOffsetsKeepTheExactWinnerWithoutDerivingEverySeed`.
The executor reported heap failure in `ExactInteger.extendOffset`.
The 448 MiB run with a separate 160 MiB Gradle heap passed 988 tests in
209 suites including physical GPU coverage, no skips, D55 minimum 3,473 MiB.
The two archives are `foreign-gpu-junit/` and `foreign-balanced-junit/`
in `build/gates/phase5/restart/requirements/connections/`.

A generation context holds physical and canonical Y seed projections.
Each sparse axis previously retained up to 512 entire addresses. One
offset can keep hundreds of branches live even after seed derivation.
Each axis now retains only the immutable field passed to the existing
position stream, indexed by the exact bounded offset for one immutable
base and coordinate policy. A sparse base plus an offset can become
dense, so select the signed length or digest marker **after** addition.
Zero-origin and ordinary dense addresses still bypass this cache.
Each worker has its own message digest. Identical concurrent misses can
compute independently outside the LRU lock. The result never stands in
for identity, address equality, coordinate storage or clipboard data.

The isolated [retention diagnostic](../scripts/ram/README.md#sparse-position-seed-retention)
used JDK 17, three processors and a 768 MiB heap per sequential JVM.
The two contexts used X and Z sectors of opposite sign at magnitude
`2^(10^100)`, and Y sectors of zero and the same positive magnitude.
Cells used seed 38106. Heap growth below is measured in MiB after
collection with both caches still live. Time is elapsed seconds for
16,384 seeded corner outputs, including output writes.

| Identity | First JVM | Original heap growth | New heap growth | Original time | New time |
|---|---|---:|---:|---:|---:|
| Legacy | Original | 246.27 | 2.33 | 7.976 | 5.946 |
| Legacy | New | 246.47 | 2.32 | 7.999 | 6.021 |
| Compact numeric | Original | 201.40 | 1.32 | 9.711 | 7.246 |
| Compact numeric | New | 201.44 | 1.32 | 9.812 | 7.440 |

All four output pairs matched byte for byte. The repeats reused the
same positions. First order is archived under `connections/seed-retention/`.
The reverse order used `scripts/ram/compare-seeds.sh` and is archived
in `build/ram/seed-retention-iWcWhBEG/`. The heap differences are for
this workload only. Full clients, typical frames, CPU, disk I/O and
paired vanilla RSS and latency still require D34 and D52–D57.

The combined build compiled main, GameTest, review and test classes and
remapped the production JAR in `connections/seeds-build.log`. A separate
run used 160 MiB for Gradle and 320 MiB for the test worker. See
`connections/seed-regular-junit/` and `connections/seed-regular.log`.
All 990 regular tests in 209 suites passed without skips in 12m 22s.
Both coordinate policies passed signed sparse-to-dense field transitions,
and three workers shared the compact cache against direct seed derivation.
The fractional biome case matched 4,096 queries with 16,821 exact calls,
the same counts as the 448 MiB run. Five native checks used the AMD
Custom GPU 0405. The 10,000 boundaries included 628 corners with zero
field or surface disagreement. D55 minimum after slab was 3,625 MiB.
The two new cases are in `GenerationAtlasTest`. P5.2 passed separately.
These runs exclude slow tests, real Minecraft clients and GameTest servers.

The remapped JAR in `connections/seed-build/` has SHA-256
`84ceb54b7cd46cd0bf00e4793b203d43c4d671e8ae57be1360f8e4ab02234a92`.
JUnit exercised development classes. The packaged build and both
P5.6 server lifetimes remain unverified. After the suite, 4,496 MiB
was available after slab against 4,992 MiB required for the smallest
supported standalone game run. Preserve the full performance matrix
and fresh D43 review before Phase 6.

## Repeated decimal powers in compact terrain

At `5ac6866` the [travel replay](phase5-resume.md#travel-replay-after-the-login-repair)
showed repeated leading-bit calculations for neighboring logical
positions. At `77e7e13` a shared 32-slot table retains only the
immutable power enclosure. Hits require equality of the full exponent
and working precision. A collision replaces one entry. An exponent or
precision exceeding 1,024 bits follows the original algorithm without
retention. Every affine adjustment, rounding check and precision
refinement still runs. The table stores no player, world or chunk state.

`scripts/ram/compare-decimal.sh 5ac6866` wrote
`build/ram/decimal-terrain-ZKEV1vJh/`. Only DecimalPowerBinary differed.
Each JVM measured 4,096 positions after 256 warmups. The times include
writing the window bounds and all three raw sample values. The bytes
are cumulative allocations by the main thread, including freed memory.

| Coordinate | First JVM | Baseline ms | Trial ms | Baseline bytes | Trial bytes |
|---|---|---:|---:|---:|---:|
| Googolplex | Baseline | 10,640.519 | 618.108 | 39,512,794,592 | 493,213,824 |
| Googolplex | Trial | 10,270.032 | 605.359 | 39,511,321,224 | 491,833,456 |
| 1234 | Baseline | 127.742 | 123.230 | 57,460,304 | 57,455,064 |
| 1234 | Trial | 131.559 | 203.489 | 57,459,488 | 57,455,008 |

All four 131,072-byte files per coordinate matched. Ordinary time was
mixed. The 216 focused JUnit cases in
`connections/login-cb9982c/cache-green-xml/` include independent dense
integer prefixes, signed quotients, concurrent eviction, colliding hashes
and oversized requests. The reuse assertion failed on the prior code
with test access enabled in `decimal/red-xml/`. The packaged JAR
`2d91c3834f3ae2de34fe679546b570d79ad2b2ae0b07583c37995f75e040fd97`
read all 36 baseline records twice in `packaged-storage-roy2gotb/`.
All 91 original and 93 copied files kept their hashes. That replay
exercises storage only. P5.2 and M2, M4, M5, M6 and M8 passed separately.

In `run-izu8f_hy/`, the same heap and P5.1 selection reached the two
checkerboard writer markers 9 s and 8 s after login. The earlier
`run-p5fas_9j/` took 60 s and 61 s with sampling enabled. Batch order
also differed. Four writer threads later ran out of heap during shutdown,
invalidating the replay. A zero process exit and completed test assertions
failed to catch the loss of those workers. No performance gate or gameplay
pass follows from these times.

The gate printed a pass for that invalid run. The corrected runner now
reads both console paths through shutdown, applying the same runtime
failure markers as the travel replay. The two new tests reproduced four
missed errors. All 39 gate report and Phase 5 regression tests passed
after the repair. In `connections/login-cb9982c/console-replay.log`,
the new reader rejected line 579 of the failed writer. The remaining
22 logs had none of these markers, including both lifetimes of P5.1
at `5ac6866`, P5.3 through P5.7 and the nine P5.9 launches. This
retrospective check does not change the original archived reports.

## Warm cache flush and publication

In two of three compact verifier samples in `run-p5fas_9j/`, the thread
holding the sky roof index lock was copying the warm map in
`Pager.flush`. In the third it was forcing a retired record deletion.
The roof index flushes the section store before and after publishing
replacement heads. Each section flush has two pager barriers of its
own. Rebuilding the entire map at each barrier also compares logical
keys during collisions. Even without dirty entries this can dominate
the cost of a barrier. When dirty entries were present, reinserting
a cleaned value promoted it in access order. The old implementation
evicted a newer entry in `connections/login-cb9982c/flush/red-only-xml/`.

Only a dirty insertion requests a scan. Keep that flag until the scan
completes, clean in place, and remove pending deletes only after
successful persistence. Always call the cold store sync, even with
no dirty entries or after a failed sync. This preserves unpublished
write barriers. It leaves force-on-delete and the disk format intact.

The local `flush-small/FlushProbe.java` uses a fresh compact SYNC
store per JVM, 1,024 initial unpublished records at signed googolplex
coordinates, 20 warmup flushes and 16 additional writes with four
flushes each. Every run reopened and compared all 1,040 payloads.
The baseline was the pager at `77e7e13`. The following amounts measure
main-thread allocation over the 64 flushes and associated writes.

| First JVM | Baseline ms | Trial ms | Baseline bytes | Trial bytes |
|---|---:|---:|---:|---:|
| Baseline | 503.028 | 77.957 | 538,674,016 | 556,976 |
| Trial | 520.010 | 79.372 | 538,674,168 | 556,808 |

The larger baseline under `flush/base/` was interrupted after a
stack sample showed Map.copyOf probing logical key equality. The
trial alone completed 1,024 flushes in 1,045.158 ms, allocated
8,333,856 bytes and reopened all 4,352 records. No paired result for
that size or claim about Minecraft RSS follows.

The 349 cases in `connections/login-cb9982c/flush-green-xml/` passed
without skips, including the three new cache regressions, interrupted
publication, native I/O worker and lighting ownership. M2, M4, M5,
M6, M8, P5.2 and both remap checks passed. In
`packaged-storage-uf6e0ggu/` the remapped JAR
`4c0d225be7fcc85080bf047c2aee5f76a858b082e7876bc6e5bd2becde073d4b`
read 36 records on each restart with 91 original and 93 copied files
unchanged. The replay detected a deliberately missing region.

### Two-server replay with both changes

P5.1 passed at `6f5421c` in `run-_qzm897z/` with the stricter runner,
1,280 MiB heaps and a minimum of 4,146 MiB after slab. Both JVMs exited
cleanly. The filtered reports have eight writers, 17 verifier cases
and one boot per process. All eight dimensions restored the exact frame,
native login and edit. Login to writer markers took 8 and 7 seconds for
the checkerboards. The compact numeric reader took 41 seconds. Three
reader samples caught two disk forces for retired records and a section
read while holding the sky index lock. Native worker samples included
noise evaluation and protochunk writes. The observed timings depend on
which batch runs last and on diagnostic sampling.

The writer still reached 1,278 MiB before full collection to 686 MiB at
99.576 seconds in `p51-flush-gc-12172.log`. The original writer reached
1,278 MiB too. The near-exhaustion and earlier intermittent failure
remain open. This run establishes neither safe shutdown under every
load nor vanilla timing or RSS parity.

### Mixed section palette saves

At 7598af5 a 768 MiB G1 server wrote the checkerboard, tall and tagged
checkerboard P5.1 worlds under JFR. See
`restart/requirements/connections/shutdown-7598af5/`. During shutdown
`before/alloc.log` sampled native palette remapping and 4,096-entry
scratch arrays. Only singular palettes had a shortcut. The new local
path reuses 17 KiB of primitive scratch per active encoding thread,
preserves vanilla identity and first-encounter order under the existing
guard and packs fresh output. Registry-wide, custom and subclass paths
stay native. No on-disk or network format change.

All 19 focused tests passed in `palette-green.log`. Native subclasses
provided the reference across block and biome widths, contractions and
delayed stream consumption. `PaletteProbeTest.java` in the same evidence
directory alternated two implementations for eight rounds of 1,024
mixed block saves each. Median per call after two warmup rounds in
`probe.log`, with equal checksums across all rounds:

| Distinct states | Native bytes | Candidate bytes | Native µs | Candidate µs |
|---|---:|---:|---:|---:|
| 2 | 19,312 | 2,352 | 42.33 | 12.03 |
| 8 | 19,248 | 2,376 | 39.99 | 11.66 |
| 16 | 19,992 | 2,408 | 39.71 | 11.80 |
| 33 | 21,537.5 | 3,688 | 45.77 | 13.52 |
| 128 | 28,384 | 4,456 | 49.11 | 16.84 |
| 256 | 37,064 | 5,416 | 58.93 | 29.49 |

Both writer-only runs validated all three selected tests. The candidate
also exercised the new path in `after/alloc.log`. The full GC remained
(765 to 572 MiB before, 766 to 573 MiB after). Allocation sampling is
statistical. No claim of a server RSS, shutdown time or D34 pass.

### Uniform queued light

The three P5.1 fixtures use format 4, with 254 body sections plus two
light halo sections. A missing block-light layer used to allocate 2,048
bytes at canonicalization. Uninitialized native zero or full effective
sky also allocated on every copy. Constant layers now have individual
NBT tags sharing private constant bytes until a caller requests a mutable
array, sets a value, scans the tag or writes to an arbitrary output.
Native replacement operations resize into a fresh array. Existing block
light, nonconstant sky and custom sampled light keep their previous paths.
The saved byte-array type, payload, section positions and native light
storage are unchanged.

Under `restart/requirements/connections/shutdown-7598af5/`, the 512-copy
fixture allocated 1,069,056 bytes for dark layers in `light-red.log`.
`light-green.log` recorded 12,288 bytes each for dark and full-sky batches.
53 focused tests and 75 wider lighting and storage tests passed. The
production JAR with SHA-256
`cadf394c085ca03d2362926e5850787223bcf6b29b2928e592a8761f0e722117`
passed 19 intermediary tests including copy, edit, scanner and byte
output checks. The same JAR read 36 published 5.7.8 storage records
twice with all 91 original and 93 copied file hashes unchanged
(`packaged-storage-tbxky9j_/`). Missing region detected.

The same three fresh 768 MiB writer diagnostics completed. JFR
`pressure.log` sums GC pauses starting in the logged second of
“Saving worlds” through JVM exit. Heap figures come from the full
compaction in the server GC logs. One observation per variant.

| Variant | Full GC before → after (MiB) | Longest pause (ms) | Pause total (ms) |
|---|---:|---:|---:|
| 7598af5 | 765 → 572 | 305.72 | 1,263.74 |
| Palette only | 766 → 573 | 318.87 | 1,074.92 |
| Palette and light | 766 → 535 | 293.34 | 1,047.62 |

Peak heap remains near the limit. This is bounded evidence about
allocation and retention. Matched gameplay CPU, disk I/O, p95 RSS,
generation, visible timing and D57 remain open.

### Restart replay at 9894e74

All 91 tests from the 13 P5.1 unit suites passed in
`shutdown-7598af5/p51-classes-xml/`. The complete 896 MiB server replay
was refused before launch at 5,367,212 KiB after slab, with 5,373,952
required (`combined.log`). No P5.1 pass on this build.

The three affected worlds ran through separate 768 MiB writer and reader
JVMs. Both XML reports in `restart-xml/` contain the boot case and
`logicalCheckerboardFull`, `logicalTaggedCheckerboardFull` and
`logicalCompactTallPresetFull`. The console logs in `restart-xml-launch/`
confirm fresh FULL generation and native carry followed by exact frame,
native relog and saved edit recovery for all three. The writer logged
missing server.properties on the fresh directory and created the file.
Both JVMs finished saving every dimension and exited cleanly. The writer
again compacted from 766 to 535 MiB. D55 minimum was 4,119 MiB after slab.
The remaining JFR samples in `light/alloc.log` include block and biome
codec results, state properties and uniform arrays detaching on actual
NBT output. Sample weights alone cannot rank retained memory.

### Keeping live sky layers compact during saves

Evidence directory `restart/requirements/connections/retention-3ad440a/`.
The JVM histogram around the full collection in `before/` reported
180,751,208 bytes of byte arrays still live. The class count alone
cannot identify the owners. The separate `baseline/` writer with a
test-only counter at the two native byte reads recorded 18,938 calls
on uniform level-15 sky layers, all on lit chunks. These calls
materialized about 37 MiB of payload across the run. They were not
necessarily all live together. Both diagnostics ran the three fresh
checkerboard, tagged checkerboard and compact tall fixtures.

In the pinned 1.20.1 serializer, the light provider may return queued
imports before their publication. Its native byte accessor expands the
original layer permanently until a reset. The two native restore tests
in `red/selected.xml` detected that side effect. Preserve the original
zero omission and raw tag on the current section. Write a compact
full-bright tag for an exact native uniform 15, copy intermediate
levels privately and keep initialized or custom layers on their own
path. Effective sky correction still runs after raw serialization.
No live light, queue order, persistence format or coordinate changes.

The separate `TagProbeTest.java` fixture fills 18,938 fresh compounds
and writes the same row set twice more. Two opposite orders. All 18
checksums matched in `tag-probe.log`. Bytes below are thread allocations
for the tag-building loop, excluding final output and compression.

| Path | Second and third pass, each | Source layers expanded |
|---|---:|---:|
| Previous native byte read | 454,512 | 18,938 |
| Private copy trial | 39,997,056 | 0 |
| Uniform tags | 454,512 | 0 |

First-pass allocations for uniform tags were 2,846,592 and 2,575,568
bytes against 42,152,224 and 41,663,600 for direct byte reads. An
actual output stream can still require private bytes. This measures
tag construction only. No timing, server heap or RSS pass follows.

Both native fixtures then passed in `raw-fixed/selected.xml` under
a 512 MiB heap. They serialize during real FULL restoration and check
that the queued full-sky layers remain unexpanded. An unlit protochunk
at the same coordinates bypasses effective-sky correction. It emits
2,048 bytes of 0xff for every expected full-sky section and no light tag
at the root. The previous geometry, sparse/dense equivalence and
diamond-shadow tests still run. The server exited after saving all
dimensions. These were the two selected methods, not an entire P4 gate.

The production JAR with SHA-256
`852ebbaf61750559c5d5d5379b903afc913a7d3720527b5d4154031a25ae17be`
passed all 21 packaged tests in `tag-production/handlers-xml/`. The
intermediary loader found the two expected section handlers on
`class_2852`. Diagnostic probes and test classes stay outside the JAR.

All 130 tests passed in `tag-regressions-xml/`. The same JAR reopened
36 records from the 5.7.8 fixture twice, preserving the hashes of 91
original and 93 copied files and detecting the missing region in
`packaged-storage-cg7rxos_/`. M2, M4, M5, M6, M8 and both remap checks
passed individually.

At 640 MiB per server, both fresh JVMs passed the three-world stress
test in `stress-xml/` and `stress-xml-launch/`. Each filtered report
has the boot case plus the checkerboard, tagged checkerboard and
compact tall preset. The verifier confirmed exact frame, native relog
and persisted edits. Both processes saved all dimensions and exited
cleanly. Minimum D55 sample after slab was 4,082 MiB. The writer
still needed three full collections at shutdown, reaching 637 MiB
in `stress-gc-22930.log`. The different heap sizes preclude a matched
comparison to the 768 MiB histogram. The full P5.1 replay, strict P5.8
matrix, stable 60 FPS and human review remain outstanding on this code.

### Private ore write index

The archived Amplified recording `motion-unbound-79z3dwva/write/flight.jfr`
assigned 761,046 KiB of sampled allocation weight to stacks whose first
UNBOUND frame was `OreWrites.set`. This includes 320,747 KiB of integer
arrays during map growth. The separate height hook also allocated, but
bypassing the original operation on private worlds could skip another
mod's wrapper. Leave those calls and the native random stream intact.

On top of `299c2f3`, keep the original ordered keys once. Probe an array
of one-based indices with at most 50% occupancy. Insertion invalidates
the last read hint, including its bucket. A growth reindexes the
ordered keys and widens the index before the one-based slot can
overflow. The index is local to one source region. No scratch pool,
shared mutable state, contribution format or cache limit changed.
`OreContribution` still freezes original and final block identities in
first-write order within each column. Failures discard the region.

Evidence is under
`build/gates/phase5/restart/requirements/connections/section-299c2f3/`.
The baseline failed the allocation check in `red.log`. The initial
32-bit index passed the first budget in `green.log` but exceeded the
smaller budget in `width-red.log`. The compact version passed all eight
overlay and contribution checks in `width-green.log`, including a
65,538-entry case, the minimum signed local Y, packed key zero, growth with a
pending miss, mixed writes and frozen ownership.

For the isolated comparison, `record/src/` and `trace-xml-launch/`
contain the diagnostic and the native registered ore run. An external
observer recorded the first 256 source owners using the original table
implementation. `genRegisteredExtensionOreFull` found 89 ore blocks in
matching positions across the translated frames and 254 eligible hosts
in the excluded column. The trace has 3,275,318 reads and 1,917,150
writes. Owners contained 1,651 to 14,209 distinct positions. The two
tables returned the same observed state on every operation and agreed
on all 1,844,729 ordered entries including coordinates and both states.
The replay uses owner-local identity labels and supplies recorded
values for misses. It excludes terrain sampling, feature callbacks,
freezing, chunk publication, lighting and saving.

After 16 warmup pairs, 12 trials per implementation alternated in
ABBA order on a single thread with a 512 MiB heap. These are medians
per full trace from `record/width.log` and `record/width-report.log`.

| Measurement | Original | Compact index | Reduction |
|---|---:|---:|---:|
| Allocated bytes | 120,697,728 | 88,676,352 | 26.53% |
| Thread CPU ms | 135.62 | 91.01 | 32.90% |
| Elapsed ms | 137.29 | 92.39 | 32.71% |

The separate 4,096-entry fill allocated 229,752 versus 131,296 bytes.
The initial full-width index had saved only 8.19% of allocation across
the trace (`record/report.log`). The comparison measures allocation
traffic, not retained heap or RSS. P5.8 still requires the matched
vanilla matrix and D57 frame and generation measurements.

On the compact implementation, all 62 cases in `width-focus-xml/`
passed, including the physical AMD GPU component comparison. The
unmodified server launcher ran the two registration fixtures without
the observer under a 512 MiB heap. In `width-real-xml-launch/` the
writer generated 346 patch blocks and 331 ore blocks, confirmed them
after eviction and return, then saved all dimensions. The verifier
reopened the write set in a separate JVM. It also generated all 89
registered ore blocks at matching positions across the independent
frames while excluding them from a control column with 254 hosts.
Both servers exited cleanly, with a minimum D55 sample of 4,150 MiB
after slab. The filtered reports in `width-real-xml/` passed both
named GameTest checks. This covers two fixtures from P5.6.

The remapped JAR
`d5f8f1967f0ebfc37238dc4f1fafc89ded845e7cc5ecc62d354eee634d10d8d4`
passed all 27 tests in `production/launch-xml/` under the intermediary
loader. M2, M4, M5, M6 and M8 passed individually along with the
palette and density mapping checks. The same JAR read 36 published
5.7.8 records in each of two fresh reader processes. All 91 original
and 93 copy hashes remained unchanged, and the withheld region was
detected in `packaged-storage-6u68ikoa/`. This checks archived storage.
The full gameplay and performance gates and D43 review remain open.

### Direct ore contribution encoding

After `d556356`, the next step in private placement still copied two
state references and the high Y bits per changed block into temporary
arrays, then discarded them for ordinary palettes. The earlier
Amplified profile assigned 182,267 KiB of sampled allocation weight
to the constructor. The direct encoder assigns the palette entry as
it fills the destination column. The 257th distinct tuple triggers a
second pass over the same local write list with full references and
height values. This cannot repeat generation, consume random draws or
expose a partially built contribution. The producer still publishes
only after construction. The consumer still checks the original host
identity and applies writes in first-insertion order per column.

Evidence in
`build/gates/phase5/restart/requirements/connections/freeze-d556356/`
uses the recorded event streams from `section-299c2f3/record/trace/`.
The source bottom for replay was −64. After excluding restored
positions, 256 owners contained 1,728,849 changes and 5 to 38 distinct
tuples each. `FreezeReplay.java` checks every column boundary, local
position, full signed relative Y, host and output identity against
`Original.java`, the previous implementation with its class renamed.
Both versions charged 5,566,051 bytes across these contributions. The
12 MiB cache and 2,048-owner limit are unchanged.

The initial benchmark showed an apparent sixfold scan regression, also
seen when comparing identical code. Those timings are excluded. Separate
methods for each loop in `control-split-bench.log` gave 7.63 and 7.60 ms
median thread CPU for the identical-code scan. The corrected benchmark
uses 32 warmup pairs per stage and 16 measured runs per implementation
in ABBA order. Medians from `separate-summary.log` cover the full trace
in a single thread on a 512 MiB heap.

| Measurement | Previous | Direct |
|---|---:|---:|
| Allocated bytes during construction | 26,864,016 | 6,109,080 |
| Construction thread CPU ms | 24.624 | 19.176 |
| Construction elapsed ms | 24.755 | 19.243 |
| Readback thread CPU ms | 7.587 | 7.587 |
| Readback elapsed ms | 7.607 | 7.607 |

The readback consumes each position and both states. It excludes chunk
writes, lighting and disk. A separate 32-position change mask trial
charged 4,419,479 bytes, but increased median readback CPU from 7.62 to
11.09 ms. Keep direct encoding alone. The 8,192-block fixture allocated
27,920 bytes instead of 126,256. `direct.log` passed ten tests including
255, 256 and 257 distinct tuples across nine interleaved columns and
writes restoring the original host. None of these measurements establishes
whole-game RSS, frame time or generation parity.

The rebuilt classes passed 64 tests including the physical AMD GPU
(`affected-xml/`). Both isolated 512 MiB servers with capped native
pools saved all dimensions and shut down cleanly. The D55 minimum
after slab was 4,031 MiB. The six selected P5.6 fixtures passed in
`native-xml/`. The four translated FULL pairs at signed vertical sector
magnitudes of 10^30 reported 12,366 ores in the deep Overworld, 4,002
in the upper Nether and 540 each in Normal and Amplified islands.
The registered ore test matched 89 placements and excluded 254 hosts.
The writer generated 346 patch blocks and 331 ores and retained them
through eviction and return. A fresh verifier JVM reopened those
changes. The console logs under `native-xml-launch/` include lag
warnings of 4,638 ms during write and 9,342 ms during verification.
These simultaneous GameTests exercise synchronous FULL requests and
frame selection. Their warnings are not a steady gameplay comparison.

The production JAR
`aafa6658e77c6014b0b6728bc29e116c57aedc5c6ba10e820962ee57ab7fb6b4`
passed all 29 packaged tests in `production/launch-xml/`. The same
bytes passed M4 and both mapping checks. M2, M5, M6 and M8 passed
individually. In `packaged-storage-_j0xkyzp/`, two separate readers
reopened 36 records each from the published 5.7.8 fixture. All 91
original and 93 copied file hashes were preserved and the missing
region was detected. P5.8 and the D43 human review remain open.

### Frame-local terrain seeds

The 9,342 ms warning in the six-fixture replay reports server
schedule debt. Yarn MinecraftServer compares its clock with the next
scheduled tick. The value covers earlier work too. In the focused
`genDeepOverworldFull` test, `GenerationGameTest.generated` synchronously
requests two 3×3 neighborhoods, runs postprocessing, waits for lighting,
serializes the centers and compares translated snapshots. Each
ServerChunkManager cache miss can execute pending tasks until its
future completes. Idle loops in ThreadExecutor request 100 μs parks.

The isolated control on `e449ea3` recorded a 10,347 ms warning before
shutdown saving started. In
`build/gates/phase5/restart/requirements/connections/lag-e449ea3/deep/`,
the earliest and latest observed test stacks span 8,111 ms. Of 926
execution samples in this interval, 875 were on three generation
workers and 25 on the server thread. Server parks of at least 1 ms
under the neighborhood request totaled 531 ms. This excludes shorter
waits. Parallel workers parked for an aggregate 3,987 ms joining
private ore contributions. Those waits can overlap. GC pauses totaled
312 ms. No single event in this recording explains all of the debt.

The baseline had 127 execution samples at the vertical tile seed
lookup in `Context.sample`. That line accounted for 310,827 KiB
of sampled allocation weight for temporary offsets alone. The
`VerticalTerrainTest` corner check recorded 13,672 bytes per fresh
mapped sample in `red.log`. Each sampler had a separate map and could
hash the same eight exact seed inputs again.

A mapping belongs to one captured generation frame. Workers share
only its immutable seed results, with separate indices for each
nearby base tile and blend offset. The two steps preserve how the
exact seed inputs were constructed under both coordinate policies.
Each of 27 base slots can lazily publish up to 27 results. No
physical block addresses are used as persistent identities. Distant
offsets and independent samplers retain the local exact lookup.
Concurrent first misses may repeat the calculation. A failed
calculation publishes no seed. Frames do not share the table.
Blend weights, lattice operations and native ordering are unchanged.

The corrected corner test in `green.log` stayed below 1 KiB per
mapped sample. All 11 terrain cases passed, including four workers
sharing the frame at a signed symbolic tile corner. The CPU and
device seed comparison used both coordinate identity policies.
The separate `Sweep.java` benchmark compared the previous source
under a different class name with the candidate. Each sweep creates
1,024 local samplers, takes 65,536 samples and prepares 1,024 grids.
The checksums cover all three doubles and each device seed. They
matched throughout ten paired warmups and twelve measured ABBA
pairs per location. The three input offsets below are physical
offsets in the synthetic sweep. See `sweep-summary.log`.

| Offset | Thread CPU ms before / after | Allocated bytes before / after |
|---:|---:|---:|
| 0 | 72.11 / 49.99 | 49,366,352 / 20,678,304 |
| 262,144 | 7.73 / 7.06 | 4,333,568 / 3,391,488 |
| −256 | 65.63 / 51.54 | 49,757,032 / 20,704,424 |

Four independent development GameTest servers then exercised
`genDeepOverworldFull` in ABBA order with the observer off, four active
processors, capped native pools and 512 MiB heaps. `manifest.json`
limits production bytecode differences to VerticalTerrain and its
nested classes. In `replay.py` the observer reads process counters on
the first Overworld A frame request and on the printed terrain result.
Timing includes frame selection, both neighborhoods and the test's
full-column scan. It excludes startup and shutdown. RSS is one sample
at the second marker. See `summary.log` and `server-{0,1,2,3}/`.

| Build | Elapsed s | Process CPU s | End RSS MiB |
|---|---:|---:|---:|
| e449ea3 | 8.190 | 34.02 | 682.42 |
| Shared seeds | 7.569 | 32.32 | 692.12 |
| Shared seeds | 7.017 | 25.29 | 731.46 |
| e449ea3 | 7.824 | 34.05 | 690.75 |

The candidate mean interval fell 8.9%, mean process CPU fell 15.4%
and mean end RSS **rose 25.21 MiB**. Two runs each cannot establish
a population effect. The isolated runs applied zero biome modifications.
All four reported 837,239 non-air blocks, 203,145 air and 12,295 ores
and passed the FULL pair comparison. The combined fixture also selects
the lush cave registration and has a different ore count. Keep the
two tests separate. JFR diagnostics under `deep/` and `deep-new/`
reported 4,812,601 and 3,508,245 KiB of sampled allocation weight
respectively in their observed windows. Sample weights are estimates.
The candidate still reported a 9,901 ms server lag warning.

`Readback.java` checked header and record CRC32C, decoded the last
stored value in each slot using NbtPayload and compared all top-level
fields against the first control. Each frame had nine FULL records
and 16 INITIALIZE_LIGHT neighbors. Across all four runs all block
states, biomes, scheduled events and FULL light fields matched.
`readback-verified.log` shows differences in LastUpdate and one
unfinished neighbor. At (15,15) in frame A, 18 sections with explicit
all-zero SkyLight arrays in the control lacked that field in the
first candidate. The second candidate and last control agreed with
the first control there. Yarn ChunkSerializer reads present arrays
even at this stage. Do not discard the discrepancy on the grounds
that the arrays contained zeros.

For the restart check, `promote.py` used the candidate as the single
reader on independent copies of the first control and first candidate
worlds. The diagnostic GameTest under `promote/` required saved
INITIALIZE_LIGHT records for the differing neighbor and its translation
before requesting FULL at those coordinates. Frame A read 256 SkyLight
tags in the control and 238 in the candidate. Frame B read 256 each.
Both processes saved and closed. `Full.java` checked FULL and isLightOn,
then compared each translated snapshot against the first one. All four
snapshots matched including the 256 sections (`compare.log`). The
existing snapshot helper shifts to a common physical origin and omits
only LastUpdate and InhabitedTime. This resolves the effect of those
18 missing tags for this case. It does not resolve other first-arrival
light differences or prove identical intermediate records.

`checks.log` passed 102 focused tests including the physical AMD GPU.
The remapped production JAR
`b8246aa283f449c50dd7c30a434e9cc1b23a65b9b6182daa045d6ff6873ea373`
passed all 32 packaged tests under the intermediary loader. M2, M4,
M5, M6 and M8 passed individually with both mapping checks. The
published 5.7.8 storage replay in `packaged-storage-ex51l7y0/` verified
36 records in each of two reader lifetimes, unchanged hashes for 91
original and 93 copied files and detection of the missing region.

In `deep/alloc.log` and `deep-new/alloc.log` the summed allocation
weight of stacks through VerticalTerrain.Context or FrameMapping was
1,225,166 and 468,641 KiB respectively. Separate from tile sampling,
the three dense axis calls in GenerationSeed.Positions.Axis.update
accounted for 1,016,619 KiB on the candidate under the exact integer
allocation filter. Investigate that path next, preserving the full
signed field bytes and both identity formats without retaining an
address per visited position. The strict D34 and D53 comparisons,
D57 play measurements and D43 review remain outstanding.

### Dense position seed fields

The deep Overworld allocation trace above led to the three adjustments in
`GenerationSeed.Positions.Axis`. The captured base stays immutable. If an
int offset cannot cross the dense representation boundary, each worker
adds it directly into its own signed byte buffer, including a sign byte
for carries. It strips redundant sign extension before writing the length.
An individual zero axis needs only the physical offset. At the boundary
the ordinary exact sum still selects the dense field or the correct
identity marker. Sparse retention, seed domain, storage and coordinate
equality are unchanged.

Evidence under `build/gates/phase5/restart/requirements/connections/dense-eebddac/`
uses eebddac as control. The new allocation test failed at 1,335 bytes
per position before the change. All 17 focused cases passed afterwards
(`red.log`, `green.log`). The reference uses independent BigInteger sums,
signed DataOutputStream framing for dense results and the direct identity
stream for paged results. It covers both policies, sign changes, int
extremes and crossings at 4,096 bits.

`Sweep.java` ran separate warmed loops in ABBA order for 12 measured
batches per build and frame. Each batch mixed 32,768 seeds into a checksum.
All checksums agreed for each frame. The table reports per-batch medians
from `sweep.log` and `sweep-summary.log`.

| Base axes | Elapsed ms before → after | CPU ms before → after | Allocated bytes before → after |
|---|---:|---:|---:|
| 0, −8192, 0 | 12.33 → 9.49 | 12.04 → 9.47 | 22,017,608 → 0 |
| ±262144 | 13.26 → 9.78 | 12.75 → 9.75 | 31,192,528 → 0 |
| ±2^800 | 35.51 → 25.35 | 35.07 → 25.28 | 50,066,704 → 0 |

The first candidate batch recorded 416 bytes. Every other measured
candidate batch recorded zero. This counts allocations on the calling
thread after frame creation. It cannot establish process RAM or FPS.

The paired vanilla suite did not fit the D55 budget. For a smaller
diagnostic, `replay.py` launched four separate headless servers in ABBA
order. Each had a 448 MiB heap and caps of 96 MiB direct, 224 MiB
metaspace and 80 MiB code cache. The guard budget was 1,392 MiB per
sequential run, accounting for the 144 MiB reduction in these caps
and heap combined. The control came from the prior build's candidate
directory. Only ExactInteger and GenerationSeed classes differed.
All four fresh `genDeepOverworldFull` runs reported 837,239 rock,
203,145 air and 12,295 ore blocks. The interval starts when the first
frame change starts and ends at the terrain report.

| Build | Elapsed seconds | Process CPU seconds | End RSS MiB |
|---|---:|---:|---:|
| eebddac | 7.471 | 30.01 | 684.95 |
| Candidate | 7.784 | 33.36 | 665.76 |
| Candidate | 7.117 | 29.33 | 682.67 |
| eebddac | 6.992 | 27.67 | 701.20 |

In `summary.log` the candidate mean end RSS fell by 18.86 MiB but
elapsed time rose 3.0% and CPU rose 8.7%. Both builds showed server
backlogs (8.87–9.77 seconds). Retain this as an allocation change
pending a larger timing comparison. Two observations per build cannot
establish a trend, p95 RSS or any of the D34, D53 or D57 requirements.

`readback.log` checked CRCs, keys and decoded records in both translated
frames (9 FULL and 16 INITIALIZE_LIGHT each per server). Across all four
worlds only LastUpdate and 18 empty SkyLight arrays varied. The first
control omitted these arrays in the same frame A neighbor at (15,15)
as the previous experiment. The other control and both candidates
included them. These fresh worlds have not been promoted for a repeated
FULL readback of that neighbor.

`checks.log` passed 108 focused tests including the physical AMD GPU.
The first packaged run failed one archaeology test on a named-only
reflective lookup. The 1.20.1 DesertPyramidStructure source and Yarn
mapping identify the private static helper as method_51181. After
resolving that name through Fabric and verifying the actual placement
and block entity arguments, both named loot tests passed again in
`archaeology.log` and all 54 packaged cases passed in `fixed/launch.log`
against the same production JAR, SHA-256
`00d2b3245c8c5b0f24fc48df858488841fd89b7ee2ef4c32af160ec9223c5900`.
M2, M4, M5, M6 and M8 passed individually, along with both mapping checks.
`packaged-storage-61zx9eql/` read 36 records twice from the published
5.7.8 fixture, detected the missing region and left all 91 original
files and 93 copied files unchanged.

### Nether spring generation profile

At 3ca49c0 two isolated servers ran the same translated upper Nether FULL
case, first on the D59 owner policy and then on D60. Each generated two
3×3 neighborhoods. The interval spans both generation calls including
postprocessing, lighting and comparison work inside those calls. The
diagnostic used a 448 MiB heap and JFR on both runs. See
`connections/flow-3ca49c0/{priorProfile,currentProfile}/` for the recording,
GC log, launch inputs and `profile.log`. The adjacent `*-single.log` files
contain the timestamps and process totals.

| Metric | D59 | D60 |
| --- | ---: | ---: |
| Generation interval (s) | 14.963 | 17.450 |
| Sampled allocation weight in interval (KiB) | 1,835,008 | 2,043,638 |
| Process CPU (s) | 101.64 | 112.27 |
| Process peak RSS (KiB) | 688,164 | 723,652 |
| Process input / output block counts | 437,776 / 101,464 | 483,712 / 102,784 |

Only six of 419 execution samples fell directly in spring generation.
Lighting samples went from 40 to 64 and biome filtering from 30 to 41.
The sample counts cannot assign the 16.6% slowdown to one feature.
Both versions spent substantial allocation weight on terrain axis arrays
and records. D60 attributed 417,095 KiB to the two axis construction sites.
This is cumulative sampled allocation, distinct from live memory. Compare
reuse of immutable grid weights against the existing arithmetic before
revisiting the [previous timing loss](#terrain-tile-blending-at-70c04e1).
The D60 save reached 446 of 448 MiB after a mixed collection. Both
processes finished. This fixed-order diagnostic provides no vanilla
comparison or evidence of frame pacing.

### Reuse of aligned terrain blend axes

The two edges of a captured tile have 513 aligned positions each
within ±2,048 blocks, including the endpoints. Both tables hold only
local axis descriptors, generated lazily with the existing formula.
The lookup checks the full signed offset before indexing. Wider
offsets and off-grid points still compute the exact contributors, with
the same seed lookup, order of operations and normalization. This
adds 1,026 arrays and 2,048 axis records once per class loader. It
retains no address, dimension, seed or generator. The interior fast
path remains independent.

In `connections/flow-3ca49c0/`, the original test run in `red.log`
measured 567 allocated bytes per paired terrain and material query.
The trial passed the 96-byte bound across 1,026 query pairs in
`green.log`, along with all 13 other terrain, concurrency, device
seed fingerprint and island cases. The two frames exercise both
relative tile indices at identical absolute points.

The same D60 case as in the [Nether profile](#nether-spring-generation-profile)
ran in order control, trial, trial, control. Both classes were built
from the same source revision with only VerticalTerrain changed for
the trial. Separate fresh test worlds and JFR were used in all four
JVMs. The measured interval begins immediately before the two
generation calls and ends before the independent frame comparison.

| Run in order | Generation ms | Allocation samples weighted KiB | Lifetime s | CPU s | Peak RSS KiB | Input / output block counts |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| currentProfile | 17,450 | 2,043,638 | 99.97 | 112.27 | 723,652 | 483,712 / 102,784 |
| currentAxes | 17,063 | 1,636,333 | 105.00 | 111.66 | 692,472 | 460,760 / 101,840 |
| currentAxes2 | 16,768 | 1,662,602 | 106.37 | 109.72 | 689,820 | 450,664 / 101,416 |
| currentControl2 | 17,404 | 2,067,541 | 109.09 | 110.49 | 691,788 | 474,328 / 101,696 |

In these two pairs mean generation elapsed fell 2.94%, sampled
allocation weight 19.76%, process CPU 0.62% and mean peak RSS 2.34%.
Mean whole-process time rose 1.10%. Startup, save and close varied
more than generation. Both builds still needed full collections.
Read the individual `*-single.log`, `profile.log` and `gc-single.log`
files before inferring a change outside this case.

The independent reader compared all 18 FULL columns from each run
with the first control. Region checksums validated. Logical keys, section
NBT (including 18,726,912 block positions), heightmaps, coordinates,
block entities, structures, block ticks and 3,714 queued fluid ticks
matched. Fluid delays already negative at save were compared by
absolute deadline with order intact. See `*-policy.log`. This covers
one translated upper Nether fixture. Full paired vanilla D34/D53,
D57 frame intervals and the complete Phase 5 rerun remain open.

The integrated JAR in `connections/flow-3ca49c0/package/candidate.jar`
has SHA-256 `42d41079a5e0252f5eb7d750112979d42b3ed1bf93c36165212ee8af65535e2b`.
All 121 focused cases passed in `axis-final.log` including real AMD
terrain grids and base noise for all four profiles. All 45 intermediary
tests passed on identical JAR bytes in `production/launch.log`.
Both suites require allocation counters for the new check. The palette
and density mapping checks passed. The published 5.7.8 storage replay
in `build/gates/phase5/packaged-storage-0lr3iu4b/` matched all 36
records across two launches, preserved 91 original and 93 copy hashes
and detected the deliberately missing region. This replay covers the
storage format only.

#### Private ore biome experiment

The first placement filter in an isolated ore region can ask for
a biome before any host blocks. A new diagnostic in `biome-src/`
caught the eager construction of full density samples (`biome-red.log`).
The experiment reused the private field's already computed samples
and lazily allocated a second grid of material values for the rest.
The test compared 704 quart positions each in deep Overworld and
Nether with scalar interpolation and subsequent block reads. All
11 interpolation and physical GPU cases passed in `biome-green.log`.

The guard declined the 944 MiB JFR trial at the nested check. A
separate unrecorded pair used a 912 MiB estimate for each server.
Both runs matched the original D60 control in the same 18-column
readback. Against aligned axes alone (`currentWeightTiming`), adding
the extra grid (`currentBiomeTiming`) changed the generation interval
from 16.855 to 16.624 s, lifetime CPU from 111.43 to 111.79 s,
peak RSS from 679,848 to 679,436 KiB and process input / output
counts from 443,512 / 85,800 to 477,352 / 85,808. Whole-process time
was 113.94 vs 101.31 s including startup, save and shutdown.
D55 refused the reverse pair before launch. With only one observation
and mixed resource effects, keep the extra grid out of the build.

### Private random patch placement

Evidence under `build/gates/phase5/restart/requirements/connections/patch-2165271/`.
In 2165271, each native random patch attempt created a placement context
and a stream, including attempts rejected immediately by the air test.
The private extension region can apply a single exact vanilla block filter
directly to a constant simple block child. That filter emits the original
position once or never. The native patch still draws all offsets and
runs the configured child for each accepted position. Ordinary worlds
and other placement shapes still call the original operation. The cost
of the added dispatch in ordinary worlds needs paired measurement.

`PrivatePatchTest` compares ordered reads, validity checks, writes,
flags, results and the next random draw after 24 patches. The separate
all-rejected proxy test measured 545 then 81 allocated bytes per
attempt (`red.log`, `green.log`). All ten patch tests passed. This
is a thread allocation measurement including the proxy, separate from
process RSS and frame latency.

One fresh upper Nether comparison with identical observers, 408 MiB
Serial GC heaps and the primary spawn workload gave these results.
The selected case was `genUpperNetherFull`, using the two test dimensions
and the AMD device. Logs are `currentFire-single.log` and
`currentOptimized-single.log`.

| Metric | 2165271 | Private filter |
|---|---:|---:|
| Selected case (s) | 19.450 | 18.551 |
| Server lifetime (s) | 88.98 | 85.07 |
| Lifetime CPU (s) | 71.41 | 68.93 |
| Peak RSS (KiB) | 646,824 | 646,196 |
| Process input / output counts | 453,072 / 81,656 | 373,312 / 81,752 |

The selected interval was 4.62% shorter in this pair. Output counts
increased slightly. A single ordered comparison cannot establish a
repeatable effect, vanilla parity or the interactive target. The
independent reader in `currentOptimized-policy.log` matched all 18 FULL
column keys, section NBT covering 18,726,912 block positions, heightmaps,
coordinates, structures, block entities, block ticks and 3,714 ordered
fluid ticks. Overdue ticks use absolute deadlines. Both runs retained the
same D61 owners, with 20 fires, 52 glowstone sources and 207 queued
springs per center.

The candidate JAR (SHA-256
`32fa7d0e7b29916358289f0b441d0d6b8b1076bbfb3a9088f011e8ddf2c986e9`)
passed 49 intermediary tests in `production/launch.log`, including the
81-byte result. All 119 Python tests passed, as did M2, M4, M5, M6,
M8 and palette and density mapping checks. The 5.7.8 storage replay
in `build/gates/phase5/packaged-storage-h4llw7gu/` matched 36 records on
each of two restarts, preserved 91 original and 93 copy file hashes and
detected a deliberately omitted region. This covers storage only.

## End fountain search at first entry

The [D74 packaged replay](phase5-worldgen.md#native-end-arena) showed a
20,906 ms backlog on first arrival at the origin arena. The switch had
already finished. To separate chunk loading, controller startup and the
block search, repeat that exact fresh private replay at d99c91e with JFR
profile settings, stack depth 96 and a 120 MiB rolling recording. Use
the same review driver, seed 0, 1,600 MiB Java heap, four processors,
854×540 private client, 30 FPS cap and the existing
low-memory G1 settings. The display is software-rendered. Hardware
terrain work remains enabled. Keep the two integrated lifetimes together.

See `build/gates/phase5/restart/requirements/connections/fountain-d99c91e/`
for `Scan.java`, the profile summaries and guard logs. The interval starts
at the beginning of the log second containing step 9 and ends after
the second containing verified native End entry. This includes the
transition and can include up to a second of adjacent activity on each
side. Count each server-thread execution sample once. Classify any stack
with `BlockPattern` as pattern work before assigning the remaining stacks
to the nearest dragon method. Allocation weights estimate churn in the
sampled interval. They cannot establish live heap, RSS or total CPU time.

Baseline `package-dv79bgit/` used production JAR SHA-256
`c98592e4b7478f274740f5cee682a849935dc7029785bbbd4a3137222c98d2ab`.
The first and last pattern samples were 17,545 ms apart. Of 1,587 server
samples, 1,476 had a pattern frame, 56 had a nearest dragon frame in
`areChunksLoaded` and one was elsewhere in `findEndPortal`. The most
common leaf was Guava's `LocalCache.Segment.getEntry` at 825 samples.
The dragon controller's 17 by 17 chunk visits and block-entity checks
remain in place.

### Rejecting an impossible height

The vertical fallback tries each Y from the top motion-blocking position
through the bottom of the physical window. Each call can try 343 front
corners and 24 orientations. The 7 by 7 by 5 fountain requires obsidian
at transformed index (3, 3, 3). Vanilla translates this by three mutually
perpendicular signed unit vectors, each multiplied by three. With the
front corner ranging from 0 through 6 on each axis, every possible center
lies between −3 and +9 relative to that search position.

Check the live palettes in the intersecting sections of at most four
resident columns. If none can match, return the same miss without
allocating a native pattern cache. A palette hit only permits the full
native search. It never selects a fountain. Recheck on every call, even
during repeated searches in one crystal-driven removal loop. Never load
a column for the filter. Missing or custom chunks, custom sections,
unknown material or center predicates, other patterns and debug worlds
take the native path. Limit the optimization to logical End profiles.

### Packaged replay and remaining delay

The two profiles used the same options (render 2, simulation 5),
normalized launch arguments, private llvmpipe display, AMD terrain GPU,
JFR settings and uncompressed review JAR entries. Only the production
fountain hook, helper, policy visibility and refmap changed. See
`jar-diff.log` and the two `launch.json` manifests. The candidate
`package-ui2xczza/` used SHA-256
`8ad5684c97be46513f9e737b0810f88aee74b8d2e226310da51e356d4c701bc0`.
Both runs restored the moved End and Overworld edit, completed linked
Nether travel, entered the origin arena, checked the platform and
gateway list, acknowledged credits and returned to spawn.

| Measurement | d99c91e | With palette check |
|---|---:|---:|
| Initial spawn preparation (ms) | 93,988 | 96,826 |
| Second spawn preparation (ms) | 88,077 | 87,906 |
| Second login backlog (ms) | 2,403 | 2,439 |
| First End arrival backlog (ms) | 22,584 | 5,117 |
| End entry sample interval (s) | 24 | 6 |
| Server pattern execution samples | 1,476 | 0 |
| All server execution samples in interval | 1,587 | 96 |
| Estimated server allocation weight (bytes) | 8,170,340,632 | 1,040,195,176 |
| Whole client sampled high-water RSS (KiB) | 2,377,128 | 2,382,648 |

The backlog warning fell 77.3% in this one comparison. Allocation weight
fell 87.3% across the corresponding intervals of different durations.
Zero pattern samples do not prove zero calls. Initial preparation took
2,838 ms longer and the peak rose 5,520 KiB. The D55 minima after slab
were 5,816 and 5,670 MiB. After two initial refusals the candidate had
an additional external 3 GiB process-tree stop, peaking at 2,411,376 KiB
in the monitor. The diagnostic did not reach that stop. No JVM tuning
changed. Offline authentication, asset pack, icon and narrator errors
remain. These samples cannot pass D34, D53 or D57.

The remaining 5,117 ms warning coincided with 53 of 96 server samples
under `EnderDragonFight.areChunksLoaded` and 628,098,584 bytes of
allocation weight on that stack. Vanilla checks one outer row with
`getChunk(FULL, false)`. A present holder with unfinished work can still
drive the server task loop until its future completes. This includes
unrelated nested work. Test readiness, actual dragon creation, ticket
retirement and time to a playable arena before changing this behavior.
Simply leaving through credits earlier could hide the pending work.

The empty-height test failed before enabling the filter (`red.xml`).
The 132 focused Java tests (`green-xml/`) cover all 768 combinations
of orientation, corner and signed edge fixture plus live edits, unknown
columns and substituted rules. All 127 Python tests passed. D55 refused
the first test admission. The successful run used one Gradle worker and
a 512 MiB test heap.

### Saved fight and dimension gate

After shutdown both native level.dat files contained a dragon UUID,
`NeedsStateScanning=0`, `DragonKilled=0`, the exit at (0, 61, 0)
and the same deliberately reordered list of 20 gateways. Each bundled
fight retained the other list and pending scan with neither UUID nor
exit. See `saved.log`. These fields confirm that discovery and creation
ran before shutdown. They do not establish subsequent entity recovery.

P5.6 passed in `build/gates/phase5/run-rlzazjz4/` with four writer and
26 verifier cases including both boots. Each dimension matched 1,000
fresh FULL pairs and the occupied 32×32 checksums through both shifts.
The two translated Nether plans retained all 91 assignments. The native
fountain fixture found the closed fountain at Y −33, opened the separate
Y 180 fountain, started the crystal respawn, verified removal of the
buried center and read 289 saved FULL arena columns after retirement.
The lowest passing D55 sample after slab was 6,172 MiB. The batch logged
a worst 31,665 ms backlog during Nether comparisons. Keep this separate
from the client replay. The individual gate result was

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

## End arena readiness

The old integrated replay accepted the arrival platform and credits
without observing the dragon. The review driver now starts a timer
before the server transfers the player. At each server tick end it
records the gap since the previous observation, including the opening
partial tick. It waits for exactly one ticking dragon whose UUID matches
the controller, a finished discovery scan, an exit and the expected
gateway order. After credits it moves the empty End frame away, checks
that the dragon is absent, returns, requires the original UUID and
checks the second native return. A dormant restart precedes both visits.
Recovery of a live dragon after a process crash remains separate.

In the mapped 1.20.1 sources, EnderDragonFight.tick adds a radius 9
DRAGON ticket before areChunksLoaded. The latter checks only Z +8
from X −8 through +8. ServerChunkManager.getChunk can run queued work
while waiting even with creation disabled. Initial portal discovery
can then access the rest of the square synchronously. D76 checks
getWorldChunk on the server thread for already completed FULL columns
and yields on the first miss. It uses all 289 columns for discovery
and the native edge plus center thereafter. No readiness survives
to the next tick. Vanilla still tests the chunk levels and owns ticket
removal. Explicit bypasses, foreign controllers and active crystal
respawns retain their native paths.

Evidence under `build/gates/phase5/restart/requirements/connections/dragon-4e94aa7/`
includes `parser-red.log`, `red.xml`, the 38 passing focused cases
in `green-xml/` and the JFR reader `Scan.java`. Each packaged run uses
a fresh Normal seed 0 world, spectator, Sodium and Iris on a private
854×540 display, render distance 2, simulation distance 5, 30 FPS cap,
a 1,600 MiB heap and four JVM processors. The two lifetimes share a
client process within each run. Compare server tick gaps separately
from total elapsed time and from the server's backlog warning.

| Measurement | 4e94aa7 | D76 candidate |
|---|---:|---:|
| First visit, ticks observed | 5 | 117 |
| First visit, longest gap in ms | 4,427.289 | 552.437 |
| First visit, elapsed ms | 5,186.257 | 5,857.551 |
| Return, ticks observed | 13 | 60 |
| Return, longest gap in ms | 2,120.414 | 220.363 |
| Return, elapsed ms | 2,811.288 | 2,946.625 |
| Client peak RSS in KiB | 2,264,596 | 2,378,588 |
| Process tree peak RSS in KiB | 2,296,408 | 2,408,380 |
| D55 minimum after slab in MiB | 5,365 | 5,155 |

The first run used `package-3pdcx4xj/` with production SHA-256
`8ad5684c97be46513f9e737b0810f88aee74b8d2e226310da51e356d4c701bc0`.
The second used `package-8u1p8093/` with
`5d25f4c44558e7cc994b7ebecb3b498ca1178566c77765202f20e2fe08a176a0`.
Both manifests point at the parent commit because D76 was uncommitted.
The manifest comparison first flagged both rebuilt JAR hashes. Checking
those hashes against the files, comparing all uncompressed review JAR
entries and normalizing the paths confirmed the same driver, libraries
and launch arguments. In both saves the dragon UUID matched both live
observations, the exit was (0, 61, 0), the scan and kill flags were
clear and all 20 gateways matched in order. See `save-checked.log`.
All 127 Python tests passed.

The longest observed gaps fell 87.5% and 89.6%. Total times increased
by 671 ms and 135 ms, and sampled client peak grew by 111.3 MiB.
The startup timers also rose from 94.714 and 84.708 s to 98.430 and
89.346 s before the arena was visited. Keep D76 for shorter stalls
pending replication. Profile the extra allocation and recheck elapsed
time before treating this as a loading or memory improvement.

The first-entry JFR windows run from the start of the second containing
step 9 through the end of the second containing verified entry. In
six baseline seconds 51 of 104 server execution samples were attributed
to areChunksLoaded, versus zero of 146 in seven candidate seconds.
Server allocation sample weights across those unequal windows were
1,079,524,376 and 1,419,366,432 bytes. The candidate's largest sampled
classes included Either.Left, HashMap and DataResult. Check their caller
stacks before choosing a new optimization. This single diagnostic pair
does not establish CPU, D34 or D53 parity, an FPS result or a full
Phase 5 pass.

Grouping by the closest UNBOUND frame in `{base,ready}-callers.log`
put PristineTerrainChunk.snapshot first in both runs, with 500,066,624
and 553,708,976 bytes of sample weight. Investigate fresh baseline
serialization against edited chunk, eviction and reopen tests. The
samples measure allocation pressure and cannot explain retained memory
by themselves.

P5.4 passed in `run-03vb016z/` with the two required JUnit suites
and eight gameplay cases across two servers plus both boots. The two
entity transfer faults were injected during verification. The journal
survived both and the recovery case passed. The isolated server heap
was 1,920 MiB and D55 recorded a minimum 5,926 MiB after slab.

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

## Repeated section palettes

The largest identifiable UNBOUND allocation source in both D76 arena
profiles was PristineTerrainChunk.snapshot. That capture runs when a
fresh FULL chunk is constructed, before ordinary gameplay edits. The
immutable comparison, entity guard and second comparison at the actual
write still need to see all fields. Delaying the capture until the first
save could classify an edited chunk as regenerable. Reusing a mutable
NBT compound across sections could also invalidate later comparisons.

D77 instead targets the two per-section encodeStart calls in the mapped
1.20.1 ChunkSerializer.serialize. PalettedContainer.createCodec encodes
the palette entries and optional packed data. A native SingularPalette
with native empty storage has exactly one entry. On a miss, slice under
the container lock captures that entry in an independent container.
Release the lock before encoding. Store one private successful template
for each of blocks and biomes in a local shared only by that serializer
invocation. Require identical codec and value objects on a hit. This
retains neither chunks nor registries across calls. No disk format or
generator revision changes.

Only the one-element native shapes qualify. Unknown shapes, mixed
palettes, custom containers and errors retain the original codec path.
NbtCompound.write uses key iteration order. The general copy constructor
can resize the map and reorder those keys. Use the default maps from
the native NbtOps builder and compare nested key order before reusing
the private template. Copy every mutable list and compound on a hit.
The test mutates the first two outputs and the live source during a
separate codec call. All later payloads must still match.

### Dry native band and save ownership

At ae8e255 the existing Phase 4 dry terrain case could no longer reach
the snapshot. It uses the native height range and a fixed undecorated
biome. The production generator excluded every profile except the End,
including NATIVE, which has no extension terrain. D78 checks the
actual bound height, native raw callback graph, stone and air inputs,
sea level, absence of carvers, features, aquifers, population and
veins. Superflat and paged profiles remain excluded. Check starts
and references on the actual source and keep every existing pre-access,
version, frame, entity and exact NBT check. In particular, this does
not authorize elision of extended Overworld terrain.

Evidence is in `build/gates/phase5/restart/requirements/connections/palette-ae8e255/`.
The unchanged eight-position selection failed in `restart/`. In
`dry-restart/` the first candidate [31, 37] qualified. The selected
void and ordinary terrain cases and boot ran in both processes on
1,920 MiB heaps. The ordinary terrain case verified absence of a
pristine record, regenerated the same content after frame retirement
with the edited neighbor loaded first, changed the target, and reopened
both records in a second JVM. The diamond block, named chest and
inventory, and emerald block survived. Each checked section matched
independent native block and biome codec calls. The void edit persisted
and reverting it removed the record. D55 recorded 6,336 MiB minimum
after slab. These selected cases precede the combined P5.6 replay.

All 88 tests in 17 suites in `dry-xml/` passed without skips. In
`dry.log` the 64 × 24 uniform air section batch allocated 5,755,392
bytes with the original codec and 1,209,856 with D77, down 79.0%.
The control uses the same existing palette packing optimizations.
This is a thread allocation test. It does not measure process RSS.

### Packaged D77 comparison

Reuse the previous D76 candidate `package-8u1p8093/` as the control.
The new candidate `package-12m3l5g7/` has SHA-256
`9b14d9d59ad75f039bc13d1fb747ad3081a76f6fdc75859555dd05e2ecc0c2f2`.
The manifests report the parent commits 4e94aa7 and ae8e255.
The same private software-rendered Sodium/Iris replay, AMD terrain
compute and JFR settings ran in fresh directories. The check in
`save-checked.log` matched launch arguments after replacing the
directory, dependency hashes, extracted review entries, exit position
and all 20 gateways. In each world both live observations matched
the UUID saved in level.dat with the scan and kill flags clear.

| Measurement | D76 control | D77 and D78 |
|---|---:|---:|
| First spawn preparation in ms | 98,430 | 97,523 |
| Restart preparation in ms | 89,346 | 84,111 |
| First live dragon in ms | 5,857.551 | 5,325.253 |
| First longest gap in ms | 552.437 | 533.816 |
| Restored dragon in ms | 2,946.625 | 3,064.797 |
| Return longest gap in ms | 220.363 | 233.913 |
| Client peak RSS in KiB | 2,378,588 | 2,366,816 |
| Process tree peak RSS in KiB | 2,408,380 | 2,396,716 |
| D55 minimum after slab in MiB | 5,155 | 4,922 |
| Fresh snapshot sample count | 117 | 48 |
| Fresh snapshot allocation weight in bytes | 565,267,320 | 125,111,048 |
| Other chunk serialization allocation weight in bytes | 425,992,040 | 147,653,248 |
| Total server allocation weight in bytes | 1,419,366,432 | 741,574,432 |

`Weight.java` looks for snapshot anywhere on the server stack so a
new helper cannot hide its samples. Use the same D76 event boundaries
in `ready-weight.log` and `singular-weight.log`, covering seven and
six seconds respectively. Fresh snapshot weight fell 77.9% in this
pair. The largest remaining nearest UNBOUND caller was the canonical
copy at 214,867,128 bytes. Actual sampled client peak fell 11.5 MiB.
Return took 118 ms longer and the restart still warned of a 2,517 ms
backlog. Preserve these tradeoffs. A single profiled comparison with
D76 cannot establish the D34, D53 or D57 result against vanilla.

### Expanded dimension gate

P5.6 now requires both save cases in both processes, plus the palette,
dry source and pristine terrain unit suites. D55 rejected the initial
unit job before launch (`expanded-admission.log`). With one Gradle
worker, 896 MiB Gradle heap and 320 MiB test heap, the full 20 required
suites passed 140 tests with no skips (`expanded-xml/`). The isolated
air batch repeated at 5,755,456 versus 1,209,856 bytes. All 127 Python
tests passed in `python.log`.

`build/gates/phase5/run-82n1ch3n/` used the isolated 1,920 MiB
gameplay heap. The executed XML contains six writer cases and 28
verifier cases including boot, with both pristine cases in both files.
Both dimensions matched 1,000 fresh FULL pairs and all three 1,024-cell
occupied checks. The two translated Nether inventories matched all 91
vanilla assignments. The writer and verifier logged delays of 2,046 and
2,538 ms. Minimum passing D55 sample after slab was 5,376 MiB.

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

`build/gates/phase5/packaged-storage-z5m0z8ew/verified.json` records
the separate storage-only replay. The packaged candidate reopened
all 36 records from 5.7.8 twice, preserved the original 91 and copied
93 file hashes and detected the withheld End region. Full performance
and integrated phase acceptance remain open.

## Pristine snapshot comparisons

Under `build/gates/phase5/restart/requirements/connections/baseline-b0360ce/`,
`singular-profile.log` attributed 214,867,128 of 741,574,432 sampled
allocation bytes to the canonical copy during one End entry. D79 stores
unordered key/value pairs and ordered list elements. It owns mutable array
data and uses the existing copy-on-write light tags. Both checks read
the later serialization directly. Unknown tag types require a full save.

In `PristineTerrainChunkTest`, after 64 warmups, 128 captures of a synthetic
26-section column and two comparisons per capture gave these integer means
on the test thread. See `red.log` and `guarded.log`.

| Allocated bytes per column | b0360ce | D79 |
|---|---:|---:|
| Capture | 69,734 | 13,445 |
| Two comparisons together | 100,640 | <1 |

All 185 cases in 26 suites passed (`guarded-xml/`), including all required
P5.6 unit suites. These are allocation measurements for a specific fixture.
They cannot establish whole-client RSS, latency or vanilla parity.

The two selected native cases passed in the writer and a fresh verifier
(`restart/GAMETEST_JUNIT_WRITE.xml` and `restart/GAMETEST_JUNIT.xml`).
They cover void edits, regenerated dry terrain, saved blocks and the chest
beside the regenerated column. The writer reported a 2,204 ms backlog.
The full dimension gate still needs a rerun on the integrated code.

The candidate production JAR
`b93ea7337bdbb959a27a8b99d13dd07578203d7036d874a6c069e296c02f15e8`
passed M4 and the packaged 5.7.8 storage replay in
`build/gates/phase5/packaged-storage-egc5fzmn/`. Two reader JVMs reopened
36 records each. The missing-region control failed as expected. All 91
original and 93 copy file hashes were unchanged. P2.4 passed separately.
A packaged client comparison and final matched performance rerun remain open.

### Packaged D79 comparison

Compare the previous D77/D78 package `package-12m3l5g7/` with e0b32b0
in `package-1xtmaccc/`. Both used the same private X11 Sodium/Iris
diagnostic, AMD terrain compute, JFR profile and 1,600 MiB Java heap.
The extra diagnostic process-tree cutoff was 3,072 then 2,688 MiB.
Neither run hit it. See `connections/baseline-b0360ce/save-checked.log`
for matched normalized arguments, dependency hashes, extracted review
entries, exit at (0, 61, 0) and the order of all 20 gateways. Each
world's two live dragon IDs matched its own saved UUID. Both worlds
retained the remote edit, traveled through the Nether and returned
from the End twice. Both clients exited normally.

| Measurement | D77/D78 | D79 |
|---|---:|---:|
| First spawn preparation in ms | 97,523 | 100,447 |
| Restart preparation in ms | 84,111 | 88,628 |
| Restart backlog warning in ms | 2,517 | 7,096 |
| First live dragon in ms | 5,325.253 | 5,367.822 |
| First longest gap in ms | 533.816 | 595.498 |
| Restored dragon in ms | 3,064.797 | 2,697.898 |
| Return longest gap in ms | 233.913 | 318.238 |
| Client peak RSS in KiB | 2,366,816 | 2,181,016 |
| Process tree peak RSS in KiB | 2,396,716 | 2,215,660 |
| D55 minimum after slab in MiB | 4,922 | 4,595 |
| First entry server allocation sample weight in bytes | 741,574,432 | 589,692,400 |
| Of which Baselines.capture | 224,852,576 | 16,010,752 |
| Of which PristineTerrainChunk.snapshot | 125,111,048 | 191,254,840 |

In `singular-profile.log` and `frozen-profile.log`, both first-entry
windows cover six seconds at console resolution. Capture samples fell
from 71 to 16. The preceding native serialization increased in sample
weight. No matching samples appeared in either recording. Peak client
RSS fell 181.4 MiB in this pair. Loads and both maximum tick gaps got
worse. The second run also logged a 2,776 ms backlog near Nether return.

In `singular-restart.log` and `frozen-restart.log`, the windows from the
second preparation completion through remote restart verification span
9 and 11 seconds. Neither contains any capture or match samples. GC
pauses totaled 2,136 and 1,116 ms respectively. SectionPaletteNbt.encode
was the nearest UNBOUND caller for 1,386,731,168 and 797,581,752 bytes
of sampled weight. NativePaletteEncoding.Scratch.encode appeared in
115 of 284 then 64 of 181 server CPU samples under the leading call
path. This identifies a recurring cost without explaining the timing
difference. Separate palette work from queue delays under repeated
runs before attributing the regression. D34, D53 and D57 remain open.

## Earlier P5.8 checkpoints

- [Pristine snapshots](#pristine-snapshot-comparisons) cut isolated capture allocation 80.7%. All 185 focused cases passed. Both native restart cases and packaged 5.7.8 storage replay passed (`packaged-storage-egc5fzmn/`). One packaged pair saw 181.4 MiB lower client peak RSS and 4,517 ms slower restart preparation.
- [Repeated section palettes](#repeated-section-palettes) cut isolated air encoding allocation 79%. One private pair saw 11.5 MiB lower peak client RSS and 118 ms slower End return. Expanded P5.6 passed 140 required unit tests and both servers in `run-82n1ch3n/`. Storage replay `packaged-storage-z5m0z8ew/` passed.
- [End arena readiness](#end-arena-readiness) cut the longest tick gap from 4,427 to 552 ms on entry and 2,120 to 220 ms on return in one pair. Same live dragon restored. First entry took 671 ms longer and client peak rose 111 MiB. P5.4 passed `run-03vb016z/`.
- [End fountain search](#end-fountain-search-at-first-entry) reduced first End backlog from 22,584 to 5,117 ms in one profiled pair. Peak RSS rose 5.4 MiB. P5.6 passed in `run-rlzazjz4/` including buried fountain and 289 saved columns.
- [Private patch filter](#private-random-patch-placement) cut rejected proxy allocation from 545 to 81 bytes. One upper Nether pair took 19.450 then 18.551 s. All 18 FULL columns and 3,714 fluid ticks matched.
- [Aligned blend axes](#reuse-of-aligned-terrain-blend-axes) passed 121 focused, 45 packaged and 36 storage records twice. Two upper Nether pairs vs 5b2cf00 averaged 2.94% faster generation, 19.76% less sampled allocation, 2.34% lower peak RSS and 1.10% longer JVM lifetime. Private biome grid excluded.
- [Nether profile](#nether-spring-generation-profile) measured 17.450 s with springs vs 14.963 s under D59 in one pair. Save reached 446/448 MiB.
- [Dense seed fields](#dense-position-seed-fields) passed the allocation regression, 108 focused tests and 54 packaged tests. Four fresh deep Overworld runs vs eebddac averaged 18.86 MiB lower end RSS, 3.0% longer elapsed and 8.7% more CPU.
- [Frame-local seeds](#frame-local-terrain-seeds) passed 102 focused and 32 packaged tests plus 5.7.8 storage replay. Four deep Overworld runs saw 8.9% lower mean elapsed and 15.4% lower CPU but 25.21 MiB higher mean end RSS. A proto skylight mismatch resolved on FULL promotion in two copied worlds.
- [Direct ore encoding](#direct-ore-contribution-encoding) cut allocation 77.26% and CPU 22.13% during isolated construction only. All 64 focused tests, 29 packaged tests, six P5.6 fixtures and the archived storage check passed. Server lag warnings reached 9,342 ms.
- [Ore writes](#private-ore-write-index) passed 62 focused tests including the AMD GPU, 27 packaged tests, native ore and patch fixtures and 5.7.8 storage replay. Replaying 5,192,468 operations matched 1,844,729 ordered entries and reduced table allocation 26.53% and thread CPU 32.90%. Whole-game parity unverified.
- [Live sky saves](#keeping-live-sky-layers-compact-during-saves) passed 130 focused and 21 packaged checks plus two native lighting cases. Three-world restart passed at 640 MiB with three full writer collections.
- [Queued light](#uniform-queued-light) passed 53 focused, 75 wider and 19 packaged tests. Three-world post-compaction heap 535 MiB vs 573 with palette change alone.
- [Mixed palettes](#mixed-section-palette-saves) passed 19 focused tests. Two-state save allocation fell from 19,312 to 2,352 bytes in isolation. Three-world shutdown still reached 766 of 768 MiB.
- [Decimal terrain](#repeated-decimal-powers-in-compact-terrain) matched 4,096 samples per input. Reject `run-izu8f_hy/` despite green XML due to writer heap errors. 39 runner tests passed.
- [Warm cache flush](#warm-cache-flush-and-publication) passed 349 focused tests and packaged storage replay.
- [Sparse position seeds](#sparse-position-seed-retention) matched 32,768 outputs in both orders. Isolated legacy heap growth fell from 246 to 2.3 MiB, compact from 201 to 1.3 MiB. All 990 regular tests with GPU passed at 320 MiB in `connections/seed-regular-junit/`. Paired gameplay RSS remains open.
- [Light callbacks](#light-notification-callbacks) reduced sampled reload allocation weight by 20.4% in solo diagnostics. RSS mixed.
- [D57 playtest](#active-play-at-88) 48.5–49 median sampled FPS in the two longest segments, 2.84 GiB peak.
- [D57 packaged flight](#d57-packaged-frame-comparison-at-99e8015) reached 58.70 FPS, 26.78 FPS 1% low, 2.43 GiB peak with trial G1. Stable 60 and 30–50% lower generation latency remain open.
- [Zig ore trial](#d54-private-ore-vein-trial) matched 216 FULL chunks per lifetime but missed timing. D55 reserves 2 GiB with a 3 GiB stop.
- [Section dictionaries](#in-game-section-dictionary) saved 30.39 MiB live after generation.
- [Aquifer noise reuse](#aquifer-barrier-noise-allocation) passed 925 regular Java tests with GPU and 216 FULL comparisons per lifetime. Two solo comparisons saw lower p95 RSS with mixed timing.
- [Paired Amplified at a183f95](#standard-paired-amplified-replay-at-a183f95) missed RSS by 378.08 MiB, CPU, mean and p95.
- [Ore profiling](#repeated-private-work-and-transient-allocations) and the
- [sky floor trial](#private-sky-ore-heights) found no generation win from either cache change.
- [Tile blending](#terrain-tile-blending-at-70c04e1) reduced allocation but lost both timing comparisons. Trial reverted. First-arrival lighting still differs.
- [Expanded P5.6](phase5-worldgen.md#combined-gate-and-end-arena-writes) passed individually in `run-sv5boh8v/` after two heap failures and D55 admission stops. All 289 End arena storage reads passed in a separate diagnostic.

## Private placement pages

Compare both full JFR recordings from the [packaged D79 comparison](#packaged-d79-comparison).
See `build/gates/phase5/restart/requirements/connections/palette-90d11cb/`.
`Route.java` separates each start-region preparation from post-load
work using console timestamps at second resolution. Count execution
samples with stacks across workers, excluding the render thread.
`Ore.java` splits the largest call site by stack and allocated type.
These are sampled weights across many allocations, distinct from live
heap, resident memory and actual CPU time.

| Window | CPU samples | In palette encoding | Nearest mod method is the extension feature call | OreWrites.grow allocation weight in bytes |
|---|---:|---:|---:|---:|
| D77/D78 initial | 17,026 | 10 | 2,714 | 5,124,833,016 |
| D77/D78 restart | 15,742 | 12 | 2,981 | 4,102,989,360 |
| D79 initial | 17,486 | 11 | 3,069 | 4,891,636,928 |
| D79 restart | 16,010 | 18 | 3,343 | 5,218,752,200 |

The leading method at the private invocation site includes the native
feature implementation. In D79 first preparation, samples attributed
3.83 billion bytes to the host hook, 3.61 billion to singleton list
iterators and 3.06 billion to the native exposure callback construction.
Keep the native feature, its eligibility and exposure checks and the
mod wrapper chain intact. D80 targets the separate overlay growth cost.

Each owner starts with capacity 16. Up to 512 positions the first
page doubles. Subsequent pages store 512 keys and their original and
current states. Grow the lookup index independently and allocate pages
on first insertion. At 1,024 and 4,096 entries the index grows fourfold
to reduce rehashing. This can temporarily cost more lookup space just
past a boundary. Above those cases the index continues doubling and
widens to full integers before a slot can wrap. Reads during construction
still see retired vine bodies. Only publication discards retired writes.
No pooled references, generator changes, extra cache or disk format change.

The trace from `section-299c2f3/record/trace/` covers 256 source owners,
3,275,318 reads and 1,917,150 writes using recorded input identities.
Compare the original 90d11cb table with each candidate in the same JVM.
After warmup alternate order across 12 pairs. All candidates matched
every returned state and 1,844,729 ordered keys and original/final states.
The benchmark includes recording changes in memory, without world queries.

| Index growth policy | Median elapsed ms, old / new | Median thread CPU ms, old / new | Allocation bytes, old / new |
|---|---:|---:|---:|
| Double throughout | 98.27 / 104.35 | 96.90 / 103.42 | 88,680,448 / 46,924,864 |
| Skip 2,048 | 100.02 / 95.90 | 98.46 / 94.73 | 88,680,448 / 44,939,200 |
| Skip 2,048 and 8,192, reuse observed misses | 115.41 / 89.67 | 111.32 / 88.73 | 88,680,448 / 43,354,528 |

See `paged-summary.log`, `jump-summary.log` and `dense-summary.log`.
The last candidate won all 12 pairs. The control median varied across
processes. Use within-run comparisons only. A valid read miss can reuse
its bucket until the next insertion, which invalidates the hint before
any growth. Lookup hits and metadata updates still read the live slot.

The allocation regression test on 90d11cb exceeded its 98,320-byte budget
at 4,096 writes (`red.xml`). The candidate allocated 80,440, 201,864 and
269,817 bytes at 4,096, 8,193 and 14,209 writes. Across six growth edges
from 16 through 65,536 the tests checked vine retirement, scheduled lava,
delta flags and independence of previously published results. All 202
tests in 30 suites passed (`focus-xml/`). P5.6 now requires OreWritesTest
and OreBandWorkTest by name.

The candidate production JAR has SHA-256
`e4cae4c7aab89bb0b66918c8fba52d1239c5f8cceea19a57afeaae421bc9810e`.
Two readers each recovered all 36 records from the 5.7.8 fixture.
The missing-region control failed as required and the 91 original and
93 copied files stayed unchanged (`packaged-storage-n02x0lu3/`).

### Interrupted packaged route

The same helper (SHA-256
`c8676d5ed0e340bafea946bda0361348aabf46858d236b075cfa770ff531e326`)
ran against the previous build in `package-1xtmaccc/` and this candidate
in `package-bvnlqlj5/`. Initial preparation took 100,447 and 95,011 ms,
restart preparation 88,628 and 87,552 ms. Both used a 1,600 MiB heap.
The latter run failed one second after verifying the remote edit on
restart. The exception came from LongOpenHashSet.rehash during vanilla
LightStorage.updateLight called by GenerationLightRestore. After Nether
return a rebase rolled back with 906 chunks still loaded. The client
reported step 8 failed and was terminated during shutdown. Its recorded
peak process RSS reached 2,394,984 KiB. D55 sampled at least 4,163 MiB
available after slab throughout. System headroom did not prevent JVM
heap exhaustion.

Compare `frozen-pressure.log` and `pages-pressure.log` from eight seconds
before through five seconds after remote restart verification at console
resolution. The latter uses only completed JFR segments, saved under
`interrupted/`. Maximum reported heap use immediately after collection
was 1,270 and 1,598 MiB respectively. This is a failed run. The evidence
does not isolate the cause or establish a load-time or vanilla RSS win.

The 384/320 MiB trace replay also compared the frozen, published
contributions across all nine target columns for each owner. All
1,728,849 published entries matched in order, host, state and position,
with identical column ranges and byte charges. Including publication,
medians for allocation were 94,791,512 and 49,465,624 bytes, thread
CPU 139.01 and 125.12 ms, elapsed 147.27 and 130.50 ms across 12 pairs
(`small-published-summary.log`). All 202 focused cases passed again in
`final-xml/`.

The shutdown recording covered both full start-region windows before
the failure. `Combined.java` counts any stack containing OreWrites,
including calls into terrain sampling. Allocation weights for those
stacks changed from 5,970,039,472 to 3,457,190,400 bytes on first
preparation and from 6,952,102,472 to 4,359,504,536 on restart. Total
non-render worker allocation weights rose in both windows. See
`frozen-Combined.log` and `pages-Combined.log`. The failed candidate
cannot establish a whole-game improvement.

## Uniform lighting during pager compression

The 13-second restart windows in `connections/palette-90d11cb/`
attributed 296,010,056 and 307,491,216 bytes of allocation weight to
uniform light serialization (`frozen-Detach.log` and `pages-Detach.log`).
Both stacks pass through UnboundStorage.writeCaptured and NbtPayload.encode.
These writes detach a 2,048-byte constant before passing the array to
a potentially mutable output. The application knows the concrete output
only in the pager. Restrict borrowing to its private final stream, with
the same buffered zlib chain and no caller-supplied sink. Keep vanilla
array length, actual edits and existing handling of all other outputs,
including a stream that modifies the array after writing it.

The regression compares two independent copies with the same field order.
One light array is edited, one resized and 254 remain uniform. The test
also checks decoding and subsequent independent mutation. Thread allocation
for one 256-section payload fell from 553,968 to 29,712 bytes with identical
compressed bytes (`sink-red2.xml` and `sink-xml/`). All 226 focused tests
and 129 Python tests passed. P5.6 explicitly requires both the storage and
light serialization suites. The production JAR has SHA-256
`d29d2e0f5b9901a162aa97c7a405bb3d855648bd5426f027e408dedbe0b90086`.
In `packaged-storage-20nw_nu2/`, both readers recovered 36 records,
the missing region was detected, and 91 original and 93 copied files
were unchanged.

The JFR old-object sample in the failed run includes 90 byte arrays
from Pager.store and no UniformTag.detach arrays among its leading
stacks (`pages-Live.log`). The former are compressed payloads cached
after a successful cold write. Counts are neither object sizes nor a
census of live data at the failure. The 32 MiB warm budget per store
is unchanged. Reducing output allocation alone does not identify the
cause of heap exhaustion.

With the same helper and settings, `package-u7yjacze/` used the D81
JAR. D55 sampled at least 4,277 MiB available after slab. A separate
2,416 MiB process-tree cutoff polled at 10 ms. Peak client RSS reached
2,103,272 KiB. Initial and restart preparation took 93,930 and 86,962 ms.
The restart logged a 2,218 ms backlog. In the same relative window, the
maximum heap use after collection was 1,216 MiB. Byte array allocation
weight under UniformTag.write fell to 7,605,400 with no detach frame
(`owned-Pressure.log`, `owned-Detach.log`). The client passed remote
recovery and Nether travel, then failed the next frame change. The
old heap error did not recur in this attempt. Retain the failure.

## Parked entity tracking

The D81 route reported 961 Overworld holders at 5 and 10 seconds after
Nether return, then zero at every five-second check through the timeout.
The player rolled back to the exact source. The client saved and returned
exit 0 but `primary-result.txt` failed. The previous quiet predicate
depended on both the holder count and the visible entity lookup. A zero
holder report did not explain what remained in that lookup.

In the 1.20.1 sources, ChunkHolder.method_31409 enqueues promotion with
thenRunAsync. Method_31408 cancels the prerequisite and applies demotion
synchronously. Cancelling an already completed future cannot withdraw
an enqueued callback. ServerEntityManager.updateTrackingStatus removes
a pending unload on promotion. The native manager tests replay that
order and a pending read separately. With no retirement, the promoted
member stayed visible for three ticks and the reader had no scheduled
unload (`park-red.xml`). This establishes a failure mode. The original
incident did not record the callback order.

D82 separates holder drain from the joint quiet check. After two ticks
without holders, progress queued native work while parked. Only when
chunk storage is idle, saving is enabled and no players are present,
snapshot remaining tracked keys and use native HIDDEN transitions.
Never clear the map or remove entities directly. The manager still loads
and saves under the old frame. Two quiet ticks and the asynchronous write
fence remain mandatory. Recheck tracking and storage after each physical
flush before committing. The two native cases require a single save,
UNLOADED_TO_CHUNK and no tracked or ticking member afterward. All 26
focused cases across five suites passed in `park-green-xml/`. The P5.1
selector now requires both ParkedEntityTrackingTest and OldFrameWritesTest.
All 129 Python tests passed (`park-python.log`).

### Integrated route with the parked drain

`package-wewnhye7/` passed the private two-lifetime Sodium/Iris route.
The JAR SHA-256 was
`6d307f9da69113089bf4c4b461081d169ae5137f89aec63f896539b1a3a7db5e`.
`park-save-checked.log` compares normalized launch arguments, dependencies
and helper contents with `package-1xtmaccc/`. Both saved fights kept
their own dragon UUID at first encounter and after reload, the same
exit at (0, 61, 0) and the same order of 20 gateways. The player kept
the remote edit, completed the Nether trip, saw credits and returned
twice from the End. After Nether return, Overworld rebase took about
15 seconds. No residual tracking was reported on this route. This pass
does not reproduce the original callback order. The dedicated P5.1 test
injects that order to exercise the repair. The two readers in
`packaged-storage-46y6flcq/` also recovered all 36 original records
each and caught the missing-region control.

| One private replay per build | D79 | D80–82 |
|---|---:|---:|
| First preparation, ms | 100,447 | 99,151 |
| Restart preparation, ms | 88,628 | 86,884 |
| Backlog after restart, ms | 7,096 | 2,324 |
| Backlog near Nether return, ms | 2,776 | 8,441 |
| Client peak RSS, KiB | 2,181,016 | 2,308,872 |
| Maximum post-GC heap in restart window, MiB | 1,270 | 1,422 |
| UniformTag.write byte array weight in window | 296,010,056 | 39,245,424 |
| First live dragon elapsed / longest gap, ms | 5,367.822 / 595.498 | 5,763.428 / 666.592 |
| Restored dragon elapsed / longest gap, ms | 2,697.898 / 318.238 | 2,792.294 / 324.256 |

D55 sampled a minimum of 4,057 MiB available after slab. See
`park.log`, `park-Pressure.log` and `park-Detach.log`. The candidate
had higher peak RSS, a longer Nether stall and longer dragon tick
gaps in this pair. The private client used a 30 FPS cap and software
rendering with GPU terrain compute. Missing title textures in the
offline assets remain outside this check. No D34, D53 or D57 pass.

### Travel gate with an occupied stale column

The combined P5.1 and P5.6 selection plus six related suites passed
326/326 cases in 45 suites with GPU terrain enabled and a 256 MiB
test heap (`combined-small-xml/`). The isolated P5.1 gate then passed
under a 1,280 MiB server heap in `run-7iwn92cj/`. The two executed-only
reports contain 9 and 19 cases including one boot each. All eight
worlds recorded generation, native coordinate carry and a saved edit.
All eight recovered their frame, native relog and edit in the second JVM.
The minimum D55 sample was 4,517 MiB available after slab.

The occupied test explicitly delivers HIDDEN then TRACKED at physical
column (−153, 171) away from player tickets, after disconnecting the
parked player. The real server exposes a new armor stand there. The
rebase logged one column hidden after holder drain. The entity left
the old manager with UNLOADED_TO_CHUNK before frame commit. After the
injected post-commit failure and recovery, the native entity store
returned exactly one matching UUID at the shifted fractional position.
The player then rejoined with the exact residual. See both
`UNBOUND_PARKED_TRACKING` receipts and `UNBOUND_NATIVE_REBASE_RESIDUAL`
in `gametest-7o_4minf-launch/verify-console.log`.

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

### Dimension gate after compression and tracking changes

The isolated P5.6 gate passed with a 1,536 MiB server heap in
`run-fuwugaq6/`. D55 sampled at least 4,546 MiB after slab. The
executed-only reports contain 6 writer and 28 verifier cases including
one boot per server. In `gametest-17nt8zq5-launch/verify-console.log`
both Nether and End reached 1,000 fresh FULL pairs, all three 1,024-cell
passes and matching shifted views. Both translated plans matched all
91 vanilla assignments in `P5_6.log`. These are generation correctness
checks. D34, D53, D57, P5.10–13, the full rerun and D43 are open.

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

### Native portal preload

The D82 client in `package-wewnhye7/` logged 8,441 ms behind near
Nether return. In the JFR window from the second of verified entry
through the second of verified return (21:03:30–41), 1,753 of 1,891
execution samples were on Worker-Main threads. The server had 74.
Sampled allocation weights totalled 4.50 GB across threads, including
791 MB on the server. GC pauses totalled 541 ms. Server parks through
`PointOfInterestStorage.preloadChunks` accounted for 73 ms. The
server can also run queued work inside the synchronous chunk call.
These samples identify a blocking path without assigning the full
delay to it. See `restart/requirements/connections/return-9ad62cf/before.log`.

D83 prepares POI columns in round-robin order. The server shares
16 pending EMPTY loads, up to 64 new columns and a 3 ms scheduling
budget per tick. A single POI read or ticket update may exceed that
budget. Native section validity and the preloaded set decide which
columns need terrain. The one-column query fringe reads POI data only.
Each ticket belongs to one request. A completed EMPTY future can
mark a column only while its source and destination are still valid.
The existing rebase purge clears those markers with the native cache.
Vanilla still selects, validates and tickets the portal. A final
block lookup can still require FULL terrain.

The first GameTest (`red-launch/verify-console.log`) failed because
the old preload finished inline. With D83, `green-launch/verify-console.log`
recorded 29 search ticks, no synchronous misses in the original square
and one fresh load when probing the fringe separately. The invalidated
request could not pre-mark the center. The initial combined run failed
the new case at tick 6,000 (`run-5yl2tq6f/`). The harness queues
multiple tests on one world. The corrected case retains a 6,000-tick
combined deadline for both requests once the test owns that world.

All 130 Python tests, four portal scaling tests and three End readiness
tests passed. M4 passed in `run-p53u6bkz/`. The remapped candidate
has SHA-256 `3678c04719f816b13b5ef9700990f88757472ec7602a2061913ed3e0896a8489`.

P5.4 passed in `run-1249rlcm/` with a 1,280 MiB heap. The log
`gametest-yr4ovrh9-launch/verify-console.log` shows acquisition at
tick 41,601, followed by 27 search ticks, zero misses and one fringe
load. All nine required GameTests ran across two server lifetimes.
D55 sampled at least 4,646 MiB available after slab.

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

The separate `packaged-storage-sjho6_sd/` replay opened 36 published
5.7.8 records on each of two restarts. All 91 original files and 93
copy files were unchanged. Withholding a region was detected.

### D83 packaged return

`package-quk2jamy/` completed the private Sodium/Iris route including
the remote edit, restart, linked Nether pair, End fight, credits,
live dragon unload and second return. Both runs retained their own
dragon UUID and identical gateway order, portal position and launch
settings after normalizing paths, build identity and JAR hashes
(`save-checked.log`). D55 refused the initial 2,784 MiB job.
The completed replay used a 2,336 MiB process tree cutoff instead of
2,416 MiB, with unchanged game settings and heap. Its tree peaked at
2,111,352 KiB and the minimum available after slab was 3,785 MiB.

| One replay per build | D82 | D83 |
|---|---:|---:|
| First preparation, ms | 99,151 | 97,593 |
| Restart preparation, ms | 86,884 | 86,614 |
| Backlog after restart, ms | 2,324 | 2,405 |
| Verified Nether entry to return, whole-second log difference | 10 | 9 |
| Backlog warning near Nether return | 8,441 ms | none logged |
| Client peak RSS, KiB | 2,308,872 | 2,082,092 |
| First dragon longest tick gap, ms | 666.592 | 511.856 |
| Restored dragon longest tick gap, ms | 324.256 | 383.898 |

A missing warning gives no exact tick bound. Over the same marker
definition the new 22:00:50–22:01:00 JFR window had 925 of 1,159 CPU
samples on Worker-Main and 159 on the server. The 90 ms of sampled
server parks were in the server loop. Total allocation weight fell
from 4.50 to 2.69 GB while server weight rose from 791 MB to 1.30 GB
and GC pauses rose from 541 to 712 ms. See `after.log`. Follow up
generation context and section palette encoding under matched load.
These unequal windows, software rendering, incomplete local assets,
30 FPS cap and single runs cannot establish sustained tick or frame
stability, causality, or P5.8 parity. D34, D53 and D57 remain open.

### D86 saved ticks and local movement

See the [signed restart replay](phase5-coordinate-alignment.md#signed-restart-consumers)
for the correctness failure. Measurement files are under
`build/gates/phase5/restart/requirements/connections/deadlines-14a34f6/`.
The metadata pass originally built three formatted keys per retained
entry and counted unassigned entries with a full extra lookup pass.
Use the registry name and three physical integers directly. Every retained
entry must be consumed once. The difference in list and map sizes then
gives the number of new orders. Missing entries still fail closed.
The existing map and stamp data remain local to serialization.

CanonicalTickMetadataTest measured eight repetitions on 4,096 assigned
ticks after four warmups. Mean allocation per annotation fell from
1,925,416 to 844,072 bytes in the focused runs. The combined test
measured 844,093. These numbers cover metadata on an existing NBT list.
New stamps increase the saved payload for affected slabs. Check the
total compressed I/O and allocation against the matched baseline.

In GameplayPosition, a movement along one axis can preserve the other
immutable axes without recomputing their sparse digits or rational
fractions. Exact local moves within one block also keep the original
sector and skip grid division. Negative steps use the exact floor before
the grid split. The cases below move by a quarter block across a sector
edge and back 256 times, with 1/3 on Y and 10^−1000000 on Z. The copies
use the production XYZ and single-axis codecs. The last case checks a
local offset at an already represented magnitude.

| Starting X boundary | Prior bytes for 512 steps | New bytes for 512 steps |
|---|---:|---:|
| 2^63 | 6,662,144 | 2,310,144 |
| −2^4096 | 6,944,408 | 2,591,736 |
| 10^4120 | 6,846,464 | 2,494,464 |
| −10^(10^100) | 6,856,704 | 2,504,704 |

See `motion-red-xml/` and `broad-xml/`. The diagnostic durations include
warm-up effects and different suite ordering. Reuse of the untouched
axes and exact return are mandatory. The 256 MiB worker passed all 389
tests across 70 suites, zero skips, with at least 4,029 MiB available
after slab. The initial remapped JAR before scheduler isolation has SHA-256
`fb88df5a66e5a51802b82f2b1cc7cfdeae918f7677613b899ab29abab5df92df`.
This is local performance evidence. The strict P5.8 metrics remain open.

### Bounded restart server

`uncapped.log` records D55 refusal for a 2,336 MiB tree. The separate
896 MiB gameplay option requires both the explicit 896 heap and
`UNBOUND_GAMETEST_NATIVE_LIMITS=896`. Keep the original value 1
specific to 512 MiB. Both options cap direct buffers at 128 MiB,
metaspace at 256 MiB and code cache at 96 MiB. Allow another 544 MiB
for other native memory, plus 160 MiB in the outer supervisor budget
for the restart driver. The 320 MiB single-worker exporter exits before
the server launches. D55 retains 2 GiB plus 1 GiB of headroom.
`native-red.log` records the previously unrecognized larger option.
All 132 Python checks passed with the explicit limits, wrong-heap
rejections and benchmark conflict checks. Neither option changes
the vanilla comparison.

### Generation and gameplay timer isolation

After [separating the two queues](phase5-coordinate-alignment.md#independent-block-and-fluid-queues),
the expanded P5.7 passed in `run-0wy1e648/` on 512 MiB heaps. D55
observed a minimum of 4,233 MiB available after slab. Backlog warnings
were 2,095 ms in the writer and 13,169 ms in verification. The latter
includes both new generation controls. The previous four-test run used
a different heap and workload. Do not compare those warnings as paired
measurements.

The final combined selection in `deadlines-14a34f6/g1-broad-xml/`
passed 449 Java tests across 83 suites including HUD and clipboard,
with no skipped cases. The 320 MiB G1 worker and 256 MiB Gradle daemon
ran sequential test classes under the 1,824 MiB job guard. The minimum
after slab was 4,082 MiB. The worker recorded 844,093 bytes per queue
annotation and 2,228,224 to 2,506,752 bytes per 512 movement steps.
Keep the earlier same-configuration comparison for percentages.
P5.2 passed in `run-dql22cdn/`. The corrected JAR has SHA-256
`528e16dd8d6162db9da2b1f08340a27460893110b80dd7b84e9a671d3bd3f664`.
In `packaged-storage-_jh45fqa/`, both fresh readers of published 5.7.8
storage matched all 36 records and detected the missing-region control.
All 91 original and 93 copied files retained their hashes. This checks
region, entity and POI payload storage only.

The 512 MiB full P5.1 attempt in `run-iclkentf/` exhausted its heap
in the writer. For the isolated retry, explicitly set both
`UNBOUND_GAMETEST_HEAP_MIB` and `UNBOUND_GAMETEST_NATIVE_LIMITS` to
768. Direct buffers, metaspace and the code cache use limits of
64, 192 and 64 MiB. The command and preflight derive from the same
table. Keep 544 MiB for other native costs and 160 MiB for the driver
for a total of 1,792 MiB. The original 512 and 896 profiles retain
their pools. All 134 Python tests passed in `tight-python.log`,
including mismatched heaps and conflicting arguments. Benchmark JVM
options are unchanged.

The 768 MiB attempt in `run-zeepkped/` also exhausted Java heap.
A final option `UNBOUND_GAMETEST_NATIVE_LIMITS=896-tight` requires
`UNBOUND_GAMETEST_HEAP_MIB=896`. With 64 MiB direct, 128 MiB
metaspace and 64 MiB code cache, the server budget is 1,696 MiB and
the complete job is 1,856 MiB. The prior 768 MiB run measured 99,101
KiB of used metaspace during shutdown and a code cache high of 50,161
KiB. The reserve and other native allowances are unchanged. All 135
Python checks passed in `metadata-python.log`.

### Frame-local terrain projection

D87 (P5.1, P5.8, P5.10–12) follows the compact travel writer profile.
Evidence below is relative to
`build/gates/phase5/restart/requirements/connections/owners-b495dc7/`.
The generation context retains the exact horizontal origin in chunks
and the exact vertical origin in blocks, including the page offset.
Extension ore ownership still uses exact additions. Each context
projects both native faces once, taking Superflat faces from its
authored band. Only comparisons within a physical window use the
clipped faces. Clipping to the integer domain followed by clipping to
a contained interval gives the same result as clipping directly to that
interval. Neither operation contributes to a persistent key or seed.
Workers retain the captured context through frame replacement.

`GenerationFrameProjectionTest` compares delayed and current queries
against direct projection and the simulation origin's chunk keys.
It exercises four dimension profiles, signed sectors, negative and
positive page offsets, materialized and compact powers, googolplex
and local TREE(3) chart arithmetic. The latter says nothing about
numerical entry or general expression equality. Superflat has a
separate three-page comparison. The third pass over 1,024 paired
window and owner lookups fell from 19,883,928 to 1,139,608 allocated
bytes on the calling thread (`red.log`, `green.log`). The allocation
test requires less than 2 MiB. It excludes frame construction.

For a game diagnostic, repeat the P5.1 writer with the same three
selectors, 768 MiB heap, JFR profile settings and 64-frame stacks in
two new saves. Both writers passed the executed-report and console
checks. Compare `before/` and `after/`, using each player's login
through the fresh FULL receipt with one-second log resolution.
The decimal column counts allocation sample weight whose recorded
Minecraft or UNBOUND stack includes DecimalPower within the first
620 characters. Total weights include all sampled stacks. Units are
decimal MB, rounded to the nearest MB.

| World | Total before | Total after | Decimal before | Decimal after | Elapsed seconds before / after |
|---|---:|---:|---:|---:|---:|
| Checkerboard | 6309 | 5228 | 1213 | 408 | 15 / 16 |
| Compact tall | 1118 | 1191 | 350 | 272 | 3 / 4 |
| Tagged checkerboard | 6532 | 5776 | 1351 | 402 | 13 / 13 |

Sampled writer peak RSS fell from 1,293,324 to 1,238,300 KiB.
The shutdown wait in VersionedChunkStorage.completeAll grew from
19,930 to 27,412 ms. Heap pressure remained high in both writers.
These single runs cannot establish a timing improvement, live heap
savings or a matched vanilla comparison. Keep D34 open. Separate the
shutdown queue from active generation in follow-up profiling. Other
observed costs include ore target iteration, exact owner hashing and
biome jitter seeds.

The final build passed 558 tests across 99 Java suites with no skips
(`broad-xml/`) and 135 Python checks (`python.log`). P5.2 passed
separately in `run-8tjk2k86/`. The production JAR has SHA-256
`94cf2ab066ed0ac88ec6e41e88379ffcbe132b48b6e14e5e47194f2678f9b8b4`.
The two readers in `packaged-storage-7e4cqqx_/` matched all 36 records
per restart from published 5.7.8, preserved 91 original and 93 copy
file hashes, and detected a missing region. This covers storage only.

For live compatibility, separate fresh server JVMs reopened copies
of the original and optimized three-world saves. Both readers passed
`logicalCheckerboardFull`, `logicalCompactTallPresetFull` and
`logicalTaggedCheckerboardFull`. The checks independently recover
each owner, the login position, the frame and a prior block edit
(`read-before/`, `read-after/`). Both 768 MiB readers exited cleanly.
These six checks cover a subset of P5.1. D55 declined a full combined
replay at the 1,856 MiB budget (`metadata-travel.log`). The last full
P5.1 result predates this change.

### Shutdown I/O and numeric position seeds

D88 evidence is under `build/gates/phase5/restart/requirements/connections/writes-c22fc23/`.
The D87 JFR recordings separate the vanilla GameTest Overworld from
the three logical worlds. After the respective "Saving worlds" lines,
`before.io` and `after.io` show 930 and 1,309 native samples in vanilla
RegionFile chunk and header writes. UNBOUND RegionLog.append had 23
and 33. The slow vanilla region file events totalled 3.424 and 9.815 s.
The recorded UNBOUND region forces totalled 0.312 and 0.398 s. These
events omit short calls and can overlap across workers. They do not
add up to the server wait or establish a cause for all of its growth.
The GameTest Overworld remained a bounded FlatChunkGenerator with
synchronous writes enabled. No durability policy or spawn settings
were changed. This setup cannot establish production primary enrollment
or a performance comparison against a vanilla peer.

During generation the decimal allocation profile in
`owners-b495dc7/after/decimal.log` includes repeated position field
construction for biome jitter. Three axes with 1,024 distinct offsets
each exceed the existing 512 entries per axis. Compare every output
with the uncached position encoder. The third sweep on a signed
googolplex frame with page offset −1 gave these calling-thread results.

| Measurement | Allocated bytes | Elapsed ms |
|---|---:|---:|
| Original in `red.log` | 20,055,888 | 32.57 |
| Reused base residues in `budget-red.log` | 4,983,080 | 11.54 |
| Separate worker field hash and single correction in `budget-green.log` | 1,517,864 | 8.56 |

The regression enforces less than 3 MiB for the third sweep. The
single times are diagnostics. No FPS, generation wall time, live RAM
or disk comparison follows from this test. Keep P5.8 open.

The installed Minecraft BiomeAccess replay uses a compact numeric
generator in a signed googolplex frame at page offset 3. For each of
1,024 positions, compute all eight corners using the direct atlas
encoder outside the measurement. Call the installed getBiome hook and
check the actual source-cell selection exactly once per request.
Both implementations selected every expected cell on all three sweeps.
On sweep three c22fc23 allocated 18,422,720 bytes in 25.31 ms
(`biome-red.log`). D88 allocated 1,733,480 bytes in 7.08 ms
(`biome-green.log`). The test requires less than 8 MiB. Both processes
used the same G1, 320 MiB heap, selectors, fixtures and worker classpath.
The old process loaded ExactInteger and GenerationSeed compiled from
c22fc23 ahead of the new build. This exercises the biome hook with
a recording source. It excludes full chunk generation and rendering.

The 101-suite standalone JUnit run passed all 576 tests in `broad.log`
using the Gradle test worker classpath. The additional installed
consumer test above ran in a subsequent ten-test biome suite.
All 135 Python checks passed in `python.log`. P5.6 now requires the
seed, atlas and biome suites. The standard gate still requires all
its other tests and the full live server replay. See the
[signed restart and field comparison](phase5-coordinate-alignment.md#signed-position-seed-fields).

### Large coordinate copies

D89 covers P5.8 and P5.13. The test combines a local named origin,
a negative third and 70,000 alternating decimal digits into one
1,219,082-character command. Measure thread allocations from the
start of formatting through the end of paste, including the result,
with equality checked outside the interval. The regression requires
less than 48 MiB on the third pass and checks every restored position.

In `build/gates/phase5/restart/requirements/connections/copied-eb3b261/`
the focused G1 runs with a 320 MiB heap recorded these third passes.

| Version | Write bytes | Paste bytes | Total bytes |
|---|---:|---:|---:|
| eb3b261 in `red.log` | 13,385,840 | 54,220,544 | 67,606,384 |
| Binary comparison in `first.log` | 12,471,888 | 39,045,128 | 51,517,016 |
| Tail check in `thirds.log` | 12,471,712 | 36,607,184 | 49,078,896 |

The writer computes CRC32C directly on its private buffer. The strict
URL decoder validates the alphabet. Reject padding and re-encode the
partial final quantum to catch ignored low bits. Full triples have a
unique spelling. Compare the parsed components serialized once against
the input payload, require the writer's literal or compact choice and
reject trailing data. Tests include recomputed checksums for redundant
encodings, noncanonical true flags and unreduced fractions.

For a second comparison, run four independent JVMs in baseline,
candidate, candidate, baseline order. Use the same 320 MiB G1 heap,
two active processors, command and JVM classpath, with the eb3b261
CoordinateText classes first for the baseline. Check each result
against the original position and the baseline command bytes. Drop
eight warmups per process, keeping 16 observations per process.
`CopyBatch.java`, `batch.sh`, `batch.txt` and `batch.log` record this
local comparison. CPU and allocation cover the calling thread only.

| 32 measured copies and pastes per version | Median wall | p95 wall | Median CPU | Median bytes |
|---|---:|---:|---:|---:|
| eb3b261 | 63.29 ms | 89.00 ms | 62.26 ms | 67,606,056 |
| D89 | 50.02 ms | 50.80 ms | 49.10 ms | 49,078,736 |

This workload used 27.4% fewer allocated bytes and 21.0% less median
elapsed time. It excludes native selection latency and measures no
whole-client RSS, generation or frame times. See [independent X11
readback and server restarts](phase5-coordinate-alignment.md#signed-scaled-selections).

### Native ore floor queries

D90 (P5.6, P5.8 and P5.12) follows the D87 checkerboard profile.
In the compact tall window alone the sampled weight of
`LocalIntRefImpl` at OreFeature.generate was 270,554,816 bytes.
Evidence for this change lives in
`build/gates/phase5/restart/requirements/connections/ore-c3711f1/`.
The installed OreFeature class with MixinExtras 0.3.5 (`transform`)
and a worker with the 0.5.5 library from the review loader
(`modern.transform`) both construct five temporary local holders
per height query. The separate section-write hook still has two.
No loader, native code or dependency changed in production.

Pass the enclosing placement argument to the operation wrapper.
The existing exact-class and isolated-world checks still apply.
For the 1.20.1 OreFeatureConfig codec size s in [0,64], the Yarn
padding ceil((s/8+1)/2) equals integer division (s+23)/16.
The radius adds ceil(s/8). The first X and Z are the origin
minus that radius, the minimum Y is origin Y minus two minus
padding, and the horizontal extent is twice the radius.
Only a matching first column with an immutable native BlockPos
can use another primed in-bounds column to satisfy the test.
The other columns still use their own completed terrain or original
height. Subclasses of OreFeature keep their native calls. The
method retains the native scan and subsequent vein call, including
the ore host checks. A third-party transformation that independently
changes the search bounds inside the stock method has not been
certified. Test that combination before claiming support.

The fixture compares the actual arguments passed by Minecraft to
generateVeinPart against these calculations at every codec size
under both signs. An independent rejected scan visits all columns
in native order and checks the next random value after each attempt.
The allocation measure includes the dynamic world proxy and native
loop. It excludes registry bootstrap, world construction and the
checks after each scan. Keep the separate full voxel and live timing
requirements in GATES.md.

For an in-game diagnostic, launch two new 1.20.1 GameTest servers
sequentially with seed zero and the single checkerboard selector.
The first used c3711f1 classes and the second used the D90 build.
See `stock/`, `optimized/`, `before.sha`, `after.sha` and
`profile.log`. Both writers enabled the physical GPU and JFR profile,
with a 512 MiB heap and 32 MiB direct, 128 MiB metadata and 64 MiB
code caps. Observed minimum available memory after slab was 3,591 and
3,624 MiB under the 1,344 MiB D55 job limit.

| One full writer process | c3711f1 | D90 |
|---|---:|---:|
| Allocation samples | 16,959 | 17,675 |
| All sampled weight, decimal MB | 13,781.6 | 14,558.3 |
| Ore height stacks, MB | 100.3 | 96.4 |
| Height local holders, MB | 48.2 | 0 sampled |
| Height argument arrays, MB | 52.1 | 96.4 |
| Vein stacks, MB | 1,400.8 | 1,211.1 |
| Maximum heap used after GC, bytes | 535,061,216 | 534,751,272 |
| Sum of GC pauses, ms | 3,664 | 3,826 |
| Startup backlog, ms | 2,051 | 2,217 |
| BoardAtlas login through writer receipt, seconds | 14 | 15 |

`OreProfile.java` classifies the first OreFeature frame in each JFR
allocation sample. It distinguishes the vein and host methods from
generate and the height wrapper. Stack truncation, sampling and
unrelated startup and shutdown work limit these totals. Login and
writer timestamps have one-second resolution. The two writers passed,
but the overall allocation, GC and elapsed results do not demonstrate
a gameplay improvement. The original operation still receives its
argument array for compatibility with chained hooks. Keep D34, D53
and D57 open and repeat against vanilla with actual process RSS.

For the rejected scan, `budget-red.log` records 37,495,680 bytes
on pass three with the original hook. The first candidate recorded
8,177,280 bytes (`first.log`). With the full compiled test suite
the JVM eliminated all measured pass-three allocations in both
`compiled.log` and `newer.log`. This variability motivated a control
with escape analysis disabled. Use the original independent scan
fixture for both JVMs and compile the original hook and enclosing
class from c3711f1 ahead of the candidate classpath for the baseline.
The third pass went from 57,493,376 bytes to 19,997,696 bytes
(`escape.log`), exactly 184 to 64 bytes per query. This isolates
the five removed holders. An allocation counter in this experiment
does not measure retained heap.

Five focused JUnit suites passed 32 cases each on the pinned 0.3.5
and the isolated 0.5.5 MixinExtras classpaths. The transformed
classes retained both local holders around section writes, and none
in the height loop (`compiled.dump` and `newer.dump`). These were
worker classpath checks, not complete modpack runs. The production
JAR SHA-256 is
`a952aa6c4a119139833cf3143255155b4ea679c8617c53d5aa3413f64dabbb79`.
The storage-only replay `packaged-storage-1k3colqo/` retrieved all
36 records from published 5.7.8 in each of two readers. It detected
the withheld region and retained all 91 original and 93 copy hashes.
See the [reopened column comparison](phase5-worldgen.md#reopened-checkerboard-columns).

The standalone Gradle-classpath replay passed 592 Java cases in
103 suites (`broad.log`) with no skips. That worker measured
19,997,696 bytes on pass three. All 139 Python cases passed in
`python-final.log`. These results do not include a new paired vanilla
performance matrix or the complete multi-world GameTest selector.

### Mixed terrain seams

D91 follows the D90 checkerboard writer. Between the BoardAtlas login
and save markers, JFR attributed 125,416,288 sampled bytes to axis
records and 116,246,488 to arrays at the single-contributor return
of `VerticalTerrain.computeAxes`. The total for that interval was
4,127,630,288 bytes. A blended X still constructed descriptors for
interior Y and Z. The previous aligned tables also missed off-grid
climate queries.

Split each bounded total by Euclidean division before shifting the low
border into its left neighbor. This avoids overflowing an int at either
extreme. In the first contributor's local frame the blend begins strictly
above 1,048,576 − 2,048. Subtract one tile for the second contributor.
The weight table holds 4,096 doubles (32 KiB payload). The two endpoints
use one sample each. Keep X, Y, Z iteration and weight multiplication
order. Seed keys, the interior fast path and the GPU interface stay
unchanged. No world data enters the table.

Evidence is in `build/gates/phase5/restart/requirements/connections/veins-1c9e0b7/`.
In `red.log` the new 4,096-point test measured 631 bytes per point.
In `green.log` all 12 tests passed with 262,144 bytes for the same
points, or 64 bytes each. The independent material test checks 12,291
raw results over three axes including endpoints. In separate Java 17
processes `Compare.java` wrote identical 9,130,176-byte streams for
1c9e0b7 and D91. Compare raw density, material, material-only and
climate bits on signed seams at offsets from −2 to +2 tiles, integer
extremes and both signs of 2^(10^100), including gapped grid seeds and
both identity policies. Both files have SHA-256
`267db7b30fdd0194a4f62cf490297dad62499c550b9583debcf4b4b76c78fef3`.

In `warm.log`, use two JVMs per version in candidate, baseline,
baseline, candidate order with Serial GC, 192 MiB heaps and two
active processors. Each alternates grid and block samples in batches
of 32,768 points, with 28 warmups and 30 measured batches per mode
per JVM. Compare the 60 elapsed times per mode and version. All sums
agreed within each mode.

| Mixed seam workload | Old bytes/point | New bytes/point | Old median ms | New median ms |
|---|---:|---:|---:|---:|
| Eight-block grid | 400 | 64 | 16.605 | 17.124 |
| Every block | 631 | 64 | 17.283 | 17.052 |

Grid time rose 3.1% while per-block time fell 1.3%. This allocation
change still needs timing work. These are local measurements without
a vanilla process, RSS comparison, rendering or disk workload.

The candidate passed 594 cases from 103 suites in one JUnit worker
(`broad.log`) and 140 Python tests (`python-final.log`). This was a
focused class list. The packaged 5.7.8 storage replay used candidate
`ac422431cb8d841bb90f47cc6586d021a1009de41a007421e9734596524c741c`
and preserved 91 original and 93 copied files across two reader
restarts, matched 36 records per restart and detected the missing
End region (`storage.log`). Storage only.

The JFR candidate was refused at D55 admission (`record-refused/`).
In a separate process-level diagnostic the direct checkerboard writer
ran on 480 MiB heap, 64 MiB direct buffers, 128 MiB metadata and 48 MiB
code. It finished in 88.37 s with 303.52 CPU seconds, 870,088 KiB peak
RSS and 525,488/99,456 input/output block counts (`candidate/write.time`).
These are child usage counters, not device transfer bytes. Login to
writer marker took about 14 seconds. Startup backlog was 2,551 ms.
The heap, code cap and profiling settings differ from D90.

The [tagged dimension](phase5-worldgen.md#d91-seam-and-clipboard-replay)
writer used a different heap and direct buffer budget. The additional
child counters in `candidate/verify.time`, `tagged/write.time` and
`tagged/verify.time` are diagnostic only.

| Process | Elapsed s | CPU s | Peak RSS KiB | Input / output blocks |
|---|---:|---:|---:|---:|
| Direct reader | 45.45 | 179.32 | 725,108 | 319,096 / 58,784 |
| Tagged writer | 88.66 | 325.36 | 875,048 | 460,656 / 100,200 |
| Tagged reader | 45.80 | 186.19 | 723,280 | 279,712 / 54,872 |

No paired client measurements were collected in D91. D34, D53 and
D57 remain open.

### Private feature bands

D92 investigates overlapping reads in the D90 `optimized/writer.jfr`
CPU and allocation samples. In the stacks through `Field.point`, the
three largest execution groups all came through `OreGeometry.block`
and `OreRegion.base` (108, 97 and 95 samples). Height queries and
exposed floors also reach this grid. See `Owners.java` and `owners.log`
under `build/gates/phase5/restart/requirements/connections/columns-e008067/`.

Each of nine owners can probe a further chunk in each horizontal
direction. At an eight-block stride, the union spans 11 by 11 lattice
points per row. Inside one sequential band sweep the generation
context, height range and immutable host terrain are fixed. Place one
origin at the northwest corner and allocate strips of samples only
when queried. Grid coordinates differ from the old offsets by whole
chunks, preserving interpolation weights and biome quart alignment.
The original frame still determines tile seeds.

Parallel tasks and the later dependent sweep each own their own
geometry. A completed contribution contains only its existing output.
The cache and waiting workers never receive a field or its mutable cell
cursor. Owner random streams, height queries, registration, block writes,
tick order and publication remain independent. A wider biome read uses
the original sampler. A window with sky island tables keeps each shape
cache local to its 16 by 16 column. GPU preparation and the chunk's
flat point array remain separate.

The red control used the old per-column constructor behind the test
interface and allocated 764,680 bytes for a nine-owner sweep. The
first trial used 125,792. Both found 7,046 solid blocks. The controlled
worker in `band-meter.log` alternated independent, shared, shared,
independent sweeps using the same JVM and seed. Each group discarded
12 warmups then measured ten sweeps per implementation. Each owner
queries all nine columns with 22 rows and four sample positions per
row. Each pair matched the solid count.

| Owners | Independent median ms | Shared median ms | Independent bytes | Shared bytes |
|---|---:|---:|---:|---:|
| 1 | 8.393 | 5.159 | 85,032 | 51,440 |
| 3 | 6.607 | 2.474 | 255,096 | 80,336 |
| 9 | 18.313 | 3.354 | 765,288 | 125,744 |

The one-owner group ran first and includes JVM warmup effects. Compare
within rows only. This deliberately exercises overlap. It does not
predict the number of cache misses or touched columns in a live world.
The scalar grid timing loss from D91 remains a separate measurement.

The full 104-suite selection in `broad.log` passed 596 cases, with
125,744 bytes for the allocation test. `python.log` covers 141 cases.
This worker uses the development classpath. The packaged JAR has
SHA-256 `abd190131496d143b4fa25ba9863634ea92763caa0badab8a31b84508b985994`.
The isolated before-save and restart checks use real Fabric GameTest
servers with development classes, distinct from the packaged replay.

D55 admitted four isolated processes with four active processors, 108
MiB metadata and 24 MiB code per JVM. The two writers used 448 MiB
heaps. Readers used 416 MiB. All used 12 MiB direct buffers except the
tagged writer, which used 8 MiB after the 12 MiB job was refused at
admission (`tagged-refused/`). Minimum available RAM after slab was
3,439 MiB. See the individual write and verify logs and time files.

| Process | Elapsed s | CPU s | Peak RSS KiB | Input / output blocks | Startup backlog ticks |
|---|---:|---:|---:|---:|---:|
| Direct writer | 93.44 | 303.41 | 806,256 | 394,504 / 99,688 | 50 |
| Direct reader | 51.97 | 167.96 | 703,836 | 239,112 / 57,400 | 44 |
| Tagged writer | 112.92 | 319.29 | 794,624 | 472,920 / 100,448 | 49 |
| Tagged reader | 48.76 | 172.24 | 702,696 | 291,336 / 54,952 | 42 |

These measurements include startup and shutdown. D91 used different
process limits and did not capture the edited chunks before save.
No matched vanilla or gameplay timing result follows from these data.

## Native ring searches

D93 traced 1,362,236,896 bytes of JFR allocation sample weight
at NoiseValuePoint.getNoiseValueList through BiomeSource.locateBiome
to StructurePlacementCalculator.method_46698. This was in the D90
checkerboard writer (`connections/ore-c3711f1/optimized/writer.jfr`).
The sample weight estimates temporary allocation across a server
with many fixture dimensions. It does not measure live heap or prove
the cause of a particular slow tick. See
[the native placement contract](phase5-worldgen.md#d93-native-ring-demand).

In `connections/climate-f18e9b6/`, Owners.java and owners.log retain
the caller analysis. RingMeter.java, measure.sh, meter.log and summary.log
compare one native 128-candidate placement with the same explicit
plains preference, Overworld sampler and seed 12345. Run six alternating
pairs in a Fabric test worker with two active processors, Serial GC
and 224 MiB heap. Discard the first pair. Sum ThreadMXBean allocated
bytes for live threads at each boundary. Background allocation and
threads entering or leaving the sample can affect these totals.
Check the full ordered result in each pair. Medians over five pairs:

| Work completed | Elapsed | Allocated bytes |
|---|---:|---:|
| Eager calculator including wait for all positions | 5,062.752 ms | 46,636,280 |
| Logical calculator with metadata lookup only | 0.121 ms | 2,144 |
| Subsequent first native request on that calculator | 5,066.030 ms | 46,634,696 |

The eager measurement includes joining the asynchronous work to
capture its cost. Vanilla startup can overlap that work. A dimension
that never reads the native position list can avoid this search.
When both paths eventually request the list, total medians including
measurement overhead were 5,062.790 and 5,066.149 ms, with 46,636,472
and 46,636,840 bytes respectively. No speedup for that case. Measure
first-use stalls, startup, RSS, CPU and I/O separately on matched
worlds. The D34 comparison, 60 FPS and generation targets remain open.

The full 384 MiB server and a separate reduced 308 MiB diagnostic
exhausted heap preparing spawn. Neither reached genNativeRingDemand.
Do not replace the installed-tag check with the explicit-biome unit.
The compiled JAR from single.log has SHA-256
`42c75e38004ddc2e129a82375a8e1578bc44341c4978ce4519eba5b40bcc5a2f`.

All 168 cases from 24 affected suites passed together on a 256 MiB
Serial GC heap (`affected.log`, 410.848 s). At 181 s the old generation
was 99% full and the VM thread had consumed 137.5 CPU seconds. The
130 s and 181 s samples show radix resizing and complementation in
the diagonal stronghold oracle. Keep this memory pressure distinct
from the cost of native biome sampling. All 142 Python tests passed.
M2 and M4 through M8 passed individually. The packaged D93 reader
reopened all 36 records twice from the 5.7.8 writer, detected the
missing region and preserved all 91 original and 93 copied files
(`packaged-storage-6lj3lx71/`).

## D102 compact region lookups

Both fresh terrain probes and stored edits pass through
`LogicalChunkKey.regionAddress` and `RegionColdStore`. A request for
a different slot in the same region used to rebuild the path before
consulting the open index. On empty terrain each lookup also tried
to open a missing directory and then checked that it was absent.

For dense coordinates and width 2^k, arithmetic right shift gives
the floor quotient on both signs. The low k bits give the Euclidean
offset. Extract a whole word only when it fits exactly. Otherwise
mask the arbitrary-precision input before extracting the bounded
offset. Keep paged, compact decimal, named chart and other divisor
paths unchanged. The independent tests use positive modulo and divide
the remaining multiple. They cover 4,030 combinations of sign, shift,
offset and magnitude through the 4,096-bit transition.

Only the compact pager reuses paths. Each synchronized store has seven
weak route references. A hash selects a hint. A full region comparison
including dimension, both axes and slab authorizes reuse. The bounded
open-index LRU still handles dirty admission, eviction and body identity.
The compact routes for the decimal and radix constructions of 10^4120
share their edit through restart. Preserve the two original legacy
path spellings when opening an older store.

The pager owns an exclusive writer lock throughout this optimization.
Only a confirmed missing directory can start a short run of fast
negative probes. Any publication attempt revokes all such runs before
writing, even if the write later fails. Close and explicit path inspection
revoke them too. Each fast lookup probes for appearance, then the store
confirms absence again after at most 31 fast lookups. A positive probe
immediately triggers the full scan. An indeterminate initial probe
also falls through to the scan. No missing slot, body or owner inside
an existing bucket earns this shortcut. The exclusive writer contract
matters here. A second process changing the files outside the lock
during an access error could evade the early appearance check.
No write may take the shortcut.

### D102 measurements

Evidence in `build/gates/phase5/restart/requirements/connections/routes-dc2fcc8/`.
On Java 17 the ordinary 32,768-split scan fell from 24,897,536 to
5,348,224 allocated bytes. In the 4,096-probe scans the last measured
missing and resident allocations were 35,574,704 and 17,281,024 bytes
before, then 1,977,344 and 1,693,696 bytes after. See `red.log` and
`final.log`. The single-route trial (`hint1.log`) regressed on the
shuffled ordinary grid from 36.81 to 69.97 ms. Retain the shuffled
regression in P5.1.

`RegionBatch.java` writes every seventh slot in the two diagonal
quadrants where the signs match, then reopens and verifies every
payload. A scan checks all four quadrants against the independent
presence bitmap. Row order uses step 1. The permutation uses step
1,301 modulo the number of keys. Use 64×64 chunks at zero and 16×16
at each signed googolplex P = 10^(10^100). X and Z have opposite
origins, with the X origin also used for the storage slab.

In `old2.log`, `final1.log`, `final2.log` and `old3.log` the four
separate JVMs produced identical 55,296-byte presence traces
(SHA-256 `ba680480d5ff5845edd4295fd6e5d41e11d7dcf165cd5821b22f8860df16bd22`).
Medians across passes three through six of both JVMs per version
appear in `summary.log`. CPU time and allocated bytes cover the
calling thread. Elapsed times include pauses. These are compact
pager probes on a 120 MiB heap.

| Origin | Order | Bytes before / after | CPU ms before / after | Elapsed ms before / after |
|---|---|---:|---:|---:|
| 0 | Row | 20,821,408 / 1,479,200 | 43.27 / 7.43 | 45.27 / 7.50 |
| 0 | Permuted | 19,717,120 / 1,479,168 | 36.29 / 6.63 | 36.90 / 6.72 |
| P | Row | 5,771,264 / 3,166,608 | 11.16 / 4.95 | 11.35 / 5.06 |
| P | Permuted | 5,771,264 / 3,166,304 | 9.40 / 3.80 | 9.54 / 3.85 |
| −P | Row | 5,781,504 / 3,166,304 | 10.04 / 2.55 | 10.26 / 2.58 |
| −P | Permuted | 5,774,368 / 3,166,304 | 9.59 / 2.32 | 10.09 / 2.35 |

### D102 independent consumers

The private X11 replay passed 52 previous receipt sets, 192 signed
owner reads, 1,088 signed diagonal reads and both End fixtures with
the new grid splitter (`final-x11.log`). The new tests cover equal Java
hashes within one forced bucket, wrong file type, orphaned body, a
neighboring slab published after a miss and distinct column ownership.

The isolated production diagnostic has SHA-256
`6287af7c377e48df423bcf85ab5b08c6be654b3996ac12a1911457502ec974b6`.
TinyRemapper 0.10.3 remapped the named archive. All prior GridMath and
RegionColdStore family entries matched the D101 package before replacing
these classes and adding the weak hint class. Every other entry was
retained. Archive integrity, jar-clean, palette-refmap and density-remap
passed. In `build/gates/phase5/packaged-storage-m7t66i1x/` all 36 published
5.7.8 payloads matched twice, the withheld region was detected, and
the 91 original and 93 copied hashes were preserved. The separate
signed stores retained all 48 records in each direction.

These results cover exact arithmetic, private clipboard selections
and storage. Rerun on the normal Gradle package and repeat live travel,
FULL generation, actual reloads and matched vanilla CPU, RSS and disk
measurements before acceptance.

### D102 compact crash replay

The original P2.3 crash scenario uses legacy paths. The new
`scripts/crash_fuzz.py --compact --jobs 1 --cases 1000` mode retains
the randomized operations, writer kills, tail damage and old-or-new
model. Both JVMs must identify their compact store. Preserve the
original legacy result separately. Within the 16 keys, six hot slots
share a signed slab, two use the same horizontal location in the
unscoped column and opposite slab, and eight use signed googolplex
coordinates with slab indices at ±2^7, ±2^15, ±2^23 and ±2^31.
The worker reports a path for tail injection only when a committed
append floor exists. Recovery must allow a subsequent durable write
and a second reopen.

The named scout passed eight cases. The isolated JAR passed four
compact cases and eight legacy controls. These overlap the full seed
schedule. In `compact1000/` the 72 MiB writer and verifier ran one at
a time. The supervisor stopped this launch on its extra safety margin
during case 639. All **639 completed cases** from seed 20261028 to
20261666 passed their data checks, with 559 reported kill requests,
258 in-flight operations and 198 damaged tails. D103 found two of those
requests followed DONE. This run did not record writer exit statuses. Sixteen verifiers recovered the complete newer value.
See `compact1000.log`, `compact1000/cases.jsonl` and `interrupted.log`.
The independent receipt check returned 2 for incomplete coverage.
Preserve the interrupted directory. The first unverified seed is
20261667. The partial run does not pass the 1,000-case requirement.

### D102 focused validation

`final.log` passed 144 tests across 19 suites, including resident
and missing-region scans and the forced hash and bucket collision.
The signed quotient oracle was then strengthened from a second shift
to independent subtraction and division. `isolated-grid.log` passed
all ten grid tests directly against the diagnostic JAR on a 10 MiB
interpreted heap. This includes all 4,030 signed combinations. The
counts overlap. M2 and M5–M8 passed individually and `selector.log`
verified the additional P5.1 suite requirement. The full Python suite,
uninterrupted compact crash run and normal Gradle replays remain open.

## D103 crash outcomes

Evidence under `build/gates/phase5/restart/requirements/connections/recovery-f588c16/`.
The old driver counted a kill as soon as it called the process API.
A writer sends B before each operation and A after completing it, then
waits for the driver. After 80 acknowledged writes it closes the pager
and sends DONE. The old line sampler also selected line 161, by which
time the writer had already closed. This affected seeds 20261270 and
20261283 in D102. Only 557 of the 559 requests selected an operation.
No writer exit statuses survived, so the number of confirmed deaths
cannot be reconstructed. Keep the original receipts and driver under
`routes-dc2fcc8/` and restart the corrected schedule at 20261028.

The driver now samples the same schedule but only interrupts on B or A.
A selected kill requires a SIGKILL exit. A timeout always fails. A clean
completion requires every acknowledgement, DONE and exit zero. The
driver records each case before advancing to the next in serial mode.
Never damage bytes below the append floor or follow a reported path
outside that case. The verifier must report exactly one success for the
expected layout and may only report a newer value for an outstanding
write. Full runs require Linux, both kill positions and actual tail
damage. Synthetic tail damage cannot simulate loss of the kernel cache.

The old driver failed 13 assertions in five tests in `red.log`.
The first five passed in `green.log`. With the additional real process
control and extra verifier output, six of seven passed in `control.log`.
The verifier had accepted a valid first line followed by FAIL. The
current driver checks the complete response, and a new eighth test
requires meaningful fault coverage. D55 declined the eight-test replay
in `confirm-resumed.log`. This admission refusal left the repaired driver unvalidated at f588c16.

### Two complete recovery runs at 0b6a863

The original interrupted D102 transcript stays separate. Both D103 runs
started at seed 20261028, with 80 operations per seed. The normal build
at de3e00d supplied the classes. Only test scripts changed through 0b6a863.
The driver and compiled spatial, pager and crash fixture digests matched
before, between and after the runs. Evidence is under
`build/gates/phase5/restart/requirements/connections/resume-de3e00d/`.
Use `recovery-inputs.sha256`, `controls.log`, `compact1000.log`,
`legacy1000.log`, both archived JSON summaries and `independent-1000.log`.
Java 17 ran with Serial GC, two active processors, 24 MiB reserved code
cache, 256 MiB per JVM and exit on OOM. Run each command separately
through D55 with a 640 MiB peak after building testClasses. No concurrent
JVMs. The block below omits the supervisor.

```sh
python3 scripts/crash_fuzz.py --no-build --jobs 1 --cases 1000 --compact
python3 scripts/crash_fuzz.py --no-build --jobs 1 --cases 1000
```

| Layout | Passed | Killed during write | Killed after ACK | Clean exit | Damaged tails | Complete newer values | Seconds |
|---|---:|---:|---:|---:|---:|---:|---:|
| Compact | 1000 | 417 | 449 | 134 | 320 | 23 | 1069.2 |
| Legacy | 1000 | 417 | 449 | 134 | 315 | 24 | 911.8 |

The separate audit regenerated each selected protocol event from the
seed. All ordinals, exits, ACKs, outstanding slots, damage eligibility,
layout replies and counts matched. Seeds 20261270 and 20261283 finished
cleanly on both layouts. The compact writer also identifies its layout.
Each verifier reopened the store, checked every slot against the complete
acknowledged model or the one allowed outstanding operation, wrote and
flushed a new marker, closed and reopened to read it. Receipt hashes
under `build/` are

- `unbound-crashfuzz-fsen_a4h/cases.jsonl` — `d57a07f89d7fab73296fb33e5c5b6192039e2b7463302a825438d1d346166880`
- `unbound-crashfuzz-78jecvtl/cases.jsonl` — `fd07e5342dec0cca7c43df830809de3ce7fe081f65ddc3914a2ff6ceae2bd8ce`

In SYNC mode the compact store checks the full owner and reserves a
new descriptor by forcing a temporary file, renaming it atomically and
attempting a directory sync. First body creation similarly forces the
header and first record before rename. Append truncates a rejected tail,
writes the complete checksummed record, forces the channel, then updates
the index. Last-slot deletion removes the file and requests a directory
sync. Even seeds write through. Odd seeds flush the warm tier before
each ACK. A process kill preserves kernel caches. Directory sync is best
effort, and these tests do not inject a cut at each filesystem operation,
loss of parent directory updates, short writes or power loss. Keep those
failure modes separate from the two process-recovery results. No policy
or storage interpretation changed.

## January 1 Amplified control

A1 and A2 of the numerical continuity brief. The question at 0b6a863
was whether 1/1 noise calls still dominate ordinary work and 7/3
requests still account for the ten worst stalls. A different grouping
would change the priority. All paths below are relative to
`build/gates/phase5/research/0b6a863/generation/`. The packaged
digest is the de3e00d digest recorded in the alignment audit. The
measurement ran the development classes exported by Loom. See
`host-before.log`, `hardware.log`, `control.txt`, `solo.py`, `summary.py`
and the per-lifetime command and classpath files. The AMD Custom APU
0405 reported eight processors, performance governor, automatic GPU
power level and 15 W cap. Temurin 17.0.21.1, low-memory G1 and 3 GiB
maximum in each fresh JVM. No claim of identical thermal conditions.

The 7,168 MiB paired job was refused before launch. Independent runs
at 5,120 MiB peak ran serially on separate roots. Use these to rank
work only. Each ran seed 0, Amplified 8/5, 16 warmups and 200 measured
contiguous FULL requests, then a fresh JVM reloading the same targets.
All six lifetimes passed the solo checks, with distinct processes,
matching fixed targets, settings, heaps and source manifest. No
generation on reload. No alternating pairs or rendered clients.
UNBOUND used 4,064 rows and compact v4 storage. Vanilla used 384 rows.
Both UNBOUND writers observed 228 GPU terrain columns and up to three
private generation workers during measured requests.

| Solo process | Median / p95 / mean / max ms | CPU ns | p95 RSS bytes | I/O bytes | High water through final ACK KiB |
|---|---|---:|---:|---:|---:|
| vanilla-plain-04a_xxqw | 53.973 / 110.415 / 61.344 / 247.369 | 28040000000 | 828112896 | 10772480 | 1002968 |
| unbound-plain-_e3xzbeu | 105.191 / 270.058 / 130.814 / 388.049 | 67200000000 | 1212424192 | 5750784 | 1184064 |
| unbound-profile-s36374ip | 113.393 / 301.222 / 137.806 / 412.092 | 66900000000 | 1074671616 | 15589376 | 1049484 |
| Vanilla reload | 0.979 / 1.752 / 3.280 / 281.807 | — | — | — | 951284 |
| UNBOUND reload | 29.686 / 213.815 / 63.206 / 446.789 | — | — | — | 1255596 |
| Profiled reload | 31.601 / 216.274 / 65.658 / 411.065 | — | — | — | 963588 |

The adjacent unprofiled observations differ by 51.218 / 159.643 /
69.470 ms, 39.16 CPU seconds and 384,311,296 bytes of p95 RSS.
Physical I/O was lower. Timing tails, CPU and RAM remain priorities.
Profiling coincided with +8.202 ms median, +31.164 ms p95 and lower
RSS. This one repetition cannot isolate instrumentation cost or
establish an improvement. In particular, the profiled I/O includes
diagnostic output.

| Private / public | Count | Slowest ten | Median / p95 / mean ms | CPU s |
|---|---:|---:|---|---:|
| 1/1 | 142 | 0 | 96.24 / 165.45 / 104.47 | 34.78 |
| 2/1 | 19 | 0 | 129.11 / 170.35 / 132.97 | 4.11 |
| 3/1 | 25 | 0 | 170.68 / 252.54 / 176.22 | 8.37 |
| 7/3 | 14 | 10 | 305.68 / 388.05 / 314.03 | 19.94 |

The two hypotheses held on this route. The slowest requests were
0, 1, 2, 44, 4, 3, 64, 24, 104 and 144 in descending order. See
`summary.log`, both cost CSVs and `requests.tsv` for individual rows.
Profiling moved one request from 2/1 to 3/1. Count categories separately
per run. Do not sum RSS percentiles.

`Probe.java` buckets JFR events by event start within grant to ACK,
including intervening control work. `sample-write.log` shows estimated
allocation weight of 10,502,419,280 bytes, with 6,078,003,880 in 142
ordinary requests and 2,111,237,352 in fourteen 7/3 requests. 405
collections recorded 802 ms of pauses. The first Minecraft or UNBOUND
stack frame was OreFeature.generateVeinPart for 307 of 3,007 execution
samples and 1,961,367,560 weighted bytes. Reload recorded 426 ms
of pauses across 173 collections. LightStorage.getLightSection led
with 205 of 973 execution samples. Neither is a causal speedup bound.

The profiled writer's post-collection histogram totals 419,078,896
live bytes, including 85,019,368 in long arrays and 70,650,528 in byte
arrays. NMT before that collection reported 872,670 KiB committed.
Reload gave 365,855,640 live bytes and 769,065 KiB committed. JVM
commit, kernel RSS, class counts and churn measure different things.
Next classify array ownership and sharing before choosing a snapshot
representation. Trace vein and lighting dependencies separately.
First retainers, per-stage waits, GC CPU, GPU transfers, sustained
play, frame presentation, thermal repeats and the remaining profiles
and distances still need evidence. P5.8 and D57 remain open.

## First referrers at 842fa04

A2 continued on the charged TREE build. Check whether the earlier
66.79 MiB of 256-word packed arrays still dominate, and identify what
would remain even after a perfect reduction in this category. The
diagnostic lives in `build/gates/phase5/research/d368ab0/first-owners/`.
The folder names the parent used during preparation. The four actual
`profile.json` receipts identify 842fa04. The remapped artifact hash
is recorded in [D108](phase5-coordinate-alignment.md#charged-candidate-replays).
No instrumentation entered the shipped JAR.

Zig 0.17.1 and JVMTI counted 16 fixture arrays occupying 449,664 bytes.
At the last FULL request in each lifetime the separate GameTest overlay
forced a collection, tagged each nonempty long or byte array on first
reference, then attributed the body to the immediate referrer class.
A shared body counts once. First reference cannot prove exclusive
ownership or distinguish a live section from a snapshot of the same
type. `fixture.sh`, `solo.py`, `summary.py`, `referrers.py`, `audit.log`
and `counts.log` retain the procedure and results. The initial line
reader failed on interleaved Java logging. The follow-up removes only
timestamped server log entries and requires exactly one parsed row per
original tag. No input log was edited.

| Nonempty array bytes | Vanilla write | UNBOUND write | Vanilla reload | UNBOUND reload |
|---|---:|---:|---:|---:|
| PackedIntegerArray, length 256 | 6,654,336 | 24,623,520 | 6,990,768 | 2,064 |
| PackedIntegerArray, other | 3,303,528 | 5,719,864 | 3,784,712 | 4,237,680 |
| SectionWordStorage, all | 0 | 14,204,440 | 0 | 20,794,144 |
| ChunkNibbleArray, length 2,048 | 4,910,256 | 11,329,296 | 4,945,344 | 23,094,096 |
| All first referrers including the above | 71,536,408 | 154,185,560 | 69,238,568 | 139,248,136 |

UNBOUND retained 78.82 MiB more byte and long arrays during generation
and 66.77 MiB more after reload. The packed 256-word plus dictionary
gap during generation was 30.68 MiB. After reload lighting alone
accounted for a 17.31 MiB gap. The previous packed-array figure would
overstate the present opportunity. The next C1 trial should inventory
actual section word distributions and classify snapshot versus live
ownership before trying a new encoding. For C3 verify predictions in
shadow mode before skipping any light solve. Investigate resident heap,
GC variation and native buffers outside these categories independently.

### Separate uninstrumented replays

The A2 launches used one process at a time, as in the January control.
Each of eight lifetimes completed all 216 requests with the same fixed
seed, targets and settings. The two heap-walk processes per implementation
used fresh disposable worlds and their own reloads. Keep their timing
separate. The plain observations below come from `unbound-plain-_r463j5t`
and `vanilla-plain-lv2tu8fx`. The plain UNBOUND run again recorded
228 GPU terrain columns and up to three private workers. The 142
one-private/one-public requests accounted for 31.13 CPU seconds. All
ten slowest requests belonged to the fourteen 7/3 requests, consuming
21.97 CPU seconds together. See `solo-cost.csv`.

| Solo observation | Median / p95 / mean / max ms | CPU ns | p95 RSS bytes | I/O bytes | High water through final ACK KiB |
|---|---|---:|---:|---:|---:|
| Vanilla | 52.514 / 106.204 / 58.978 / 259.994 | 27300000000 | 1085509632 | 11706368 | 1060124 |
| UNBOUND | 106.380 / 280.484 / 132.874 / 493.755 | 64410000000 | 1003687936 | 5976064 | 1082592 |
| Vanilla reload | 0.993 / 4.485 / 4.271 / 171.888 | — | — | — | 812696 |
| UNBOUND reload | 30.525 / 223.250 / 66.251 / 325.387 | — | — | — | 878092 |

The median difference was 53.866 ms. The p95 and mean differences
were 174.280 and 73.896 ms. CPU was 37.11 seconds higher. I/O was
lower. Process p95 RSS was 78.03 MiB lower here, while high water
was higher. The previous solo launches had the opposite p95 outcome.
Do not average them or attribute this reversal to coordinate parsing.
Keep D53 open pending the matched matrix. These servers cannot measure
the player's first presented frame or stable FPS.

### Gameplay follow-up on 842fa04

The same charged production implementation passed P5.3 in
`run-xy8xi7tq/`, P5.7 in `run-rnz_jlvq/` and P5.6 in `run-5dpr14qx/`.
Each isolated server used D55 with a 4,608 MiB peak estimate. The
respective highest backlog warnings were 4,136 ms, 13,648 ms and
2,918 ms. Each dimension produced 1,000 fresh FULL pairs and completed
two 1,024-cell checksum passes. Both translated Nether plans matched
all 91 assignments and each other. These observations supplement the
[other individual D108 checks](phase5-coordinate-alignment.md#charged-candidate-replays).
Each invocation printed

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

No current aggregate receipt exists. P5.8 and the pending P5.10–13
commands still prevent Phase 5 completion. Keep the fresh D43 review
and acceptance record pending.

### C1 sparse private sections at 842fa04

The question was how much of A2's excess could be removed by changing
four-bit snapshot bodies alone. The 3 GiB probe was refused by D55.
A separate inventory with a 2 GiB heap and 4,608 MiB whole-job estimate
completed 16 warmups and 200 targets each on write and reload, using
the Amplified 8/5 seed-zero route. Discard timing and process comparisons
from this job. See `build/gates/phase5/research/842fa04/snapshot/`,
including `inventory.py`, `inventory-only-_ehp15e6`, `SnapshotRead.java`,
`snapshots.c`, `sparse.py` and `compare.log`.

After the last write-side FULL request, a collection and JVMTI walk found
346 retained snapshots with 8,304 sections. Exclude 5,251 singular, 160
five-bit and 63 six-bit bodies. Of 2,830 four-bit references, ten were
aliases. The 2,820 unique arrays comprised 1,792 dense and 1,028 dictionary
bodies. Read them without forcing the dictionary to expand. The independent
decoder matched all 721,920 words and 11,550,720 palette indices. Thirteen
synthetic cases passed and a missing exception was detected. Reload had
zero retained snapshots at this barrier and gives no savings estimate.

Store a modal word plus four 64-bit masks and exceptions in position order,
or one word for the 104 uniform bodies. With 16 bytes per array and free
dispatch metadata this beats 2,359 bodies, costs more for 455 and ties six.
Always using it takes 2,864,872 bytes against 4,282,816 today. Taking the
smaller encoding for each body takes 2,712,296 bytes. That optimistic
1,570,520-byte reduction is under 2% of the separate A2 array gap in scale.
Reject promotion on this route. Sharing with live sections could further
reduce real savings. No live mutation, packet, eviction or process benefit
has been established. Keep D81 intact and test C2 sampler reuse separately.

### C2 strip reuse at 0888b27

Test a two-row cache per touched strip, then a fully materialized tile.
Require no increase in terrain samples for the same order of reads.
Use the shared D92 implementation as control. The evidence is in
`build/gates/phase5/research/0888b27/strips/`. The first standalone
launch lacked Fabric access widening and failed during registry setup.
The Java 17 Fabric rerun used the normal test classpath. See `sources`,
`overlay.diff`, `run.sh`, `StripTrace.java`, `fabric.log`, `replay.py`
and `replay.log`. No profiler hook entered production.

For each owner, sample nine Nether columns from −408 through −240 in
eight-block steps at four horizontal positions per row. Repeat with
owner order reversed and rows permuted by stride seven modulo 22.
The 12 sweeps matched all 41,184 block states against independent
chunk-local samplers. The nine-owner sweeps each found 7,046 solid
blocks. Record the order of 329,472 corner reads and the raw bits of
all three doubles. Check each repeated corner against the first value.
Record first and last consumer per corner in the CSVs under `fabric/`.

| Owners | Strips | D92 samples | Two rows forward | Two rows stride 7 | Full tile | Peak needed between first and last read |
|---|---:|---:|---:|---:|---:|---:|
| 1 | 49 | 1,127 | 1,863 | 3,564 | 2,904 | 211–232 |
| 3 | 77 | 1,771 | 5,589 | 10,692 | 2,904 | 851–943 |
| 9 | 121 | 2,783 | 16,767 | 32,076 | 2,904 | 1,495–1,587 |

The shadow cache kept even and odd row tags independently per strip.
Reverse owner order gave the same counts. Two rows hold at most 242
points across all strips. The working set for three and nine owners
exceeds that capacity even with perfect knowledge of future reads.
The eager 11 × 11 × 24 tile computes an unused row here and unused
strips in smaller sweeps. Reject both before changing production.
This says nothing about a lazy flat tile or routes with different
locality. No candidate FULL latency, RSS or ore publication claim.
Keep prepared grids, sky islands and wide biome reads unchanged.

In `OreBandWorkTest`, a two-worker pool accepts the first submission
and rejects the second. Require each of nine builds exactly once,
with the captured context restored on return. Separately throw a
CancellationException from an owner with a stolen build in flight.
Require the same cause after sibling completion. A disposable mutant
that returned early on rejection or swallowed cancellation failed
both tests, missing owner zero and losing the cause. See `negative.sh`
and `broken.log`. The normal Gradle run passed all 26 tests across
OreBandGeometryTest, OreBandWorkTest, OreContributionTest and
OreWritesTest, zero skipped. This covers an owner raising cancellation,
not forced termination of the pool. See `focused.log` and archived XML.

## C3 island light at fbdc0ff

D109, January 1. Investigate reuse on imported horizontal SKY faces
before adding a skip. Reject even one false prediction against native
light after changing a roof. See `build/gates/phase5/research/fbdc0ff/light/`
for the hypotheses, test commands, pre-change binaries, Java 17 fixtures,
decompiled provider sources, raw failures, samples and emitted classes.

The earlier 0b6a863 Amplified contiguous 8/5 solo control, seed 0,
has 16 warmups and 200 requests in each of two JVMs. In the reload
recording, 400 of 973 execution samples include getLightSection.
Only 40 include GenerationLightRestore and four include CanonicalLighting.
Estimated allocation beneath restore was 144,067,904 bytes. In the write
recording 754 of 3,007 samples include OreFeature.generateVeinPart,
with 3,584,981,696 weighted bytes. These inclusive JFR counts overlap.
They motivate inspecting ore allocation next. They do not attribute
elapsed time to a particular hook. See Origin.java, reload.log and write.log.

**Failed control.** The original equal-bright shortcut accepted an
excluded roof at Y 464 above a window ending at 448. On a mixed west
edge the engine still returned 15 under a closed shaft at group floor
320, against native 0. See red.log and two-red.log. Reading the right
cutoff cured closure but left 5 when reopening required 15 (first.log).
Activating missing sources just on the face passed the shaft tests but
left interior cells at 0 in a pair of dark imports (dark.log). Indirect
propagation loses intensity and cannot replace a direct source.

**Correction.** Keep the existing exact-owner, saved-light, geometry,
provider and publication guards. Work on installed arrays before the
native update. At a layered island use each column's current group
profile, including its excluded upper roof. For a uniform bright pair
both bottom rows must be direct. For a dark pair both top rows must be
below the cutoff. A missing profile cannot certify either shortcut.
Check each mixed face against the same profile. When the face proves
a mismatch, compare all 4,096 cells of that section on the affected
side. Queue stale 15s for native checks and missing direct sources for
native all-direction increases with the source flag (method_51573).
The provider processes decreases before increases. No new persistent
state, cache, BLOCK rule, ownership change or format conversion.

CanonicalWindowLightingTest now closes and reopens a shaft on every
horizontal face at group floors 320 and −192, varying the receiving
side. Compare the reopened volume to a separately solved open world,
including indirect 14 across the edge and the unaffected atmosphere.
Two 8,192-cell checks restore adjacent stale dark sections through the
saved route and remove adjacent stale bright sections under an excluded
roof through the projected route. Withhold a profile to deny permission.
See axes.log, body.log and final.log (52 focused cases). This tests
mismatches visible at a face. It does not detect arbitrary corruption
confined to the interior or prove all first-tick invalidations.

**Rejected cache.** Compare the intermediate face-only correction A
with B, a 32-int face cutoff cache. Four fresh 512 MiB JVMs in ABBA
order, 3×3 chunks at Y 64–575, open, solid and striped roofs at 352,
60 warmups and 100 observations per scene per JVM. All queued 0, 0
and 3,072 checks respectively. Median open allocation rose from 26,520
to 26,664 bytes. Open medians in ms were A 0.455/0.449 and B
0.295/0.579. Striped medians fell from 3.764/3.853 to 3.683/3.632,
but p95 rose from 5.077/4.787 to 5.250/4.900. Retire B. See
cache.py, measure/SkyMeter.java, meter.sh, cost0–3.log and metrics.log.
These are settled synthetic scenes on a superseded implementation.

The original fbdc0ff class (cost5) and the final D109 repair (cost4)
also ran separately with the same scene protocol. One JVM each,
original then corrected values below, despite reverse launch order.

| Scene | Median elapsed ms | p95 ms | Median CPU ms | Median allocated B |
|---|---:|---:|---:|---:|
| Open | 0.252 → 0.907 | 0.551 → 1.327 | 0.253 → 0.902 | 23,424 → 26,520 |
| Solid | 0.231 → 0.330 | 0.327 → 0.596 | 0.231 → 0.328 | 23,424 → 26,520 |
| Stripes | 4.149 → 4.718 | 5.082 → 5.871 | 4.118 → 4.683 | 1,099,344 → 1,176,408 |

See more.log. Counts still agree at 0/0/3,072. This pair measures
settled rechecks and shows higher cost in every scene. Keep the
correctness fix and investigate its cost separately. Do not restore
the false skip or count this as a performance improvement. No elapsed
FULL, rendered frame, steady RSS or disk claim follows from this trial.

The D55 4,096 MiB offline build (build.sh, build.log) passed 1,264
cases in 236 reports with zero skips, errors or failures (count.log,
regular/). All five hardware cases used the AMD Custom GPU 0405,
RADV VANGOGH. The 10,000 field comparisons including 628 corners
had zero maximum field and reconstructed surface disagreement.
The archived production JAR has SHA-256
`39e7898cfec35b3ea203efef74abc775644c51ee8ee0d7062093339ceaef9e2d`.
Use fbdc0ff plus source.patch, SHA-256
`becf8d5ecd7e0468d2014b4553d9042012d711d96bf6ef05c47d442dc13b7565`.
M2 and M4–8 each returned
`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`.

### Ore host allocation in the January control

Use `research/fbdc0ff/ore/` under the Phase 5 archive. The predeclared
threshold for a hook trial was more than one quarter of sampled vein
allocation in both the ordinary 1/1 and expensive 7/3 shapes. Run
DirectCosts.java on the unchanged
`research/0b6a863/generation/unbound-profile-s36374ip/write/`
flight recording with Java 17 and a 256 MiB heap under D55. Match the
10,502,419,280 total and 3,584,981,696 vein weighted bytes before
interpreting the breakdown. Classify LocalRefImpl at the transformed
OreFeature line 161 separately from Object[] with the section-write
wrapper as the allocating frame. The inclusive version (costs.log)
attributed one extra 222,520-byte sample to the 7/3 wrapper. Use
direct.log for the narrower claim.

| Private/public | Requests | All weighted bytes | Vein bytes | Local holders | Wrapper arrays | Combined / vein |
|---|---:|---:|---:|---:|---:|---:|
| 1/1 | 142 | 6,078,003,880 | 2,105,128,248 | 345,886,720 | 253,787,848 | 28.5% |
| 7/3 | 14 | 2,111,237,352 | 688,727,688 | 92,979,192 | 169,552,624 | 38.1% |

Prioritize measuring the two local captures and forwarding array over
porting the entire vein algorithm. Preserve host revalidation, chaining
of third-party operations, callback order, native randomness and nested
exception cleanup. This is an allocation hypothesis for one Amplified
route. These are samples of churn, not retained bytes or a measured
speedup. No production ore code changed in D109.

### D109 gameplay evidence

Use gameplay.sh with D55 peak 3,584 MiB for the compact isolated
GameTest configuration (1,920 MiB game heap, separate 512 MiB Gradle
export, one worker, four active processors). It keeps the full selected
assertions and the standard D55 system reserve. It is independent of
the matched performance settings.

P5.9 passed all nine server lifetimes in `run-1w3nvqmq/` and
`d35-_x_0o4ob/`. Both signs near and far retained exact 8:1 and 1:8
portal travel. The sub-ULP residual survived the fresh login, return
and save. Both Normal and Amplified Y 2,048 tests checked projected
terrain shadow, roof removal, BLOCK, zombie targeting and pathfinding.
The fresh processes checked player position, roof, emitter and light.
Both prepared and cold googolplex walks passed. The largest warning
was 20,947 ms (418 ticks) on the cold walk. These servers exercise
gameplay through production classes. The stale nibble injections are
separate Java tests. The focused runner printed

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

P5.6 in `run-1ja0p530/` with the same launch profile returned the
same single-check summary. Nether and End each generated 1,000 fresh
FULL pairs. Both 32×32 occupied snapshots matched after a shift and
return (baseline plus two comparisons per dimension). Both Nether
plans matched all 91 vanilla assignments. The remap check and selected
Java and GameTest checks passed, including saved
beacons, native population, private terrain and extension ores.
The highest observed server warning was 31,254 ms. Keep the
[unkeyed placement warning](phase5-worldgen.md#d109-flat-reef-inventory-warning)
and P5.12 open. These are correctness checks. Neither the stability
target nor the performance comparison is satisfied by these timings.

### Rejected neighbor reuse

D109a changed only four temporary neighbor ChunkPos lookups from once
per section to once per scan. See next.txt and hoist.py. In cost6–9.log
(ABBA, same fresh JVM meter as above), A was the D109 correction and
B reused addresses. The counts remained 0/0/3,072. Open and solid
allocation fell 26,520 → 23,576 B, meeting the 2,500 B forecast.
However open median CPU in ms increased 0.501 → 0.673 and
0.340 → 0.369, and p95 elapsed increased 0.984 → 1.011 and
0.402 → 0.427. Striped median CPU increased in both comparisons too.
Reject B under the preregistered rule. No production or save change.
Full raw CPU, elapsed, scan and allocation samples in the four logs,
medians and elapsed tails in hoist-metrics.log.

### D109 admission after gameplay

At 42d174c, D55 refused the 8,704 MiB matched P5.8 job before launch
with 6,772 MiB available after slab against 11,776 MiB required.
It also refused the separate 4,096 MiB M1 gate retry. See matched.log
and M1.log under the C3 light archive. The earlier direct offline build
is independent. There is no new aggregate gate or vanilla comparison.
Keep P5.1, P5.3 and P5.7 reruns on this build outstanding alongside
the remaining regression, compatibility, performance and review work.

### D109 affected gameplay on 68b50a9

P5.1, P5.3 and P5.7 now have fresh writer and verifier evidence
for D109. Each used the same 3,584 MiB supervised compact gameplay
profile. All paths below are under `build/gates/phase5/`. Commands,
aggregate stdout per check and package digests are under
`research/68b50a9/gameplay/`. The candidate hash is unchanged.

| Individual check | Run | Evidence | Maximum backlog warning |
|---|---|---|---:|
| P5.1 | run-x_yzwsnp | Exact and vanilla teleports, paste isolation, recovery, signed traversal, both reopened checkerboards | 25,231 ms |
| P5.2 | run-5hl_4y_0 | HUD, clipboard and exact parsing suites | No server |
| P5.3 | run-t86fyblg | Spawn, anchors, recovery compass, vehicle return and POI cleanup | 3,444 ms |
| P5.7 | run-qc4sbo67 | Furnace, crops, catch-up, piston event, neighbor ticks and pending post-processing | 12,014 ms |

Each invocation printed
`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`.
The slowest P5.6 and P5.9 warnings remain separate. These backlogs
do not measure steady gameplay. The unchanged 3,584 MiB job estimates
for P5.4 and P5.5 each required 6,656 MiB available after slab and
were refused before launch. Preserve both logs. Rerun those checks
when admitted and repeat the full phase independently. The current
build has no matched P5.8 result or human review.

## Ore host forwarding at 2151601

P5.8 and P5.6, January 1. Follow up the Amplified 1/1 and 7/3
allocation split under `build/gates/phase5/research/2151601/hosts/`.
Source and JAR fingerprints are in before.sha. The 1.20.1 Yarn source
shows that OreFeature.generateVeinPart reads the block once, tests each
target, reads the winning target's state and invokes the five-argument
section write directly. A wrapper must pass through the actual operation
even on a private feature section. GenerationWrites records only within
its registered scope. Native match predicates can be replayed during
merge. Other callbacks must instead keep the originally observed state.
Preserve nesting, exception cleanup and later same-state writes.

### Rejected per-vein slots

Hypothesis in intent.txt. Save the winning target and observed state at
the field read in a pair of MixinExtras Share slots per method invocation.
Keep the write wrapper. Compare against unchanged 2151601. Java 17,
four active processors, 336 MiB heap, 1,280 MiB D55 estimate, no change
to the production source. See HostMeter.java, meter.sh and share/.
Use native size-16 generation over a counting section returning stone
on zero, half or all of the sites. Reset the same seed for each scene.
Each process warms 24 batches and measures 24 of 1,000 attempts per
scene. Require identical placement successes, reads, writes, ordered
position checksum and next random value. This first diagnostic isolates
the section call and has no recorder or actual palette mutation.

With escape analysis disabled, 469,873 successful writes in the all-hit
scene cost 88 B each above the matching miss run (initial.log). The new
version lowered that difference to 40 B and charged 48 B per empty vein
(shared.log). Reject the change on the normal JVM. Across eight fresh
processes in ABBA BAAB order the median of mixed allocation medians
rose from 3,482,680 to 3,902,832 B per thousand attempts. Mixed CPU
went from 4.024 to 4.125 ms, while elapsed p95 fell from 4.876 to
4.665 ms. Full-hit p95 increased from 5.273 to 6.444 ms. In three
of four control JVMs the additional allocation per write disappeared.
All recorded streams matched. See score.py and score.log. A reduction
with JVM optimization disabled need not survive a running VM.

### Forwarding through one call site

The first workload let HotSpot inline one section implementation.
For the second workload, use both/HostMeter.java. For each batch of
1,000 attempts, ten rounds of 90 private attempts alternate with ten
recorded ones. The latter use a registered GenerationFeatureSection
over a real native palette. Re-place stone on stone. Check the frozen
host identity, ordered positions, actual state, recorder teardown
and the private stream controls. This ratio exercises polymorphism.
It is synthetic. Keep both exposures distinct from real gameplay.

Start from the original locals. Change the duplicate forwarding calls
to one call inside a conditional try/finally. Compare ACCA CAAC in
fresh Java 17 processes. Median mixed allocation fell from 3,977,144
to 3,895,804 B per 1,000 attempts, but CPU rose 4.265 → 4.336 ms and
elapsed p95 rose 5.950 → 6.680 ms. The all-hit CPU also increased
4.511 → 4.591 ms. This does not justify a change. Keep the normal
wrapper. See intent-2.txt and both/summary.log.

### Nested host lifetime

For P5.6, run GenerationWritesNativeFeatureTest and GenerationWritesTest
against the real OreFeature. An outer vein misses its granite rule and
matches stone. During its first section write, another chunk records a
custom match and throws after the inner mutation. Catch that specific
failure and finish the outer vein. Check the frozen inner guard against
both stone and ore without invoking the callback a second time. Check
every outer ore entry by winning rule identity, then an unrelated gold
write and final recorder teardown. This exercises the call stack, not
concurrent world ownership or transaction rollback.

The 11 cases passed on both MixinExtras 0.3.5 and 0.5.5 under Java 17.
Two disposable mixin mutations each failed only the new case. Omitting
leaveOre leaked the inner guard onto the outer write. Passing the
replacement state into enterOre lost the original stone guard. See
`lifetime/{check,modern,broken,wrong}.log` and the four class directories.
The test stays in the existing P5.6 suite. No rebuilt package is implied.

### Small forwarding helper

Keep the two local captures and scoped try/finally unchanged. Extract
only the Operation.call varargs site into one private static @Unique
method, with fresh arguments on every call. The Java JIT can then
inline the short call independently. This experiment concerns a
MixinExtras boundary with Java references, not a native compute kernel.
No argument pooling and no bypass of another mod's operation.

See `intent-3.txt` and `both/{meter.sh,helper.py,helper-result.log}`.
Four fresh process pairs ran EDD E / DEE D (E control, D helper).
All 72 measured rows per process matched their reference fingerprints.
Per 1,000 attempts, medians of the four process summaries follow.
CPU is current-thread time. The last field is the median of four p95s.

| Work | allocated bytes E → D | CPU ms E → D | elapsed ms E → D | p95 ms E → D |
|---|---:|---:|---:|---:|
| Empty | 3,471,226 → 3,482,920 | 3.737 → 3.783 | 3.748 → 3.804 | 5.504 → 4.090 |
| Mixed | 4,380,144 → 3,911,804 | 4.357 → 4.328 | 4.374 → 4.350 | 7.185 → 5.703 |
| Hit | 5,249,496 → 4,321,860 | 4.675 → 4.551 | 4.695 → 4.575 | 6.610 → 4.959 |

Mixed allocation fell in four pairs. D4 was slower on CPU and D3 had
a higher mixed p95. Empty median cost rose slightly. Pass the screening
rule and check the native consumer separately.

### First native helper pair

`server/runner.py` used the 68b50a9 P5.1 launcher inputs from
`run-x_yzwsnp`, one fresh root per arm, separate writer and verifier,
Java 17, 896 MiB heap, four reported processors, D55 2688 MiB per
invocation. Only the compiled OreFeatureHostMixin differed between
the two main overlays (A1 and D1). No remapped artifact was changed.
Both writers used JFR profile with stack depth 64. Both readers ran
without JFR. Figures include initialization, shutdown and disk flushes.
RSS uses Linux VmRSS sampled around 50 ms, I/O uses the last available
process sample. See `server/{baseline,isolated}/*verified.json`, JVM
arguments, console logs, XML, reports and raw TSV in those roots.

| Process | elapsed s | CPU s | p95 RSS bytes | read bytes | write bytes |
|---|---:|---:|---:|---:|---:|
| A1 write | 87.675 | 242.317 | 1,080,721,408 | 204,234,752 | 79,994,880 |
| D1 write | 86.987 | 230.861 | 1,044,750,336 | 173,563,904 | 77,012,992 |
| A1 verify | 45.976 | 127.132 | 838,336,512 | 132,284,416 | 28,639,232 |
| D1 verify | 44.552 | 127.418 | 815,562,752 | 114,601,984 | 29,216,768 |

Each logicalCheckerboardFull writer and reader passed. `server/compare.py`
matched 18 selection files and both compressed and decompressed columns
across arms. Each 11,282,864-byte stream has 32,512 cells, 35 states,
SHA-256 `5ce82764341d7106e31db737dd846ad6c8ae040b74d8c13fcd129cf65d0bcefc`.
`server/OreJfr.java` attributed 214,256,352 → 150,117,680 sampled bytes
to Object[] at OreFeature leaves and 362,340,008 → 22,668,232 to
LocalRefImpl on vein stacks. Weighted estimates cover the whole writer,
including startup. Total sampled allocation was 12,083,824,760 →
11,602,066,352 bytes. Vein execution samples rose from 801/5,166 to
882/5,285. Peak post-GC heap fell from 601,550,952 to 584,084,176 bytes.
Reader CPU and writes rose. A single pair cannot establish improvement
against vanilla or a sustained frame rate. Keep the helper isolated
until the effect survives order reversal, the registered ore consumer,
packaging and the matched campaign.

### Reversed native helper pair

Reject the helper. The predeclared repeat in `server/order.txt`
required lower sampled array-plus-holder weight, total sampled allocation
and writer p95 RSS in both orders. In reverse order all three increased.
The helper exists only in the disposable overlay. See `server/order.sh`,
`server/result.py` and `server/order-result.log`, alongside the per-arm
JFRs, JVM arguments, samples, XML and byte comparisons.

| Process in execution order | elapsed s | CPU s | p95 RSS bytes | read bytes | write bytes |
|---|---:|---:|---:|---:|---:|
| D1 write | 79.812 | 237.556 | 1,085,140,992 | 219,103,232 | 79,167,488 |
| D1 verify | 42.712 | 119.122 | 777,207,808 | 123,412,480 | 29,458,432 |
| A1 write | 80.016 | 234.235 | 1,069,223,936 | 201,695,232 | 78,028,800 |
| A1 verify | 39.823 | 130.139 | 786,825,216 | 121,495,552 | 29,044,736 |

Comparing control to candidate, combined sampled arguments and holders
rose from 431,719,632 to 555,601,112 bytes. Total sampled allocation
rose from 11,739,647,248 to 12,170,876,040 bytes. Peak post-GC heap
rose from 588,322,304 to 602,847,936. Both repeated pairs matched the
first control on both columns and all 18 selections. A separate
genRegisteredExtensionOreFull run per arm had 89 ore and 254 excluded
hosts at the same target, translated and excluded chunks. That fixture
uses scattered ore and checks compatibility. It cannot measure the
effect of changing OreFeature.generateVeinPart.

Keep the nested-host tests. Further work should target the measured
retained objects or remove allocation at its producer with an independent
correctness check. These three variants give no reliable reason to
change the forwarding site. All runs used development classes. There is
no new result for D34 or D57.

### Placement stream allocation on 57d066b

P5.8 and P5.12. Reuse the four checkerboard writers from 2151601
in A1, D1, D1, A1 order. Attribute each allocation weight and execution
sample to its nearest UNBOUND worldgen frame. Rank by the smallest
observation across the four writers to avoid chasing one unusual VM.
See `server/{Producers.java,producers.log}` and
`build/gates/phase5/research/57d066b/{Emitters.java,emitters.log}`.
This is stack attribution. The closest UNBOUND frame is often the
caller of vanilla code. Samples do not establish retained sizes.

- RawOffsetSamples.uncached led execution samples in this breakdown
  with 678, 692, 684 and 659. The vertical field evaluation had 388,
  387, 449 and 376. The near-build Object[] site still weighed at
  least 301 million bytes in each writer after the forwarding trials.
- Stream heads under ExtensionOreGeneration.positions accounted for
  192–251 million sampled bytes per writer. Square and height range
  placements used one stream each. Conditional modifiers can return an
  empty stream. Preserve callbacks, close behavior, interleaved draws
  and order, including for modified implementations.

Screen Java 17 Stream.mapMulti with inline sequential draining in a
try-with-resources against the current flatMap. Retain each native
getPositions call. Use a real 32-count modifier, square and uniform
Y −64 to 319. Each downstream action draws from the same source.
A second chain adds a lazy zero-to-two-output callback including
random draws and close tracking. Inject an exception at the third
action and compare the following random draw, prefix and closes.
The first harness omitted registry bootstrap and never produced data
(`no-bootstrap.log`). The corrected harness initializes Minecraft first.

`PlacementMeter.java`, `streams.sh`, `stats.py` and `stats.log` in the
57d066b directory contain the screen. Two fresh JVMs reversed the order
of the alternatives. Each used 24 warm-up and 24 measured paired
batches of 1,000 chains per workload. Hashes, draws and closes matched.
Median allocation stayed exactly 7,864,000 bytes on ordinary chains
and 17,256,444 on custom chains for both methods in both processes.
Ordinary p95 changed 7.903 → 6.752 and 5.066 → 6.696 ms. Custom p95
changed 8.935 → 9.319 and 7.812 → 9.268 ms. Reject against the 5%
minimum allocation reduction in intent.txt. The inner stream creation
remains. Retain flatMap. Do not replace modded callbacks with built-in
random draw sequences. The next CPU investigation should distinguish
the sources of uncached raw samples before adding worker state.

### D111 admission on 57d066b

D55 refused M1, P5.4, P5.5, P5.8 and the combined Phase 5 run at
launch. See `research/57d066b/{M1,P5.4,P5.5,P5.8,full}.log`.
The paired invocation had 6,446,344 KiB available after slab, below
12,058,624 KiB required. No test result or aggregate receipt was
generated by these attempts. Development class replays cannot establish
the current remapped JAR, current full-phase status or D34/D57 parity.

## D112 raw noise ownership

At a03a3a3 follow the Java 17 worker through the native
DensityFunction.Noise.sample redirect, RawOffsetSamples.sample and the
private leaf scope. The inactive path calls the sampler directly. An
active worker keys entries by source identity and the three raw double
bit patterns inside one generation context. A synchronous callback can
select a different owner, clearing the old entries and completing a
nested sample. Leaving that callback restores the caller's scope.
The slot table can still belong to the nested owner.

Reproduced in the installed redirect with a one-slot table, identical
source, X −17.25, Y negative zero and Z 31.5 in two vertical frames.
The callback modeled distinguishable values. The immediate second B
read returned A's 1.0 instead of B's negative zero. No vanilla terrain
corruption was observed. The test forces reentry inside the miss,
distinct from consecutive requests that switch owners between calls.

Remember the active weak owner token before evaluating. If a nested
callback changed the table's token, return the outer result to the
caller and leave the nested entry untouched. The next access from
another owner revalidates as before. Exceptions propagate without a
write. No allocation, eviction rule, cache size, serialization or seed
change is needed. Test normal completion, failed outer evaluation,
both raw bits and call counts, immediate nested reuse, restored outer
reuse, worker cleanup and the unchanged 553-byte test budget.

### Native ring attribution

Evidence is in `build/gates/phase5/research/a03a3a3/noise/`. Read
`Calls.java`, `Roots.java` and `Strata.java` with calls.log, roots.log
and strata.log. Revisit the four 2151601 checkerboard writer profiles
in A1, D1, D1, A1 order. All 693, 698, 709 and 746 execution samples
containing RawOffsetSamples.uncached passed through vanilla
StructurePlacementCalculator.method_46698 and BiomeSource.locateBiome.
None passed through WorkerCache.sample. All ring stacks preceded the
server-ready marker, using the log's one-second resolution. Across the
four writers the two leading worldgen frames after that marker were
VerticalTerrainGeneration.Field.evaluate (388, 387, 449, 376 samples)
and Field.point (341, 365, 360, 362). These counts include callees.
They are neither invocation counts nor direct self time.

In a separate fresh D111 checkerboard writer a disposable observer
matched calculators to ServerWorld chunk managers by reference. The
40 logical calculators each deferred a 128-candidate search. The three
eager calculators belonged to the bounded flat test Overworld and
the vanilla Normal and Amplified control worlds. All 2,316 recorded
join hooks were on that Overworld calculator. No unmatched calculator
at the census. The board checksum stayed
`5ce82764341d7106e31db737dd846ad6c8ae040b74d8c13fcd129cf65d0bcefc`.
See control/write.log, trace.sh and RingTrace.java. No observer ships.
Keep the real vanilla controls intact. Increasing the logical memo
cannot accelerate these startup calls. The distinct automatic noise
fixture had 19 and 26 non-ring uncached samples after server startup
and merits separate analysis. A ready marker does not isolate active
play, generation or shutdown.

### D112 development runs

The old code failed only the new test (red.log). The three focused
suites passed all 18 cases (green.log). The P5.6 runner omitted
RawOffsetSamplesTest. Its negative test failed on the omission and
passed after adding the suite (gate-red.log and gate-green.log).
The disposable server validated genNativeRingDemand, including the
128 ordered native positions with live tags, genProjectedBiomesSurviveCacheEvictionBeforeNoise
and genProjectedNoisePreparesOnlyOwnNativeSource. See full/reports.

For logicalAutomaticNoiseFull, each arm used a separate fresh save and
two JVMs. Both arms passed the original edit and relog checks. The
D111 main and test trees are the base. Only RawOffsetSamples and its
WorkerCache changed in the fix tree (changed.txt). Java 17, 896 MiB
heap, four active processors, JFR profile on writers only, D55 2688 MiB
per invocation. See logical-base/ and logical-fix/ for commands, XML,
JFR and per-process samples at approximately 50 ms intervals.

| Arm | elapsed s | CPU s | p95 RSS bytes | read bytes | write bytes |
|---|---:|---:|---:|---:|---:|
| Base writer | 58.953 | 147.978 | 877,051,904 | 236,249,088 | 59,920,384 |
| Fix writer | 55.194 | 141.725 | 897,720,320 | 234,082,304 | 59,580,416 |
| Base reader | 39.838 | 113.194 | 779,362,304 | 111,132,672 | 30,543,872 |
| Fix reader | 41.135 | 113.382 | 750,108,672 | 125,886,464 | 27,951,104 |

These are whole-process diagnostics in one order. Writer p95 RSS,
reader CPU, wall time and read bytes increased. Keep the ownership
correction for correctness. No speedup, parity or D57 claim.

### D112 package and clipboard

In the noise archive's `package/` folder, compile.sh built 516 production
sources into an isolated named class directory using Java 17. Source
digests were checked before and after compilation. The named archive
predating D110 has 976 UNBOUND classes. The current compile has 978.
The two additions are the D111 exception types. Use build.py to check
that the complete set of changed production sources since 42d174c is
GridResidues, ResidueExpression, SuperflatTerrain, ExtensionInventory,
ExtensionOreGeneration and RawOffsetSamples. Remap both named archives
using TinyRemapper 0.10.3 and the Loom mappings. Require the old
remapped members of all six families to equal the known D109 JAR.
Require every changed remapped class to belong to those families.
Copy the 28 new family entries into an isolated archive, retaining
every unrelated entry of D109 verbatim at the entry-content level.
No installation or existing build artifact was replaced.

SHA-256 `5a610607681549cfa9307eb06f890e958126df4c04c54ba71c4ddfc8f6dc1900`.
The 1,057-entry diagnostic archive passed integrity, jar-clean,
palette-refmap and density-remap. This is a diagnostic package.
The Gradle remap and M1 remain outstanding.

The published 5.7.8 writer and this reader passed two fresh-process
reads of 36 records each. The withheld region failed as expected.
All 91 original and 93 copy hashes stayed intact, with 48 signed
owner records per direction. See storage.log and
`build/gates/phase5/packaged-storage-wnqkndz9/verified.json`.
This proves the tested storage compatibility only.

The separate private display rerun used the freshly compiled named
classes and the earlier server receipts under run-x_yzwsnp. The
independent X11 client passed signed diagonal (1,088), scaled (256),
product (48), End checkerboard (240) and End center (384) readbacks,
including axis selections. See clipboard.log for stale view, missed
inspection and large selections. It does not refresh the 52 server
receipts or demonstrate independent numerical entry into TREE.

The four differences outside the six changed families in the fresh
named compile were anonymous subclasses of LogicalOverworldGameplay,
GpuTerrainQueue, CanonicalPopulation and GenerationChunkSnapshot.
`javap -p -c -s -l` showed only local variable table parameter names
changing to argN (package/diffs/). The archive retains the original
four classes. No D109 mixin, access widener or refmap was regenerated.

### D112 regular test suite

The independent Java 17 run compiled all 516 main and 255 test/perf
source files. After the failed test compile in all-direct.log, tests.sh
included both test roots configured by build.gradle. No old project
class directory appeared on the runtime classpath. The JUnit Platform
launcher scanned the compiled test root, excluded the separate slow
tag as the regular test task does, and required both physical GPU
suites. With 1 GiB Java heap and D55 2,688 MiB, 1,268 tests in 237
containers passed, none skipped or aborted. Execution took 619.624 s.
Minimum sampled memory after slab was 5,160 MiB. See direct-all.log,
test-results.txt, source.sha, tests.sha, Suite.java and tests.sh
in the package directory.

The terrain test covered 10,000 distinct boundaries including 628
corners. Maximum field and reconstructed surface disagreements were
both zero. Physical base noise ran on AMD Custom GPU 0405 (RADV
VANGOGH) for Normal, Amplified, Nether and End. Regular unit tests
include the four new regression cases across D110–112 and ore guards.
This run does not stand in for slowTest, Gradle build, aggregate
GameTests, the paired performance campaign or a rendered playtest.

### Vertical corner reuse on D112

P5.8. After separating bounded startup work, Field.evaluate and
Field.point appeared in the terrain stacks. Test whether carrying
four corners forward or backward by one cell reduces lookup cost.
Use the unchanged D112 Field against an isolated source replacement.
Reject below 5% less median thread CPU in either ordered direction,
higher median allocation or more than 5% scattered p95 regression.

Evidence under `build/gates/phase5/research/a03a3a3/noise/field/`
includes intent.txt, candidate.py, both sources, FieldMeter.java,
bench.sh, read.py, split.py, all eight logs and their binary streams.
Java 17, four processors, 512 MiB heap, D55 1,680 MiB per JVM.
Each measured round rotated four 7,128-position Nether traversals
through nine overlapping owners, alternating aligned and shifted
coordinates. Each process also ran OreBandGeometryTest and
VerticalTerrainInterpolationTest. Each aligned sweep saw 7,046
solid blocks. Across all eight JVMs the 912,384 ordered block IDs
per process matched byte for byte, SHA-256
`0af5402e7c2fdc8a5fb279ff71ebcd3aaaa517349384aa8e0c34a4d3f7d8991c`.

The first ABBA used 32 warm-up and 32 measured rounds. A1 rose from
around 3.5 to 12.7 ms inside round 48. Its median was sensitive to
which side of the transition included the middle observations.
The apparent pooled 8.179 to 3.780 ms descending win did not survive
a reversed BAAB with 160 warm-up rounds and the same 32 measured
rounds. The cause of that initial transition remains unassigned.

Results from steady/stats.log, milliseconds over 64 sweeps per arm
and order. Both arms allocated a median 125,744 bytes throughout.

| Order | CPU median base | Trial | Wall p95 base | Trial |
|---|---:|---:|---:|---:|
| Interleaved | 3.501 | 3.556 | 4.023 | 4.073 |
| Up | 3.496 | 3.506 | 3.860 | 3.988 |
| Down | 3.493 | 3.525 | 3.752 | 4.042 |
| Stride seven | 3.519 | 3.584 | 4.048 | 4.011 |

Reject. Neither ordered direction met the CPU threshold. Keep
the original point lookups and the diagnostic JAR intact. This
trial answers a field access question only. It provides no FULL,
vanilla RSS or presentation measurement.

### D113 admission on 42c064f

January 1. Fresh logs in `build/gates/phase5/research/42c064f/admission/`.
D55 measured 5,916–5,942 MiB after slab at the five heavy attempts.
It declined M1 (7,168 MiB required), P5.6 and P5.1 (6,656 MiB
each), P5.8 and full Phase 5 (11,776 MiB each) before launch.
No build, gate result or fresh vanilla pair came from these attempts.
Keep all job estimates, reserve and burst margin intact. The
[479-case selection](phase5-coordinate-alignment.md#combined-d113-selection)
exercises the modified Java lists directly. The four independent
P5.10–13 invocations each returned
`GATE 5: FAIL (0 pass, 0 fail, 1 todo) | human gate: PENDING`.
D34, D57, migration, independent entry and D43 remain open.

The six focused M2 and M4–M8 checks each returned
`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`.
M4 inspects the existing Gradle archive. The D112 diagnostic package
has its own clean and remap results above.

### D114 server observations

P5.1, P5.8 and P5.13. See the [allocation comparison](phase5-coordinate-alignment.md#allocation-and-latency)
and `build/gates/phase5/research/c86192c/ranges/`. Both fresh
headless processes used Java 17, 896 MiB heap and four processors.
Different workloads, no vanilla peer. In the six-case gameplay
server, coarse log timestamps give 6, 17, 6, 3, 3, 5 and 12 seconds
between paired tall-world rebase start and finish messages. The
17-second interval was the second bigTeleportExact displacement,
toward powers of ten of exponent 30. These durations include
asynchronous work. They measure neither individual tick duration
nor request-to-visible latency. The longest reported tick backlog
was 2,475 ms. See Times.py, timed.log and gameplay/single.tsv.
Process p95 RSS was 1,239,023,616 bytes, wall 112.247 s and CPU
287.840 s.

The profiled three-case writer took 125.017 s wall and 363.576 s
CPU. Its sampled p95 RSS was 1,161,830,400 bytes. The 21,778 ms
backlog logged during signed travel is accumulated lag, with the
previous checkerboard in the interval. Avoid assigning it to a
single teleport. Hot.java partitions JFR events by coarse batch
start time. The first board interval attributed about 429 MB of
allocation weight to Object arrays and 352 MB to stream heads on
extension feature stacks. The tagged board interval attributed
371 and 322 MB respectively. Only 14 post-batch CPU samples
included CoordinateText across the writer. These figures count
sampled churn, not retained memory. The final interval also
includes shutdown and its 23,353 ms of future waits. Separate
shutdown and active play before selecting a scheduling change.

The over-one-second parks in delays.log show VersionedChunkStorage.completeAll
under the signed fixture save (1,904 ms), board save (1,106 ms)
and MinecraftServer.shutdown (23,343 ms). The last one began at
12:25:04.807 local, after the reported lag. None demonstrates
that changing the durable write contract would fix the backlog.

### Ore section cache screen at b8a7d1b

The profiled D114 writer logged a 21,778 ms backlog at 12:24:32.
Separate the prior board, its save and the beginning of the signed
batch. See Window.java and window.log under c86192c/ranges.
Second-resolution bin boundaries are approximate. Assign each
sample once with priority to native OreFeature, other extension
ore frames, lighting, terrain, rebase, fixture and remaining work.
For 12:23:56 through 12:24:24 exclusive, 1,260 of 3,344 CPU
samples included other extension ore frames. In the eight seconds
from 12:24:24 to the warning there were only 431 CPU samples
total, 155 in vertical terrain. The warning does not localize
the backlog. Of 867 native vein CPU samples across the longer
interval ending at 12:24:47, 176 started at OreWrites.bucket.
Object array allocation weights in native vein stacks included
260,562,072 bytes at the previously screened forwarding hook
and 90,879,096 in Long2ObjectOpenHashMap construction inside
ChunkSectionCache. The latter is independent of host forwarding.

P5.8 and P5.12. Inspect the Yarn 1.20.1 sources for OreFeature
and ChunkSectionCache. Native code creates one cache per vein part.
It locks on first access, caches the last section, and iterates
the map values on close. UNBOUND private OreChunk views implement
no-op locks. General native and modded sections need not do so.

Screen changing only the map's expected size from default to four.
No game installation edits. Compile both cache classes from the
same decompiled source and use separate disposable copies of the
merged development archive. Verify the bytes and assert the loaded
capacities 32 and 8 respectively. See
`build/gates/phase5/research/b8a7d1b/cache/` for intent.txt,
CacheMeter.java, cased.sh, A3, B3, B4 and A4 logs, and order.py.
Java 17, 336 MiB heap and four processors, D55 1,536 MiB.
Native size-16 iron generation over instrumented section views
with a deterministic stone and granite pattern. Rotate center
and signed corner attempts, reseed every batch, 40 warm-up and
40 measured batches of 1,000 per scene per process. Compare
successes, individual read and write counts, ordered access and
lock checksums, next random value, per-section lock balance and
a separate unlock trace. The counters do not mutate a real palette.

Eighty measured batches per arm per scene. Per 1,000 attempts,
the following are pooled medians and wall p95, in milliseconds
for timings. See score.log.

| Scene | Allocated bytes default → smaller | CPU default → smaller | p95 default → smaller |
|---|---:|---:|---:|
| Center | 3,442,520 → 4,055,552 | 3.844 → 4.459 | 11.236 → 10.667 |
| Corner | 3,580,400 → 4,320,688 | 4.438 → 5.120 | 11.904 → 17.096 |

Access checksums, counts and draws matched across all forks.
Mean unique locks were 1 and 6.80025 per vein. Every attempt
released all sections. Corner release order checksums differed
in 80 of 80 matched batches, ruling out a general replacement.
Even the no-op private case misses the allocation and CPU
conditions. Allocation varied between smaller-cache forks.
B4 alone used 3,183,232 center and 3,485,020 corner bytes,
while B3 used 4,065,460 and 4,338,072. Do not infer that the
map itself allocated more from these whole-call measurements.
Reject the trial. No cache changes or modified game classes ship.

### D114 gate admission on b8a7d1b

See `research/b8a7d1b/cache/admission/`. D55 refused M1,
P5.1, P5.2, P5.4, P5.5, P5.8 and full Phase 5 before launch.
The available amount after slab was 5,749–5,773 MiB. The
minimums were 7,168 MiB for M1, 6,656 MiB for the four
individual gameplay gates and 11,776 MiB for the paired
and complete runs. No official result was generated. Retain
D34, D57 and the separate D43 requirements.

M2 and M4–M8 each emitted
`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`.
M4 checks the previous Gradle JAR. The separate D114 diagnostic
JAR passed the three package checks independently. Each P5.10–13
selection emitted
`GATE 5: FAIL (0 pass, 0 fail, 1 todo) | human gate: PENDING`.

## D115 region durability

P5.1, P5.11–12 and E2, from 419f410. Evidence under
`build/gates/phase5/research/419f410/barrier/`. See `intent.txt`,
`prefix.diff`, `complete.diff`, `check.sh`, `red.log`, `redAppend.log`,
`shortRed.log`, `green.log` and `green2.log`. Reject any change that
allows an early column switch or eviction, writes beyond a missing
prefix, forgets a failed sync or blocks a legitimate last-entry deletion.

**Reproduction.** With one resident region, removing the dirty body let
the incoming write evict the original. Truncating a staged append back
to its last complete version passed sync and allowed an append across
the gap. With a real compact SectionStore, a withheld body caused the
roof flush to report failure, yet a new index read 11 instead of the
previously committed 1 after the file was restored. A separate extraction
of the single-write creation operation on a blocking channel accepting
three bytes per call emitted only 3 of 1,025 bytes. This last injection
models a short write in a test channel.

**Order and recovery.** The single writer checks a full exact compact
owner including the storage slab. Reservation writes and forces a
checksummed temporary descriptor, renames it atomically and requests
directory sync. An owner may exist before its body. Creation and
compaction write every byte to a temporary body before replacement.
Appends require the scanned prefix, discard only an excess tail and
finish the record before updating the index. Zero progress raises an
I/O error. SYNC forces ordinary writes before return. Unpublished SYNC
appends and BATCH writes can still be pending until the barrier. A final
deletion records the intentional absence in the index.

Dirty membership follows the resident log. The barrier opens every
expected live file without creation, checks the indexed length on that
handle and forces it. Directory sync also covers final deletion.
Only a fully successful pass clears membership. Eviction cannot drop a
dirty index on failure. Staged column records must clear the barrier
before publication. Restoring the withheld bytes allowed retry and
reopen with value 11. Both layouts exercised failed eviction, both
durability modes exercised truncated compact records, retry, deletion and
recreation. Seven Java 17 suites passed 82/82 with no skips or aborts,
including the existing compact collision, orphan, allocation, salvage,
warm budget and section tests. No additional resident index budget.

The check covers presence and length. It cannot detect equal-length
external replacement or certify ownership against external tampering
while an index is live. Directory force remains best effort. Process
kills cannot prove power-loss ordering. Preserve the existing crash
oracle, both normal-build campaigns and the original partial run.

**Packaging.** Direct Java 17 compilation and isolated Tiny Remapper
comparison using the D114 procedure. See `package/{classes,named,remap,pack,checks}.log`.
The diagnostic JAR SHA-256 is
`d08fa495d385d26220ce6b1e047e53f004fa3503b0d01492dff410ffab27ecb3`.
Only the nine selected families differed from the pinned remap, plus
the two D111 exception classes within those families. The overlay keeps
the original unrelated classes, including four known compiler differences.
Clean JAR, palette and density checks passed. See `package/storage.log`,
`build/gates/phase5/packaged-storage-8sbz1whm/` and `package/product.log`.
Two 36-record reopens, unchanged hashes for 91 originals and 93 copy
files, 48 signed records in each direction and withheld-region detection
passed. Product replay checked 40 compact and two legacy owners, eight
edited logs, two reopens and stale rejection. Ordinary Gradle build and
the full gameplay gate remain required.

**Fresh-process recovery scout.** `barrier/scout.sh` compiled the three
crash fixtures against the fresh 516-source build and ran a private
copy of the unchanged driver in a disposable root. See `scout.log`,
`scout/{sources,classes}.sha`, `scout/gates/results/` and both new
`scout/build/unbound-crashfuzz-*/cases.jsonl` files. Java 17, Serial GC,
256 MiB heap, two processors, D55 960 MiB. Seeds 20261667–20261698,
80 operations, one job. Compact and legacy each passed 32/32, with
13 kills in flight, 15 after acknowledgement, four clean exits and
one complete newer value. Tail damage hit ten compact and nine legacy
cases. This independent scout leaves the [two complete D103 campaigns](#two-complete-recovery-runs-at-0b6a863)
and partial D102 results separate. Repeat 1,000 cases per layout on the
normal build of the selected candidate.

### Six teleport save waits

P5.1 and P5.8 A1. See `build/gates/phase5/research/419f410/drain/`,
including intent.txt, probe.py, make.py, io/, split.py, attribution.log
and each single.{json,log,tsv,verified.json} under the run directory.
On separate disposable servers run the exact command fixture
`bigTeleportExact`, 704 MiB heap, four active processors, 2/2 distances
inside the fixture, 2,560 MiB D55. Four finite destinations including
the ordinary return, then a symbolic binary power and the TREE chart.
Six rebases, no seventh return. The first offline split expected seven
and refused the logs. Corrected after checking the fixture and UUIDs.
All four runs passed, including placement and saved player position.

| Run | Wall s | CPU s | p95 RSS bytes | Peak RSS bytes | Read bytes | Write bytes |
|---|---:|---:|---:|---:|---:|---:|
| plain-run, 419f410 | 111.701 | 297.639 | 1078743040 | 1080262656 | 138297344 | 119255040 |
| timing, stage clocks | 99.141 | 274.392 | 1057742848 | 1064763392 | 123092992 | 118448128 |
| repaired-run, D115 | 108.371 | 287.332 | 1036959744 | 1075675136 | 87592960 | 127639552 |
| producer-run, D115 plus write counters | 103.480 | 264.555 | 998043648 | 1053765632 | 147972096 | 102367232 |

On the first instrumented run 33.116 of 42.592 rebase seconds elapsed
between submission of the old-frame write barrier and observing readiness.
Only 0.219 s remained after readiness, including both final save passes.
On the second, 42.227 of 49.975 seconds elapsed in that interval. The
six waits were 10.812, 2.515, 14.156, 7.372, 2.582 and 4.790 s. Server
thread CPU advanced 39.628 s in the accelerated tick loop. The global
storage counters observed 3,388 completed appends, with 36.071 s in
data force and 3.234 s in payload encoding. No metadata or directory
force completed between these markers. Counter deltas include operations
straddling the sampling boundaries and can include other dimensions.
Times overlap and are inclusive. These independent runs show substantial
variance, including lower whole-process elapsed with probes enabled.
They do not resolve instrumentation overhead, normal TPS, client frames,
overall speedup or matched vanilla parity. Keep both synchronous final
saves and all durable-write acknowledgements.

### Synchronous append replay after D115

P5.8 A1 and E2, under `barrier/dsync/`. Test whether Java 17 DSYNC
can lower durable append latency without increasing CPU or write bytes.
See intent.txt for the 10% and tail thresholds. The first fixture
passed a bare filename without a parent. Creation failed before timing.
`absolute/` keeps that correction separate. Its run.sh, variant.diff,
Replay.java, individual raw logs and replay.log reproduce the comparison.
D55 896 MiB, two processors, Serial GC, 160 MiB heap. Take the first 257
PUT payloads in sorted region path and record order from the repaired
server. Create one record, time 256 distinct sequential slot appends
including open, size check, write and close. Reopen and compare all
payloads, then compare the entire file. Sixteen separate JVMs in
ABBA BAAB order twice. A is the compiled D115 log. B opens synchronous
appends with DSYNC in place of force(false), keeping creation unchanged.

| Median of eight forks | A | B |
|---|---:|---:|
| Batch ms | 1035.46 | 1038.82 |
| Append median ms | 3.755 | 3.777 |
| Append p95 ms | 5.714 | 5.805 |
| Caller allocation B | 500296 | 510536 |

All 16 logs matched byte for byte (283,213 bytes). Each arm used 0.98
process CPU seconds and charged 10,649,600 write bytes across the timed
batches. B lost when A led and won when B led. See analysis.log and
summary.py. Reject DSYNC. No production switch. This screen checks
regular file writes and reopens only. The next question is which of
the queued saves carry unique edits or simulation state. Prove exact
reconstructibility and restart equivalence before eliding any write.

### Early generation records at 7b06460

P5.8 A1 and P5.12. See `build/gates/phase5/research/7b06460/state/`
for Group.java, Shapes.java, Compare.java, scripts and raw logs. Reopen
the four disposable servers' region logs read-only, verify header and
record CRCs and decode each PUT through NbtPayload. These counts include
startup, returns and shutdown. They cannot identify individual operations
in the timed interval.

| Run | Region logs | All PUTs | STRUCTURE_STARTS | Repeated starts slots | FULL |
|---|---:|---:|---:|---:|---:|
| plain-run | 24 | 5388 | 4409 | 345 | 16 |
| timing | 24 | 5381 | 4402 | 338 | 11 |
| repaired-run | 24 | 5382 | 4409 | 368 | 8 |
| producer-run | 24 | 4266 | 3687 | 366 | 13 |

Checking only FULL cannot address the majority of these writes. For
STRUCTURE_STARTS verify each physical stamp and compare the entire
decoded compound after removing xPos, zPos, unbound_wchunk and LastUpdate
in diagnostic copies. Exactly two shapes remained across the four runs,
each with 254 sections. The shapes differed in Heightmaps. Every repeated
starts slot changed shape. No repeated starts slot was an exact duplicate.
The zero counts for inhabited time, ticks, entities and structure data
do not certify safe regeneration. Keep all writes. Before considering
any elision, independently regenerate the specific owner under the
same generator and version. Check later-status continuation, earlier
edits, neighboring writes, postprocessing, light, time and restart.
A partial status or an empty-looking structure list cannot authorize
removing an existing body.

### D115 admission on 7b06460

Under `build/gates/phase5/research/419f410/barrier/admission/` the
focused M2 and M4–M8 checks passed individually. M4 examines the
ordinary existing JAR. P5.10–13 each remained TODO. D55 refused M1
(4,096 MiB), P5.1 (3,584 MiB), P5.8 and full Phase 5 (8,704 MiB each)
before launch. The direct regular suite also lacked its 2,688 MiB
allowance in barrier/regular.log. The separate focused recheck passed
82/82 in barrier/final-unit.log. No new D34, D57, D43 or full phase
result. Leave normal-build crash campaigns and D114's fresh reader open.

### Synchronous worker groups at 86af5bf

P5.1, P5.8, P5.12 and E2. Isolated trial in
`build/gates/phase5/research/86af5bf/group/`. The previous six-teleport
trace motivates sharing a data force across up to eight **fresh**
STRUCTURE_STARTS records on one open region. Preserve one CRC and slot
per record, one actor, native admission order and the existing file.
Only acknowledge after forcing. Never replace existing slots, delete,
compact, group canonical writes or combine logical owners. At most 16 KiB
compressed per selected body. Fall back to ordinary writes on refusal.
No production change.

The original worker issued 16 forces for 16 writes (red.log). The first
compact fixture lacked its required layout. With the proper slab marker
both layouts reported two forces. A foreground read still saw its queued
value before any write completed. The instrumented native worker,
canonical, policy and reopen tests passed 23/23 (improved.log).
Persistent injected data-force failure produced zero successful
acknowledgements. Retry and reopen recovered the expected data. The
pager selection passed 80/80 (recovery.log, using the prior compiled
pager tests plus GroupedRegionTest). At all 189 byte cuts across eight
new records only complete records and the old committed value were
visible. A damaged fourth record retained the old prefix and later
complete records. Signed slabs and digest collisions stayed separate.
This does not cover power loss or replace the D115 suite or crash runs.

**Replay.** NativeReplay.java loaded 256 real 254-section records from
the repaired server, changed physical positions, queued them behind
a stopped real StorageIoWorker, released it and awaited completeAll(false).
Each fork included 64 warm-up writes, then 256 each in runs of 64, 1, 4
and 8 contiguous slots across four regions. Every decoded reopen and
file hash matched. These are controlled schedules. The source logs
cannot recover inter-region arrival order. See intent.txt, prototype.py,
refine.py, check.sh, native2.sh, cost.py, summarize.py, native2/ and
native3/. The first launcher lacked /usr/bin/time. Use the procfs
wrapper, Java 17, 512 MiB heap, four active processors and 1,856 MiB
D55. Each comparison had two JVMs per arm.

| Schedule | Timed queue seconds | Timed CPU seconds | Charged write B | Thread allocation delta B |
|---|---:|---:|---:|---:|
| ABBA control | 14.776 | 6.41 | 10477568 | 78632392 |
| ABBA grouped | 10.055 | 5.33 | 5242880 | 82913712 |
| BAAB control | 15.285 | 5.91 | 10477568 | 78563896 |
| BAAB refined | 7.829 | 5.99 | 5242880 | 77668856 |

The refinement screens physical regions before allocating and still
checks the exact logical owner and routed log. Median process p95 RSS
in the second pair rose from 762,810,368 to 762,912,768 bytes. Alternating
one slot per region kept 256 forces and rose from 1.312 to 1.946 seconds.
CPU also rose in the four-slot case. Reject promotion. Preserve the
trial for a larger warmed control and a real queued-order capture.
Repeated overwrites can also cause wasted encoding before fallback.
Neither trial establishes matched vanilla, TPS or rendering performance.

### Column encoder at 89878b6

P5.8 and P5.12. Separate experiment after rejecting worker groups.
See `build/gates/phase5/research/89878b6/writer/`, intent.txt,
control/, focus.sh, red.log, green.log, Measure.java, bench.sh,
samples/, score.log, long/Measure.java, long.sh, long-run/ and
longscore.log. Keep a column-local compressor, reset for every new
geometry and body, emit independent zlib records and release native
resources on every exit. Drop scratch after malformed input or large
output. No sharing across columns. The first control wraps the unchanged
single-record encoder, leaving the actual writer unchanged. The short
254-section allocation assertion failed with 3,395,472 bytes. The trial
used 67,056 bytes. Across 124 focused tests no skips, aborts or failures.
Covered invalid UTF keys, random bytes across buffer boundaries, oversized
pages, decoding, scanning, ticks, light, retries and independent opens.

**Cost.** Each fork starts a Java 17 JVM with four active processors,
512 MiB heap, D55 1,856 MiB. Precompute 508 exact geometry/page encodes
per column and compare every byte for ten warm-ups and 15 measured
batches. Separately alternate stone and gold blocks through a real
32-section compact canonical terrain write and sync, then reopen and
check the saved edit. Two forks per arm per order. ABBA used 8 warm-up
and 12 measured writes. BAAB used 48 and 64. Numbers are medians of
fork medians, with separate process sampling.

| Workload | Control | Body encoder |
|---|---:|---:|
| ABBA encode ms / caller CPU ms | 13.958 / 13.498 | 10.823 / 10.785 |
| ABBA write ms / caller CPU ms | 48.370 / 19.745 | 47.178 / 20.918 |
| ABBA write allocation B | 4829628 | 4008910 |
| ABBA process p95 RSS B | 561612800 | 554979328 |
| BAAB encode ms / caller CPU ms | 11.965 / 11.878 | 10.323 / 10.277 |
| BAAB write ms / caller CPU ms | 76.154 / 9.836 | 39.175 / 9.984 |
| BAAB write allocation B | 4765184 | 3947528 |
| BAAB process p95 RSS B | 548270080 | 552181760 |

The body-only version missed caller CPU in both schedules and process
RSS in the longer one. Wall time includes large sync variation. Reject
the body-only scope. This canonical path is separate from ordinary
early-generation writes and cannot explain a teleport improvement.

**Artifact cross-checks for the body-only trial.** The isolated remap
a49c10ff1ff14a1150f1c9eb69085e2e2c9fe55322707bb2f6ac0213a76dd2ca
reused the D115 named classes after checking all source digests other
than the two rebuilt files. See package/{stage.sh,build.py,pack.log,
checks.log,codec.log,replay.log}. Both D115 and the published 5.7.8
binary read 256 records written by the trial and reproduced identical
bytes on the same tags. Packaged storage and the withheld-region
control passed in packaged-storage-w3wly5t3. Results describe the trial
only. None of these diagnostic archives replaces the release build.

**Extending the writer lifetime.** See whole/intent.txt, whole/delta,
fullwriter.log, comparison/, wholescore.log and orders.log. Reuse the
same encoder for the header, catalog, metadata replacement and halos
within the synchronous column write. Close it after the last halo.
All 38 focused tests passed. Repeat the longer 48 + 64 write schedule
in eight fresh JVMs, ABBA BAAB.

| Median of four fork medians | Control | Whole column |
|---|---:|---:|
| Encode ms | 12.001 | 10.388 |
| Live write ms | 38.657 | 59.557 |
| Live p95 ms | 55.528 | 86.248 |
| Write caller CPU ms | 9.890 | 9.767 |
| Write allocation B | 4767248 | 3873618 |
| Process p95 RSS B | 571310080 | 562780160 |

The individual write distributions include storage contention. Both
orders missed the live median (36.891 to 61.511 ms, 39.722 to 59.557
ms). Median process p95 RSS rose in the second order. Do not infer
that the writer caused all of the variation. Reject promotion. The
production tree was restored and checked against the D115 source hashes.
The first patch and tests remain in body-only/ and the second change in
whole/delta. Next separate encoding, stage writes, durable barriers and
unrelated storage pressure on the same clock. Neither candidate passed
the consumer screen. No D34 or D57 conclusion follows.

### D116 admission on 2bdd2f0

`build/gates/phase5/research/2bdd2f0/admission/` records each D55
refusal before launch. M1 required 4,096 MiB, P5.1 and P5.2 each
3,584 MiB, P5.8 and the full run each 8,704 MiB plus reserve and
burst margin. Available memory after slab was about 5.35 GiB.
M2 and M4–M8 each passed in isolation. M4 checks the existing
ordinary artifact. P5.10, P5.11, P5.12 and P5.13 each reported one
TODO. No release or current vanilla result. D43 remains pending.

### D117 admission on f5e1d6d

See [paste measurements](phase5-coordinate-alignment.md#d117-compact-paste-scratch)
for the reduction in temporary allocation. At
`build/gates/phase5/research/f5e1d6d/verification/` D55 refused
M1, P5.1, P5.2, P5.8 and full Phase 5 before launch. After the
slab deduction 5,334–5,361 MiB remained. The largest job needs
11,776 MiB including system and burst reserves. M2 and M4–M8
passed independently, M4 against the existing Gradle artifact.
P5.10–13 each returned one TODO. No new vanilla or D43 result.

### D118 admission on 199d2fd

See [ordered Nether division](phase5-coordinate-alignment.md#d118-ordered-nether-division)
and `build/gates/phase5/research/7240d8e/nether/final.log`. The
final 512 MiB launcher included both P5.4 Java suites and passed
87 tests without skips or aborts. This overlaps the earlier 84.
The 87 tests in package/hud.log are a separate, also overlapping
selection. The 516 production source digests matched at 199d2fd.

`build/gates/phase5/research/199d2fd/verification/` records D55
refusals before M1, P5.1, P5.2, P5.4, P5.5, P5.8 and full Phase 5.
Available memory after slab was about 5.1 GiB. The complete job
needs 11.5 GiB with reserves. M2 and M4–M8 passed separately.
M4 checked the old Gradle artifact. P5.10–13 each returned a TODO.
Keep fresh live transfers, restart, D34/D57, full gate and D43
pending. No current matched vanilla baseline or client measurement.

### D119 admission on d3da559

[Active dimension types](phase5-worldgen.md#d119-active-dimension-types)
adds one registered-reference check at world construction. The
packaged comparison exercised the enrollment paths, without measuring
steady play or matched generation. See
`build/gates/phase5/research/d3da559/verification/`. The final named
launcher passed 74 tests including detached storage and coordinate
policy checks, with 4,663 MiB minimum after slab. Overlaps the distinct
65-test intermediary run. D55 refused M1, P5.1, P5.6, P5.8 and the
complete gate before launch, with 5,158–5,173 MiB after slab. M2 and
M4–M8 passed separately. M4 checks the existing ordinary artifact.
P5.10–13 each returned one TODO. No new gameplay, D34 or D57 result.

## D120 saving dark sky

P5.6, P5.8 A2 and P5.12. The earlier first-referrer walk found
about 17 MiB excess in 2,048-byte light arrays after reload. It
does not identify how many are due to this path. The experiment
targets saving sections outside the upper SKY domain.

In Yarn 1.20.1 build 10 SkyLightStorage.createSection gets an
InitializedDarkSky from CanonicalSkyDomainStorageMixin outside
the domain. It must report initialized so native column enabling
cannot supply 15. ChunkSerializer.java:250–251 therefore asks
for its raw byte array. ChunkNibbleArray.asByteArray allocates
and retains 2,048 bytes and the NBT tag takes the same array.
This happens before canonicalization can replace a sky tag.

For the final InitializedDarkSky class alone, an explicit layer
with null backing still represents untouched zero. Write the
existing private dark UniformTag in the serializer hook. Preserve
the explicit 2,048 zeros and detach on mutation or escape. Once
a caller takes the bytes or writes a nibble, the native path
applies even if all values happen to be zero. After clear use
vanilla semantics. No changes to the solver, column scheduling,
height, packet or save format. LightData.java:60–66 already takes
a copy before requesting bytes.

### Controls and resource measurement

`build/gates/phase5/research/1572d16/dark/` contains intent.txt,
env.txt, check.sh, first.patch, consumer.patch and red.log.
The original 1,024 fresh saves allocated 2,252,800 bytes. An edit
to a raw tag changed the live layer from 0 to 12. The candidate
allocated 139,264 bytes including initial map entries and the
live layer remained dark. The consumer suite passed 35 tests
including CanonicalWindowStorageTest. Check one edited byte in
a four-section column after close, frame reset and reopen. Verify
live edits after capture cannot alter the queued dark snapshot.
LightData was written to a native packet buffer and read back.
The initialized mask, exact bytes and live copy behavior matched.

**Isolated performance.** DarkMeter.java, bench.sh, cost.py,
A1–4, B1–4, analyze.py and stats.log. A is D119, B replaces
only the two changed classes and nested classes. Four Java 17
processes per arm in ABBA BAAB order, 384 MiB heap, four active
processors, D55 1,408 MiB. Per process discard 32 rounds and time
40 rotating batches per input, 8,192 rows per batch. Time only
the SKY decision and raw write. Reuse prefilled section maps.
Replace the dark layers before each batch. Keep bright and
edited layers across rounds. Verify every tag's size, first and
last byte, expansion counts, 256 pager encodes and decodes per
input and matching compressed hashes across all forks. Require
over 90% lower allocation and faster first writes, at most 10%
higher median CPU on each control. Values below are medians
across forks of per-fork batch metrics.

| Input | Allocation B | Median CPU ms | Median elapsed ms | p95 elapsed ms |
|---|---:|---:|---:|---:|
| Fresh dark | 17,104,896 → 196,608 | 2.342 → 0.414 | 2.370 → 0.414 | 6.924 → 0.473 |
| Full sky | 196,608 → 196,608 | 0.500 → 0.423 | 0.499 → 0.421 | 0.690 → 0.483 |
| Edited | 196,608 → 196,608 | 0.666 → 0.593 | 0.669 → 0.592 | 0.879 → 0.729 |

After collection the median used heap fell from 50,341,768 to
33,368,572 bytes. Median process p95 RSS fell from 441,460,736
to 109,811,712 bytes. Median peak RSS went from 445,849,600 to
112,660,480 bytes. The test deliberately generates hundreds of
thousands of new dark layers, retaining one batch. Allocation
pressure and JVM heap expansion amplify the RSS difference.
Controls share these processes. No standalone speed claim for
already edited or bright layers. No estimate of in-game heap,
process RSS, disk throughput, FPS or generation latency follows.

### Packaged and lighting controls

All 86 wider cases passed in wider.log, including lighting
publication, restored edges, complete bands, sparse Amplified
SKY and canonical windows. As for D119, package/stage.sh
verified all 516 main sources with the two expected changes.
Remap and clean JAR, palette and density checks passed. SHA-256
`682d8bc1484d605e819edd9798c99b94529923ee54fb672a0fa0f6bde1477f5e`.
The Fabric intermediary launcher loaded the class from this
diagnostic JAR. See package/intermediary/{compile.sh,run.sh,
verify.py,verify.log,isolated,previous}. The same 22 tests
passed on D120 and failed in four places on D119. The latter
expanded the live packet source, exposed saved bytes to live
edits and vice versa, and exceeded the allocation threshold.

Separately, package/typed/HookTest.java invoked the actual
transformed ChunkSerializer SKY callback on 256 layers. A
name-only lookup in package/hook/ matched the generated bridge
too and failed before invocation. Match the layer, Operation
and NbtCompound signature. Both JARs wrote 192 exact tags,
omitting only the 64 cleared zero layers. The candidate kept
64 of 64 untouched dark sources compact against zero on D119.
This calls the hook directly with the native omission predicate.
It does not create a ServerWorld or exercise a full chunk save.

Under `build/gates/phase5/`, packaged-storage-fiinsuol passed
the 5.7.8 reader and signed reverse checks, two reopens and
missing-region detection. packaged-coordinates-lwu1aij3 matched
52 earlier positions, rejecting clipped fields and arguments.
Keep provisionally for the isolated cost and ownership results.
Fresh writer and reader games, actual frequency, D34, D57 and
the ordinary Gradle package still need verification.

### D120 admission on 0ea8371

`build/gates/phase5/research/0ea8371/verification/` contains the
production and test source digest check and D55 logs. M1, P5.1,
P5.6, P5.9, P5.8 and full Phase 5 stopped before launch with
about 5 GiB after slab. M2, M4, M5, M6, M7 and M8 each passed.
M4 exercised the ordinary pre-existing JAR. P5.10–13 still report
one TODO each and D43 remains pending. Do not infer a current
vanilla result from the serialization fixture.

## D121 generating dark sky

P5.6, P5.8 A2/C1 and P5.12. On e45e3db, prepareExtensions
allocated 256 dense dark SKY arrays for the 4,064-block deep
window, including two halos. Use D120's InitializedDarkSky for
each of those layers. Native zero would mean missing. Each layer
now acquires private storage on a write or raw access. BLOCK,
the native band exclusion and the enable order are unchanged.

ChunkStatusFeatureBarrierMixin calls this for fresh extension-only
terrain before reconciling BLOCK. Snapshot.projectTo also uses it
outside the source band. Loading, layered SKY and complete native
bands bypass the initialization in that hook. Do not extrapolate
deep column counts to ordinary origin generation.

**Evidence.** See `build/gates/phase5/research/e45e3db/extensions/`
for intent.txt, env.txt, candidate.patch, workflow.txt and the raw
runs. The original failed the compact layer assertion (red.log).
The candidate passed 87 lighting tests including two native batches,
Nether without SKY, edited neighbors and the full LightData mask and
bytes. The new case uses chunk (−1, 2), seed 0x71ca1, a negative
10^30 vertical sector and a physical bottom of −2032.

**Measurement.** ExtensionCost.java runs under Fabric, Java 17,
four active processors, 512 MiB G1. ABBA BAAB, six warmup and
eleven measured rounds per fork. Each round creates 24 independent
native lighting providers over the same empty prototype. Time
preparation, native drain and LightData creation. Keep all providers
through a forced collection and compare against the pre-round heap.
Check one packet and all 256 raw SKY tags per round outside timing.
Process RSS includes bootstrap, explicit GC and the fixture itself.

Medians of four JVM medians per side, 1,056 measured provider
cycles per side. Process p95 uses 50 ms samples in each JVM.
The packet plus raw NBT SHA-256 was identical in all 136 rounds,
including warmup (`8439c7b0…b36a8d68`). See results.py and stats.log.

| Per provider unless marked | e45e3db | D121 |
|---|---:|---:|
| Prepare allocated bytes | 1,752,776 | 1,224,392 |
| Through packet allocated bytes | 2,490,552 | 1,962,168 |
| Retained bytes after collection | 1,272,052 | 743,668 |
| Caller CPU ms | 3.861 | 3.659 |
| Elapsed ms | 3.874 | 3.671 |
| Process p95 RSS bytes | 572,876,800 | 551,991,296 |
| Process peak bytes from getrusage | 573,718,528 | 553,195,520 |
| Whole JVM CPU seconds | 57.45 | 55.77 |

The retained difference of 528,384 bytes agrees with removing
256 separate 2,064-byte allocations. All trials still allocate
the full wire payload. This does not measure FPS, disk traffic,
generation through FULL, actual extension frequency or vanilla
parity. The production rollback is the single SKY constructor
in prepareExtensions. Leave the earlier D120 save hook intact.

**Package and restart.** Under package/, stage.sh verified all
516 source digests against D120 with only CanonicalLighting changed.
The D112 diagnostic remap kept the four original anonymous classes
with debug differences. compare.py verified only the five class
files in the CanonicalLighting family changed relative to D120's
remapped archive, 1,057 entries on both sides. The diagnostic SHA-256
is `5c5e7905d3fcbe9e62f5ab567de7f30570d76a82212e35c9fbcceca0a007b69b`.
Clean JAR, palette and density remap checks passed. Intermediary
Fabric loaded CanonicalLighting from the probe archive. D121 passed
42/42 tests. D120 failed only the new compact row assertion.

intermediary/ExtensionRoundTrip.java generated 256 SKY rows, edited
the last nibble in sections −127 and +126, invoked the transformed
ChunkSerializer SKY hook and saved through UnboundStorage. Mutating
other untouched rows after capture did not change the saved bytes.
Two fresh JVMs (D121 then D120) read every byte and rebuilt the
same native LightData after enabling the column. This exercises the
hook, store and explicit requeue in a fixture. A full server restart
with its normal loader and live terrain is still required.

The packaged coordinate replay matched 52 selections and rejected
208 clipped fields and 156 clipped arguments. The separate 5.7.8
storage copy passed two reopens, both signed owner directions and
the missing-region control. Neither replay establishes continuous
TREE entry, the full clipboard path or worldgen compatibility.
Keep this local allocation reduction provisionally. Check published
SKY canonicalization separately before changing it.

### D121 admission on 4e37064

`build/gates/phase5/research/4e37064/verification/` records the
source and test hash match. D55 refused M1, P5.1, P5.3, P5.6–9
and full Phase 5 before launch at about 4.9 GiB after slab.
M2 and M4–8 passed individually (M4 on the existing Gradle JAR).
P5.10–13 each returned one TODO. D34, D57, fresh gameplay,
the ordinary package and D43 remain open.

### D121 configured deep sky

A separate experiment at 7e5c4aa checked whether the effective SKY
save step undoes the saving. See `build/gates/phase5/research/7e5c4aa/published/`
for intent.txt, PublishedCheck.java and control.log. The first D121
measurement used a native provider without a world domain. A live
Overworld installs one before surface refresh. For the deep fixture
the terrain window places the native floor at physical Y 2096,
above even the top halo. Reproduce the nonlayered Overworld branch
of CanonicalSkyDomain.configure with install, then refresh, prepare,
drain and canonicalize. This reconstructs the domain on a real
provider without starting a ServerWorld.

| D121 setup | Compact live | Uniform tags | Expanded tags | Allocated per canonical save |
|---|---:|---:|---:|---:|
| Provider alone | 256 | 0 | 256 | 728,218 B |
| Deep Overworld domain | 256 | 256 | 0 | 175,028 B |

For each setup count the tags before reading their mutable bytes.
Check all 1,048,576 nibbles against native effective light. Allocation
is the mean of 20 saves following 20 warmups on one JVM. The
difference reflects setup on identical code. It is **not** another
optimization. The configured path already returns DARK_SKY outside
the domain before testing the layer type. Reject changing
PublishedSky.uniform here. It also controls edge repair.

**Configured control and candidate.** In configured/ compare
e45e3db and 7e5c4aa using the same D121 ABBA BAAB protocol and
byte checks. Install the domain before surface refresh outside
the timed interval. There are 1,056 measured cycles per side.
All 136 packet plus raw tag samples matched the original digest.
The median retained reduction repeated exactly, 1,272,052 to
743,668 bytes per column. Allocation through packet creation fell
from 2,490,576 to 1,962,192 bytes. Median caller CPU fell from
3.728 to 3.614 ms and elapsed from 3.741 to 3.631 ms.

Process p95 RSS **rose** from 564,492,288 to 578,146,304 bytes
(+2.42%). The median getrusage peak also rose 2.81%. Three
of four pairs had a higher p95. This reverses the initial RSS
direction. See configured/stats.log and fixed/split.log.
The first forced collection immediately before preparing the
first column had 152 MiB live on both sides, with median heap
capacity 306.5 vs 334 MiB. After the final 24 retained columns
the live totals were 181 vs 169 MiB at capacities 312 vs 334 MiB.
G1 committed capacity and live heap are different measurements.
Neither separates all native or graphics allocations.

**Regression check.** lights.log passed 88 tests. realpath/verify.py
verified the 43 packaged test identities, hashes, Fabric code source,
zero skips and errors. Both new compactness assertions failed on
D120. All 43 passed on D121. The first test remap in intermediary/
left getBiomeSource unmapped when pointed at a directory symlink.
Keep both logs. Pass the resolved production classes directory to
Tiny Remapper for inherited methods. No production JAR changed.

fixed/mappings.log confirms that all named test entries matched
and only CanonicalLightingTest and DimensionGenerationProfileTest
changed on remap. The unmatched named reference disappeared.

**Heap sensitivity.** fixed/ repeats ABBA with a diagnostic
384 MiB starting heap on both sides, the same 512 MiB limit
and 528 measured cycles per side. Both first and last capacities
were 384 MiB. The packet and tag digest and retained saving of
528,384 bytes repeated. Median caller CPU was 3.846 vs 3.522 ms.
Process p95 was 634,058,752 vs 630,124,544 bytes (−0.62%),
while whole JVM CPU rose 0.17%. The RSS sign changed again.
Keep the allocation improvement and report process memory as
inconclusive. No shipped heap flags changed. The next useful
measurement is a matched live run with a count of extension
columns and retained arrays by owner at the same progress point.

## D122 continuation reads

**Candidate based on f711985.** See [measurements](#d122-measured-continuation-reads) and [reopens](#d122-build-and-cross-reopen). P5.2, P5.8 and P5.13.
The receiver stores a multi-page HUD value under a private directory
and opens it only after the last page. GameplayAddressPersistence
also opens immutable chains through PagedValueStore. A single HUD
packet bypasses this reader. CoordinateUpload has its own file
and does not use PageInput.

For an immutable acyclic chain of n pages, the previous full reader
requests n records for delivery, n again for the slow cursor, and n
again for the fast cursor. Each request opens and checks a whole
file. The proposed reader takes the slow cursor from the current
page's checked successor and uses that link for the shared first step.
The fast cursor then has n−1 records left to read. Predicted full
read count is 2n−1, including one open for a singleton. This is a
source calculation. File opens do not measure physical disk traffic.

**Invariant.** Let x₀ be the root, xᵢ₊₁ the successor of xᵢ and
the successor of null be null. Before delivering the kth page
(k starts at 1), the checked page is xₖ₋₁, its successor xₖ and
the fast cursor x₂ₖ. At the root, the checked link is x₁ and the
first fast lookup supplies x₂. Each subsequent load advances one
page and two fast links. Compare the same non-null xₖ and x₂ₖ as
before. A stem of length s entering a ring of length r meets at
the first positive multiple of r at least s. Test the exact failure
point, including self-loops and nonzero stems. No runtime counter,
visited set, cache, shared stream or changed address format.

The earlier availablePage installed a new page with offset zero
before checking for a loop. On a caught exception, the next read
could skip the transition and return that page's bytes. This is a
source finding on a retried stream. No world corruption has been
observed. Close the failed reader on an I/O error. Repair requires
a fresh open. Keep checksums, exclusive creation and durable file
and directory synchronization unchanged.

**Initial admission and trial design.** Under `build/gates/phase5/research/f711985/continuation/`
retain original.java, intent.txt, check.sh, PageCost.java, cost.sh,
summary.py and the admission logs. D55 declined the 640 MiB isolated
test, Python gate tests, P5.2, P5.8 and the full gate before launch.
Run the original and candidate against the same retry cases, compare
file opens under strace separately from eight ABBA BAAB forks,
and check old/new cross-reopens and corrupt input. Require at least
25% lower caller allocation on 129 pages and no more than 10% median
caller CPU regression in the seven-page HUD replay. Any changed bytes,
fault frontier or failure cleanup rejects the change. Keep all
packaging and matched gameplay checks open.

**P5.2 report coverage.** The existing Gradle XML in
`continuation/receipt/previous-3.xml` lists only three methods.
A class-level check can still accept that subset. Require these five
methods together in the Gradle report for
`dev.kyoki.unbound.gameplay.PagedValueStoreTest` via `junit-methods`.

- `valueBeyondOldOneMiBFieldLimitStreamsAcrossDurableReopen`
- `changedOrTruncatedContinuationFailsInsteadOfReturningAnotherValue`
- `referenceIsNotPublishedWhenWriterFails`
- `cycleDetectionStopsAtTheSamePageAndCannotBeBypassedByRetrying`
- `failedLookaheadNeverReleasesTheUncheckedPageToABulkReader`

A missing method or report leaves coverage incomplete. Fail a malformed
report, wrong owner, count mismatch, duplicate case, skip, error or
failure. The extra check covers method presence in one report. It does
not establish which binary produced that report. Keep fresh M1 and
the selected artifact checks. See `receipt/unit.log` and
`receipt/p52.log` for D55 refusals before either new check ran.

### D122 measured continuation reads

At f711985 with the local D122 changes, the original reader passed
three of five cases. It returned a byte after cycle rejection and
allowed a bulk retry after missing lookahead. The candidate passed
all five. In the table A is the original and B reuses the verified
link. The test loads real files using PagedValueStore and submits
actual frames to HudPageTransport.Receiver on one calling thread.

| Work per operation | A → B page reads | A → B caller allocation | A → B caller CPU | A → B elapsed |
|---|---:|---:|---:|---:|
| 1 durable page | 3 → 1 | 5,560 → 1,920 B | 0.642 → 0.339 ms | 0.652 → 0.341 ms |
| 7 durable pages | 21 → 13 | 184,696 → 113,208 B | 1.142 → 1.015 ms | 1.153 → 1.014 ms |
| 129 durable pages | 387 → 257 | 3,827,128 → 2,541,496 B | 11.242 → 7.827 ms | 11.357 → 7.987 ms |
| Single HUD frame | 0 → 0 | 1,096 → 1,096 B | 0.044 → 0.043 ms | 0.043 → 0.040 ms |
| Seven HUD frames | 21 → 13 | 965,248 → 889,912 B | 2.906 → 2.694 ms | 2.942 → 2.719 ms |

A separate strace run counted successful read opens and per-file
multiplicity, including a two-page control at 6 → 3. The other
columns are medians of four JVM medians per variant in ABBA BAAB
order. Each 96 MiB heap JVM used Serial GC, two active processors
and tier 1 compilation. Each durable size used four warmups and
12 measured reads. Each HUD workload used eight warmups and 32
measured receives. Check content, EOF, completion order, equality
and private directory cleanup. Trace runs are excluded from timing.

The 129-page caller allocated 33.59% less, exceeding the 25% target.
Seven-frame caller CPU fell 7.30%, within the 10% regression limit.
Median sampled process p95 RSS across these short forks fell from
76,052,480 to 75,165,696 B. The CPU and memory measurements apply
only to this workload. D34 needs independent paired terrain results.

Raw evidence under `build/gates/phase5/research/f711985/continuation/`
includes Atrace and Btrace, A1–4 and B1–4, per-fork samples and JVM
commands. See `resume-1535/` for red.log, green.log, results.log,
the source patch and guard records. Keep prior refusals separate.

### D122 build and cross-reopen

The Gradle build in `build/gates/phase5/run-xtpoao76/M1.log` passed
1,284 regular tests with no skips. The separate physical GPU task
passed five cases on AMD Custom GPU 0405 (RADV VANGOGH), covering
the terrain batch and native noise for Normal, Amplified, Nether and
End. See `resume-1535/gpu/xml/`. Both the old and new method lists
were checked. The old three-case PagedValueStoreTest was correctly
incomplete and the fresh report had all five cases. M2, M4–8 and
P5.2 passed individually. The focused `run-0old3epu` result was
`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`.

The remapped JAR SHA-256 was
`76257091c5b428239781e06f7fcf4fe495e92a2dad74bdb3bbd13d85af31ca1a`.
In `resume-1535/cross.log` this JAR and the earlier D121 diagnostic
JAR each wrote 57,585 bytes. Two fresh JVMs on the other build read
the original bytes through EOF and left all file hashes intact in
each direction. Separately, `packaged-storage-fguc2r7f` used the
published 5.7.8 JAR and the Gradle candidate. It matched 36 payloads
on each of two restarts, checked 48 signed records each way, rejected
the missing region and preserved 91 original and 93 copy files.
These are disposable storage fixtures. Existing worlds were untouched.

Keep the validated reader. Its benefit is limited to page readers.
The next resource comparison still needs an actual matched vanilla
workload and the separate client route.

### D122 matched admission

D55 admitted the focused gameplay checks and the private clipboard
replay. It refused the full P5.8 budget of 8,704 MiB plus reserve
before any server or client opened. It also refused the 7,168 MiB
Amplified contiguous 8/5 server comparison at 10,345,928 KiB after
slab, below the required 10,485,760 KiB. See `resume-1535/P5.8.log`
and `resume-1535/pair.log`. Retain the prior matched failures until
a full replacement comparison is measured on the combined build.

### D122 Amplified control

On 2027-01-01 at 6df44f5 the paired runner lacked memory. Run
UNBOUND then vanilla separately on the same 8/5 contiguous route.
See `build/gates/phase5/research/6df44f5/generation/` for intent,
host, commands, manifests, JVM inputs, four sets of ordered ACKs,
requests.tsv, summary.log and cost.csv. No changes to the benchmark.
Each server used Java 17.0.21.1, eight processors, the same G1 flags,
a 3 GiB heap, seed zero, 16 warmups and 200 measured FULL requests.
The two fresh reload JVMs made zero generation stage calls.
UNBOUND used 4,064 blocks, compact numeric ownership and format 4.
Vanilla used 384 blocks without the production mod. The UNBOUND
write recorded 228 GPU terrain columns and up to three private workers.

| Sequential observation | Median / p95 / mean / max ms | CPU ns | p95 RSS bytes | I/O bytes | High water through last ACK KiB |
|---|---:|---:|---:|---:|---:|
| Vanilla | 55.098 / 108.665 / 62.096 / 260.441 | 23340000000 | 1130942464 | 10407936 | 1105264 |
| UNBOUND | 107.580 / 297.258 / 134.552 / 399.919 | 70230000000 | 1065738240 | 5521408 | 1040124 |
| Vanilla reload | 0.990 / 2.052 / 3.832 / 184.483 | — | — | — | 912472 |
| UNBOUND reload | 28.850 / 220.338 / 66.697 / 444.197 | — | — | — | 924648 |

The generation median gap was +52.482 ms, p95 +188.593 and
mean +72.456. CPU was 46.89 s higher. Sampled p95 RSS was
65,204,224 bytes lower and I/O was 4,886,528 bytes lower.
This fixed-order diagnostic has no alternating peer, client,
presentation or D57 data. It cannot certify D34 or attribute any
difference to D122. The prior matched failures still stand.

| Private / public noise calls | Count | In slowest ten | Median / p95 / mean ms | CPU seconds |
|---|---:|---:|---:|---:|
| 1 / 1 | 142 | 0 | 99.795 / 159.126 / 106.981 | 37.75 |
| 2 / 1 | 18 | 0 | 135.262 / 195.562 / 140.070 | 4.70 |
| 3 / 1 | 26 | 0 | 169.300 / 207.058 / 172.485 | 7.33 |
| 7 / 3 | 14 | 10 | 340.258 / 399.919 / 336.664 | 20.45 |

Keep both targets. The common shape consumed 53.8% of CPU and
the largest shape 29.1%. The ten slowest writes were ordinals
1, 2, 4, 3, 0, 24, 64, 144, 44 and 124. The slow reloads at
3, 2, 1, 44, 4 and 144 also occurred among those ten despite
zero new generation. Separate lighting and deserialization from
noise before changing worker scheduling or cache sizes.

### D54 Zig SKY source trial

P5.8 and P5.12, 2027-01-01. This isolates the mixed branch of
SkyIslandLight.propagate after cutoff construction. The untouched
fully open shortcut clears a whole section. The mixed branch must
preserve any earlier light below the cutoff and emit updates in Z,
X, descending Y order. Transfer only physical section data after
the owner, dimensions and group have been resolved in Java. Use a
single 23,552-byte direct buffer per worker for 256 cutoffs, 1,024
neighbor cutoffs, 2,048 initial bytes and up to 4,096 ordered records.
Each call copies the cutoffs and existing light in, then the light
back, and reconstructs packed queue entries. Reuse the backing
arrays. The fixture includes the copies, JNI boundary and queue
writes. It excludes group discovery, lazy layer materialization,
queue growth and subsequent propagation. No game hooks or saved
data changed.

At 6df44f5, see `build/gates/phase5/research/6df44f5/sky/` for
intent.txt, first-source and light-8IhBwFWy. The binding and scan
use Zig 0.17.1 ReleaseSafe, without a second native language.
Use Temurin 17.0.21.1 and the named Minecraft 1.20.1 classes for
ChunkNibbleArray.set, BlockPos.asLong and class_8531.method_51578.
Check every nibble and the complete ordered queue on 4,096 sections
at signed section bases −2,048 through 2,032. They matched across
6,684,061 events including entirely full queues. Reject missing,
heap, short and misaligned buffers. Exercise the Java fallback outside
the physical test range. A swapped west/east pair failed section zero.

Four Java and four Zig processes in ABBA BAAB order used two active
processors, Serial GC and a 128 MiB heap. Each row is a median of
four JVM statistics in ms per 256 sections. Every scene has 32 warmup
and 32 measured batches per fork. Paired input signatures include
warmups. The workload is synthetic and hardware speed varied between forks.

| Initial exchange | Median elapsed Java → Zig | p95 elapsed Java → Zig | Median thread CPU Java → Zig |
|---|---:|---:|---:|
| Mixed cutoffs | 9.113 → 8.593 | 9.344 → 8.818 | 9.091 → 8.577 |
| Mostly open | 7.197 → 3.203 | 8.137 → 3.317 | 7.170 → 3.195 |
| Fully blocked | 0.114 → 0.154 | 0.172 → 0.209 | 0.115 → 0.153 |
| Full queue | 17.156 → 16.539 | 17.466 → 16.667 | 17.110 → 16.487 |

The first exchange returned five booleans in each packed event.
Mixed CPU fell 5.66%, below the preregistered 10% requirement.
Blocked sections regressed. Both had zero median measured caller
allocation. Median sampled process p95 RSS was 129,339,392 versus
129,816,576 bytes. The first Java and last Zig mixed batches took
roughly half the time of their other three forks. Reject this version
for integration. Test the packing separately and profile actual usage.

### D122 attribution on the same coordinates

See `build/gates/phase5/research/6df44f5/profile/`.
The Java 17 replay in unbound-profile-xhnyzxo2 added JFR profile
recording, NMT summary and GC logs to the sequential control.
The two JVMs completed all 432 grants including warmups with identical
coordinates and source manifests, 228 GPU columns on write and zero
generation calls on reload. Check each profiling path independently.
Strict per-request noise counts did **not** match. At 100 and 199
the private count changed from two to three. At 103 and 139 it
changed from three to two. The 1/1 and 7/3 request sets matched.
Keep both failed summary checks. The attribution pass checked the
actual counts and kept each request in its observed group. It cannot
supply a paired comparison or isolate the cost of JFR.

| JFR measurement | Write | Reload |
|---|---:|---:|
| Median / p95 / mean ms | 108.459 / 279.750 / 134.006 | 32.249 / 248.206 / 73.691 |
| Total elapsed difference vs plain | −0.406% | +10.487% |
| Execution samples inside measured grant windows | 3,015 | 1,138 |
| OreFeature / VerticalTerrainGeneration | 1,440 / 586 | 0 / 0 |
| GenerationLightBatch / ChunkSkyLightProvider | 128 / 82 | 999 / 693 |
| LightStorage / ChunkSerializer.deserialize | 84 / 0 | 611 / 44 |
| SkyIslandLight.propagate | 12 | 0 |
| Sampled allocation weight B | 9,947,216,416 | 3,155,310,744 |
| Collections / pause sum ms | 91 / 295.349 | 137 / 395.934 |
| Committed JVM / heap KiB before histogram | 975,329 / 669,696 | 835,077 / 536,576 |
| Live class histogram bytes after collection | 418,145,128 | 365,952,024 |

Each stack family counts once per execution sample. Families overlap.
The time windows include acknowledgement work. Heap totals include
arrays with shared or unknown ownership. The profiler's write p95
RSS of 1,309,806,592 bytes exceeds the plain run and belongs only
to this diagnostic. Do not equate committed or live bytes with RSS.

For 1/1 versus 7/3 writes, OreFeature was present on 717/1,491
and 407/812 samples respectively. On reload at those same addresses,
GenerationLightBatch accounted for 448/548 and 317/333 samples.
The new Zig experiment covers initial source emission, a small part
of generation. It cannot address the main observed reload cost.
Investigate the repeating LightStorage.getLightSection and
ChunkSkyLightProvider.method_51531 calls before proposing a live change.

### D54 packed SKY events

Use the same thresholds, bytes and JNI boundary. Replace Java
repacking of each event with the original flags in the upper bits
of the existing 32-bit result. In the named 1.20.1 class_8531
method_51578 the level is 15 and direction bits start at ordinal
plus four. UP is absent from these sources. The new reader rejected
the old exchange at mask 1. The west/east mutant failed at mask 8.
The new pair matched all 32 direction inputs plus all 4,096 original
sections and 6,684,061 events. Costs again include transfer, JNI and
ordered queue writes. See `sky/packed-intent.txt`, flags-old.log and
light-iIubZib8 under the [first trial](#d54-zig-sky-source-trial).
Use [the diagnostic](../scripts/lighting/README.md) to reproduce.

| Packed exchange | Median elapsed Java → Zig ms | p95 elapsed Java → Zig ms | Thread CPU Java → Zig ms |
|---|---:|---:|---:|
| Mixed | 9.233 → 3.634 | 9.586 → 3.779 | 9.202 → 3.619 |
| Mostly open | 7.159 → 2.532 | 7.549 → 2.747 | 7.135 → 2.521 |
| Fully blocked | 0.117 → 0.162 | 0.188 → 0.255 | 0.118 → 0.161 |
| Full queue | 17.116 → 5.890 | 17.361 → 6.318 | 17.068 → 5.865 |

Median of the four sampled process p95s was 129,808,384 versus
127,186,944 bytes. Median caller allocation was zero on each side.
Mixed CPU fell 60.7% and p95 fell 60.6%. Even the fastest Java fork
had higher mixed CPU than all four Zig forks. Blocked CPU rose 36.6%.
Keep this diagnostic. Test a no-source bypass before considering
integration. Require exact observer order, layer materialization,
fallback, supported hardware, packaging and real-world replays.
Do not install a version-specific JNI path on this evidence.

### D122 reload lookup stacks

In `profile/lookups.log` there were 454/1,138 reload execution
samples with LightStorage.getLightSection. Of these, 222 went
through hasSection on the sky increase path and 83 through get
on the same propagation method. The 1.20.1 ChunkSkyLightProvider
method_51531 checks section presence and then reads the nibble.
Both go through a light section lookup. A growth in the number
of cache entries did poorly in the [earlier Nether experiment](../WALL_OF_SHAME.md).
Measure an exact, single-section read with native domain guards and
unchanged callback ordering before introducing another cache.

### D54 rejected admission scan

Only in the isolated experiment, check whether at least one own
floor is at or below the current top before copying anything to Zig.
Keep all JNI and queue checks. The original entered JNI for a fully
blocked section (sky/bypass-red.log). The new version avoided the
transfer and preserved the last direct cell even when it was the only
one. The first mutant also altered the last source's queue, stopping
before the intended direction control. Hold those two adjacent cutoffs
equal in that fixture only. The separate mutant failed mask 8 again.

In light-ut3H4QlI the 4,096 sections and 6,684,061 events still matched.
Mixed CPU fell from 9.196 to 3.628 ms per batch. Blocked CPU rose
from 0.114 to 0.275 ms and p95 elapsed from 0.132 to 0.315 ms
including the extra pass over 256 floors. Reject and remove this
admission scan. Preserve bypass-source and light-ZjoosBJH beside
the complete run. The checked-in diagnostic retains the packed
version. Only test a future minimum while gathering the already
required group cutoffs. The 1,138-sample reload profile gives the
increase path priority.

### Rejected same-section sky lookup

P5.8 at b679602. The 1.20.1 increase queue in ChunkLightProvider
method_51567 reads the source light before calling method_51531.
Test the hypothesis that skipping a second presence check for a
neighbor in the same physical section would improve reload work.
Keep the sky transfer guard. Restrict the shortcut to a configured
domain and exact vanilla provider and storage classes. Preserve the
other lookups, nibble reads, decreases, callbacks and publication.
Use separate test overlays only.

See `build/gates/phase5/research/b679602/sky-lookup/`. In shadow-test
the original test still ran on every call. In the striped scene
3,937,692 of 4,565,184 queries were local, all present. Solid had
2,304 of 2,304. Open had no calls. The overlays used the working
writer tables, native providers and actual block geometry over
3×3 columns from Y 64 through 575. Each final field contained
1,179,648 bytes with both SKY and BLOCK. Every byte matched the
base across all three scenes and five JVMs. Measured edge counts
also matched. The first wrapper stopped after A1 because Fabric
prefixes the mode marker. The corrected reader required the prefix
and retained the same raw files.

Run two base and two changed JVMs in ABBA order. Use 60 warmups
and 100 measured passes per scene with four processors and a
512 MiB heap. Exclude the counting run. In analyze.log mixed median
caller CPU fell from 3.877 to 3.817 ms, 1.55% against a required 5%.
Median p95 elapsed rose from 4.748 to 5.621 ms, 18.38% against a
5% limit. Reject the shortcut. Query counts alone overstate the
opportunity in the native two-entry cache. This does not establish
safety under reentrant callbacks or give a matched server cost.
A new trial should address more work per call, preserving queue
order across source increases, decreases and neighbor edits.

## D123 light queue growth

At c7a4904, inspect the D122 Amplified 8/5 reload recording under
`build/gates/phase5/research/6df44f5/profile/unbound-profile-xhnyzxo2/reload/`.
In 200 measured request windows the increase and decrease queues
accounted for 715,952,840 and 58,946,928 bytes of JFR allocation
sample weight, respectively. Both stacks grew long arrays in
LongArrayFIFOQueue. Together they account for 24.6% of the
3,155,310,744 sampled bytes. This estimates allocation pressure.
Resident memory and the total CPU cost require separate measurements.

See `build/gates/phase5/research/c7a4904/sky/` for QueueProfile.java,
trace.log, the pinned fastutil 8.5.9 bytecode, intent, controls,
commands and raw measurements. The writer still installs the queue
only on empty exact vanilla slots in supported light storage. The
initial page uses the inherited 32 words. Growth links another page
of 512 words or reuses one detached page. During propagation the
writer may retain one spare. Drain or clear releases all links and
keeps only the current head, at most 4 KiB of payload. After a large
drain that can retain more than D122's reset to a small array. No
global pool, extra workers or per-word JNI calls. A Java serialization
proxy copies only the live range on explicit serialization. The
Minecraft save format and the light engine's work order stay unchanged.

The D122 control failed the warmed allocation check at 5,243,056
bytes for 131,072 pairs. D123 used 2,117,632 bytes for 2,097,152
bytes of work and allocated zero on drain. Six tests cover growth,
drain, steady propagation at 521 pending pairs, both ends and
serialization, interleaved native order and existing or custom slots.
The old three-method XML failed the new P5.6 requirement.

Replay the same 3×3 native lighting scene as the lookup experiment,
using the configured writer in eight independent Java 17 processes
in ABBA BAAB order. Each uses four processors, a 512 MiB heap and
60 warmups plus 100 timed reconciliations per scene. All 24 final
packed SKY/BLOCK fields matched their respective controls byte for
byte over 1,179,648 positions each. All 2,400 measured passes had
the expected edge counts of 0, 0 and 3,072. Report the median of
four fork medians or four nearest-rank p95s per variant.

| Scene | Caller allocation B | Caller CPU ms | Elapsed median ms | Elapsed p95 ms |
|---|---:|---:|---:|---:|
| Open | 26,520 → 26,520 | 0.410 → 0.415 | 0.415 → 0.413 | 0.639 → 0.626 |
| Solid | 26,520 → 26,520 | 0.378 → 0.371 | 0.386 → 0.375 | 0.562 → 0.564 |
| Striped | 982,600 → 627,864 | 3.709 → 3.476 | 3.747 → 3.503 | 4.738 → 4.529 |

The striped case met the trial thresholds of over 25% lower allocation
and no regression above 5% CPU or 10% p95. Allocation fell 36.1%,
CPU 6.27% and p95 4.41%. Open CPU rose 1.24% and solid p95 rose
0.34%. Keep the candidate provisional. Revert the queue change on a
light mismatch or a confirmed whole-game regression. D34, D53 and
D57 still apply to the combined build.

### D123 build

On c7a4904 with the candidate applied, M1 in `run-cqfqqygj` passed
1,292 tests across 237 suites with no skips, errors or failures.
The five physical tests were included in that total. They recorded
AMD Custom GPU 0405 (RADV VANGOGH) for all four native noise
profiles and the signed grid. M2 and M4–M8 passed separately.
The candidate JAR SHA-256 is
`e1f5e8a89d67bbd53bbbb23d881e14a3afcc9caaad8e6c4da62e0f0a0784e331`.
See the same sky directory for d123.jar, new.xml and current.log.
After isolating the two launcher fixtures, all 165 Python tests
passed twice, with ordinary and compact host settings. This includes
the test removing each required queue method from the report in turn.

### D54 buffer ownership replay

Kyoki prioritizes explicit control of low-level work. Document the
[23,552-byte scratch buffer](../scripts/lighting/README.md#work-and-buffer-ownership-under-d54)
and check the bytes outside each declared output. In the same c7a4904
sky directory, old-check.log records the old checker accepting a Zig
mutant that changed one bit in the first unused event. In
`light-eHgC7VW2/`, negative-write.log rejected that change at offset
7,168. The direction mutant failed mask 8. The original kernel passed
the input, guard, unused output and rejected height checks, plus
4,096 sections and 6,684,061 events. The eight-fork replay recorded
mixed CPU 9.193 → 3.583 ms and blocked CPU 0.114 → 0.169 ms per
256 sections. Keep this Zig kernel diagnostic only. D123 uses Java
for the existing fastutil event interface.

## D124 blocked sky

The game gathers the source cutoffs once per atmosphere group. A
section can emit direct sky only if at least one local cutoff reaches
its top voxel or lower. A neighbor can illuminate it indirectly, so
skip only direct emission. Keep the existing light, neighbor updates
and lower atmospheres. Compute a fresh minimum in the same pass on
each sweep. The maximum across both local and neighboring columns
continues to control the fully open case.

In Minecraft 1.20.1 LightStorage.method_51547 copies a clean section
on the first request for writable storage. Check for an existing
section with hasSection when first entering a group and ask for the
writable view only after the direct source check. Store the 256 local
cutoffs and the 64 cardinal neighbors in one 18×18 array, leaving
the four corners unused. That reduces floor reads per group from
1,280 to 320 and scratch payload per sweep from 5,120 to 1,296
bytes. No cross-call cache or new saved state.

### Measured source sweeps

See `build/gates/phase5/research/210cfee/blocked/`. The original A
failed both the blocked scratch test and the published row identity
test. In the first trial, adding the minimum alone increased open
CPU by 11.0%, solid CPU by 6.24% and mixed p95 by 14.02%. Reject
that version. See analyze.log and details.log. The second trial
in edge/ used the smaller array. Both trials ran the actual
configured 1.20.1 writer on a 3×3 grid spanning Y 64 through 575,
with roofs at 544. Time the center column's source sweep through
publication including cutoff collection. Use ABBA BAAB, 60 warmups
then 100 measurements per scene per JVM, four processors and a
512 MiB heap. Report medians across four fork statistics on each side.
Each trial matched 24 packed SKY and BLOCK fields of 1,179,648
positions each.

| D123 → smaller array | Elapsed median ms | Elapsed p95 ms | Caller CPU ms | Allocation B |
|---|---:|---:|---:|---:|
| Open | 0.495 → 0.382 | 0.708 → 0.532 | 0.493 → 0.380 | 16,096 → 12,256 |
| Solid | 0.499 → 0.414 | 0.677 → 0.595 | 0.493 → 0.410 | 19,168 → 18,064 |
| Striped | 1.649 → 1.671 | 2.444 → 1.913 | 1.639 → 1.661 | 235,248 → 231,408 |

In edge/widecase-game.log all 19 window lighting tests passed.
The irregular roof comparison checked 49,152 center voxels against
unmodified native sky at group bases 320 and −192. The edit test
opened and closed the last shaft, checked a top-cell-only source
and retained a level 14 indirect neighbor across another sweep.

### Zig dispatch

The diagnostic now records the minimum during fixture construction
and skips staging and JNI on a blocked section. It still tests the
raw kernel separately. The first swapped-direction build failed the
new last-cell assertion before the expected mask assertion. Run
the original direction checks first and keep both controls.
In light-M7iq0IjL the altered kernels failed mask 8 and offset
7,168. The original passed 4,096 sections and 6,684,061 events.
Per 256 sections the hybrid path cut blocked caller CPU from
0.223 to 0.030 ms, median elapsed from 0.223 to 0.029 ms and p95
from 0.237 to 0.046 ms. Mixed CPU fell from 5.388 to 3.657 ms.
The blocked saving comes entirely from skipping work on the caller.
These numbers exclude cutoff construction. The Zig kernel remains
outside the production JAR. The game trial above includes the cost
of gathering cutoffs and uses the JVM event path.

### D124 warm roof comparison

The short trial omitted several roof shapes. Under edge/shapes/
compare the original game code and the smaller array in BAAB ABBA
order on striped roofs, sparse holes, uneven roofs, scattered blocks,
one shaft and a solid roof. Use 200 warmups then 200 measured sweeps
per scene per process. Retain the 5% CPU and 10% p95 regression
limits, require lower solid roof CPU and allocation and check that
the sum of the six median CPU totals improves. Treat this equal
workload mix as a diagnostic. Each trial compares 48 complete fields
and records 9,600 measured passes. The timings include publication.

| Trial under edge/ | Sum of median CPU totals, D123 → trial | Result |
|---|---:|---|
| shapes | 1,093.38 → 1,166.92 ms | Reject the rim alone. Solid CPU +103.85% despite 25.98% lower allocation. |
| bottom | 1,109.27 → 1,068.36 ms | Fill a whole section if the maximum equals the group floor. Uneven p95 +10.58% breaches the limit. |
| bright | 990.27 → 991.22 ms | Extending the fill to other exact base rows and emitting just the downward events raised sparse-hole CPU by 32.13%. Reject. |
| split | 1,037.50 → 863.74 ms | Moving the mixed loop into its own method and reading each neighbor once per column lowered median CPU in every scene. Sparse-hole p95 rose 13.25%. Reject this version. |
| rows | 1,026.65 → 880.94 ms | A minimum per row still raised sparse-hole p95 by 16.48%. Reject. |
| collect | 1,022.55 → 888.89 ms | Separating group collection from the sweep raised sparse-hole CPU by 12.79%. Reject. |
| mask | 1,108.97 → 848.72 ms | Descending row masks reduced CPU in every scene. See below. |

These trials matched every packed byte. Compare only within each trial
because control timings varied between runs.
VmHWM is a high water observation through the last field, distinct
from D53's sampled process p95 RSS.

In rows/stagecost.log and split/compiler.log the sparse scene showed
an expensive source pass each seventh iteration. In rows/B1.log
passes 202, 209 and 216 took 228, 335 and 314 microseconds before
publication. The usual time was around 96 microseconds. In the
instrumented split run the pattern persisted without one matching
compiler event per spike. The final shell reader used a leading space
in the filename. Read the intact compiler.log and jit.xml directly.
The cause remains open.

### D124 descending columns

The mask trial keeps one 16-bit set in an int for each row after
the 324 heights, for 1,360 bytes of scratch payload. A set bit means
the source still needs examination. If its cutoff exceeds this
section's top it must also exceed all lower tops in this group.
Remove the bit until the next group. Visit low bits first to keep
the original queue order. Every call starts with new scratch. A
fully bright section at the group floor can use a uniform fill
because no downward update can cross the floor. Equality elsewhere
still uses the ordered emitter. Each candidate must match all
fields against D123 with the existing native writer and light engine.

| Warm scene | Median CPU change | p95 time change | Median allocation change |
|---|---:|---:|---:|
| Striped | −22.90% | −20.11% | −3.36% |
| Sparse holes | −20.24% | −0.84% | −9.15% |
| Uneven | −33.37% | −28.99% | −4.25% |
| Scattered blocks | −19.81% | −7.29% | −1.40% |
| One shaft | −34.42% | −44.41% | −3.91% |
| Solid | −56.65% | −58.55% | −51.27% |

See edge/mask/analyze.log and B-game.log for the 48 field
comparisons and 19 window tests. The median process high water
through the last scene fell from 580,198 to 564,472 KiB across
four forks. Treat the sparse p95 result as near parity. This is a
source replay, without a vanilla server peer or a rendered route.

In edge/mask/short/analyze.log the independent original ABBA BAAB
trial matched 24 further fields. In open, solid and striped scenes
respectively, median CPU fell 71.36%, 44.53% and 30.77%. P95 elapsed
fell 52.82%, 55.05% and 44.38%. Caller allocations fell 61.93%,
13.02% and 3.36%. Keep these measurements separate from the longer
reverse-order trials. No estimated FPS or generation gain follows.

### D124 build evidence

At 56d4757 with the mask candidate, run-792f81g7 passed M1 with
one Gradle worker, a 768 MiB daemon, the normal 2 GiB test heap,
four active processors and physical GPU tests enabled. All 1,294
tests in 237 suites passed including five AMD VANGOGH checks. M2 and
M4–M8 passed separately. See edge/mask/build/ for the previous XML
rejection, both required new methods, 165 Python tests, commands
and d124.jar. Its SHA-256 is
`ff6b2fed7e3f64e3ff4896c2e6e8fc47b2af8235e259a988b2b80b18dd7de4bd`.

### D124 packed writes rejected

At 9dc4bd4 compare the current descending masks (A) with an isolated
change to the mixed section loop (B). Minecraft 1.20.1 ChunkNibbleArray
stores adjacent X levels in one byte. In the trial only, obtain the
writable array once per section, OR the source nibble with 15 and
preserve its neighbor. Keep the setter on subclasses. The direct
event order, cutoffs and group lifetime are unchanged.

See `build/gates/phase5/research/9dc4bd4/packed/` for intent, run.sh,
commands.txt, both game logs, all fields and analyze.log. Both passed
19 window tests. All 48 fields matched across BAAB ABBA with the same
six scenes, 200 warmups and 200 samples per scene per JVM. The sum of
scene median caller CPU totals fell from 875.29 to 825.01 ms (5.74%).
Median caller allocation was unchanged in every scene. Striped roofs
breached the 10% p95 limit at 1.307 to 1.464 ms (+11.97%). Reject B
and retain D124. The measurements cannot establish a gain in FPS,
whole-server RAM or generation time against vanilla.

## First page of private ore writes

P5.8 and P5.12 at c94fbf7. See `build/gates/phase5/research/c94fbf7/overlay/`.
OreFeature appeared in 1,440 of 3,015 [Amplified generation samples](#d122-attribution-on-the-same-coordinates).
Only 72 samples started at OreWrites.bucket. Leave native vein geometry,
host checks, random draws and placement wrappers intact. Test two changes
to the temporary lookup table inside one private owner. The table is
discarded after freezing. Cache accounting uses the final contribution.

In the first screen, use fourfold growth after 32 and 128 entries,
skipping two reallocations before the first 512-entry page is full.
In the second, also halve the 32,768-slot index and allow 75% occupancy
before widening it. The second screen saved 12.43% on allocations but
cost 7.41% more CPU, so reject the denser index (fill-summary.log).
The first screen saved 3.08% on allocations and 8.21% on CPU
(early-summary.log).

### Independent forks

Replay the recorded 256 owners from section-299c2f3. Require identical
state identities for 3,275,318 reads and 1,917,150 writes and the same
1,844,729 ordered keys with their original and final states. Each of
eight separate Java 17 processes in ABBA BAAB order verified those
controls, warmed 16 times, then timed 40 repetitions. The control and
candidate used the same class and method names. See confirm.sh, score.py
and score.log. Median of four fork statistics per side, per replay.

| Measurement | D80 | Earlier fourfold growth | Change |
|---|---:|---:|---:|
| Median elapsed | 86.234 ms | 81.556 ms | −5.42% |
| p95 elapsed | 109.209 ms | 107.283 ms | −1.76% |
| Median caller CPU | 85.328 ms | 80.570 ms | −5.58% |
| Median allocated | 43,354,528 B | 42,019,232 B | −3.08% |

In sizes.log, including growth, allocation stayed flat through 32
positions, rose 1,024 bytes at 33–64, fell 1,072 bytes at 65–128,
rose 3,024 bytes at 129–256 and fell 5,216 bytes at every tested
size from 257 through 65,537. The recording contains 1,651–14,209
positions per owner. Its distribution does not cover sparse owners.
The final capacity and live array sizes are unchanged from 257 on.
These measures exclude the costs of native generation, publication,
GC on other threads and the lifetime of the process.

### Live placement and restart

Use both compiled versions on separate copies of the named class
tree, changing only OreWrites. See live/runner.py, both registered
feature reports, both board worlds and their raw samples. Each server
had an 896 MiB heap, four active processors and a 2,688 MiB D55
budget. Only the checkerboard writers had profiling enabled.

The registered fixture used control then trial. Both found 89 ore
and 254 excluded hosts, with matching translated positions. The
checkerboard ran trial then control. Both 32,512-cell columns
matched across restart. Both compressed files and all 18 route
selections matched across arms. Whole-process changes in report.log
include boot and shutdown. Sample the process at about 50 ms intervals.

| Server | Wall | CPU | p95 RSS | Read | Written |
|---|---:|---:|---:|---:|---:|
| Registered ores | +12.67% | +2.81% | −0.93% | −4.86% | −0.04% |
| Checkerboard writer | −1.65% | +2.19% | −1.33% | −5.41% | +0.07% |
| Checkerboard restart | −14.86% | +1.31% | −1.00% | +8.05% | −2.53% |

The writer's JFR sampled 389,277,520 → 405,075,856 bytes on stacks
that included OreWrites and 12,260,435,880 → 12,036,719,576 overall.
The first figure includes geometry reached through the overlay.
Neither weighted estimate directly counts array allocations. See
sampled.log. The registration and board runs are different workloads.
One pair each cannot establish causality, FPS or vanilla parity.

### Placement size census

A separate diagnostic counted index growth and recorded frozen sizes.
The initial console stream cut off after five categories during shutdown.
Discard board-histogram.log. The corrected writer used a private file
with a completion marker and a second set of counts at every growth
edge. The summed distribution matches each counter independently.
See census/inject and live/sizes.py, with results at
`../skyfields/stats-ore.log` and `../skyfields/stats-board.log`.
The two new fixtures matched the registration markers and the control's
compressed checkerboard respectively. Exclude instrumented server
timings. The distribution is specific to those executions.

All 375 registration owners exceeded 256 positions. Of 12,644
checkerboard owners, 2,028 stopped by 32, 472 at 33–64, 1,320 at
65–128, 1,827 at 129–256 and 6,997 above 256. Applying the measured
size differences estimates 1,956,000 and 31,903,216 fewer allocated
bytes respectively. The two most expensive intervals affected 2,299
checkerboard owners. Keep D80 unchanged. All three server CPU
observations moved against the trial and the registration wall
time rose 12.67%. Only the experiments use these growth policies.

## Sky island ore density rows

P5.6, P5.8 and P5.12 from c94fbf7. Local evidence lives in
`build/gates/phase5/research/c94fbf7/skyfields/`. The private
extension owner checks whether any island surface intersects the
band and its halo. An empty neighborhood can exit before any block
query. The shape table and sky biomes use SkyIslands directly.
The first trial built the sampler on the first block query. Explicit
air reads still allocated 788,096 extra bytes in clip/red.log. D126
waits for the first block inside a shape in a sky-only column and
reuses the sampler thereafter.
Keep mixed windows and D92 shared bands eager. The same captured
context, geometry bounds, coordinate identity and biome source
remain with one worker. No shared cursor, saved data or change to
the shape test.

The original 64-column test in red.log allocated 1,049,600 extra
bytes when the unused extent grew from 432 to 4,064 rows. Both
sample the same physical Y interval [432,848). The first focused
run passed 27 tests. In edge.log the four geometry methods included
a separate overlap with a window starting 256 lower, inside the
native band. Check 46,080 block reads, first biome and shape access,
and 768 height lookups across opposite signs of googolplex and zero
horizontal sectors. This is a local alignment and sampling check.

### First trial in real upper worlds

See live-check.log and live/ for four fresh servers. Each used the
isolated D125 launch with an 896 MiB heap under D55 at 2,688 MiB.
Only the compiled OreGeometry class was exchanged between arms.
Run Amplified control first and Normal trial first. In all four,
the FULL fixture at a vertical sector of 10^30 recorded 19,483
non-air blocks including 540 ores and 1,020,901 air blocks. Translated-frame
snapshot, biome, decoration and light assertions ran in the fixture.
The counts alone cannot establish identical world bytes.

| Server | Wall s | CPU s | p95 RSS bytes | Read bytes | Written bytes |
|---|---:|---:|---:|---:|---:|
| Amplified control | 64.89 | 140.98 | 811,683,840 | 195,698,688 | 41,721,856 |
| Amplified trial | 72.94 | 138.70 | 828,874,752 | 204,500,992 | 41,758,720 |
| Normal control | 56.60 | 134.79 | 872,611,840 | 189,415,424 | 41,721,856 |
| Normal trial | 64.88 | 138.48 | 809,832,448 | 187,195,392 | 41,693,184 |

Both trial lifetimes increased by about eight seconds. From
"Saving worlds" until all dimensions finished, Amplified took
30 → 38 s and Normal 22 → 31 s by second-resolution console
timestamps. The longest gap in each was while saving the primary
Overworld. Keep these observations open. There is only one pair
per profile and no matched vanilla result or causal attribution.

### Diagnostic controls

A first benchmark compared raw biome IDs across JVMs. Even two
control JVMs disagreed on all 1,024 numbers. See score.log and
diff.log. The per-process fixture registry was built in iteration
order. Reject that trial. In keyed/ sort only the test registry
by identifier, require identical ID maps across processes, then
compare the actual results again. Preserve production registry order.

In keyed/score.log the first variant had 11.91% higher median CPU
in the shape-only sweep and 23.49% higher mixed elapsed p95.
Reject it. In air/ skip the cached EMPTY_GROUP and test shape
membership before creating the sampler. This also avoids allocating
a density grid on a miss when a caller explicitly reads air.
Mixed p95 still rose 10.47%. Reject that variant as well. Preserve
the 5% median CPU and 10% elapsed p95 regression thresholds per
scene. No changes to the workloads between these runs and clip/.

### D126 clipped island groups

The final change also skips groups where the entire requested interval
falls outside the possible solid shape. This uses the existing
SkyIslandsTest separation bounds. Within a 256-block group the
elevation is 92–131, depth 30–56 and relief 20–72. The depth term
cannot put the bottom below 92 − 2 − 56 = 34. Check the other possible
bottom, surface minus one, separately. Lattice values are in [−1,1].
The quintic smoothing polynomial has derivative 30t²(t−1)² on [0,1].
Noise interpolation gives hills and local variation in [−1,1] and
ridges in [0,1] in real arithmetic. The surface variation before
applying the ramp lies between −31.04 and 80. The ramp is in [0,1].
These bounds have ample room for rounding. Even widening each noise
and ramp endpoint by 0.001 puts the surface between 60 and 212 after
flooring. Inputs to each smooth and lerp operation are bounded and
the products and sums have absolute rounding error below 1e-12 per
operation here. Both possible bottoms exceed 32 and the surface is
below 224. Combining shapes takes the minimum bottom and maximum
surface, preserving both inequalities.

Only skip a group for a half-open host or height interval ending
at or before base + 32 or starting at or after base + 224. Use the
captured group's actual base, including partial groups below the
local origin. No global height limit follows. Keep biome lookup
outside the solid shape and density sampling inside it. Preserve
authored island biomes. Revisit this bound if the generator changes.

In clip/score.log, eight fresh JVMs in ABBA BAAB order verified
identical biome ID maps and identical result buffers. Each case
covers 64 signed columns at the same Y range, with 100 warmup and
160 measured passes per process. The mixed case adds 1,024 biome,
1,024 height and 2,048 block reads per pass. Four active processors,
512 MiB heap, D55 1,408 MiB per fork. Medians of four fork statistics
per side follow.

| Sweep | Median elapsed ms | p95 ms | Median CPU ms | Allocated bytes |
|---|---:|---:|---:|---:|
| Host presence | 1.860 → 1.150 | 2.411 → 1.839 | 1.837 → 1.143 | 1,308,744 → 717,136 |
| Mixed queries | 2.422 → 1.555 | 3.264 → 2.184 | 2.411 → 1.544 | 1,648,296 → 749,504 |

For presence only, increasing the unused extent cost an extra 3,584
bytes. The mixed case still needed the grid on some columns and
cost 248,744 extra bytes. Performance depends on the overlap with
empty margins. This particular 416-row interval ends just 16 blocks
into a new group. Do not extrapolate to full groups or game FPS.

### D126 build and server checks

In clip/ see missing-guard.log and stale.log. The original gate
command omitted all five required method names. The regular Gradle
report predates the three new tests and correctly returns TODO.
After adding the gate, all 172 Python tests passed. D55 declined
M1 at 4,096 MiB and the first compile-only launch at 2,688 MiB.
With more RAM available, the same 2,688 MiB compilation completed
assemble, gametestClasses and testClasses. JAR SHA-256 in package.sha256
is `019f5044c80995a82d49c5f5b784d02a37d7db74809502f3382cca884b7d8ef8`.
In isolated.log, eight Gradle suites passed all 55 tests with one
768 MiB worker and a 512 MiB daemon under a 3,200 MiB D55 budget.
The five-method check passed on that suite's own XML in checked.log.
The regular reports remain untouched.

M2 and M4–M8 passed separately, including the JAR inspection.
The density remap check passed. P5.6 and P5.8 both stopped before
launch under D55 at 3,584 and 8,704 MiB respectively. No full build
verdict, restart, release comparison or new vanilla result follows.

Four single-stage development servers ran in ABBA order using the
same heap and processor count as the previous live trial. A used the
original classes and B overlaid the candidate SkyIslands and
VerticalTerrainGeneration classes, including their nested classes.
See clip/live/*/single.verified.json, single.log and single.tsv.
Both Normal and Amplified FULL passed in every server, including
the translated snapshot checks. Each reported the same 19,483
non-air blocks, 540 ores and 1,020,901 air blocks as before.
Normal ran first in B-both only. Keep the two pairs separate.

| Run | Wall s | CPU s | p95 RSS bytes | Read bytes | Written bytes |
|---|---:|---:|---:|---:|---:|
| A-both | 57.496 | 141.251 | 895,451,136 | 185,720,832 | 42,180,608 |
| B-both | 54.700 | 144.119 | 827,154,432 | 205,582,336 | 42,205,184 |
| B-reverse | 54.505 | 149.298 | 800,796,672 | 227,917,824 | 42,180,608 |
| A-reverse | 60.914 | 148.373 | 847,540,224 | 221,913,088 | 42,217,472 |

The candidate's p95 RSS fell 7.63% and 5.52%, with CPU up 2.03%
and 0.62% and reads up 10.69% and 2.71%. In clip/windows.log, at
20 seconds before either FULL fixture, B had already read 30,334,976
more bytes in the first pair but 8,261,632 fewer in the second.
Whole-process reads include startup noise. Count them in full.
The interval from server ready to saving worlds took nine seconds
in all four logs at one-second resolution. From saving to shutdown
the two comparisons were 22 → 18 and 21 → 17 seconds. These data
do not establish faster chunk generation. Batch backlog reached
5,207 ms. Retain D126 provisionally for the sampler and memory
results. Require the matched D34 CPU and I/O checks and separate
active-play TPS and FPS measurements before acceptance.

## D126 comparison under memory pressure

The combined build at ffd67d8 includes the light queue, descending sky
column and island ore work. Measure the whole request rather than adding
their individual percentages. The earlier 3 GiB runs used different
code and memory conditions. They cannot serve as the other arm here.

On January 1, run separate 896 MiB G1 development JVMs serially, with
2,048 MiB additional allowance inside each 2,944 MiB D55 estimate.
No other build, test or client runs alongside them. Use the same eight
processors, Java 17, seed zero, contiguous FULL route, 8/5 distances,
16 warmups and 200 measured requests. Reload those targets from the
same disposable save in a fresh JVM. UNBOUND uses 4,064 rows, compact
numeric identity and v4 slab storage. Vanilla uses 384 rows without
production resources, mixins, access widener or entry points.
Start with UNBOUND for Amplified and vanilla for Normal.

The local archive is `build/gates/phase5/research/ffd67d8/limited/`.
Keep host.txt, intent.txt, each profile's solo.py, summary.py, commands,
prepared class and JVM inputs, ordered grants and acknowledgments,
actual command.json, logs and raw results. Loom exports the standard
3 GiB plan. Only the isolated diagnostic changes the launched heap
and enables GC logging. Check both running heaps against 896 MiB.
Every figure below is a serial diagnostic, outside the alternating
3 GiB D34 comparison. The earlier matched failures remain in force.

### D126 generation and reload results

Eight lifetimes completed, including 800 measured generations and
800 measured reloads. Each reload had zero generation calls. The
two UNBOUND writers recorded 228 GPU terrain columns each and up to
three private workers. See compare.log, each summary.log, cost.csv,
the raw results, status.txt and GC logs. The process RSS below is
the generation requests' p95. CPU and I/O sum those same 200 requests.

| Contiguous 8/5 | Median ms | p95 ms | Mean ms | Max ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---:|---:|---:|---:|---:|---:|---:|
| Normal vanilla | 60.79 | 120.79 | 66.44 | 269.43 | 32.97 | 652.98 | 10.50 |
| Normal UNBOUND | 111.49 | 300.51 | 139.08 | 567.90 | 81.74 | 953.73 | 5.71 |
| Amplified vanilla | 53.95 | 105.71 | 60.41 | 264.57 | 28.20 | 712.97 | 11.39 |
| Amplified UNBOUND | 111.89 | 301.67 | 136.09 | 531.31 | 75.95 | 973.85 | 5.41 |

Median differences of 50.705 and 57.942 ms leave just 9.295 and
2.058 ms against the 60 ms reference. Both p95 and mean differences
exceed it. The RAM excess is 300.75 MiB and 260.88 MiB respectively.
I/O is lower in both runs. Keep the process figures separate from
allocation counts and the 4 GiB interactive limit.

| Reload 8/5 | Median ms | p95 ms | Mean ms | Max ms |
|---|---:|---:|---:|---:|
| Normal vanilla | 1.03 | 2.85 | 3.41 | 210.09 |
| Normal UNBOUND | 31.06 | 242.31 | 69.11 | 390.72 |
| Amplified vanilla | 1.04 | 3.17 | 4.73 | 249.15 |
| Amplified UNBOUND | 30.06 | 231.06 | 69.40 | 386.29 |

As in the [D122 control](#d122-amplified-control), all ten slowest
generations per profile fell among the 14 requests with seven private
and three public noise calls. Those requests consumed 26.33 s of CPU
on Normal and 25.54 s on Amplified. The 142 and 143 requests with
one of each consumed 39.60 and 37.53 s. A faster rare path alone
would still leave most CPU spent elsewhere. Four of the ten slowest
writes per profile also ranked among the slowest ten reloads.
Profile the shared neighbor loading, lighting and storage costs
separately. A server FULL request can span several frames without
blocking the renderer. Never infer FPS or tick latency from this table.

### D127 tick margin during the packaged flight

TravelReplay and PlaytestTiming observe the same integrated server.
The route assigns each interval to the stage at its start. Match the
tick number and native work duration, then use PlaytestTiming's own
wall clock to include between-tick dispatch stalls. The callbacks run
at different instants. Requiring equal wall-clock intervals would
reject real data. Exclude observed pause crossings during setup and
reject a change of pause epoch during the active route. Keep the map
interaction after DONE outside the flight measurement. Subtract the
p95 work from 50 ms to describe tick margin. Also count ticks over
budget and retain the longest interval with the work at that tick.
The 16.67 ms frame budget at 60 FPS is independent.

The private check uses a fresh remapped JAR and review helper.
Run these jobs sequentially from the repository root with Xvfb
available on PATH. Substitute the new directory printed by stage.py.
The last command supervises itself at 3,072 MiB, including 2 GiB
beyond the 1 GiB heap for the launcher, private X server, graphics
and native memory. Keep the standard clipboard and primary budgets.

```sh
python3 scripts/memory_reserve.py --peak-mib 2688 -- ./gradlew --offline --no-daemon --max-workers=1 -Dorg.gradle.jvmargs=-Xmx512m -I scripts/clipboard/stage.gradle clipboardClasspath
python3 scripts/memory_reserve.py --peak-mib 1792 -- python3 scripts/clipboard/stage.py --flight
python3 scripts/clipboard/rendered.py --flight FRESH_PACKAGE_DIRECTORY
```

The helper enables only the presentation mixin. Require the 8/8
view records, complete route, two commands, flight of at least 64
blocks, held map receipt, active presentation batches, server stop
and saved dimensions. Retain the manifest and hashes, console.log,
travel-ticks.csv, travel-result.txt, map-result.txt and flight.json.
The private display uses software rendering capped at 30 FPS. The
frame records check the instrumentation only. Reserve D57 for the
hardware comparison at playtest settings.

### D127 flight on ffd67d8

The private Sodium/Iris 8/8 replay in `build/gates/phase5/package-uxwmwoqw/`
used the [D126 remap](#d126-build-and-server-checks). The comparison
archive above includes stage.log, flight.log, past.log, cli.log and
current.log. Each historical 8/8 hardware replay also passed the new
clock join. Their old frame rates still describe those builds only.
The private run observed 1,613,240 KiB peak RSS. It saved all
dimensions and exited zero. Both command destinations matched the
server, HUD and visible client. From dispatch to visible arrival,
`/unbound tp 0 60000 0` took 5,765 ms and `/tp ~1 ~ ~` took 67 ms.
Flight covered 212.27 blocks. The held-map test passed both slider
edges, reopen, tracking, held key and ground reset.

| Stage | Active ticks | TPS | p95 work ms | Margin ms | Work above 50 ms | Longest interval ms | Work on that tick ms |
|---|---:|---:|---:|---:|---:|---:|---:|
| Before command | 201 | 19.865 | 59.101 | −9.101 | 16 | 233.324 | 221.163 |
| Logical travel | 115 | 20.245 | 57.743 | −7.743 | 14 | 190.107 | 6.107 |
| After travel | 201 | 19.997 | 42.095 | 7.905 | 6 | 76.716 | 12.126 |
| Flight | 400 | 20.000 | 32.775 | 17.225 | 1 | 87.962 | 28.621 |

All 1,385 native work readings matched. Exclude three startup pause
crossings. The native relative command covered just one tick and
cannot estimate a distribution. Short windows can include catch-up.
The large gap during logical travel occurred with little tick work.
The long interval before dispatch included 221 ms of work. Investigate
those separately. One 20-second flight does not certify sustained play.

This fixture uses the separate unbound:overworld. Vanilla dimension
warnings apply to this run. It does not test D48 primary enrollment.
Prism's offline login, missing local assets, narrator, AMD display probe
and busy X sockets logged errors. The private server passed the socket
ownership check and used llvmpipe. No graphics verdict. D55 sampled
at least 4,565 MiB after slab during the client. It declined the full
gate, P5.8 and a standard paired Normal run before launch.

### D128 pending light sections

At 5dfae94 the serial Amplified 8/5 writer and restart each completed
16 warmups and 200 requests at 896 MiB with JFR. The reload never
generated terrain. Of 1,079 execution samples in its measurement
windows, 941 included GenerationLightBatch, 670 ChunkSkyLightProvider,
566 LightStorage and 44 ChunkSerializer.deserialize. These overlap.
JFR estimated 229.15 MB allocated under LightStorage.updateLight and
228.95 MB by map entry type across the run. These are independent
sample totals, neither retained memory nor attribution of a pause.

In 1.20.1 LightStorage.updateLight asks for a fast cursor but fastutil
8.5.9 wraps the entry set in a synchronized set without FastEntrySet.
The ordinary iterator allocates an entry even for a section that has
to stay queued. Use the native fast iterator on the same backing table
only for sharded writers. Acquire it under the queue monitor. Vanilla
already traverses the iterator on the writer outside that monitor.
Each entry dies before the next step. Keep get, put, removal, wrapping,
cache invalidation, dirty marking, retention and publication in place.
Any other map class, replaced view or unsharded writer keeps the original
path. Each storage keeps one additional pair of references in a helper.

Local evidence is in `build/gates/phase5/research/5dfae94/restore/`.
Keep profile.log, raw recordings, reload.log, javap.log, commands.txt,
red.log, greenB.log and focused.log. The first summary treated distinct
recording output paths as policy differences. check_recording.py verifies
the full expected recording option per lifetime before comparing all
other flags. The first class overlay left the prior Fabric descriptor
active. Use the full resources directory and check Gradle output separately.

With the same 8,192 pending keys, the original SKY writer allocated
3,149,056 bytes across 16 scans. The new writer used 3,712 bytes for
each light type over those scans. The focused Gradle-class replay passed
85 tests. P5.6 now requires the allocation bound and both native-order
and lifecycle controls. The missing-method control failed before that
requirement was added. All 175 Python tests then passed.

PendingMeter.java runs enqueue and native updates with sharded writers
in both variants, checks live and published rows after each pass and
compares the second pass in four new JVMs ordered ABBA. A is 5dfae94,
B enables the cursor. See meter.txt and compare.log. The following
values average two process results per build. CPU is current thread
time per sweep. Latency is the mean of the process p95s.

| Keys and type | CPU µs A → B | Allocated bytes A → B | p95 µs A → B |
|---|---:|---:|---:|
| 8,192 pending SKY | 192.11 → 177.02 | 196816 → 192 | 216.52 → 207.02 |
| 8,192 pending BLOCK | 191.38 → 175.60 | 196736 → 269 | 225.98 → 197.54 |
| 256 installed SKY | 22.13 → 20.88 | 24400 → 18248 | 31.03 → 27.48 |
| 256 installed BLOCK | 21.54 → 21.21 | 23824 → 17716 | 28.43 → 28.90 |

One installed BLOCK initially went from 760 to 818 ns CPU (+7.64%).
SingleMeter.java repeated that case in BAAB order with 120,000 iterations
per pass and the median of three measured passes per JVM. CPU rose
from 722 to 730 ns (+1.18%) and p95 from 925 to 1025 ns. The 5% CPU
regression did not repeat. One installed SKY went from 881 to 768 ns
on repeat. Do not assume a gain on tiny queues. No native boundary
crossing is needed to reuse an existing Java iterator.

The remapped JAR assembled. A fresh development server using the built
classes passed genAmplifiedUpperFull and genDefaultUpperFull, then
saved every dimension. Both reported rock 19483, air 1020901 and ores
540. See live/B-live/single.log, single.verified.json and reports.
Count only those selected cases. The missing initial server.properties
message came from a disposable first boot. This checks generation
and teardown, without a reload or frame comparison. D55 declined
the candidate 2,944 MiB profiling job before launch. No candidate
JFR or whole-process performance credit. D55 also declined M1,
P5.6, P5.8 and the full gate. M2 and M4–8 passed individually.
Recheck elapsed time, tick intervals, process RSS and allocation
sites on a fresh write and restart before relying on these savings.

### D130 rejected queue packing

Under `build/gates/phase5/research/ea8ea7d/lighting/` the prior
5dfae94 Amplified 8/5 reload profile attributed 196,821,928 sampled
bytes to growth of the increase queue and 22,922,368 to decreases.
Try packing the physical X and Z sign extensions with the 12 native
flag bits. The overlay expands a page on any out-of-range input.
No logical coordinate conversions, queue ordering changes, persistent
format changes or native calls. Keep production on the D123 queue.

All eight queue tests passed, including outliers, intervening deque
operations and serialization. On 131,072 physical pairs, warmed growth
fell from 2,113,496 to 1,071,056 bytes. But on the D123 striped scene
the reduction was only 11.45% (637,068 → 564,120 bytes) against a
required 25%. CPU rose 0.17% and elapsed p95 rose 4.36%. All 24 final
fields and the edge counts matched. See intent, red.log, green.log
and compare.log. Do not accept a queue-only win as a scene-level win.

### D130 primitive skylight cutoffs

ProfileMeter.java exposed repeated boxing of the island floor in
the striped scene. The initial JFR allocation sample included a
large carried weight beyond the measured interval. Use that profile
to identify sites, not to estimate bytes saved. In the actual 200
Amplified reload windows at 5dfae94, 112 samples attributed 18,384,328
bytes to Integer.valueOf under the island cutoff handler. See
cutoff/cost-reload.log. This is a fraction of 2,479,134,272 sampled
bytes. No such samples appeared in the writer. No process RAM or
generation speed conclusion follows from the lighting fixture.

Minecraft 1.20.1 calls method_51585 once for the center in method_51529
and four more times for adjacent columns in method_51591. Redirect
exactly these five primitive calls. Outside an island call the original
private method. Inside an island keep the provider's original two-slot
chunk lookup, exact local X/Z, source Y, live profile read and the
caller's distinct missing-column sentinel. Avoid the cancellable
return callback and its Integer. No field caches or new allocations.

The two initial controls in red-cutoff.log and cutoff/green.log used
an unconfigured provider and allocated 1,102,680 and 856,920 bytes.
Both missed the server writer budget. The fixture now explicitly
installs the server writer before configuring either signed domain
in both variants. Other tests still use the unsharded provider.
The old code then failed at 638,616 bytes. The changed provider
reported 392,856 at Y 320 and 393,720 at Y −192. See sharded-A.log
and sharded-B.log. Check 3,072 edge operations on every pass, direct
and indirect light, the blocked cell and the layer below.

Run SkyMeter.java in four fresh JVMs per implementation, ordered
ABBA BAAB, with a 512 MiB heap and four processors. Require the same
3×3×512 final fields and edge counts as the control. The initial
100-pass comparison after 60 warmups matched all 24 fields and all
2,400 counts. See cutoff/compare.log. The striped median allocation
fell from 635,520 to 389,760 bytes (−38.67%), CPU fell 4.07% and
p95 elapsed fell 1.73%. Open CPU rose 9.38% and solid allocation
rose 6.20%. Repeat the comparison with longer warmup and measurement
before drawing conclusions about sparse work.

**Rejected.** With 500 warmups and 1,000 measured passes per scene
in four new JVMs ordered BAAB, all 12 fields and 12,000 counts matched.
Solid roof CPU rose 96.41% and p95 rose 97.68%. One candidate process
spent much of the run around 0.52 ms and subsequently dropped near
0.10 ms. Neither solid nor open queued edges during measurement.
This shows variability, without proving the redirect caused it.
Keep the failed comparison in cutoff/repeat/compare.log.

Also tested checking exact native SKY bytes against zero or full
before skipping a uniform face with matching geometry. Use only the
effective bottom row on inherited sections. This second overlay passed
32 tests, including mutations and both signed cutoffs. The same long
BAAB comparison matched fields and counts but open CPU rose 13.51%
against a 5% limit. See cutoff/dense/compare.log. No code from either
trial ships. The proposed allocation assertion stays with the trial
in headroom/rejected.patch. D55 declined assembly before launch.

### D130 generation headroom

Use the [D126 serial comparison](#d126-generation-and-reload-results)
to estimate the size of the remaining problem on ffd67d8. It predates
D128 and the rejected D130 trials. The 896 MiB processes ran separately.
Match each of the 200 request ordinals and coordinates in each world.
No pairing or alternation credit. No generation result predicts frame
time. See build/gates/phase5/research/ea8ea7d/lighting/headroom/
for budget.py, budget.log, verify.py, verify.log and history.csv.

| Contiguous 8/5 | Median margin ms | Mean margin ms | p95 margin ms | Required p95 reduction | Requests over vanilla +60 ms | Longest run |
|---|---:|---:|---:|---:|---:|---:|
| Normal | +9.30 | −12.64 | −119.73 | 39.84% | 86/200 | 12 |
| Amplified | +2.06 | −15.68 | −135.97 | 45.07% | 92/200 | 12 |

The p95 reduction assumes unchanged vanilla timings. The 14 requests
with seven private and three public noise calls included the ten slowest
in each world. Their CPU excess was 18.27 and 18.87 seconds respectively.
The common one-private, one-public group cost **more** excess CPU overall
at 21.04 and 21.41 seconds, with 35/142 and 38/143 individual overruns.
Profile shared work across both groups and the extra neighbor generation
on the slowest requests. Recheck reload lighting separately. At least
200 ms elapsed on 25/200 Normal and 28/200 Amplified reloads versus
1/200 and 3/200 in vanilla. The release timing limit applies to generation.

scripts/perf_costs.py now reports remaining p95 margin as vanilla p95
plus RELEASE_GAP_NS minus UNBOUND p95. Count strictly greater individual
gaps and the longest consecutive run on the original ordinal axis.
Subgroups cannot bridge omitted requests. Solo reports leave these
fields empty. This is diagnostic only. The original 3,200 validated
pairs at 03153ca reproduced seven negative p95 margins. The two new
tests failed before implementation and all 178 script tests passed
afterwards. D55 declined P5.8 and the full Phase 5 gate. M2 and M5–8 passed
individually. Repeat full paired timing,
RSS, CPU, I/O and the hardware route before making a gameplay claim.

### D131 private ore targets

Revisit the 200 measured Amplified writer windows at 5dfae94 after
[D130](#d130-generation-headroom). With one private and one public
noise call, OreFeature appeared in 730 of 1,532 execution samples.
For seven private and three public calls the ratio was 423 of 871.
Of those ore samples 383 and 208 respectively included the private
ExtensionOreGeneration stack. Another 342 and 212 were attributed
to FeatureIsolation. The two Guava iterator classes on the extension
ore stacks carried 391,080,848 and 166,865,392 bytes of JFR sample
weight respectively. Neither figure measures live memory. The prior
host forwarding helpers failed their reverse-order comparisons.
Leave recorders, target predicates and section writes alone.

Local evidence under `build/gates/phase5/research/ed97946/shared/`
includes Groups.java, Sites.java, groups.log, sites.log, intent.txt,
TargetMeter.java, A1–4 and B1–4 logs, compare.py, compare.log,
commands.txt and the separate recheck directory. The original
`5dfae94/restore/` holds the profile and request boundaries.

In 1.20.1 OreFeature.generateVeinPart obtains a new iterator from
config.targets after each valid block read. It consumes targets in
order until the first successful write or exhaustion. No iterator
is passed to a predicate, another method or the section. Test a
cursor owned by the vein invocation via MixinExtras @Share. Reset
on each loop entry including after partial consumption. Only accept
the two observed exact Guava list classes at length one or two,
with reference identity on reuse, for stock OreFeature in a
PrivatePatchRegion. Keep the original iterator for every other
list, world or feature subtype. No retained world or thread cache.
No JNI transition for Java references. Mods wrapping the same
iterator operation still need explicit compatibility tests.

Adapt D114's instrumented section test. Each process runs 60 warmup
and 40 measured batches of 1,000 veins per scene through the native
generator. Use four processors, a 448 MiB heap and deterministic seeds.
Record reads, writes, successes, per-section lock balance, ordered
access and release fingerprints and the next random draw. The meter
counts writes without modifying palettes. Compare against actual
palette changes separately. Take the median of four process results
per arm, with within-process median caller allocation and CPU and
nearest-rank p95 elapsed time. Require at least 5% lower private
allocation for each immutable scene, at most 5% higher fallback
allocation, and at most 5% CPU and 10% p95 regressions in each scene.

The first eight JVMs ran ABBA BAAB. Then make the target reference
private, check identity through owns(), compile both main variants
from source, and run BAAB ABBA. Both comparisons passed. All 3,840
measured batches across the two comparisons matched the controls'
fingerprints and counts. These 3.84 million measured attempts include
both implementations, the public fallback and mutable controls.

| Scene | First allocation | First CPU | First p95 | Recheck allocation | Recheck CPU | Recheck p95 |
|---|---:|---:|---:|---:|---:|---:|
| One target, center | −19.34% | −0.02% | −2.21% | −27.78% | −5.72% | −21.73% |
| One target, corner | −18.50% | −0.41% | −13.49% | −26.57% | −3.94% | −16.07% |
| Two targets, center | −22.01% | −1.07% | −13.31% | −30.06% | −8.65% | −21.73% |
| Two targets, corner | −21.13% | −0.73% | −16.38% | −28.83% | −5.94% | −4.19% |
| Mutable pair, center | −9.28% | −1.82% | +4.90% | −17.92% | −8.75% | +3.66% |
| Public singleton, corner | −9.01% | +3.04% | +1.18% | −17.51% | +1.48% | +9.08% |

Whole-call allocation also changed on the fallback paths. Do not
attribute the whole difference to iterator removal. Public CPU rose
in both orders and the second public p95 approached the screening
limit. Confirm on mixed real workloads before widening eligibility.
Keep the release gates open. Actual retained RAM, save traffic, FPS,
generation latency and tick time cannot be inferred from these batches.

GenerationWritesNativeFeatureTest exercises the actual transformed
OreFeature and a pair of 4,096-block sections per list length.
A nested predicate throws before the outer target iteration completes.
Check 24 placements per list length, both resulting sections and the
random stream after each attempt. A foreign list throws on indexed
access and requires repeated calls to its iterator. Also require
partial iteration, exhaustion and independent cursors. The report
test rejected missing P5.6 methods before the gate was updated.
All 178 script tests passed. The final compiled development overlay
passed all 126 tests across 19 classes. See missing.log, suite.log
and recheck/finaltests.log. Standalone javac logged missing API
Guardian annotation warnings. M2 and M5–8 passed individually.
D55 declined Gradle assembly, the fresh FULL server, M1, P5.6,
P5.8 and the full gate. No remapped JAR or integrated result yet.

### D132 capped gameplay on D131

At 560d894 the uncapped exporter and runtime profiles still need
more memory than the host can spare under D55. Use the existing
[bounded restart server](#bounded-restart-server) for gameplay.
This changes neither the parity workers nor the reserve. Keep
a single offline Gradle worker at 320 MiB heap for launch export.
Wait for its process to terminate before each headless server.
Set UNBOUND_PARITY_LOW_MEMORY and UNBOUND_COMPACT_GAMETEST to 1,
UNBOUND_GAMETEST_HEAP_MIB and UNBOUND_GAMETEST_NATIVE_LIMITS to
896. The supervisor budgets 2,176 MiB including 896 heap, 128
direct, 256 metadata, 96 code, 544 additional and 256 for the driver.
These are development launches. The game processes use compiled
classes rather than the packaged JAR.

Evidence in `build/gates/phase5/research/560d894/ore/` includes
profile.txt, commands.txt, compact.log, private, private-launch,
fixtures.py and fixtures.log. The first fresh server matched 346
patch blocks and 331 ore blocks across generation and eviction,
then the second matched them again on restart. The registered
scattered fixture matched 89 ores across independent worlds with
254 eligible hosts in the excluded biome. The translated deep
Overworld and upper Nether reported 12,366 and 3,254 ores. Normal
and Amplified each reported 540. The first three and second eight
filtered cases include a harness each. Minimum observed usable RAM
was 4,535 MiB after slab. The default properties file was absent on
first boot. The intentional bounded controls and unsupported reef
placement warnings remain on record. These runs do not isolate the
cursor's cost or measure sustained gameplay.

Remapping the binary completed before the 320 MiB daemon exhausted
heap on remapSourcesJar. Keep remap.log and the interrupted sources.
The separate 512 MiB daemon with capped native pools and an increased
2,240 MiB job estimate completed remapSourcesJar. See source.log.
M4 and density-remap passed. The first source check compared Yarn
directly to intermediary names and failed. Compare after reversing
the referenced 1.20.1 build 10 class and field mappings and accounting
for Loom's extra RuleTest import. Do not accept the partial archive.
The 256 MiB build daemon and 448 MiB test worker produced 311 passing
cases across 39 required suites with no skipped, failed or errored
cases. See requirements.py, test.init.gradle, actual-xml and test.log.

Both archives passed checks for corruption. The two mapped source
files matched after normalization. The binary included the cursor
and host injection. See sibling zig/mapped.log. SHA-256 for the
binary was `4b8e2ba91136b8d6a4586e9f802ee71ee5179acf3522dec3347338e3b95dc910`
and sources `013bb1e2231700a12f2648c90920c593a050ea7aa0687253639cab39874eca32`.
The [focused P5.6 restart](phase5-coverage.md#p56-restart-on-d131)
also passed. Run the whole matrix separately for performance.

### D133 Zig vein batches

Kyoki authorized larger Zig replacements on 2027-01-01. Aim the
boundary at the largest useful unit of deterministic work. For private
ore a placement must finish before the next one consumes randomness.
Use one native call per vein and repeat only the numerical pass when
storage grows. Keep this trial outside production and off by default.

On Linux x86_64 the Zig library now includes the JNI entry point.
The Java worker draws radii in stock order and lends a direct native
order buffer synchronously. The first 512 bytes hold up to 64 radii.
Zig interpolates all three centers with the float-rounded fraction,
prunes contained spheres and visits clipped points in Minecraft order.
Keep the original BitSet index formula even for coincident indices.
Write a 15-bit local offset per point in a 16-bit slot after the header.
The initial 1,024 bytes accommodate 256 points. Count any excess and
retry against exact capacity using the same radii. A 16,384-bit visited
set bounds the output to 33,280 bytes including the header. A worker
retains its largest buffer. Growth and nesting can temporarily hold more
until Java reclaims old direct buffers. Zig borrows no live world object
and retains no address. The bounds apply only to a stock local placement.

Use Minecraft's ChunkSectionCache for reads, placement and lock release.
World-level writes on the private overlay can dispatch other feature
logic. Do not bypass custom iterators. Keep a separate buffer during
nested placement and preserve exceptions. Leave host recording on the
regular path. Third-party injection composition still needs validation
before any production use.

See `build/gates/phase5/research/560d894/zig/`. Tested Zig 0.17.1
ReleaseSafe. The rebuilt local library SHA-256 was
`4c8cef8c6efee8b2bfeaeb6ce4ad88cdeb15b739c185aa451ba26c4766b16517`.
The new tests first failed on the missing entry point, then rejected
invalid buffer state and direct world calls. The revised trial passed
four tests. The independently invoked named suite passed all 44 tests,
including these four. See original.log, oracle.log, revised-oracle.log
and named.log. Compare the actual Minecraft generator on 8,320 clipped
and signed placements of sizes 0 through 64, then 576 paired placements
in real sections across three exposure settings and two list kinds.
Require the same ordered writes, successes, next draws and final content.
Exercise lock release and continued outer placement after a nested throw.

VeinMeter.java calls generateVeinPart or the opt-in placement inside a
controlled proxy region with instrumented sections. It alternates a
center and signed corner. Each JVM alternates the two sides per batch.
Reverse the starting order for the middle two of four JVMs. Warm up 60
batches per side and size, then measure 40 of 1,000 attempts for each.
All 960 measured batches matched placement counts, reads and writes,
an ordered access fingerprint and the next random draw. See forward1,
reverse1, reverse2, forward2 and results.log. Compare medians of the
four JVM medians and the median of the four nearest-rank p95s.

| Size / exposure chance | Caller allocation | Caller CPU | Median batch | p95 batch |
|---|---:|---:|---:|---:|
| 8 / 0 | −46.87% | −19.47% | −19.44% | −20.16% |
| 16 / 0.5 | −49.49% | −24.21% | −24.29% | −24.36% |
| 32 / 1 | −43.55% | −24.45% | −24.95% | −23.79% |

This combines the effect of changing placement code and geometry.
The proxy records operations without persisting edits. The measured
calls include staging, native calls, checks and cache close. They
exclude worker and library startup, generator dispatch, persistent
world state and the rest of chunk generation. Caller allocations
exclude direct storage. These numbers cannot establish RSS or FPS.

#### Isolating the Zig contribution

Repeat with ArrayTrial.java in geometry/ using the same placement
loop, target handling, section views and order. The Java control uses
reusable heap arrays for 64 spheres, visited bits and 16,384 packed
offsets. Its three applicable oracle tests passed. The same four-JVM
schedule added another 960,000 measured attempts, all matched. Compare
the entire Zig handoff against this Java-only geometry implementation.
See geometry/control.log and geometry/results.log.

| Size | Caller allocation | Caller CPU | Median batch | p95 batch |
|---|---:|---:|---:|---:|
| 8 | unchanged | −1.69% | −1.93% | −5.30% |
| 16 | unchanged | −5.35% | −5.26% | −0.35% |
| 32 | unchanged | −3.38% | −3.71% | −2.85% |

Each size saved median CPU in every JVM. The p95 was inconsistent.
At size 8 in reverse1 it rose from 1.730 to 1.970 ms. This limits
the case for a native switch. The first table's allocation savings
are reproducible with Java scratch arrays and the same placement
loop. Neither table establishes peak memory savings.

After adding explicit capacity-growth and rejection assertions, all
44 focused cases passed again under -Xcheck:jni with no JNI warning.
See final-code.log and final-jni.log. The direct javac run warned
about absent API status annotation metadata. D55 declined the separate
Gradle suite and the requested development server before launch. See
zig-gradle.log and live.log. The D132 server used Java. Keep the
Zig game, registry, restart, compatibility and cost checks open.

M2 and M4–M8 passed individually. M4 inspected the existing D132
archive. D55 declined M1, P5.8 and the full Phase 5 command before
launch. The review remains pending.

### D134 shared Zig bindings

The grid, palette and private ore diagnostics now use one Linux x86_64
Java 17 JNI table in scripts/jni17.zig. Verified the slots against
the local JDK 17 jni.h. Slots 171, 222 and 223 handle array length,
acquire and release. Slots 230 and 231 borrow direct memory. The
packer checks bounds before acquiring the array. It runs only bounded
numerical loops and releases even on the alignment error path. The
grid rejects a partial or read-only view before passing the buffer to
Zig and validates every origin before writing. No tracked C source
remains in these diagnostics.

See `build/gates/phase5/research/12ab7bd/jni/`. D55 refused the
combined grid comparison. Separate javac, compiler and JVM stages.
Cap the single-worker Zig compiler with prlimit --as=1610612736,
budget 1,792 MiB for that stage, and use LLD. The non-LLD experiment
left the JNI symbols undefined. See grid-jni.log and the corrected
lld/commands.txt, lld/grid-final.log, lld/pack-final.log and
lld/veins-jni.log. Verified the three defined entry points with nm.
The comparison scripts passed shell syntax checks. The components ran
separately under -Xcheck:jni. Keep these results as correctness data.

- For each batch size 1, 16 and 256, all 331,776 grid double bit
  patterns matched Java. An invalid second record left the first
  untouched. A sentinel after a valid grid survived.
- The 257 width cases and 271 dictionary cases matched at every
  size. Checksums were 7bc6e350ec99235d and 3d288a821f722685.
  All six native JVMs reported zero copies. Each had higher p95 RSS
  than the corresponding Java process by 484–2,144 KiB. Do not
  activate either packing method to reduce RAM on this evidence.
- The revised shared binding passed all 44 ore tests with the same
  release-safe geometry. No JNI warning in these logs. The D133
  timings predate the shared binding.

### D135 private ore callback compatibility

D131 reused an immutable list cursor by returning early from a
MixinExtras wrapper. Depending on priority this can skip another
mod's operation. At 039556a a separate Fabric probe wrapping the
same List.iterator call saw 986 of 986 callbacks per scene at
priority 1100. At 900 it saw zero callbacks in each of the first
four scenes, missing 3,944 total. A Redirect at either priority
also missed all 3,944. Mutable and public controls still saw 986
callbacks each. Using Redirect for UNBOUND would introduce a new
conflict with those mods. Keep the original operation chain.

Evidence under `build/gates/phase5/research/039556a/compat/` includes
base-wrap, redirbase-redirect, candidate-wrap and candidateR-redirect
logs. The standalone loader's Mixins.getMixinsForClass returned an
empty set even for the instrumented class. The loaded methods carried
the runtime MixinMerged annotations, including the probe. See
metaprobe-wrap-900.log. Inspect once after transformation. Require
both known production owners. Permit the separate diagnostic hook.
Preserve native iteration, height calls and placement when another
owner is present or inspection fails. Host tracking remains active.
This conservative choice can forgo savings even with an unrelated
handler on the class. It does not detect bytecode changes outside
Mixin or a transformer selectively removing its own markers.

With the guard, both kinds and both priorities observed all 986
calls in each of the six scenes. Keep separate JVMs for composition
and cost. The tests cover stock lists, mutable lists and order at
the named site. They do not certify arbitrary generators or mods.

A veto fixture also failed before the fix. In the first private
placement it observed zero calls for 20 reads. Run
`scripts/terrain/ore-compat.gradle` separately from the stock
JUnit suite. Each fixture tests private and public generation,
one and two immutable targets and a mutable pair. It observes the
actual list and iterator, rejects any borrowed cursor, allows all
writes, vetoes all writes on replay and allows them again. Each
attempt checks read and callback counts, success, writes, lock
balance and the next draw. Exposure chance is zero in this fixture.

#### D135 placement cost

Compare original iteration (A, ed97946), D131 (B) and a candidate
(C) in fresh JVMs. Use the six D131 scenes, 60 warmup batches and
40 measured batches of 1,000 placements for each. Four JVMs per
variant. Require matching placement counts, read/write fingerprints,
lock cleanup and next random draw. Use the original limits against
A. Also require no more than 5% additional allocation and caller
CPU and 10% additional p95 time against B per scene.

The first version checked the cached compatibility flag inside both
wrappers. Reject this version. Public p95 rose 25.71% versus A and
18.81% versus B. Public CPU rose 8.88% versus A. Mutable allocation
and CPU rose 5.42% and 6.05% versus A. Single-target private allocation
fell only 4.15–4.23%. Some JVMs differed considerably even on the same
variant. See compare.log and the twelve raw logs. Keep these results
separate from the second experiment under scope/.

The second version consulted the flag at cursor creation and on
eligible height reads. All six scenes stayed within the limits
against B. Against A it still missed four scenes. Single-target
allocation fell only 4.49% and 4.56%, mutable allocation increased
5.06% and public caller CPU increased 10.04%. Two-target allocation
fell 7.65% and 7.63%. Across both comparisons 5,760 measured batches
(5.76 million placements) matched the semantic checks. Retire the
production iterator override. Retain the cursor only for the D133
diagnostic. This relinquishes the two-target savings. The retained
guard applies to isolated floor lookup and admission to the opt-in
vein trial. The iterator now follows the original Minecraft call in
every production world. Recheck actual process costs on this build.

#### D135 validation

See grad-compile.log, grad-final.log, select.gradle and the four
oreWrapProbe and oreRedirectProbe logs. Gradle prepared the actual
test classes, classpaths and mod descriptors. Run each in a fresh
JUnit Platform process with a 512 MiB heap after the compiler
terminates. All four veto probes passed with the expected handler
logged. The stock suite requires the known handlers to be recognized,
so disabling the shortcuts globally would fail. All 45 ore and Zig
cases passed under -Xcheck:jni in vanilla-ore.log. The new method
requirement first failed in gate-red.log. All 53 report tests then
passed. All 312 cases from the 39 required P5.6 suites passed without
skips in suite.log, minimum sampled RAM after slab 4,308 MiB. These
direct JUnit runs do not replace the XML or the server gate.

The development JAR SHA-256 was
`f95dacc38f70abfd708564366252a350d78d9162634faefb20a1b167cdf2ea30`.
archive.py matched four class files and checked that test probes,
cursor and vein trial are absent. Compilation reported existing
mapping and deprecation warnings. M2 and M4–M8 passed individually.
M4 still inspected the earlier remapped archive. D55 declined the
new remap, aggregate Gradle test command, P5.6, P5.8, M1 and full
gate before launch. The server needed 5,373,952 KiB after slab and
had 5,071,108 KiB. Keep D132 server results attached to 560d894.

### D136 matched ore evidence

Following D135, replay the six affected GameTests on the isolated
512 MiB gameplay profile before adding snapshot output. See
`build/gates/phase5/research/e544013/registered/`, native.log,
fixtures.py and fixtures.log. The writer and verifier passed two and
seven cases including one harness each, saved all dimensions and
exited cleanly. The fresh writer reported a missing server.properties
before initial creation. Minimum memory after slab was 4,076 MiB.
The largest batch catch-up warning was 14,146 ms.

Run the [seven-fixture comparison](../scripts/terrain/README.md#whole-chunk-comparison-for-the-vein-experiment)
with the End void case included. Budget 512 MiB heap, 128 direct,
256 metadata, 96 code and 544 additional, plus 160 for the driver.
The offline 256 MiB exporter exits before each server starts. Cap the
jobs at three active Java processors. D55 remains in force at 1,696
MiB per job. Use independent fresh directories and close both Java
lifetimes before starting the trial. Keep memory and launch settings
equal across these two arms. This is a correctness comparison in
development GameTest servers. It neither runs vanilla nor measures
gameplay FPS, steady TPS, production RAM or the D34 matrix.

Both arms passed two writer and eight verifier cases each, including
the server harness in each process. Each saved and exited cleanly.
Both fresh writers reported the initial missing server.properties.
Minimum sampled system RAM after slab was 4,084 MiB for the Java
pair and 4,030 MiB for Zig. Catch-up warnings peaked at 13,084 and
2,171 ms respectively. The scripted test batches block the server.
Do not interpret those two warnings as a speedup.

The two input inventories matched, including D134 libveins.so
SHA-256 `982e5e6f5cd87eca4f94152bfc3286c3b48daf1fbc8c4d4e4d52fb90666d5d79`.
The trial writer reported native batches on three workers after
the initial patch checks. The verifier reported two workers before
the first FULL result and later the server thread. Java reported
none. This establishes execution in both processes. It cannot
attribute individual features to a specific batch. Scattered ore
uses a separate generator. Retain it as a compatibility control.

Each profile compared two horizontal frames in the game. After
post-processing and the lighting barrier, the existing serializer
shifts the chunk to local coordinates and removes LastUpdate and
InhabitedTime. Compare those results byte for byte between engines.
All five matched. Deep Overworld had 12,366 ore blocks, upper Nether
3,254, upper Amplified and Normal 540 each and End zero. The two
upper Overworld snapshots were identical, so these are four unique
payloads. All 89 scattered positions matched in order. The excluded
control retained 254 hosts. Restart reported 346 patch blocks and
331 ore blocks. All eleven text records and two inventories matched
after removing only the writer PID from extension-patch.txt.

See control.log, trial.log, their launch directories, matchfinal.log
and negativefinal.log. The comparator rejected 31 one-byte changes
across six NBT payloads, 13 records and 12 sets of launch inputs. It
rejected both reversed engine labels. See red.log, missing-checker.log
and beforeflags.log for initial test failures. Two Java capture tests
and all 183 Python tests passed. Leave the trial disabled by default.

M2 and M4–M8 passed individually. M4 checked the previous D132
archive. The RAM guard declined M1, P5.6, P5.8 and full Phase 5.
The bounded controls and unsupported fill_layer warning for
unbound_test:valley/reef remain visible in both server logs.

### D137 vein process costs

Run the same [D133 workload](#d133-zig-vein-batches) in separate
JVMs to test whether a smaller allocation count translates to lower
resident memory. Local evidence is under
`build/gates/phase5/research/5073fb1/vein/`. See intent.txt,
VeinMeter.java, ArrayTrial.java, sample.py, results.py and the per-JVM
console, log and JSON files. D135 production hooks are active in J.
A and Z invoke the placement function directly on the same recording
world. A uses reusable Java scratch arrays and Z uses D134 Zig through
the direct buffer. Both reuse target cursors. Only Z loads the library.
J invokes Minecraft's generateVeinPart. These timings include section
lookup, random draws, target and exposure checks and ordered simulated
writes. Dispatch, actual terrain, asynchronous neighbors, persistence
and game rendering are outside the measured loop.

Use each order exactly once, JAZ, AZJ, ZJA, ZAJ, AJZ and JZA. Each
of the 18 sequential JVMs has a 448 MiB heap, G1 and three active
processors. D55 budgets 1,664 MiB. Each processes 1,000 attempts per
batch at sizes 8, 16 and 32. Exclude 60 rounds per size from timing
before measuring 40 rounds. Reset the same seed for each batch.
Check placement counts, reads, writes, ordered access fingerprint,
lock balance and the next random value on warmup and measured work.
The first launcher missed the Fabric prefix on START after its JVM
finished. The failed-parse directory retains that run. Restart the
entire schedule with corrected marker parsing.

For each process, read Linux VmRSS and I/O counters about every 20 ms.
Use the first through last sample inside the measured interval. Record
the JVM process CPU delta across that interval, including GC and JIT.
Compute nearest-rank p95 per JVM, then take medians over the six JVMs
per implementation. Keep lifetime peak RSS and total CPU from child
resource usage separate from these windows. These short experiments
are sensitive to heap growth, compilation and collection timing. File
counters sample a synthetic world that performs no region-file saves.

All 5.4 million attempts matched the semantic checks across the 300
distinct seeded scene batches. This includes 2.16 million measured
attempts. The system reserve bottomed at 4,125 MiB after slab. See
costs.log and metrics.csv. An independent reader in verify.py
checked the batch identities, timing boundaries, scene p95s and
RSS p95s. Each measured interval contained 55–75 samples.

| Median over six JVMs | J stock | A arrays | Z Zig | Z vs J | Z vs A |
|---|---:|---:|---:|---:|---:|
| Measured elapsed s | 1.450 | 1.182 | 1.132 | −21.96% | −4.22% |
| Measured process CPU s | 1.795 | 1.395 | 1.500 | −16.43% | +7.53% |
| Measured p95 RSS MiB | 567.89 | 642.85 | 644.87 | +13.56% | +0.31% |
| Lifetime CPU s | 38.38 | 35.70 | 35.99 | −6.23% | +0.81% |
| Lifetime ru_maxrss MiB | 568.24 | 643.36 | 646.08 | +13.70% | +0.42% |

Elapsed and measured process CPU both fell against J in all six
orders. Z's p95 RSS fell in just two, and increased in four. The
difference of medians was **+76.98 MiB**. Against A, Z had lower
elapsed time in five orders and lower process CPU in three. Read
counters had a zero median in each arm. Median writes were 12, 12
and 8 KiB respectively. These include console activity.

| Per 1,000 attempts | J p95 ms | A p95 ms | Z p95 ms | Z vs J caller allocation | Z vs A caller allocation |
|---|---:|---:|---:|---:|---:|
| Size 8 | 1.909 | 1.712 | 1.625 | −48.96% | 0.00% |
| Size 16 | 6.714 | 5.696 | 4.866 | −54.88% | 0.00% |
| Size 32 | 29.382 | 25.132 | 23.315 | −48.71% | 0.00% |

The table below gives each order's results in fixed J / A / Z
column order. Linux child ru_maxrss sometimes fell below the
observed VmRSS. See peak.log. Taking the greater of sampled VmHWM
and ru_maxrss per process gives medians of 568.24, 643.36 and
646.12 MiB. Neither peak metric participates in the p95 calculation.

| Launch order | CPU s | Elapsed s | p95 RSS MiB | ru_maxrss MiB |
|---|---|---|---|---|
| JAZ | 1.82 / 1.66 / 1.22 | 1.45 / 1.27 / 1.12 | 558.72 / 638.60 / 533.39 | 559.04 / 639.26 / 533.62 |
| AZJ | 2.24 / 1.25 / 1.83 | 1.43 / 1.14 / 1.15 | 657.24 / 634.93 / 648.38 | 657.91 / 635.49 / 648.69 |
| ZJA | 1.62 / 1.76 / 1.49 | 1.53 / 1.18 / 1.11 | 481.30 / 518.12 / 641.73 | 481.20 / 518.38 / 642.42 |
| ZAJ | 1.77 / 1.27 / 1.55 | 1.43 / 1.15 / 1.14 | 481.62 / 650.68 / 644.94 | 481.18 / 650.63 / 645.17 |
| AJZ | 2.00 / 1.50 / 1.35 | 1.45 / 1.22 / 1.14 | 577.06 / 656.11 / 644.80 | 577.45 / 656.11 / 646.99 |
| JZA | 1.58 / 1.29 / 1.51 | 1.49 / 1.18 / 1.11 | 587.82 / 647.10 / 650.74 | 587.96 / 647.46 / 652.74 |

Reject production deployment from this screen. The difference
between J and Z includes the common placement rewrite, target
cursor and scratch reuse. The array control shows much of the
gain is shared. The measurements cannot isolate why RSS increased
or establish a comparison with a vanilla game. Preserve both
controls when evaluating the next candidate.

#### Where the larger Zig trial can help

[D131's profile](#d131-private-ore-targets) puts substantial work
on two stacks. The D136 deployment experiment reaches the private
extension owner. It does not reach the other major contributor,
FeatureIsolation.buildRecipe. Keep these costs separate.

1. First identify retained bytes and heap expansion during real
   writes. Attribute repeated section construction and transient
   target allocations separately. A process can reach a high water
   mark while a previous allocation is waiting for GC.
2. For extension terrain, test a bounded batch of pristine host
   queries against the existing lazy OreBandGeometry implementation.
   Count unused samples and all staging bytes. OreWrites owns the
   mutable overlay. Every read still needs to observe earlier writes,
   exposure draws and callbacks in order.
3. For isolated feature recipes, preserve GenerationWrites registration,
   the prior host rule through nested calls and failure, and the
   independent owner merge. The current packed scan assumes a small
   local origin. Confirm exact local indexing and unchanged floating
   point decisions at shifted origins before considering that caller.
   Require loaded-handler veto tests and translated server comparisons
   on this path too. No expansion to public generation is implied.

These are investigation targets. Neither new path has been timed.
Keep the D34 generation and reload runs and D57 playtest independent.

M2 and M4–M8 passed separately. M4 still used the D132 binary.
D55 declined M1, P5.8 and full Phase 5 before launch.

### D138 heap residency

[D137](#d137-vein-process-costs) flagged a 76.98 MiB p95 RSS increase
in the vein trial. Distinguish retained heap usage, JVM commitment and
physical pages in a new experiment. See
`build/gates/phase5/research/d12eb46/heap/` for intent.txt, observe.py,
VeinMeter.java, commands.txt, the 18 launches, console and GC logs,
54 smaps snapshots, analyze.py, summary.csv and final.log. The meter
uses the D137 scenes with extra checkpoints. All 5,400 batches matched
the original seeded J reference, including the 60 warmup passes per
scene. Run one JVM at a time with 448 MiB maximum heap, 64 MiB direct,
192 MiB metadata, 96 MiB code cache, 544 MiB additional and 128 MiB
for the driver. D55 minimum was 4,105 MiB after slab.

J denotes the stock placement operation under UNBOUND, A the Java
array control and Z the opt-in Zig path. Run the orders JAZ, AZJ and
ZJA on default G1. Interleave with JZA, ZAJ and AJZ on the shared
low-memory G1 flags in gen_perf.py. The worker reports heap usage and
commitment via MemoryMXBean, direct pool memory and collection count.
It waits on a private pipe after warmup, after STOP, and after one
explicit GC outside the timed window. The observer captures Linux
smaps each time. Verify the full collection in each JVM log.

Use [heap_residency.py](../scripts/heap_residency.py) with that JVM's
gc+heap+coops debug log, smaps and maximum heap bytes. The HotSpot
reservation includes read/write pages from classes.jsa. The Linux
mapping named [heap] is outside that range in these JVMs. Require
complete coverage of the reservation. Count actual Rss in all its
mappings and report the remaining process Rss separately. The first
analysis incorrectly equated writable address space to commitment.
All 36 warm and end snapshots agreed, but after GC in LZAJ-Z the JVM
reported 194 MiB committed, also in the full GC log, while 195 MiB
was still writable. Preserve this discrepancy. Read commitment from
the JVM and never estimate it from permissions.

Medians of three processes per cell. Each end snapshot is after
the measured work and before explicit GC. Independent column medians
need not add up. All memory figures are MiB.

| G1 | Path | Committed | Heap RSS | Other RSS | Total RSS | Used after GC | Collections during work | Elapsed s | CPU s |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Default | J | 355 | 352.25 | 199.13 | 552.96 | 152.40 | 10 | 1.479 | 1.87 |
| Default | A | 448 | 445.40 | 187.70 | 633.10 | 152.62 | 4 | 1.180 | 1.60 |
| Default | Z | 448 | 445.54 | 199.57 | 645.11 | 152.51 | 4 | 1.131 | 1.56 |
| Low memory | J | 188 | 185.50 | 203.87 | 388.67 | 152.66 | 183 | 1.639 | 2.13 |
| Low memory | A | 190 | 185.25 | 195.89 | 380.50 | 152.48 | 90 | 1.214 | 1.40 |
| Low memory | Z | 192 | 189.43 | 200.72 | 384.53 | 152.62 | 89 | 1.181 | 1.61 |

With default G1 the Z heap had an extra 93.29 MiB resident at end.
Most of this gap was already present at warmup. Across all launches
heap used after full GC ranged from 152.29 to 152.66 MiB. The Z direct
pool had 12,893 bytes at end versus 11,869 for J and A. The measured
gap in these fresh processes therefore comes primarily from resident
heap pages. The data cannot explain the policy's exact expansion
decision or attribute every page in the earlier D137 run.

Low-memory G1 narrowed the committed difference to 4 MiB. Collection
frequency rose sharply. The smaller end RSS for Z under this policy
cannot overturn D137. Snapshot totals are distinct from request p95.
No new JVM flags for users. Profile shared heap policy during actual
game generation and reload with both peers under identical limits.

### D140 palette guard state

The P5.1 writer on 653b51a ran the 19 P5.1 selectors with the same
disposable launch as D125, with three active processors and class
histograms. The explicit gameplay-only profile `512-tight` needs
512 MiB heap, 32 MiB direct buffers, 128 MiB metaspace and 64 MiB code
cache. D55 includes 544 MiB other native costs and 160 MiB for the driver,
1,440 MiB total. Existing profiles and benchmark options are unchanged.
Evidence is in `build/gates/phase5/research/653b51a/travel/`.

The first run reached the signed terrain Crossing0 marker after the
five compact FULL writers. A region delete failed to allocate file
attributes on IO-Worker-7. That stack identifies the failed allocation
only. In hist.log, GC(1084) still held 377,736 chunk sections, 755,484
paletted containers and 755,484 independent guard wrappers. The wrappers
alone consumed 12,087,744 shallow bytes. Byte arrays and long arrays
accounted for 153,058,376 and 59,663,160 bytes respectively. This
histogram does not identify their owners.

Keep the original native helper and constructor redirects for subclasses
and unrelated names. Move the private volatile guard state from a separate
wrapper into its owning vanilla container. Resolve the single marked field
at class initialization, including after private mixin renaming. Missing
or ambiguous fields fail initialization. Acquire and release still use
atomic compare-and-set. The first collision still promotes exactly one
detector for that container. This removes a reference traversal and one
allocation per container. Java retains ownership of these on-heap objects.
No changes to palettes, resize ownership, serialization or logical keys.

The isolated contention test previously depended on another test
initializing Minecraft's game version. After explicit bootstrap,
redguard2.log failed only the new transformed field check. In the first
combined smoke timing the revised lock loop was slower. Isolate timing
from the intentionally thrown crash tests and additional receiver types.
For each fresh Fabric JVM in the table, construct 32,768 real single-state
block palettes per round and sweep them 48 times, locking and unlocking
each once per sweep. Use the last 12 of 24 rounds. Measure thread
allocation and median elapsed time per pair. See Measure.java, the
pair logs and screen.py.

| Launch order | Bytes per construction | Bytes per sweep | ns per lock and unlock |
|---|---:|---:|---:|
| Inline | 88 | 0 | 12.22 |
| Separate | 104 | 0 | 12.80 |
| Separate | 104 | 0 | 12.33 |
| Inline | 88 | 0 | 10.80 |

Both orders saved 512 KiB per batch. This measures caller allocation.
Keep process RSS, generation, turnarounds and presentation checks separate.

The same 19 selectors on the revised classes reached all eight
49-step signed writer markers. The writer then exhausted heap during
the reef fixture. The first failed allocation was in VerticalTerrain
normalization during GPU result collection. After further I/O and
worker heap failures the failed JVM was stopped. There was no verifier.
In revisedtrial/ GC(1887) after collection held 631,311 containers
at 40 bytes each, no PaletteGuard wrappers and 527,978,040 total
shallow bytes. These snapshots cover different fixture stages. Do not
subtract them for a matched memory comparison or infer the cause of
the failure from one stack. Trace byte and long array ownership next.
The instrumented server reported a 21,805 ms backlog during crossings.

The capped Gradle compile, testClasses, gametestClasses and remapJar
succeeded. Production JAR SHA-256
`e322928758552c74436e66a9568316bacd1dd05c16c0c7ae4a3fdea1d44adf93`
passed palette-refmap and density-remap. The sources archive predates
this change. The final standalone run with the added subclass and
promotion assertions passed 55 tests in nine palette and lighting
suites. The gate inclusion test failed before adding PaletteGuardTest
and GenerationPaletteCopyTest to P5.6. All 55 gate report tests then
passed. M2 and M4–M8 passed independently. The initial P5.6 budget
missed the GameTest prerequisite and D55 aborted run-gywey2qk.
D55 declined the corrected P5.6 budget, 896-tight chain, M1, P5.8
and full gate. Keep this candidate separate from release acceptance.

### D141 descending Zig skylight groups

The [group trial](../scripts/lighting/README.md#descending-skylight-groups)
extends D54 to a complete downward sweep of mixed skylight sections
sharing one height grid. The Java worker still owns the bounded input,
output and queue. It stages the grid once, skips dark sections, fills
open ones, and expands ordered events. Zig tracks active columns across
calls in that worker's buffer and writes light and contiguous runs of
events. Only physical sections enter the trial. No production switch.

Evidence under `build/gates/phase5/research/e0618e0/sky/` includes
the first version in individual/ and measure.log. The old library
failed to link the new call. Returning one record per event passed
the oracle but took 3.29 vs 2.64 ms on rugged heights and 3.56 vs
2.53 ms on alternating heights per 256 sections. See span/ for the
first compressed result. That revision also shifted Java medians to
4.70 and 4.99 ms. Separate the Java and Zig methods and retain the
earlier, faster Java comparison as a check against overstatement.

The final run in light-tlUETWhM used a fresh 9,552-byte direct buffer
per Zig worker. The original section experiment used 23,552 bytes.
Both use the same physical light format. The compressed output bound
comes from four adjacent heights and one downward transition per
column. Require matching nibbles and exact order against the original
unpruned Java scan. Run four fresh JVMs per variant in ABBA BAAB order,
32 warmup and 32 measured batches per scene. Each batch processes
16 synthetic groups of 16 sections. Compare median elapsed, nearest
rank p95 elapsed, and median calling-thread CPU in ms per batch.

| Scene | Median Java → Zig | p95 Java → Zig | CPU Java → Zig |
|---|---:|---:|---:|
| Rugged | 2.619 → 2.156 | 2.833 → 2.364 | 2.616 → 2.153 |
| One open column | 0.077 → 0.099 | 0.096 → 0.108 | 0.079 → 0.101 |
| All blocked | 0.029 → 0.030 | 0.039 → 0.040 | 0.030 → 0.032 |
| Alternating | 2.538 → 1.675 | 2.722 → 1.814 | 2.531 → 1.669 |

The all-blocked case never calls Zig. Median thread allocation was zero
in all measured scenes. Across the four forks per variant, median p95
process RSS was 126,988,288 bytes for Java and 123,564,032 for Zig.
One Java fork took 6.79 ms on rugged and 7.43 ms on alternating terrain.
Even the fastest Java median in those scenes exceeded the slowest Zig
median. Include this outlier in the record.

The exact run matched all 4,096 sections and 3,239,663 ordered events
with 2,388 native calls, plus the separate rejected group. Reversing
west and east failed group 0 section 15. A write into the first unused
record failed at byte 3,412. The old section fixture also matched
6,684,061 events using the original library. See priorcheck.log.

A separate experiment in sparse/ scanned the interior grid for a second
column with a source at or below the group top. Stop at the second,
or stay in Java with a single source. Native calls fell to 1,796 for
the same output. The sparse median rose to 0.119 vs Java 0.076 ms,
rugged p95 reached 3.747 vs 3.016 ms and p95 process RSS rose to
126,464,000 vs 125,804,544 bytes. Reject the extra pass. Test source
counts collected during actual height discovery before dispatching.

Keep the compressed trial out of production. It measures a prepared grid,
light transfer and queue expansion. It omits world lookup, live lighting
publication and downstream queue growth and execution. The sparse case
regressed. Actual group frequencies, mod compatibility, saved light,
live process costs, D34 and D57 remain open. Do not extrapolate these
per-batch differences to whole-game speed or FPS.

The recorded source hashes matched the final code. All 55 launcher
and gate report tests and independent M2 and M4–M8 passed. D55
declined M1, P5.8 and full Phase 5 before launch.

### D143 counting skylight sources during discovery

D54 allows testing connected stages together. Extend D141 upstream
through gathering the height grid. Keep world lookup, publication
and draining the propagation queue outside this diagnostic. Gather
all 320 heights used by the real loop and ignore the corners. Only
the hybrid counts possible interior sources at the top of the whole
group during this pass. It needs no second scan. When there is just
one source, every illuminated cell has at least two blocked interior
neighbors, even at a corner. Emit the actual direction flags for this
column directly in Java. Continue to use the Zig kernel for mixed
sections with multiple potential sources. Zero and one never cross JNI.

Under build/gates/phase5/research/6f5ea88/discovery/ see sources.log,
commands.txt and the per-trial directories. Check the D141 kernel,
JNI and classpath hashes and reuse the matching diagnostic library.
The first source count with a generic Java rescan cost 171 µs per
sparse batch vs 80 µs. Initializing active rows during discovery
still cost 142 vs 98 µs. A direct visit reduced the prototype to
126 vs 100 µs. The longer prototype reversed the result at 36.5
vs 59.7 µs. Java fork medians varied substantially. Keep the short
series and add a separate longer series. Do not select a warmup
schedule by which variant wins.

The final SkyGroup tests first match 4,096 sections and 3,239,663
ordered events with 1,796 native calls vs D141's 2,388. Rejection
still falls back. Check another 512 groups, varying every single
source position, floor and border data, then adding a second source
at the top. Check all bytes, queue order and dispatch. The two
mutants still fail at group 0 section 15 and byte 3,412 respectively.
See exact-final.log and final-{wrong,extra}.log.

Results from final.log and final-long.log, four fresh processes per
variant per series in ABBA BAAB order. Elapsed µs per 256 sections.
The short series has 32 warmups and 32 measured batches. The longer
series has 96 warmups for rugged and alternating, 512 for sparse and
blocked, and 128 measured batches per scene. Take the median of fork
medians and of nearest-rank fork p95s. One longer Java fork took
6.72 ms on rugged and 7.42 ms on alternating. Include all forks.

| Scene | Short median Java → hybrid | Short p95 | Longer median Java → hybrid | Longer p95 |
|---|---:|---:|---:|---:|
| Rugged | 2,674 → 2,167 | 3,067 → 2,411 | 2,637 → 2,155 | 2,901 → 2,394 |
| One open column | 84.9 → 122.0 | 101.4 → 176.3 | 58.4 → 45.9 | 74.3 → 56.9 |
| All blocked | 34.4 → 35.4 | 36.1 → 41.5 | 18.6 → 19.1 | 20.7 → 21.8 |
| Alternating | 2,533 → 1,605 | 2,808 → 1,850 | 2,518 → 1,604 | 3,240 → 1,730 |

Median measured thread allocation was zero in every scene. Median
p95 process RSS changed from 124,127,232 to 123,125,760 bytes in
the short series and from 124,596,224 to 126,613,504 in the longer
one. No reliable RAM saving. The blocked case regressed under both
schedules. Keep this trial out of production. Investigate sharing
the sparse and blocked paths with Java and measure group frequency
before taking on any permanent native staging costs. No D34 or
D57 credit and no implied whole-game speedup over vanilla.

The original section-only path still matched 6,684,061 events plus
fallback and completed its eight-process comparison. The driver
passed bash syntax validation. These runs reused the compiled Zig
libraries. A clean kernel build through run.sh has not been repeated.
M2 and M4–M8 passed individually. M4 inspected the existing JAR.
D55 declined M1, P5.8 and full Phase 5 before launch.

### D144 freezing feature writes

[The D142 heap analysis](phase5-coverage.md#d142-terrain-delivery-in-the-travel-fixtures)
found 8,401,224 bytes in 1,344 PackedFeatureChanges.positions arrays
across 1,050,153 recorded writes in the failed 512 MiB writer. This
excludes state references, guards and headers. The snapshot predates
D142 and cannot predict either the hit rate or resident memory savings
of this change. Other owners included 10,813,966 bytes of warm pager
payloads and 9,906,424 bytes in fastutil LongOpenHashSet keys. Dropping
warm entries could add I/O. The set total spans multiple owners.
Start with the records whose chunk ownership is already known.

GenerationWrites.record captures ordered native writes, including
same-state restores, in per-chunk maps. freeze receives final states
and first-input host predicates. FeatureIsolation.Contribution.between
preserves these alongside metadata. The recipe cache charges each
immutable result by retained size, evicts by both count and bytes
and can rebuild an owner. Merges apply in the existing owner and
insertion order. A rejected host also suppresses dependent metadata.
No registry lookup, random draw or predicate runs during decoding.

A candidate layout for 32 or more writes stores a common physical
chunk origin, a state table keyed by identity and one int
per write. Bits 31–20 hold signed physical Y, 19–16 and 15–12 hold
local Z and X. The remaining field selects the state. Check every
native BlockPos round trip before packing. Keep guards indexed in
their original order. The table starts with 16 slots. At 128 or more
writes it can grow to 64. Reuse the preceding slot on a repeated
state. On a different chunk or exhaustion of the applicable table,
expand all previous records once into the existing long and reference
arrays and continue without rereading the input. Use that layout
directly for small maps and if the physical Y field is not 12 bits.
The cache still charges references at eight bytes and counts owned
state-match guards. Logical coordinates, block storage on disk,
native callbacks and worker lifetimes are unchanged.

Evidence under build/gates/phase5/research/19bb265/memory/. Before
the change, initial.log failed the one-word budget for 4,096
ordered writes across every signed physical Y. The first fixed
16-slot implementation passed 62 tests in seven suites. It ran
all 19 P5.1 selectors in writer mode with a copy of the existing
named main classes, replacing PackedFeatureChanges, and the four
compiled D142 GameTest classes. Reuse D142's isolated two-processor
settings with a 440 MiB heap, a 1,136 MiB whole-process budget and
an OOM dump on the disposable save only. See compact440.log and
server440/write-cmd.json. Seven worlds saved and retired. Eight
signed writer markers completed. The last tagged board captured
2,080,768 samples and then exhausted heap while saving. Largest
backlog 63,511 ms, minimum passing host sample 3,508 MiB after slab.
No restart, gameplay timing or P5.1 gate credit.

OwnerScan.java and Tables.java inspected this failed JVM. In
parsed.log, queued terrain payloads were zero. Live nibble arrays
held 37,488,640 bytes of mixed light, 4,925,440 full and 2,785,280
zero. Warm pager payloads held 28,702,820 bytes. These are leading
targets for investigation. Measure ownership, active use and I/O
before considering compression or eviction. This heap snapshot
cannot stand in for RSS.

In tables.log 1,061 compact lists held 333,158 writes. Another
273 small lists held 3,113. The remaining 187 were the expensive
ones. The 118 lists with 17–32 distinct states accounted for 444,807
writes and 69 lists with 33–55 states had 312,597 more. In those two
groups 687,804 of 757,404 writes repeated the previous state by
identity. This explains the growth policy and last-slot check. The
fixed table failed the new budget at 17 states in wideRedRun.log.
The coverage now includes 16, 17, 32, 33, 55, 64 and 65 distinct
native states with guard checks across late overflow. A separate
fixture exercises a late chunk change. The prior P5.6 method
requirements also failed the new check in reportred.log.

Profile.java measured construction and traversal for 64 lists of
1,024 writes at 2, 8, 16 and 23 states. The fixed 16-slot version
allocated 1,059,840 bytes on construction at 23 states, up from
790,528 in the control. The revision allocated 288,768. CPU was
variable. See widesummary.log. These are synthetic runs.

Patterns.java extracted anonymous state equality sequences within
the 187 diverse lists. No absolute coordinates, block IDs or NBT.
Replay.java used the sequences with fresh physical positions and
distinct vanilla wire states as objects. This tests repeated states
and traversal order. It does not reconstruct the world. Compare two
fresh JVMs per layout in original, revised, revised, original order,
11 batches of 17 lists each, 24 warmups and 32 measured passes per
batch. Verify the independent position and state signature on every
pass. Sum the batch medians. See summaryReplay.log.

| Layout | Allocated during freeze (bytes) | Cache charge (bytes) | Freeze ms | Traversal ms | Thread CPU ms |
|---|---:|---:|---:|---:|---:|
| Original A | 9,101,192 | 12,142,400 | 8.81 | 11.52 | 20.20 |
| Revised A | 3,107,928 | 3,149,296 | 11.97 | 13.59 | 25.42 |
| Revised B | 3,107,784 | 3,149,296 | 9.50 | 9.13 | 18.53 |
| Original B | 9,101,192 | 12,142,400 | 8.67 | 10.16 | 18.70 |

Both revised freezes were slower. CPU varied and the highest p95
batch CPU rose to 5.53 ms vs 3.37 ms. Allocation on construction
fell about 66%. A smaller cache charge may let additional recipes
remain resident. No claim of a process memory reduction, timing
parity or a win over vanilla. Measure the full generation consumer
and process RSS before adoption.

EqualBytes.java compared full byte contents within each group in a
third pass over the same dump. Of 12,172 warm payloads exactly two
matched each other, for 206 duplicate bytes. Avoid adding a deduplication
index there. The mixed light rows had 14,495 distinct contents among
18,305 rows, leaving 7,802,880 repeated bytes. The zero and full groups
had another 2,783,232 and 4,923,392 respectively. This counts one copy
per distinct value, without headers or indexes. It is an upper bound
on payload savings from sharing identical rows in this snapshot.
ChunkNibbleArray.asByteArray exposes mutable storage. Check ownership
at publication, mutation, packet construction and serialization before
sharing anything. See equal.log. Verified the recorded digest and
removed the temporary 647,281,470-byte dump.

Java 17 direct compilation and Fabric JUnit launcher checks used the
named development classpath and fresh classes for this change. The
25 P5.1 suites passed 202 tests (p51unit.log). The 113 worldgen
suites outside the physical GPU tag passed 574 tests (worldtests.log)
with no skipped or aborted tests. Minimum passing host sample 3,438
MiB after slab. All 10,000 terrain boundaries, including 628 corners,
matched in production fields and reconstructed surface heights.
Eligible structure counts near origin and far away were 225 and 245
villages, 1,501 and 1,465 desert pyramids, 2,503 and 2,504 jungle
temples and 4,148 and 4,117 mineshafts. Equal areas for each pair.
No new hardware compatibility claim.

The subsequent allocation regression failed on the original layout
at 792,576 bytes in allocold.log. Require less than 524,288 bytes
on 64 batches of 1,024 writes with 55 identities. D55 declined
the 256 MiB heap for that rerun. With a 208 MiB heap and unchanged
native allowance, all 64 focused tests passed in limited208.log.
This includes the new allocation check and overlaps worldtests.log.
All 55 gate-report checks passed after the P5.6 changes. Preserve
the earlier failure in methodRed.log. No combined restart or packaged
benchmark for the final layout yet.

M2 and M4–M8 passed individually. M4 used the prior JAR. D55 refused
M1, P5.1, P5.6, P5.8 and full Phase 5 before launch. The direct
unit runs do not substitute for those gates.

### D145 private light snapshots

A completed source solve supplies a retained lighting provider to
population and a private projection to visible chunks. The projection
used to expand every effective BLOCK and SKY layer to 2,048 bytes
when capturing the center. Even an empty Overworld column held
52 arrays, including the halos. Keep the retained provider unchanged.
Use its published data, independent of pending writes. Honor the SKY
domain, upper override and sparse inheritance before choosing a copy.

A missing native BLOCK layer is uniform zero. Copy a native compact
layer without expanding it. For a materialized vanilla array check
for all zero or all fifteen using the existing import logic. Copy
mixed rows independently. A sparse mixed SKY layer still replicates
its effective bottom plane. Keep the byte copy for custom layers
and the voxel fallback for other views. Cache accounting already
charges only the arrays actually held. The resulting eviction order
may change. Do not share a writable array across projections.
Explicitly initialize each projected copy before enqueueing it so
that native column enabling and packet masks see the original state.
No change to persistence, extension light or logical coordinates.

Evidence in build/gates/phase5/research/904674f/light/. initial.log
found zero of 26 compact SKY rows. reportRed.log caught omission of
the new method from P5.6. With the change, light.log passed 52 tests,
lighting.log passed 109 including cache eviction, population and
saved light, and reports.log passed all 55 report checks. Direct
Java 17 tests used the existing named dependencies and recompiled
the changed sources with D144's feature writes. Compiler warnings
included missing annotation metadata and unchecked operations.

LightProbe.java in that directory replays 26 signed sections of
both channels after each real 3×3 solve. Compare the old byte path
and the compact path byte for byte before timing. Each of three
fresh JVMs alternates 512 warmup captures per scene then measures
eight batches of 256 in ABBA BAAB order. Report the median across
processes of the within-process medians. See probe1.log through
probe3.log and summary.log. CPU and allocation are per capture on
the calling thread. The saved array payload excludes object headers.

| Scene | Arrays avoided | Payload saved | Allocated bytes before → after | CPU µs before → after |
|---|---:|---:|---:|---:|
| Empty | 52 | 104 KiB | 109,200 → 1,248 | 34.16 → 4.35 |
| Stone floor | 51 | 102 KiB | 109,440 → 3,480 | 28.67 → 5.86 |
| Uneven roof and emitters | 7 | 14 KiB | 110,448 → 94,752 | 20.24 → 18.74 |

The probe excludes solving, map insertion, subsequent projection,
native queue processing and cache turnover. The three fixture
frequencies in gameplay are unknown. Projecting a uniform layer now
fills a fresh live array instead of cloning an existing one. Measure
the combined cost in the server and client before drawing conclusions
about RSS, frame pacing, generation or parity with vanilla.

worldtests.log passed 576 tests from the 113 non-device worldgen
classes. The 10,000 distinct boundaries included 628 corners and
matched both the fields and reconstructed surfaces. These tests used
a 192 MiB heap and a 912 MiB job limit. The smallest D55 sample
after slab was 3,442 MiB. The two GPU suites were excluded.

M2 and M4–M8 passed separately. M4 used the existing JAR. D55
refused the M1 build, P5.6, P5.8 and full Phase 5 before launch.

### D146 Zig through the lighting queue

The [engine check](../scripts/lighting/README.md#d146-engine-check)
moves beyond collecting events into an array. Use the real source
sweep in a disposable copy, two independent Minecraft lighting
providers, logical server queue and column settings, actual storage
writes, propagation and publication. Check the Java event sequence
against the events entering the second provider. Each record carries
the packed block position and native light direction flags.

For a mixed island group with at least two possible sources, stage
the 324 heights and 16 active masks on the first mixed section.
Reuse one 9,552-byte direct buffer on one owner thread. Copy the
2,048 prior bytes in and updated bytes out per call. Decode the
bounded Zig spans directly into the provider in native order. The
diagnostic fails on an unsupported layer, rejected call or count
outside the span bound. Production would require a validated
fallback and safe ownership across reentrant and concurrent calls.
The sparse case uses the ordinary Java sweep. D143's single-column
shortcut was excluded to isolate the mixed path. This experiment
does not modify the shipped source sweep.

In build/gates/phase5/research/904674f/engine/ verified.log checks
the D141 group kernel, JNI source and existing library. initial.log
rejects the copy that never calls Zig. exactBalanced.log passed on
five separate 3×3 fixtures using bases −192 and 320. For each scene
compare effective SKY and BLOCK at every position across 288 layers,
including both halos. Also compare section presence, allocation state
and bytes. Repeat after two sweeps and after edits. Check one complete
center sweep's ordered event list per scene.

| Roof | Ordered events checked | Zig calls per repeated center sweep |
|---|---:|---:|
| Uneven | 20,394 | 16 |
| One opening | 256 | 0 |
| Fully blocked | 0 | 0 |
| Alternating | 32,768 | 16 |
| Open sky | 0 | 0 |

All 53,418 ordered events matched. The worker executed 447 calls
including initial lighting and edits. The swapped east/west library
failed on SKY at (−15, −192, −14) in wrong.log. The staged copies
matched the tested sources byte for byte. No server restart, hardware
frame or native deployment claim.

D55 declined the 888 MiB timed job before launch in one.log. The
short check in exact.log exhausted 136 MiB of heap during a Fabric
transformation. For the same 808 MiB overall correctness budget,
use G1 with a 160 MiB heap, 80 MiB metaspace, 8 MiB direct, 16 MiB
code and the same 544 MiB native allowance. The lowest sample after
slab was 3,628 MiB in the successful run. Keep those two C1 samples
out of performance results.

The full timed sweep remains unmeasured. The 55 gate report tests
and M2 and M4–M8 passed separately. M4 used the previous JAR. D55
declined M1, P5.8 and full Phase 5 before launch.

### D149 separating the queue costs

Kyoki authorizes broader and deeper Zig replacements across connected
stages wherever profiling supports them. For D146, distinguish source
work through enqueue from draining and publishing. Use the per-sweep
difference before taking medians. If propagation dominates elapsed
time, compare ownership of a whole group's propagation scratch in
Zig. Include any conversion back into Minecraft's queue, thread
ownership, fallback and resident memory in that comparison. Keep
D54 and D133. See the [reader and protocol](../scripts/lighting/README.md#d149-queue-timing-evidence).

In `build/gates/phase5/research/2e51fac/queues/`, finalExact.log
validates the D146 archive with 447 calls and 53,418 ordered events.
reject-exactBalanced.log, reject-initial.log, reject-wrong.log and
reject-one.log reject short timing, missing dispatch, the direction
swap and the failed launch respectively. countersRed.log caught two
zero counter deltas that previously passed. finalTests.log records
60 focused tests. The 640 MiB script collection was refused in
scripts.log. The full 640-row case is covered only by synthetic test
data. No engine timing or deployment decision follows yet.

### D150 borrowed skylight sections

The D146 diagnostic stages 2,048 light bytes in each direction on every
mixed section. Try lending the actual byte array to the same Zig sweep.
The caller still owns the direct grid, active masks and ordered spans.
Borrowing reduces that buffer from 9,552 to 7,504 bytes per worker.
A VM may still choose to copy. Pinning may also interfere with GC.

See the [driver](../scripts/lighting/README.md#d150-borrowing-the-light-layer).
Validate geometry, direct size and alignment, all masks and the exact
array length before acquisition. Acquire once and release with mode zero
before returning, including when the VM supplied a copy. No allocation,
wait or other JNI entry inside that region. Each call handles at most
4,096 cells and 1,536 spans. The caller consumes spans after release.
On rejection or acquisition failure abort the disposable probe. Keep the
default staged D146 mode and leave production on the existing Java path.

Local evidence under `build/gates/phase5/research/4474a2a/skylight/`.
The previous library lacked the new symbol in red.log. In
transfer-N6prMoX7 the independent oracle matched all 4,096 layers
and 3,239,663 ordered events under checked JNI, including heights,
masks, previous light and unused slots. Both wrong-direction and
extra-write controls failed. The corresponding library hash matched
the earlier check.so. In finalLayer-false.log and finalLayer-true.log
the D146 adapter used the same binary and real 1.20.1 ChunkNibbleArray
instances. Each mode checked 64 layers at four signed bases and 262,144
cells, preserving the prior copy and untouched nibbles. Wrong owner
and custom class failed before materialization. D55 refused the full
engine probe in borrowedEngine.log. No claim of queue or save coverage.

**Transfer measurement.** See intent.txt and transfer-N6prMoX7/report.log.
Eight fresh Java processes in ABBA BAAB order. Measure 128 batches
per scene after 96 warmups, 256 sections per batch. The standalone
48 MiB Serial GC JVM has one active processor and uncompressed pointers.
Use the median of four fork medians and of four nearest-rank p95s.
Units are microseconds per batch. The baseline here is staged Zig.

| Input | Elapsed median | Elapsed p95 | Thread CPU median |
|---|---:|---:|---:|
| Uneven | 1,138.2 → 1,105.3 | 1,302.9 → 1,267.9 | 1,134.0 → 1,101.9 |
| Alternating | 902.1 → 842.2 | 997.2 → 885.7 | 899.7 → 839.7 |
| Two openings | 63.1 → 54.0 | 67.0 → 60.3 | 63.9 → 54.8 |

CPU fell 2.83%, 6.66% and 14.25%. The VM indicated no copies in
393,216 measured borrows. No proof of a lower peak or p95 RSS.
Across the 512 measured alternating batches per arm, three staged
and four borrowed batches each allocated 256 bytes. All other
measured batches recorded zero. Keep the zero-allocation target
open. All three preliminary series in report.log, stats.log and
uniformStats.log showed one such allocation per JVM. Moving output
after a scene and keeping instrumentation identical across warmup
and measurement did not remove it. In uniformStats.log elapsed p95
increased 3.11% on uneven and 2.13% on alternating. Do not infer
a consistent improvement in the tail. transfer-o93RMF5l had zero
CPU at A3 scene 7 sample 96. Exclude the entire series.

Retain as diagnostic only. Require evidence of the VM copy path,
collector impact, concurrent ownership and reentry, ordered replay
through publication, edits and restart, actual costs including
falling back and all gameplay gates before deployment. The 61 focused
reader tests in reportTests.log include four queue report tests.
The old D146 log passed default mode and failed borrowed mode.
M2 and M4–M8 passed individually. M4 used the existing JAR.
D55 declined the first M6 attempt, full script discovery, M1,
P5.8 and full Phase 5. The phase remains open.

### D152 resource margins

Use [perf_costs.py](../scripts/perf_costs.py) to choose the scope
of the next Zig comparison. For a validated generation group,
each margin is the budget minus the measured value. A negative
number gives the minimum reduction needed at an unchanged reference.
Median, mean and p95 allow 60 ms above the corresponding vanilla
statistic. CPU and I/O use sums. The p95 RSS budget is vanilla
p95 minus one byte. A zero margin therefore means exactly one
byte below vanilla. Compute each percentile separately. Do not
sum subgroup margins for RSS, or attribute process memory to
an individual task. The subgroup shares the JVM and its history.
The release decision stays with gen_perf.py.

Local archive in `build/gates/phase5/research/50c4f4c/budget/`.
In red.log the reporter lacked median margin and accepted bad
counters. In focused.log 110 tests passed. In history.csv and
validation.log all 135 old rows retained every prior field from
D130. Checked the six margins independently on all 16 groups
of 200 pairs at 03153ca. Negative counts were 6 median, 6 mean,
7 p95, 14 CPU, 16 memory and 2 disk. This is the earlier full
generation archive. Its reload failure remains on record.

**Separate serial diagnostic.** At ffd67d8 use the D126 896 MiB
8/5 results. Match seed, ordinals and coordinates in memory only.
Verify each total and noise subgroup against the raw requests.
Units are signed margins. RSS is exact bytes. All other units
are rounded for presentation.

| Profile and private/public calls | Requests | Median ms | Mean ms | p95 ms | CPU s | RSS bytes | I/O MiB |
|---|---:|---:|---:|---:|---:|---:|---:|
| Normal all | 200 | +9.30 | −12.64 | −119.73 | −48.77 | −315,363,329 | +4.78 |
| Normal 1/1 | 142 | +17.16 | +12.06 | −16.34 | −21.04 | −315,383,809 | +2.47 |
| Normal 7/3 | 14 | −143.43 | −181.10 | −238.47 | −18.27 | −306,696,193 | −0.31 |
| Amplified all | 200 | +2.06 | −15.68 | −135.97 | −47.75 | −273,551,361 | +5.99 |
| Amplified 1/1 | 143 | +16.04 | +8.13 | −18.53 | −21.41 | −273,432,577 | +5.38 |
| Amplified 7/3 | 14 | −160.74 | −180.07 | −206.74 | −18.87 | −261,754,881 | −0.79 |

At that reference, Normal and Amplified require roughly 31.53%
and 26.79% less p95 RSS and 59.66% and 62.87% less CPU.
Even setting CPU for all 14 of the 7/3 requests to zero while
holding everything else fixed would leave 22.44 and 22.21 seconds
above the complete vanilla CPU totals. Profile shared work as well
as neighbor generation. Test the full lighting path and the placement
and storage path in both workloads. D137 and D138 show why to
measure process residency before extending the lifetime of scratch.
Do not add isolated Zig gains to the archived baseline.

M2 and M4–M8 passed separately. M4 inspected the prior JAR.
D55 refused P5.8 and Phase 5 before launch. No new game,
hardware frames, tick data or release comparison here.

### D153 island skylight cutoffs

**Rejected for deployment.** Keep dense live integer rows and the new
P5.6 gameplay regression. D152 calls for savings that apply even outside the heavy neighbor
requests. SkyIslandLight.refresh allocated one array of 256 integers
per atmosphere group, even for empty groups. A 16-group table had
16,384 bytes of element storage plus array headers and references.
The frequency and retained count of these profiles on the full
route remain to be measured.

The first trial uses one array of shorts. Store the physical cutoff
minus the group's bottom. The scanner returns its lower bound or y + 1 for a block in
the group. Thus 0 through 256 inclusive are necessary and sufficient.
Check the difference before casting. The last group can instead take
a full integer from the excluded roof. In that case keep a separate
256-int row for the whole last group. Keep it independent of the input
roof and update individual cells after edits. Empty, partial and
lower-clipped groups still start at the same physical height.

The new table belongs to one Profile. Populate it before publishing
the profile through NativeSkyCutoffMixin. The native refresh replaces
the whole profile, and the normal edit hook recomputes just the
affected cell. Neighbor lookup and propagation see the original full
heights. The direct grid, queue, native missing-value behavior,
light serialization and signed coordinate arithmetic are unchanged.

Evidence in `build/gates/phase5/research/26cfcdf/skylight/`.
In red.log the control wrapping the old int matrix used 16,880 bytes
per table. The wrapper is part of this measurement. In old-array.log
the same control failed both allocation and rejection of out-of-group
values. In floors.log all three tests passed against the production
storage class. Measurements include initialization and one update per
group, 64 profiles in the third round. The 16-group allocation was
8,248 bytes without external geometry and 8,784 bytes with a full
final row. Both are under 60% of the old element payload. The test
uses an interpreted 24 MiB JVM and includes neither chunk scanning
nor the parent profile. This does not measure CPU or resident memory.

In verifiedZig.log the D150 source and binary manifest matched.
FloorBridge.java stored 16 groups in each of five independent tables
and reconstructed the neighbor rim. Mixed.java used four signed
fixtures, before and after edits. Compare the original input with
each reconstructed grid. Use the D150 voxel oracle on both staged
and borrowed transfers under checked JNI. Across both modes,
bridge.log matched 4,096 section visits and 3,680,220 expanded events
including ordering, flags, previous light and unused records.
direction.log rejected the reversed horizontal directions. This
exercise bypasses Minecraft's profile installation and provider.
The Zig library stays outside production.

In redGate.log the report test caught missing gate requirements.
In required.log 62 script tests passed. The new ProtoChunk test
builds a clipped bottom, 15 opaque group tops and one external
roof. Verify a signed edit, no change on the repeated check and
all 16 groups before and after an explicit refresh.

**Cost screen.** See intent.txt, Meter.java, measure.sh, optimizing.sh
and measure.py. Measure 32 profiles of 16 groups per batch including
the wide final row. Compare the dense matrix with four alternatives.
A batch constructs 32 tables, reads 131,072 cells or performs 8,192
read-modify-write edits. Use 128 warmups then 128 measured batches
per scene per fork, ABBA BAAB. Match checksums, compare 512 batches
per arm and report all CPU results. The construction checksum itself
is constant. Verify table contents independently with the three
storage tests. No read or edit allocated at the median. Require
at least 40% lower construction allocation and at most 10% higher
read and edit median CPU in this trial. These are calling-thread
comparisons on a single-processor 24 MiB JVM. They exclude block
scanning, propagation and process RSS.

The flat candidate stores group-relative offsets. The rows variant
uses per-group offsets relative to the start of the profile. The
absolute variant stores signed physical heights in local rows.
Both row variants retain a wide last row when supplied a roof.
Escape uses a short sentinel for exceptional values with a separate
full-width final array. The absolute and escape trials assume the
physical range of this fixture. Neither is a general replacement.

| Candidate | Allocation | C1 read / edit CPU | C2 read / edit CPU | Tiered read / edit CPU | Tiered build CPU |
|---|---:|---:|---:|---:|---:|
| Flat | −47.96% | +429.86% / +222.79% | −0.04% / +2.86% | +384.57% / +77.97% | +26.68% |
| Rows | −45.45% | +50.40% / +87.83% | −0.04% / +4.10% | +35.41% / +33.38% | −4.18% |
| Absolute | −45.45% | +22.39% / +86.77% | −0.10% / +2.45% | −0.59% / +36.81% | −13.90% |
| Escape | −42.27% | +50.37% / +87.45% | −0.09% / +3.37% | +125.04% / +46.00% | +95.79% |

See stats*.log for C1, summary*.log for synchronous C2 and
normal*.log for ordinary tiered compilation. Absolute tiered
p95 elapsed per read batch rose from 92,510 to 196,640 ns
despite similar median CPU. Every layout failed on edits in
two profiles. Keep the original table. Avoid extrapolating
either the C2 result or the allocation win to a live server.

Compiler indexing exhausted the 24 MiB heap with the full classpath.
After D55 refusals the direct subset needed a 4 MiB direct allowance
and Fabric interfaces. See compileBoth.log, direct4.log, api.log
and layers.log. Both D150 adapters matched 64 Minecraft light
layers each under checked JNI. The compact patch and storage tests
are archived in rejected.patch. The final caller and test class
compiled against the mapped game and direct dependencies in
retained.log. In scriptFinal.log 108 focused Python tests passed.
M2 and M4–M8 passed individually. M4 inspected the existing JAR.
D55 refused M1, P5.6, P5.8 and full Phase 5. The new Minecraft
regression has compiled but has not run. Live publication, restart,
process RSS and D57 remain open.

### D155 compact Zig output through the increase queue

D54 and D133 allow replacing several connected stages. In D150 the
Zig sweep already produces ordered runs in one 32-bit word each.
D146 immediately expanded each lit block into two longs even when a
whole column had the same flags. This experiment carries the native
format through queue storage and expands a single position and flags
at the point of consumption. See [how to repeat it](../scripts/lighting/README.md#d155-keep-zig-spans-through-the-sky-increase-queue).
All new code is diagnostic. The Zig binary is the unchanged D150
check.so. Java handles the existing paged FIFO, its lifecycle and
the interface to Minecraft. No additional native allocations.

Use one worker and the 7,504-byte borrowed buffer. Copy only the
completed prefix into GenerationLightQueue after JNI returns. For
two or more spans enqueue a section base and a marked count followed
by two spans per long, with one valid low half in the odd tail.
A single span uses the existing expansion. The marker relies on
ordinary light flags being nonnegative. Minecraft 1.20.1 named
ChunkLightProvider.method_51566 appends a position then flags to
field_44735. method_51567 reads them in pairs and may add work as it
drains. Its other queue stays unchanged. BlockPos.asLong assigns
26/12/26 bits to X/Y/Z. Assemble the low four physical bits of each
axis only within an aligned section. The D150 oracle checks that
downward steps never cross that section. No logical values enter
this encoding. The decoder reports the expanded size even when the
last storage page has been released. It must keep the final flag
until the second read. A clear drops pending state.

**Checks.** In build/gates/phase5/research/040643f/queues/ verified.log
checks the D150 source and binary manifests. voxel.log checks 4,096
sections under checked JNI. control.log failed the storage target on
two ordinary queues. In passExact.log all 3,239,663 events matched,
including additional raw traffic interleaved with the source batches
and more enqueues during drain. Overwrite the staging words before
reading. The sum of queued words before each drain, including the
initial raw pairs, fell from 6,488,030 to 148,722 (97.71%).
This sum measures neither peak queue capacity nor process memory.
In controls.log six invalid shapes were refused and 41 clear points
allowed exact reuse. In negative.log flipping a bit in each upper
span failed on FIFO order. In focusedFinal.log 143 script tests passed.

**Performance.** The initial pair-at-once reader in widerStats.log
saved 63–79% CPU in active scenes. It does not model the two calls
made by Minecraft. Use the two-read consumer for comparisons.
fifoStats.log showed a 12.55% blocked CPU penalty. The revision in
passManifest delegates ordinary reads to the existing queue until
there is compressed work. Run two independent eight-process ABBA
BAAB series, A expanding the Zig result and B keeping the spans.
Linux x86-64, Java 17, one processor, 24 MiB Serial GC heap. Use
128 warmups and 128 measured samples per scene, including previous
layer copy, Zig borrow, queue growth and drain. Each uneven or
alternating sample has eight groups of 16 sections. Sparse and
blocked samples have 64 groups for timer resolution. Median of four
fork statistics per arm. No VM copies observed. Both arms run Zig.

| Scene | Median allocation per batch, bytes A to B | Median caller CPU change first / repeat | Elapsed p95 change first / repeat |
|---|---:|---:|---:|
| Uneven | 3,089,088 to 66,432 | −47.41% / −47.76% | −47.74% / −45.18% |
| Alternating | 4,251,648 to 66,432 | −51.73% / −51.73% | −52.84% / −52.74% |
| Two openings | 531,456 to 0 | −44.70% / −43.87% | −39.43% / −45.86% |
| Fully blocked | 0 to 0 | +1.55% / +11.51% | −9.90% / +3.19% |

See passStats.log and confirmStats.log. The active scenes met the
predeclared allocation, CPU and p95 screen. Keep blocked CPU open.
The fully blocked synthetic loop calls the kernel and appends raw
traffic even though the actual source sweep skips those kernel calls.
Compare raw traffic after a mixed group and providers that never
need a compact batch in the engine. Neither timing series measures
downstream propagation, live memory, vanilla parity or FPS.

**Engine path.** spanSecond.log staged a private named overlay.
Only the trial's SKY increase queue is wrapped. It captures the
provider's actual dequeued prefix during publication and checks it
against the Java source events. The reader requires two compressed
batch receipts. hooks.log and probe.log compiled the staged classes
in parts against the matching D146 sweep. layerRun.log checked 64
Minecraft layers and 262,144 cells with checked JNI. D55 declined
the full compilation and actual engine launch. The overlay has
never loaded in a game. Require the full engine checks, ordinary
queue compatibility, safe fallback on rejection, concurrency, GC,
restart and paired RSS before considering production.

M2 and M4–M8 passed individually in meta.log. M4 inspected the
previous JAR. D55 refused M1, full script discovery, P5.8 and
Phase 5 before launch. The standalone reproduction shell passed
syntax checking. The two recorded series used separate supervised
JVMs with an additional 104 MiB resident-memory stop per process.

### D156 disconnecting the span decoder

**Rejected.** The D155 queue delegated raw requests but the wrapper
was still present between waves. In the new trial, the original
GenerationLightQueue handles ordinary writes and reads. The first
compact batch attaches a decoder to the existing queue, keeping any
raw prefix. The final flag read or an explicit clear restores the
original queue. A decoder cannot be attached twice. Only the
single-threaded probe used this ownership transfer.

Evidence in build/gates/phase5/research/3118667/queue/. The unused
writer check failed in red.log. In wave.log every signed event and
storage count matched D155. The two ABBA BAAB series in
waveTrialStats.log and waveConfirmStats.log used the same workloads,
24 MiB JVM and statistics as D155. Active median CPU fell by 36–45%
relative to expanding Zig output. Both comparisons missed the 5%
p95 limit on the blocked control, which rose 47.89% and 72.97%.
Blocked CPU rose 4.29% and 4.49%. This synthetic control still calls
the kernel. In rawStats.log, measuring only 32,768 ordinary pairs,
median CPU changed +1.27% before a mixed sweep and −5.27% after one.
These results do not isolate a cause for the tail.

Keep wave.patch and decoder.manifest separate from retained.log.
The retained D155 diagnostic now checks six bad batch geometries
and all 43 stop positions in a 42-word sequence. These include
a clear with a pending flag, a complete drain and raw reuse after
each stop. Its 3,239,663 source events and 148,722 retained words
matched the prior diagnostic under checked JNI. No production decoder.

### D157 staging only mixed island light

Keep the full D153 cutoff rows. Read one center row at the first
present section of an atmosphere. If its lowest cutoff exceeds the
top voxel, no direct source can enter this or any lower section
of that group. Continue descending without reading neighbor rows,
allocating a grid or requesting a writable light array. Preserve the
existing section and any indirect light. Check the next atmosphere
independently. A missing profile row retains the group floor fallback.
The minimum shortcut at cell zero is valid because the scanner's
lower limit is at least the group floor and an excluded roof can
only raise it.

For a reachable group, compute the greatest cutoff across the
center and the four touching faces. If it equals the group base,
the existing full-light clear applies in every section including
the bottom one. An older scratch grid, if present, is never sampled
in that group. Otherwise copy 16 rows, gather the rim and reset
the active masks before the first mixed sweep. Allocate the grid
at most once per propagation call. No profile reference escapes
to another call, queue or worker. Non-island sections still read
native ChunkSkyLight values, including the missing-neighbor default.
The Zig diagnostic counts reachable center columns directly from
the same row. It still skips fully blocked and daylit sections.

**Evidence.** Local archive build/gates/phase5/research/3118667/grid/.
In red.log the helper was absent. In gateRed.log and lightingRed.log
P5.6 lacked the required methods. Both new grid tests passed in
lanesTest.log, including 512 generated grids with all combinations
of missing rows, signed groups, clipping, masks and the last open
column. In mixed.log the staged and borrowed D150 Zig workers ran
under checked JNI using the new grids. Four signed fixtures of 15
groups, before and after edits, matched the independent light and
event oracle across 3,840 layers and 3,452,670 events in total.
The production sweep and the new signed Minecraft regression compiled
against named classes in mainCompile.log and gameCompile.log.
In focused.log 147 Python tests passed. No live server here.

**Cost of preparation.** GridMeter.java compares a model of the
prior cell-by-cell reads against the new helper on dense 16-group
profiles. It excludes Minecraft world lookup, actual mask consumption,
light writes, queue work and publication. Use 128 columns per batch
and 128 warmup and 128 measured batches in each scene. Compare
medians of four fork statistics per side in ABBA BAAB order,
Java 17 with one active processor and a 24 MiB Serial GC heap.
The first version had one accumulator for each reduction and checked
each minimum for equality with the base. Reject it on uneven (+26.68%)
and last-opening (+48.48%) CPU in firstStats.log. Use four independent
accumulators for each bound. Evaluate against the same 5% CPU and
p95 regression limits, preserving the original mixed allocation cap
and requiring no grid allocation in uniform groups.

| Fixture | Median thread CPU change first / repeat | p95 elapsed change first / repeat | Median bytes per column before / after |
|---|---:|---:|---:|
| Fully sealed | −76.72% / −76.37% | −76.59% / −74.20% | 1,384 / 0 |
| Fully daylit | −63.69% / −63.36% | −65.33% / −63.94% | 1,384 / 0 |
| Uneven | −12.76% / −13.25% | −8.00% / −5.22% | 1,384 / 1,384 |
| Last opening | −13.14% / −13.87% | −17.01% / −5.67% | 1,384 / 1,384 |
| Alternating | −34.73% / −34.86% | −36.90% / −32.65% | 1,384 / 1,384 |
| Mixed groups | −49.70% / −49.46% | −42.99% / −42.88% | 1,384 / 1,384 |

See lanesStats.log and repeatStats.log. These comparisons concern
preparation only. The D155 blocked FIFO result remains unresolved.
The native part of a layered sweep can still require scratch.
Confirm how often entire sweeps qualify, and measure the full process
against vanilla before attributing any memory or timing gain to play.

M2 and M4–M8 passed separately in meta.log. M4 used the existing
JAR. D55 refused the updated engine overlay staging, full script
discovery, M1, P5.6, P5.8 and Phase 5 before launch.

### D159 tight skylight span bound

D141 reserves six 32-bit runs per column. For the current Zig
`sweep`, **800 runs suffice for a whole 16 by 16 section**.
This is a bound on the compressed output for one call, independent
of the number of expanded propagation events or downstream writes.

* Descend one active column from the section top to its illuminated
  floor. Each horizontal bit only turns on. It requires a neighbor
  strictly higher than the current block, which is at least as high
  as the source floor. Hence at most the lower endpoint of each
  internal edge can use that edge. A bit already set on entry also
  consumes that edge. There are 2 × 16 × 15 internal edges and 64
  outer edges. Each corner contributes two different outer faces.
* The downward bit can turn on at most once per column. The sweep
  skips zero flags. Each returned run starts with at least one new
  bit, including the first nonempty run. Ties can only merge starts.
  An inactive column adds no runs. The bound is 480 + 64 + 256.
* The bound is tight. In 1-based interior coordinates set the height
  above the section bottom to `1 + 2 * ((x + 2*z) % 5)`. Use 11 on
  the west and east rim, 13 on north and south. The four neighbor
  residues differ from the source and one another. Every higher
  neighbor contributes a distinct transition, separated from the
  downward bit by at least one block. All floors exceed the group
  base and all transitions fit. Every source and edge contributes.

The new transfer fixture checks the maximum with both workers at
the first and last section of four signed groups. It also runs the
independent full voxel comparison on each. Keep check.so and Java
from the same layout. A changed capacity requires rebuilding every
consumer, including the engine overlay, its log reader and the FIFO.

Evidence in `build/gates/phase5/research/aed8618/spans/` on January 2.
Checked the original D150 source and binary hashes. In oldKernel.log
the existing ReleaseSafe Zig library emitted exactly 800 spans in both
modes on eight worst cases. Another 256 signed sections included random
active masks and extreme cutoffs. Compared expanded events, masks,
packed light, unchanged inputs and all unused bytes against an
independent voxel scan. The Python harness supplies five JNI memory
callbacks in isolation. It cannot check JVM borrowing or collection.
In red.log the original library rejected the smaller layout as expected.
The two D150 negative libraries failed on swapped horizontal events
(badDirection.log) and the first unused word (badWrite.log).

The proposed `narrow.patch` would use 3,200 bytes for events. That
would reduce borrowed direct scratch from 7,504 to 4,560 bytes and
staged scratch from 9,552 to 6,608 per worker. Five reader tests
passed against the candidate in newReader.log. D55 declined isolated
compilation. Keep the current capacities pending the rebuild, checked
JNI controls, full queue and engine comparisons. No RSS, gameplay or
vanilla gain is credited. A larger Zig propagation trial must account
for all scratch per worker and the full drain and publication cost.

### D161 reload perimeter and G1 pauses

P5.8, January 2. Archive under `build/gates/phase5/research/f0ed3b8/heap/`.
This reanalysis uses the [D126 serial runs](#d126-generation-and-reload-results)
at ffd67d8, 896 MiB G1, seed 0, 8/5. Eight JVMs, 16 warmups and 200
timed requests per JVM. Preserve every timing, including the slowest
requests. No new client, server, native binary or release comparison.

**Could the recorded pauses explain the misses?** In pauses.py and
mixed.log, check each raw result against the grant and acknowledgement,
including process, nonce, serial, coordinates and completed work. All
reload generation counters were empty. Each JVM had one G1 log spanning
the observations. The range of wall clock minus uptime was 1 ms in
each. For a sensitivity check, deduct the *whole* duration of each
logged G1 pause touching the grant through acknowledgement, with
10 ms extra on each side, flooring the result at zero. This is wider
than the chunk timer. A pause can count against multiple requests.
The CPU cost of concurrent collection, allocation, unlogged stalls and
other contention remain unknown. Never apply the deduction to a gate.

| Profile | Work | Vanilla p95 ms | UNBOUND p95 ms | UNBOUND p95 after deduction ms |
|---|---|---:|---:|---:|
| Normal | Generate | 120.79 | 300.51 | 284.28 |
| Amplified | Generate | 105.71 | 301.67 | 285.22 |
| Normal | Reload | 2.85 | 242.31 | 233.66 |
| Amplified | Reload | 3.17 | 231.06 | 222.99 |

The same UNBOUND p95s result with 2 ms slack. Even the generous
deduction leaves generation 103.50 and 119.52 ms above unadjusted
vanilla plus 60 ms. The respective reload counts above 200 ms are
24 and 22. The generation allowance does not apply to reload.

**Where do stalls repeat?** cohorts.py and cohorts.log join the two
serial reloads to the [D122](#d122-attribution-on-the-same-coordinates)
and [D128](#d128-pending-light-sections) Amplified JFR replays by
ordinal and chunk position. Use raw times for the JFR replays.
Eighteen requests exceeded 200 ms in all four series. Ordinals
0–4, 43–44, 63, 83–84, 104, 144, 164 and 184–188 accounted for
33.30% and 34.00% of the serial residual totals and 33.20% and
33.15% of the recorded totals. This is a retrospective intersection.

The 216 requested targets form ten 20-wide rows plus 16 on the last
row. Include the warmup locations in that shape. Of the 200 measured
targets, 41 lacked at least one cardinal neighbor in the shape.
All 18 recurring stalls were among the 41. Ordinal 168 at (16015,
16009) alone lacked only a diagonal. Its four raw times were 41.95,
54.41, 39.83 and 40.86 ms. Neither the route nor request order proves
which adjacent chunks were saved, loaded or eligible for light reuse.

In jfr.awk, jfr6df.log and jfr5df.log, split each recording's 200
request windows by position on that fixed route. Read the execution
counts from the original Probe output. Use the inclusive stack totals
from the same recording. Even assigning every other sample to a given
method leaves at least the following number of hits at the perimeter.

| Replay | Perimeter / total samples | Other samples | GenerationLightBatch minimum | ChunkSkyLightProvider minimum |
|---|---:|---:|---:|---:|
| D122 | 837 / 1,138 | 301 | 999 − 301 = 698 | 693 − 301 = 392 |
| D128 | 785 / 1,079 | 294 | 941 − 294 = 647 | 670 − 294 = 376 |

The bounds can overlap. These are samples inside grants, not elapsed
time shares. GenerationLightBatch wraps native work too. Neither
reload recording sampled SkyIslandLight.propagate. The D155 queue
result alone therefore cannot predict the change in this workload.

**Next Zig comparison.** Count actual reuse, missing leases, failed
3×3 fences, repairs and directional queue work per grant. Separate
the target from dependency work. Retain lease validation through
PRE_UPDATE, provider identity, revision invalidation and edit order.
Compare a batch spanning face classification, increases and downstream
propagation with the original Java provider. Keep decreases before
increases, preserve domain and shape checks, and check complete fields,
edits, publication, restart and all worker scratch. Do not infer
light validity from the benchmark footprint. Replay the identical route
and a different order separately before attributing cost to geometry.
Keep generation profiling separate. D122 counted 1,440 of 3,015 write
samples in OreFeature and only 82 in ChunkSkyLightProvider.

D55 declined route.log, route2.log and red.log before launch.
The proposed footprint reader and tests remain unverified in the
archive only. The sample counts above come from the completed
jfr6df.log and jfr5df.log runs. See commands.txt. D55 also refused
the D159 compiler and transfer, P5.8 and Phase 5. No gate changed.

### D162 bounded Zig queue in the engine

January 2, at 2f463e1 with the D159 capacity change in the diagnostic
sources. Archive in `build/gates/phase5/research/2f463e1/lighting/`.
No production classes, saves or installed libraries changed. Zig 0.17.1
ReleaseSafe, Java 17.0.21.1. All runs supervised and sequential.

**Storage.** The previous library rejected the smaller input (red.log).
Rebuilt the Zig kernel, both transfers, standalone FIFO, overlay and
reader together. Reserve 800 four-byte events. The height and mask
area stays at 1,360 bytes. The borrowed worker now takes 4,560 bytes
and the staged worker 6,608. Each saves 2,944 bytes of direct scratch.
These are capacities, not RSS.

* In transfer-BwCOryHP, both negative kernels failed on the intended
  check. The valid kernel matched 4,096 sections and 3,239,663 events
  under checked JNI with no reported copy. Eight maximum cases per
  transfer covered high and low layers and signed coordinates. Old
  capacities were rejected. See also witness.log for the independent
  scan including 256 additional signed cases.
* layerfalse.log and layertrue.log covered 64 real ChunkNibbleArray
  layers and 262,144 cells each with checked JNI. The other-thread
  and custom-array probes were refused. The unmodified engine without
  dispatch failed the expected assertion in noDispatch.log. Swapping
  horizontal flags changed SKY at (−15, −192, −14) in wrong.log.
* The isolated engine overlay in engine-0h99ojog exercised the
  D155 compact increase queue. actual.log and actualRead.log checked
  five scenes, 447 calls and 53,418 ordered events. Both mixed scenes
  drained the actual compressed prefix (20,394 and 32,768 events).
  Compare raw layer presence, initialization, bytes and effective
  SKY and BLOCK across 3×3 columns at initialization, after publication
  and after edits. No timing from the short probe.

**Separate queue workload.** fifo1.log and fifo2.log use D155's two
reads per event. Both arms use Zig. The compact queue retained 148,722
words against 6,488,030 before drain, summed over all batches. Six
invalid submissions failed and 43 drain or clear points allowed reuse.
CPU fell 42.71–46.08% on uneven, 48.40–50.57% on alternating and
30.62–33.38% on two openings. Fully blocked CPU rose 3.00% and
1.91%. Blocked p95 rose 8.90% and 26.05%. Keep the regression open.

**Engine timing.** Each of three fresh JVMs ran 32 warmups and 64
alternating pairs per scene on initialized providers, 640 timed
sweeps per process. Java here is the UNBOUND reference. The hybrid
uses the borrowed Zig sweep and compact FIFO. Take the median of
the three per-JVM values for each arm, then compute percentage
changes from those medians. p95 is rank 61 per arm per JVM.
See trial1–3.log, read1–3.log and comparison.log.

| Scene | Enqueue time | Drain time | Total µs Java → hybrid | p95 µs Java → hybrid | CPU | Caller allocation B Java → hybrid |
|---|---:|---:|---:|---:|---:|---:|
| Uneven | −62.29% | +1.72% | 1,678.73 → 1,404.63 | 2,779.18 → 2,031.39 | −15.39% | 365,464 → 42,856 |
| One opening | +5.17% | +6.41% | 103.97 → 112.54 | 131.87 → 175.91 | +7.76% | 44,552 → 44,552 |
| Blocked | −0.96% | +5.04% | 12.57 → 12.73 | 16.93 → 19.13 | +1.34% | 4,976 → 4,976 |
| Alternating | −77.47% | +3.87% | 3,800.46 → 3,462.19 | 4,756.40 → 3,900.06 | −8.92% | 563,920 → 46,920 |
| Open | +5.56% | +3.04% | 16.25 → 17.08 | 28.80 → 27.33 | +4.90% | 5,360 → 5,360 |

The two mixed scenes saved CPU, elapsed and p95 in each process.
The other three scenes regressed in median CPU in all three processes.
No Zig sweeps were dispatched in those three scenes. They still pay
for the hybrid's Java selection and queue configuration. The comparison
cannot attribute overhead to either in isolation. Keep the compact
queue experimental. It does not establish process RSS, sustained FPS,
world generation, restart or vanilla parity. D161 still applies.

The fresh M1 build in run-0w6i9368 passed 1,320 tests with zero ignored
and 10,000 distinct P4.3 boundaries including 628 corners. See
M1-index.html and gradle.log in the archive. scripts.log passed 216
Python tests. M1 and the native experiment are independent.

### D163 island repairs on reload

P5.8 diagnostic, January 2. Local archive under
`build/gates/phase5/research/2f463e1/lighting/`. See observe.log,
replay.log and `unbound-plain-z5caxtaj/` for the first pass. The
second pass in `bands/unbound-plain-tgeycifk/` adds section counts
and a reversed route. See observeBands.log, readBands.log,
readReverse.log and dist.log. The standalone D162 staged worker
also matched 3,239,663 ordered events in groupExact.log.

Both writers used the normal benchmark path with an 896 MiB heap,
Amplified, seed zero, 8/5, 16 warmups and 200 contiguous FULL
requests. The second writer closed before we copied the disposable
save for the second reload. Preserve the first 16 requests in order
and reverse only the remaining 200. The replay checks server nonce,
request serial, PID, coordinate, completion, no generation calls on
reload, selected observer classes and launch hashes. Each observer
used private classes. Ignore its times. D161 defines the perimeter
using all 216 coordinates including the warmups.

**Which restore path ran?** On each of the 200 timed coordinates
in every replay the server took the saved-light path without a
lease and ran edge repair once. This is consistent with the format
4 compact slabs in `unbound/perf_launch_amplified`, bottom −2,032,
height 4,064. SectionStorageFormat.Opened.canonical excludes slabs.
CanonicalChunkAdmissionMixin attaches the lease only on canonical
section admission. No evidence points to a failed fence or bad
proof. Enabling lease reuse without the corresponding ownership,
neighbor and persistence checks would be unsafe.

**Where did the queue drain?** Count each position and flag pair
removed from the active world's SKY increase FIFO during the FULL
request. Classify positions by horizontal chunk relative to the
target. Other activity on that provider can contribute. Counts
are neither unique blocks nor measurements of CPU time. The
first forward replay and the instrumented forward replay agree
on the total and perimeter counts.

| Measured requests | Forward pairs | Reverse pairs |
|---|---:|---:|
| All 200 | 54,224,872 | 53,794,267 |
| 41 missing a cardinal neighbor | 52,034,973 | 51,604,368 |
| 158 with all eight neighbors | 2,162,112 | 2,162,112 |
| One missing just a diagonal | 27,787 | 27,787 |
| Perimeter share | 95.961% | 95.929% |
| Perimeter, outside requested chunk | 50,639,455 | 50,211,870 |
| Perimeter, Y ≥ 320, one horizontal chunk away | 35,383,093 | 35,408,843 |
| Of those, source bit set | 17,954,609 | 17,954,605 |

All 41 of the largest forward counts and 40 of the largest 41
reverse counts were on the perimeter. The two orders differed
on 41 coordinates. Route shape cannot predict the exact work or
authorize a skip. Both orders recorded 4,443 neighbor section scans
inside repairIslandSources. All were on perimeter requests. Each order
queued 17,953,899 corrections out of 18,198,528 cells examined. These
include checks for obsolete sources as well as missing source increases.
Do not identify them one for one with the source-bit counts. The
latter also include directional work. A level-15 source can generate
further increases before the next source is published.

Compare classification, storage of direct increases, ordered
consumer drain and the resulting light fields together. Preserve
native check ordering, unknown roof behavior and sparse boundaries.
The 896 MiB observations cannot establish release parity. D55 refused
the 7,168 MiB headless pair and both 8,704 MiB release jobs before
launch (paired.log, p58.log, phase.log).

### D164 Zig saved-light classifier and queue

P5.8, January 2. See the [replay procedure](../scripts/lighting/README.md#d164-saved-island-source-repairs)
and `build/gates/phase5/research/2f463e1/lighting/`. No production
class, save format, acceptance rule or test resource changed. The
native code handles only bounded, physical, 16×16×16 sections.
Classification uses a Java-owned 4,096-byte direct buffer per
writer. Zig reads the 256 floor values and the packed effective
light and emits masks for missing direct sources and obsolete
15s. The Java consumer preserves the scalar path for any checks
or fewer than 256 increases. The other sections use a two-word
header, with 64 additional words if partial. Reconstruct each
position and flag pair in the original order. The compact path
retains no pointer into the scratch.

**Controls.** See compileRepair.log, repair-5mmZuknV/ and
repairActual.log. Rejecting a swapped-nibble build is expected.
The standalone Java 17 oracle compared 4,443 generated sections,
9,835,799 increases and 2,272,226 checks. It also exercised signed
section extremes, unknown geometry, invalid buffers, queue clears,
source alignment, trailing empty masks, chained batches and raw
appends during drain. For 1,792 selected synthetic batches the
FIFO held 69,120 words for 14,401,298 logical words before drain.
These are counts across all batches. No process memory conclusion
follows from them.

**Live observer.** See mirror/solo.py, observe.py, replay.py,
tally.py, `mirror/unbound-plain-i3gl8ztb/`, mirrorRead.log and
mirrorTally.log. Repeat the D163 forward route from a fresh writer.
The disposable class overlay on reload checks the classification
against each resolved cell in the Java loop. For selected sections
it checks the shadow drain position and flags against each source
before the original method enqueues it. It leaves the real queue
and update loop entirely in Java. The capture includes warmups.
Discard all instrumented timings.

All 4,443 repair calls during the measured 200 reloads were for
neighbors. Of 17,953,899 corrections, all were increases. The
classifier selected 4,275 full sections and 163 partial sections.
All 17,953,243 decoded pairs matched. Five sections with 656
remaining sources used the scalar path. The corresponding encoded
word count including fallback is 20,620 against 35,907,798.
The whole Java SKY increase queue still drained 54,224,872 pairs.
Subsequent propagation and unrelated work remain substantial.
No live stale-source case was present on this route.

Including warmups, the capture in `reload/sections.dat` has
6,262 records, 25,749,344 bytes, SHA-256
`3a5f7c47bd193210e39d03760defb1b9b7d8e60a7db45582bfc7a9e45fa83f77`.
The offline reader checks both masks and counts against the
capture before timing. Replay 25,404,523 source pairs per arm,
draining every 107 sections and at the tail. Each of three fresh
JVMs ran 4 warmup and 12 measured pairs, reversing order on
alternate pairs. Compare median per JVM then median across JVMs.
See repairStream.log and verdict/repair-yVfPFK7D/bench1–3.log.

| Full trace replay | Java | Zig classifier + compact Java FIFO | Change |
|---|---:|---:|---:|
| Elapsed ms | 327.90 | 240.62 | −26.62% |
| Calling thread CPU ms | 321.08 | 239.92 | −25.27% |
| Calling thread allocated bytes | 410,262,248 | 78,584 | −99.98% |
| Words summed before each drain | 50,809,046 | 24,258 | −99.95% |

The two arms emitted the same counts and ordered digest in all 36
measured pairs. corrupt.log rejected a short record, misaligned
base, wrong counts and each corrupted mask. repairPython.log passed
217 tests. The initial trace loader exhausted its 16 MiB direct
buffer allowance before timing. Streaming fixed it at the same
limit. Keep that run separate in repairActual.log.

These figures cover pre-resolved inputs through FIFO drain including
copy, native dispatch, any fallback and reconstruction. They combine
the representation change with the Zig classification. There is
no independent estimate of the language contribution. Allocation
counts are cumulative for one calling thread. The difference does
not represent freed resident memory. Compare the actual provider
under identical saved fields through edits and publication next.
Preserve native checks and test both decrease-heavy and sparse
fallback workloads before considering production use.

### D165 repair through native publication

P5.8 diagnostic, January 2. The [D164](#d164-zig-saved-light-classifier-and-queue)
replay ended at the decoded pair and saved 25.27% of caller CPU on
captured repair inputs. This experiment instead measures each
reconciliation from installing imports through native decreases,
increases, secondary propagation and publication. It uses two
independent, single-threaded providers in the same Fabric process.
Setup and edits are correctness checks outside the timer. Neither
the operating system nor another server is simulated by this test.

Archive in `build/gates/phase5/research/2e09b2f/live/`. Both providers
use GenerationLightColumns.configureWriters with the logical server
queue and sharded table. Install fresh incoming arrays at the
shared face of two adjacent columns. At both signed group bases
exercise actual layer lookup and initialized geometry. In one JVM
compare the exact order of every SKY decrease and increase pair
consumed during two rounds in each scene, including new work
appended during the drain. The table gives counts per round.
Compare published SKY and BLOCK levels, layer presence, initialization
and bytes over 3×3 columns including the halos before repair, after
the series, after adding glowstone at the edge and after its removal.

| Scene | Physical group base | Queued edges | Decreases | Increases |
|---|---:|---:|---:|---:|
| Open, two dark imports | −192 | 8,960 | 0 | 17,150 |
| Uneven roofs | 320 | 6,569 | 2,623 | 18,505 |
| Single opening | −192 | 4,754 | 22,480 | 39,645 |
| Stale bright under solid roof | 320 | 9,472 | 8,192 | 0 |
| Mixed corrections | −192 | 7,744 | 3,072 | 22,648 |
| Unchanged | 320 | 0 | 0 | 0 |

Each timing series uses three fresh JVMs without taps. Run 24
alternating warmup pairs per scene per JVM and measure 64 more pairs.
Take medians of per-JVM medians and of rank 61 p95s for each arm.
The Java reference uses the same fixture and engine settings. Report
changes from those values. The arms share a JVM and GC history.
Do not infer separate process RSS, gameplay or release parity.

**Always installed.** In a/, liveA.log and timeA1–3.log, dense
preparation fell 39.89% but drain time rose 10.44%. Total CPU rose
0.48%. Uneven CPU fell 0.73%. The single opening, stale bright and
mixed correction cases used 4.65%, 2.68% and 5.65% more CPU.
The unchanged case dispatched nothing. Dense caller allocation fell
only 9.41% despite D164's much larger isolated reduction. An unrelated
disk search overlapped part of these initial trials. Retain them as
diagnostics only. Do not infer the exact cost of dispatch from the
other costs of this wrapper.

**Attach only on demand.** The second trial leaves the original
queue in place until it accepts a batch. Its owner keeps track of
the unconsumed original prefix and new secondary work separately.
A check-only bright import and fewer than 16 possibly direct columns
cannot supply 256 missing direct cells. Both stay on the scalar path
without JNI. Stage initialized native layer bytes directly, without
calling asByteArray on an uninitialized or custom layer. Preserve
the effective bottom row on repeated layers. Only the mixed
correction case calls Zig and then falls back in this fixture.

See provider-MzExT3kc/. disabled.log caught a missing kernel call
and swapped.log detected the wrong increase order at the uneven
roof. In exact.log, all 15 clear boundaries passed and both rounds
matched on all six scenes. Both native dispatch and successful batch
counts are checked separately. fork1–3.log and summary.log record
the longer comparison. The initial geometry and timing
windows are identical between arms within each run.

| Scene | Java → trial ms | CPU change | p95 change | Caller bytes change |
|---|---:|---:|---:|---:|
| Open | 2.416 → 2.286 | −5.54% | −3.83% | −9.44% |
| Uneven | 5.485 → 5.430 | −0.89% | +0.29% | +3.67% |
| Single opening | 12.787 → 12.790 | +0.16% | −0.81% | 0% |
| Stale bright | 3.294 → 3.277 | −0.55% | −4.28% | 0% |
| Mixed | 4.515 → 4.536 | +0.54% | +7.23% | 0% |
| Unchanged | 0.01181 → 0.01177 | −0.16% | −3.74% | 0% |

The open case recovered a measurable improvement through publication.
Its preparation fell 46.21%, but drain still rose 4.01%. The uneven
fixture allocated 20,680 more caller bytes per repair. Mixed p95
increased from 5.306 to 5.689 ms. Small median differences need more
replication. Keep the queue experimental. Test repeated adjacent
sections, distinguish new FIFO page allocation from field copying and
measure real server memory before deciding how far to extend it.

### D167 tall neighbor propagation

January 2, 2027. The D163 Amplified trace included imports of 107
adjacent sections. Exercise that depth in a synthetic open volume
from Y 320 through 2031. This isolates a large repair and does not
recreate the terrain. Compare the existing UNBOUND provider with
the D165 Zig classifier and compact FIFO. Neither arm is vanilla.

See `build/gates/phase5/research/2e09b2f/live/` for tallCheck.log,
tallTime.log, tall/exact and tall/timed. The original one-off driver,
fixture, launch arguments, SHA manifests, individual Java logs and
20 ms process samples remain in tall/. The [reusable driver](../scripts/lighting/README.md#d167-whole-column-through-propagation)
uses the same fixture with stricter receipt checks.

The verifier checked both ordered lanes twice. Each round included
465,664 submitted edges, no decreases and 903,929 increases including
secondary work. Each of 438,272 missing direct cells reached 15.
Check both types of light, raw section bytes and layer presence in
the complete 3×3 region including the two vertical halos. Repeat
the comparison after each glowstone addition and removal at three
heights. No change to production code or saves.

Run each arm in three fresh JVMs, order Java, trial, trial, Java,
trial, Java. Per JVM use 16 warmups then 64 measurements, rank 61
for p95. Time reconciliation through publication with incoming dark
arrays queued before the timer. Take the median of each statistic
across forks. Process RSS covers startup through shutdown, including
warmups, using Linux VmRSS and VmHWM. CPU and allocated bytes are for
the caller only. Allocation is cumulative per operation.

| Metric | Java | Trial | Change |
|---|---:|---:|---:|
| Preparation ms | 5.442 | 1.730 | −68.22% |
| Drain and publication ms | 87.144 | 92.171 | +5.77% |
| Total median ms | 92.718 | 93.927 | +1.30% |
| Total p95 ms | 104.060 | 100.035 | −3.87% |
| CPU ms | 92.085 | 93.012 | +1.01% |
| Allocated bytes | 8,287,592 | 7,811,976 | −5.74% |
| Process p95 KiB | 564,008 | 542,012 | −3.90% |
| Process high water KiB | 564,260 | 542,260 | −3.90% |

The component medians need not sum to median total. Java p95 RSS
ranged from 542,752 to 565,920 KiB and the trial from 533,324 to
545,192 KiB. One Java fork allocated 15,279,312 bytes per call at
median. Inspect the outlying fork before attributing the spread to a
particular queue. The observed RAM ranges overlap. Keep this trial
out of production. There is no supported claim of a faster complete
repair, smaller server RSS or vanilla parity.

Kyoki authorized extending Zig deeper into the engine where useful.
Prioritize secondary propagation. Preparation now takes only
1.73 ms. Require agreement on native event order,
changes to neighbors, partially occupied sections, decrease work,
edit and reload behavior before deployment. Keep logical coordinate
arithmetic exact in the spatial layer. D34, D53, D55 and D57 stand.

The committed runner staged identical Java overlays to the original
trial and reproduced the ordered traces in live-lfcj2guo with
--exact-only. columnReceipt.log rechecked all seven original logs
and RSS series with the new reader. scriptsColumn.log records 222
passing Python tests including invalid counters, incomplete drains
and out-of-order RSS series.

### D170 Direct SKY propagation

January 2, 2027. The D167 compact queue reduced preparation time
but increased median total time. Test the next operation on the same
107-section fixture. Compare Java UNBOUND against the D165 classifier
and FIFO plus the new [Zig transfer](../scripts/lighting/repair/dense.zig).
Both providers publish through Minecraft. This is an isolated
comparison with no vanilla arm.

In this fixture every incoming direct cell reaches 15. Its first
eligible neighbor transfer raises that neighbor to 14. Later direct
sources suppress duplicate transfers. Decreasing directions already
point at completed cells or protected faces. At a vertical group
boundary the first cell of the new group receives no carry.
For each section Zig consumes 512 bytes of eligible bits and writes
1,536 bytes of UP, SOUTH and EAST masks. Java checks each direct
record and applies writes in order to Minecraft light storage.
Minecraft drains the actual 438,265 secondary entries and publishes
the result. Include geometry checks, dispatch, native writes and
publication in total time.

A fresh closed halo, isolated writer, no pending checks or decreases,
and known complete direct stream are fixture assumptions. Some
checks happen during mutation. A mismatch aborts the disposable JVM.
Before adoption, establish eligibility before any mutation, preserve
normal handling of other input, verify mixed and partially blocked
sections, interleaved work, edits, restart and ownership under load.
Retain the full D34 comparison and the D55 reserve.

See `build/gates/phase5/research/cbb4820/east/` for denseTrial.log,
live-dh7i8mvq/ and pythonDense.log (223 passing tests). The swapped
south/east kernel failed the scalar oracle. The correct version matched
all 256 input patterns with 835,121 secondary transfers. Also checked
malformed buffer and carry arguments. Both 903,929-entry SKY drains
matched in order. Both light fields, raw layers and publication calls
agreed after initialization, the two repairs and each of six edits.
Ordered notification counts were 10,878, 981, 981, 20, 20, 80, 80, 60,
60. Disable the trace for timing, keep the actual propagation and
publication. Use the D167 sampling rules, 16 warmups and 64 repairs
in each of six fresh JVMs in order Java, trial, trial, Java, trial, Java.

| Median across three forks | Java UNBOUND | Trial | Change |
|---|---:|---:|---:|
| Preparation ms | 5.482 | 2.515 | −54.12% |
| Drain and publication ms | 84.575 | 29.294 | −65.36% |
| Total median ms | 90.130 | 32.080 | −64.41% |
| Total p95 ms | 95.396 | 34.288 | −64.06% |
| CPU ms | 89.803 | 31.947 | −64.43% |
| Caller allocated bytes | 8,267,072 | 7,811,952 | −5.51% |
| Process p95 KiB | 539,728 | 556,452 | +3.10% |
| Process high water KiB | 539,964 | 556,552 | +3.07% |

Every trial fork finished the median repair faster than every Java
fork. Total p95 varied between 34.234 and 43.313 ms in trial forks.
The process p95 ranges overlap (Java 514,212–547,840 KiB, trial
542,112–560,100 KiB). The observed median penalty was 16.3 MiB.
Do not infer a sustained RSS saving from lower caller allocation.
Retain the trial outside production. No credit for vanilla parity,
frame delivery, whole chunk generation or reload.

**How representative was the fixture?** fit.py and fit.log check
the two D163 detail.json files by request. In each order only eight
of 41 perimeter requests had 107 neighbor section scans with 438,272
corrections and that many source increases above Y 319 one horizontal
step away. All eight involved SKY decreases somewhere in the request.
At horizontal Manhattan distance two, all eight forward and six
reverse requests also had SKY increases above Y 319. These totals
cannot establish simultaneous queue contents, group eligibility or
ownership. Capture real mixed sections and outward transfers, including
checks and decreases, before choosing a production dispatch condition.

### D171 Packed secondary light updates

January 2, 2027. Repeat the D170 closed case, then load a second
dark chunk west of the imported column. Put stone at the receiving
face where (z + (y & 3)) is a multiple of five. Require level 14
in every air cell on that face and 0 in every stone cell after
publication. The source is still an isolated, direct, open column.
The receiving chunk is mixed. This is a synthetic provider and
does not reproduce the full Amplified restart trace.

Store four direction bits per source Y. Each Zig dispatch consumes
a 2,592-byte scratch area, including 16 west-face masks. The writer
retains 107 × 256 longs (214 KiB payload) and reuses them across
repairs. The direct scan emits 438,265 internal transfers and 21,828
west transfers. A raw sequence of 460,093 pairs of longs would need
7,361,488 bytes before queue overhead. Decode the masks while
Minecraft consumes the queue. Append the next 323,140 native pairs
to the ordinary queue behind the compact prefix. Restore the original
queue on the last flag, even with appended work pending.

Check positions and flags in order in a separate verification process.
The bad control changed only the replayed direction flags of westward
exits. The checker detected a different SKY increase stream. The
correct variant matched 903,929 pairs twice on the original closed
fixture, then 1,248,897 twice with an outward face. In each mixed
round the new face had 21,828 lit cells and 5,564 blocked cells.
Compare raw and effective fields, storage presence, ordered
notifications and three placements plus removals as in D170.

Local evidence under `build/gates/phase5/research/cbb4820/east/`.
See badWest.log, passClosed.log, passWest.log, packedTime.log and
packed/live-iq9mb6jo/. The mixed exact and six timing runs used the
same classes and library, with source and artifact hashes checked
after each run. Use the D167 warmups, sample counts and fork order.
Each row is the median of three per-process statistics.

| Metric | Java UNBOUND | Packed trial | Change |
|---|---:|---:|---:|
| Preparation ms | 5.544 | 1.803 | −67.48% |
| Drain and publication ms | 141.422 | 88.097 | −37.71% |
| Total median ms | 147.113 | 90.074 | −38.77% |
| Total p95 ms | 154.513 | 93.436 | −39.53% |
| Caller CPU ms | 146.340 | 89.618 | −38.76% |
| Caller allocated bytes | 8,868,136 | 1,410,816 | −84.09% |
| Process p95 KiB | 560,520 | 555,860 | −0.83% |
| Process high water KiB | 560,600 | 556,108 | −0.80% |

The p95 RSS ranges overlap. Java ranged from 558,492 to 561,200 KiB
and the trial from 523,440 to 558,504 KiB. The observed median saving
of 4.55 MiB is too small to establish sustained RAM headroom. The CPU
and allocation reductions are clearer. Timing includes preparation,
direct storage changes, replay, subsequent propagation and publication.
This compares the entire candidate with Java UNBOUND on the same
fixture. The D170 column had a different halo. Neither test measures
a change in vanilla-relative performance or isolates the cost of
packing from the cost of propagation.

Keep test-only. Require general detection of input eligibility before
any write, checks and decreases, multiple irregular faces, sparse
sections, nontrivial opacity and shapes, callbacks, worker ownership,
cancellation, restart and a fresh matched D34 comparison. Test a
real perimeter import before using the isolated improvement to
predict changes in gameplay.

The reusable [driver](../scripts/lighting/README.md#d171-packed-secondary-light-updates)
reproduced the closed case in live-18futbre and the wrong-flag rejection
and correct mixed case in live-fehu8kwc. packedRecheck.log confirms
byte equality for 27 Java source, class and library files with the
timed mixed run. Re-reading the six archived logs and RSS series gave
the same medians. packedPython.log records 225 passing tests including
receipt corruption and truncation. D55 refused P5.8 and the full
Phase 5 job before launch at about 8,005 MiB usable versus 11,776
required. See d171P5.8.log and d171all.log. No paired result.

### D172 Real SKY repairs at the loaded perimeter

January 2, 2027. After D171, check whether the full section and
air geometry assumptions actually occur. Local archive
`build/gates/phase5/research/217aec9/real/`. On 217aec9 run an
unmodified Amplified writer (8/5, 896 MiB, seed zero). Preserve the
completed disposable save and copy it for each isolated reload.
The 16 warmups retain their order. Traverse the 200 measured FULL
requests in both directions. Check nonce, serial, PID, coordinate,
completion, no generation during reload and private class identities.
All timings on these observers are excluded from D34 and D57.

**Shadow.** See route/unbound-plain-vz1cdxw2, writer.log, dry.log,
testForward.log, testReverse.log, readForward.log, readReverse.log,
counts.log and countsReverse.log. Inspect the real SKY increase FIFO
after checks and decreases. Before considering any substitution, read
ahead through the pages without consuming a word. Require the entire
4,096 pairs in z/x/y order from the section corner with native direct
source flags. Restrict to layered SKY geometry inside the chunk on a
known provider, default AIR and an ordinary working nibble layer.
Unwrap a native wrapper before reading its geometry. Stage levels
below 14 using 256 shorts. Run D171 with all external directions
disabled, capturing only the internal prediction. Compare every
in-section secondary position and flag in order as Minecraft appends
it. The input/output buffer is 2,592 direct bytes per participating
provider, reused on its own thread. Zig keeps no pointer on return.

| Measured reload count | Forward | Reverse |
|---|---:|---:|
| Requests with full air sections | 41 | 40 |
| Of those with SKY decreases | 41 | 40 |
| Of those with cross-section appends | 41 | 40 |
| Eligible complete sections | 4,275 | 4,275 |
| Internal predicted and observed appends | 15,520,285 | 15,531,752 |
| Internal appends from strictly interior cells | 11,730,600 | 11,377,224 |
| External appends handled by Minecraft | 2,108,016 | 2,098,082 |
| All SKY increases | 54,224,872 | 53,794,267 |

Counts refer to operations inside FULL requests and can include
other work on the same provider. A decrease in the same request
does not place it inside an eligible batch. No request is selected
by location. The 4,275 complete sections cover 17,510,400 direct
entries in each order. The new dispatch handles only the inner
14 cubed (11,730,600 sources), leaving all six faces and subsequent
propagation to the existing engine. The previous Z row in
the traversal already sent light south to the east and upper neighbors of
each inner source. Before acting on the Zig mask, check all six
live levels at that source. Any unexpected condition after selection
fails the disposable process. These are experimental preconditions,
not a concurrency or compatibility proof.

**First substitution.** route/interior/ added a private mixin
dispatch, retaining the native provider, writes, append flags and
notification calls. In realBase.log and realActive.log the control
and enabled runs completed. The strict comparison in
receiptsForward.log failed at request 1. diffCA.log showed 18 of
216 combined streams differed, 11 with different notification counts
and nine with different publication batch counts. Neither queue nor
write counts changed on any request. Across the 200 measured requests
both runs had 54,224,872 SKY increases, 1,919,167 decreases and
55,531,924 writes. The original control repeated with the same classes
and dispatch disabled (secondBase.log, diffCC.log) also changed 17
combined streams, ten notification counts and ten publication batch
counts. This establishes variation between Java-only runs and does
not explain away any mismatch in the enabled run.

**Separate the observations.** Retain the combined digest. Also hash
the ordered SKY increase, decrease and write records separately from
publication. At FULL capture one published directory and record the
presence, initialization, values and bytes of all 256 vertical slots in
each of 25 columns centered on the request. Missing, uniform and
materialized layers have distinct encodings. This bounded snapshot
does not inspect every loaded chunk. Serialize diagnostic access and
reject late events or repeated receipt creation. Include a second
Java control and a reversed control/substitution pair, all from the
same fresh writer. Require the same compiled probes across each pair
and compare all 216 requests including warmups.

**Result.** [The reusable runner](../scripts/lighting/README.md#d172-amplified-reload-with-interior-dispatch)
completed a new writer and all five server reloads under D55 in
`build/gates/phase5/interior-reload-sj18v_du/`. See realTrial.log for
all request indices. The combined comparison **failed**, with these
counts out of 216 requests per pair. Columns overlap.

| Pair | Ordered operations differed | FULL window differed | Combined stream differed | Batch count differed | Notification count differed |
|---|---:|---:|---:|---:|---:|
| Forward control vs repeat | 0 | 0 | 16 | 12 | 13 |
| Forward control vs enabled | 0 | 0 | 15 | 9 | 10 |
| Reverse control vs enabled | 0 | 0 | 35 | 21 | 21 |

The enabled runs handled 11,730,600 interior sources per direction
outside warmups. Forward had 55,531,924 writes and reverse had
55,065,322. The operation digest includes ordered increases, decreases
and writes. The wider stream also includes publication markers,
notified positions and their then-published layer bytes. The FULL
snapshot is taken at the result callback. Matching final data cannot
prove identical intermediate publication. An unmeasured render or
network consumer could see a different intermediate state.

Keep the publication requirement. Next record PRE batch membership
and compare the Java and substituted operations under the same delivery
order, including callback reentry and changes between PRE tasks. The
new controls still load Zig to calculate predictions and validate
every working neighbor. They are unsuitable as timing controls.
No production dispatch is installed.

#### D172 publication differences by eligibility

On the same archive, split each of the 216 requests by whether
`light_diag.eligible` is positive on both sides. Check that eligibility
agrees and only an enabled reload records `handled`. Compare the
combined digest and both event counts within each group. See
`research/217aec9/real/byDispatch.py`, byDispatch.log and reVerify.log.

| Comparison | Differences on eligible requests | Differences on remaining requests | Different digest with equal batch and notification counts |
|---|---:|---:|---:|
| Forward control vs repeat | 16/57 | 0/159 | 3 |
| Forward control vs enabled | 15/57 | 0/159 | 5 |
| Reverse control vs enabled | 35/56 | 0/160 | 14 |

All 66 differences occurred on requests with eligible work, including
the 16 disagreements between controls. In 22 comparisons even both
counts matched. Counts alone cannot distinguish reordered delivery,
different batch membership or differences in published data. Capture
individual batch inputs and outputs starting at request zero, where
all three comparisons diverged. Preserve the warmups in this check.
