# Phase 5 restart evidence

The combined gate at `842dfc9` in `run-sbf6p7rx/` reported

`GATE 5: FAIL (15 pass, 1 fail, 0 todo) | human gate: PENDING`

P5.8 remains open. The diagnostics below cover different revisions and cannot
be combined into a passing gate. Paths refer to local archives under
`build/gates/phase5/`. The new human review is still required.

## P5.8 generation at 03153ca

Both writers in `vanilla-parity-8f7uc293/` completed 16 warmups and 200
measured requests in each of 16 groups on matched 3 GiB heaps. The
generation validator accepted all 3,200 pairs. The table shows UNBOUND
minus vanilla. Positive values mean UNBOUND used more time or resources.
The first three limits are +60 ms each. The other three limits are zero.

| World | Distances | Pattern | Median (ms) | p95 (ms) | Mean (ms) | CPU (s) | p95 RSS (MiB) | I/O (MiB) |
|---|---|---|---:|---:|---:|---:|---:|---:|
| Normal | 8/5 | cold | -2308.11 | -6434.20 | -3048.79 | +1345.96 | +457.00 | -1518.65 |
| Normal | 8/5 | contiguous | +489.80 | +576.07 | +482.97 | +173.34 | +910.59 | -4.94 |
| Amplified | 8/5 | cold | -2153.31 | -6890.33 | -3094.07 | +1651.27 | +455.30 | -1539.09 |
| Amplified | 8/5 | contiguous | +543.75 | +606.46 | +526.51 | +241.48 | +601.79 | -3.16 |
| Nether | 8/5 | cold | -3306.86 | -7320.06 | -3858.60 | +773.48 | +647.42 | -1557.62 |
| Nether | 8/5 | contiguous | +312.34 | +367.57 | +310.84 | +134.81 | +775.99 | -5.38 |
| End | 8/5 | cold | -4013.37 | -9335.16 | -4867.97 | -277.20 | +465.59 | -1598.89 |
| End | 8/5 | contiguous | -6.52 | -126.52 | -24.12 | +1.67 | +534.54 | -1.53 |
| Normal | 12/12 | cold | -2583.23 | -7063.46 | -3709.79 | +1345.37 | +496.25 | -1511.74 |
| Normal | 12/12 | contiguous | +510.27 | +508.66 | +485.03 | +189.61 | +767.50 | -2.11 |
| Amplified | 12/12 | cold | -2631.00 | -7110.58 | -3642.18 | +1546.36 | +511.20 | -1543.61 |
| Amplified | 12/12 | contiguous | +523.94 | +621.80 | +503.62 | +188.65 | +762.33 | -1.30 |
| Nether | 12/12 | cold | -3363.72 | -7868.67 | -4333.22 | +717.30 | +618.14 | -1559.73 |
| Nether | 12/12 | contiguous | +336.26 | +327.88 | +309.27 | +121.89 | +746.77 | +3.86 |
| End | 12/12 | cold | -4270.44 | -9675.91 | -5339.00 | -341.78 | +569.00 | -1588.86 |
| End | 12/12 | contiguous | +20.18 | +148.34 | +35.46 | +6.92 | +584.08 | +1.55 |
| **Over limit** | | | **6/16** | **7/16** | **6/16** | **14/16** | **16/16** | **2/16** |

The vanilla JVM exhausted its heap after 164 measured Normal reloads.
Neither rendered lifetime ran. In a separate reproduction from a copy,
live StorageIoWorker results rose from 2,959 after 16 requests to 67,981
after 160. Chunk holders stayed at 7,459. See the heap histograms in
`reload-probe-w6_8gixf/`.

The revised harness waits for outstanding region writes every 16 server
reload requests and at the last request on each side. The FULL timer
still measures the entire synchronous chunk request. The alternating
batch includes the waits, and the report lists their durations separately.
No generation or rendered request has these added waits. In the copied
vanilla save `reload-probe-i3_25te8/`, all 216 requests finished without
regeneration and the final live heap was 395 MB. Heap histograms force
collection, so the diagnostic only tests the backlog and correctness.

## Gameplay and travel at 8299189

- M1 passed all 870 unit tests with GPU checks required in `run-9_rpucad/`.
  M4 passed separately. The production JAR and the copy in the replay
  both have SHA-256 `a757dd557af639b6f62a707179a582d194e627bf28a5b843fa49c7372a64635c`.
- In `native-matrix-gxtmpigp/`, the P5.1 through P5.7 selectors passed.
  The filtered XML in `combined/` contains five write cases and 50 verify
  cases plus a boot check in each JVM. Each of Nether and End matched
  1,000 fresh FULL pairs and the occupied 32 by 32 rebase and shifted views.
  Nine more JVMs ran the six isolated P5.9 selectors, including both halves
  of three persistence tests. All nine executed their requested case.
  These diagnostic servers used a 2 GiB heap after Gradle exited.
- The fresh `package-ix9r5d7f/` client used Sodium 0.5.13, Iris 1.7.6,
  Fabric API 0.92.12, a separate replay helper and a 1,536 MiB heap.
  No shader pack was enabled. Both `/unbound tp 0 60000 0` and `/tp ~1 ~ ~`
  reached their expected destinations. Flight continued for 212.27 blocks.
  The server saved all dimensions and closed. Outside the active height
  window, native coordinate travel supports one player without a facing
  target. Group travel, other entities and facing targets are rejected.

The client recorded these server timings in `travel-result.txt` and
`travel-ticks.csv`. The short relative command contributes just three ticks.
Catch-up ticks can hide long stalls in the average.

| Segment | Ticks | Seconds | TPS | p95 work (ms) | Worst work (ms) |
|---|---:|---:|---:|---:|---:|
| Spawn | 509 | 39.639 | 12.841 | 59.183 | 13032.801 |
| Before transfer | 201 | 10.049 | 20.003 | 38.112 | 130.185 |
| Long transfer | 121 | 6.047 | 20.010 | 57.067 | 1554.159 |
| After transfer | 201 | 10.051 | 19.997 | 45.969 | 71.223 |
| Relative command | 3 | 0.149 | 20.153 | 22.308 | 22.308 |
| Flight | 400 | 20.000 | 20.000 | 50.991 | 466.417 |

## Earlier partial P5.8 at 292ed3c

The two server writers in `vanilla-parity-bvj2blon/` finished with 3 GiB
heaps. After 16 warmups per group, 16 groups each yielded 200 measured
pairs. Reload stopped at the memory reserve after 72 pairs. Neither
rendered stage ran. A fresh full comparison is required.

Each cell below is UNBOUND minus vanilla, rounded after comparison.
The first three limits are +60 ms each. The other three limits are zero.
CPU and disk I/O are totals per group. The distances are view and simulation.

| World | Distances | Pattern | Median (ms) | p95 (ms) | Mean (ms) | CPU (s) | p95 RSS (MiB) | I/O (MiB) |
|---|---|---|---:|---:|---:|---:|---:|---:|
| Normal | 8/5 | cold | -2755.84 | -7246.30 | -3486.65 | +1331.18 | +376.50 | -1428.70 |
| Normal | 8/5 | contiguous | +537.57 | +603.83 | +528.79 | +255.89 | +346.15 | -5.93 |
| Amplified | 8/5 | cold | -2379.88 | -4808.08 | -3023.22 | +1630.30 | +410.05 | -1501.17 |
| Amplified | 8/5 | contiguous | +516.66 | +595.55 | +502.74 | +215.85 | +610.61 | -3.38 |
| Nether | 8/5 | cold | -3100.79 | -8978.56 | -4156.60 | +729.05 | +598.94 | -1536.32 |
| Nether | 8/5 | contiguous | +310.26 | +381.78 | +313.47 | +132.49 | +731.09 | -5.37 |
| End | 8/5 | cold | -4063.68 | -7178.72 | -4389.17 | -266.96 | +442.32 | -1602.55 |
| End | 8/5 | contiguous | +7.92 | -84.11 | -12.85 | +1.77 | +476.63 | -1.51 |
| Normal | 12/12 | cold | -2392.95 | -5606.06 | -2969.79 | +1369.75 | +437.77 | -1522.37 |
| Normal | 12/12 | contiguous | +509.95 | +519.97 | +486.77 | +200.93 | +740.41 | -6.89 |
| Amplified | 12/12 | cold | -2552.94 | -6854.47 | -3547.58 | +1480.84 | +476.95 | -1527.38 |
| Amplified | 12/12 | contiguous | +528.18 | +529.13 | +484.18 | +184.87 | +767.18 | +4.53 |
| Nether | 12/12 | cold | -3247.31 | -7450.52 | -3765.26 | +716.81 | +632.65 | -1550.12 |
| Nether | 12/12 | contiguous | +319.15 | +378.63 | +316.38 | +119.50 | +783.84 | +8.60 |
| End | 12/12 | cold | -3951.90 | -7911.21 | -4658.56 | -295.92 | +497.60 | -1580.47 |
| End | 12/12 | contiguous | +32.20 | +74.78 | +32.32 | +7.22 | +566.06 | -3.58 |
| **Over limit** | | | **6/16** | **7/16** | **6/16** | **14/16** | **16/16** | **2/16** |

The source file is `generation-only-validated.json` (SHA-256
`1902f8e456d1a5bf198cd942530b662239fab286e14f47ae6b60ccbf84560e14`).

## P5.8 adjacent terrain experiment after d79328e

Normal at view distance 8 and simulation distance 5, with 16 warmup pairs
and 40 measured pairs per run. The columns below report generation times
in milliseconds and total sampled process CPU time in seconds. These
server-only diagnostics intentionally return INCOMPLETE.

| Archive | Side | Median | p95 | Mean | CPU |
|---|---|---:|---:|---:|---:|
| `vanilla-parity-fb7dqx1b` | Vanilla | 54.24 | 111.57 | 61.76 | 7.30 |
| | Original | 558.62 | 650.52 | 567.57 | 35.54 |
| `vanilla-parity-w66dtwyq` | Vanilla | 54.45 | 127.63 | 65.78 | 9.08 |
| | Island lookup only | 561.85 | 721.13 | 573.15 | 39.58 |
| `vanilla-parity-oxdb5zfe` | Vanilla | 51.32 | 121.81 | 63.69 | 7.93 |
| | Island lookup and packed ore writes | 243.92 | 444.47 | 251.95 | 24.77 |

The combined change cut the observed UNBOUND median by 56%. All three
generation metrics still exceed the allowed gap. Contiguous reload median
was 158.03 ms versus 1.17 ms. The separate release reload workload, visible
clients and remaining generation groups all require new measurements.

The ore cache still admits at most 2,048 owners and 12 MiB. It retains the
ordered final writes for each recipient and checks the original host state
when replaying them. A wide palette falls back to full references. Two
instrumented server runs on the same route recorded 4,944 builds and 662
cache hits before packing, then 1,628 builds and 4,846 hits afterwards
(`timing-profile-wps9piqf` and `timing-profile-z2l5jfmu`). Concurrent
workers can also join a pending build. These counts include warmup and
depend on task order.

All 49 focused tests passed in `restart/time-focus/packed-junit/`.
Separate JVMs using copies of the original and combined builds generated
the same 56 FULL chunks. The ordered block states (including properties)
and biomes matched exactly after decompression in
`voxel-comparison-y9u_z00_/`. That comparison covers this route only.

The focused P5.6 gate passed in `run-t6axz3qv/`. Nether and End each
matched 1,000 fresh FULL pairs, then matched 1,024 cells in the original,
shifted and returned frames with the player present.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

## P5.8 isolated ore preparation after 5794777

Independent ore bands use the existing native worker pool. The caller
claims any unstarted work before waiting, and waits only for its own
tasks. Bands with hosts confined to an earlier band's write halo still
check their eligibility in replay order. Only the recipient thread updates
the chunk. The same 12 MiB cache now stores a two-byte position and one
byte indexing a host, replacement and upper Y bits. Oversize palettes
retain full references.

`vanilla-parity-7b7fjmmn/` contains 16 warmups and 200 measured pairs
at Normal 8/5, contiguous, with matched 3 GiB heaps. Generation results
follow. This diagnostic subset exits 2 by design and P5.8 remains open.

| Metric | Vanilla | UNBOUND | Meets D34 in this sample |
|---|---:|---:|---|
| Median (ms) | 55.47 | 113.19 | Yes |
| p95 (ms) | 109.87 | 300.47 | No |
| Mean (ms) | 62.59 | 142.72 | No |
| CPU (s) | 32.41 | 72.62 | No |
| p95 RSS (MiB) | 758.17 | 1275.89 | No |
| Disk I/O (MiB) | 11.91 | 5.61 | Yes |

Fourteen requests prepared three GPU terrain columns each. Their median
was 348.15 ms against 115.20 ms on the matching vanilla requests. The
other 186 prepared one column each and took 111.62 ms versus 54.33 ms.
Contiguous reload median was 34.42 ms versus 1.00 ms and p95 was 190.33 ms
versus 1.86 ms. No rendered or cold comparison is implied.

The isolation regression and 60 other focused tests passed in
`restart/time-focus/band-isolation-green-junit/`. P5.6 passed in
`run-cwpe4sa5/` with all 1,000 FULL pairs per dimension and both occupied
32 by 32 round trips. Both earlier parallel timing runs are rejected
because the earlier scheduler leaked context. See `WALL_OF_SHAME.md`.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

A separate replay with the corrected build in `voxel-comparison-p403i_qn/`
matched the original 56 FULL chunks from `voxel-comparison-y9u_z00_/`
for every block state and biome.

## P5.8 contiguous generation and restart at 580a070

`vanilla-parity-ckqiqbva/` completed all 1,600 adjacent generation pairs
and 1,600 paired reloads in separate JVMs. Every group had 16 warmup
and 200 measured pairs. Source drift was empty. No measured reload called
a generation stage on either side. The subset returned INCOMPLETE as
expected. Cold generation, cold reload and rendered comparisons are separate.

Values are UNBOUND minus vanilla. Each generation timing limit is +60 ms.
CPU, p95 resident memory and disk I/O each have a zero limit. Reload is
shown separately for diagnosis. Times are in milliseconds except CPU.

| World | Distances | Median | p95 | Mean | CPU (s) | p95 RSS (MiB) | I/O (MiB) | Reload median | Reload p95 |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Normal | 8/5 | +72.75 | +219.58 | +85.36 | +62.12 | +414.11 | -6.39 | +37.07 | +223.13 |
| Amplified | 8/5 | +61.21 | +198.72 | +78.66 | +40.69 | +473.08 | -7.46 | +37.87 | +197.36 |
| Nether | 8/5 | +244.33 | +353.38 | +250.22 | +122.57 | +669.97 | -4.59 | +125.45 | +168.11 |
| End | 8/5 | +6.13 | +14.31 | +7.40 | +4.68 | +589.38 | -2.95 | +7.00 | +13.44 |
| Normal | 12/12 | +73.26 | +200.98 | +83.73 | +48.07 | +658.23 | -1.38 | +32.41 | +202.51 |
| Amplified | 12/12 | +84.26 | +275.03 | +100.62 | +61.07 | +701.08 | -5.72 | +26.54 | +195.47 |
| Nether | 12/12 | +214.65 | +258.60 | +214.28 | +117.10 | +764.37 | -0.68 | +130.20 | +173.39 |
| End | 12/12 | +8.49 | -16.52 | +2.77 | +4.08 | +687.56 | -1.57 | +7.01 | +13.95 |

The earlier isolated Normal 8/5 median pass did not repeat. Only the two
End groups met all three timing limits. All eight groups exceeded CPU and
memory limits. Disk I/O passed in all eight. No group passed D34 overall.

## P5.1 packaged replay on d0c53d2

The full Gradle build ran 882 Java tests with no failures, errors or
skips (`restart/time-focus/full-junit/`). The production JAR passed
M4 and the spatial narrowing check. Its SHA-256 is
`a9e320313b4597985840ae5bd2cc4bedfa6f526fd99216702cf977cfb8c25976`.

In `package-ism6k4_3/` a fresh 3 GiB Sodium 0.5.13 and Iris 1.7.6 client
without shaders passed the long logical and native relative commands,
flew 211.73 blocks over 400 ticks at 19.999 TPS and passed the held map
controls, including reopening at 270, player tracking and return to 200.
Spawn's longest tick was 6.28 s. Travel took 6.60 s at 13.64 TPS with
a 2.02 s maximum tick. Steady flight p95 was 48.60 ms. The earlier
packaged run took 3.93 s to travel. This is a regression to investigate.

The profiled repeat in `package-hytsts_s/` passed both commands, flight
and maps. Between rebase start and the overload warning, three server
thread parks show the player eye-fluid check synchronously requesting
a chunk. This identifies a blocking path but does not account for the
whole stall. Preserve the profile separately from comparative timings.
Both runs were automated and closed. Neither satisfies human review.

## P5.1 cold parking tick

At 350ffa5 the focused P5.1 and D35 gates passed in `run-cy1ggimt/`
and `run-73x1ag1k/`. A separate sampled Sodium/Iris replay in
`package-mp65x3ef/` took 8.805 s for travel with a 3.692 s longest
tick. The server was waiting for the parking chunk in the player's
water check. The fresh native /tp test in `native-drain-082g7i8p/`
reproduced that synchronous load.

Only while the travelling player is in the temporary dimension and
the floor or its collision margin is unavailable, defer that player's
body tick, including cooldowns. Player tickets continue loading terrain.
The network tick and native inventory and health sync still run.
The same fresh test in `native-drain-_pemy2s_/` observed no forced load,
exact arrival, flight restoration and a ticking pickup delay on arrival.

At 23f759a P5.1 passed in `run-jvugg9xl/`. The production replay
`package-ziot3qtv/` took 8.001 s (13.37 TPS). Its 600 ms maximum tick
work hid a 3.648 s interval between ticks. Sampling `package-l1z6vjdp/`
showed a second synchronous load in the movement handler. After the
client confirmed its temporary teleport, even a stationary movement
packet reproduced it in `native-drain-vlkh8ltx/`.

The movement guard runs after native invalid-coordinate and pending
teleport checks. It discards movement in the same unloaded parking
window as the body tick guard. No input is queued for the destination.
`native-drain-pp5kl_dh/` passed both cold probes and the arrival checks.

At 259a9d1 `package-hu4fa2ch/` passed both commands, maps and flight
but retained a 2.17 s tick interval during the 8.15 s transfer. A trace
in `package-waqxjieh/` showed the periodic LOCATION trigger waiting
on biome data. That replay failed on a lighting worker heap error at
shutdown. The location trigger runs separately from the player body.
The cold guard now also covers that trigger. The test uses an actual
advancement listener on a twentieth tick and checks that it runs on
arrival. Red in `native-drain-0ehfz4tx/`, green in `native-drain-ae45_wz1/`.

## P5.1 packaged transfer checkpoint at c0aa94b

The focused P5.1 gate passed both server lifetimes in `run-mk87bupv/`
including all three cold checks and the post-arrival assertions.
M4 and spatial narrowing passed. Production JAR SHA-256
`3b6fcc1b36266ad32711a29c5874b40f0090e97f4f6234d8006db5b89ece3e23`.
Both fresh 3 GiB Sodium/Iris runs without shaders passed long travel,
native relative teleport, held map controls and 212 blocks of flight.
The earlier control and both repeats used the automatic client.

| Package | Travel seconds | Travel TPS | Longest tick interval (ms) | Flight TPS | Flight p95 work (ms) |
|---|---:|---:|---:|---:|---:|
| `package-ism6k4_3/` before | 6.601 | 13.635 | 2047.496 | 19.999 | 48.60 |
| `package-5lvt_rfc/` | 7.267 | 19.953 | 595.395 | 20.000 | 49.44 |
| `package-s8w48fj1/` | 7.704 | 19.990 | 736.345 | 20.000 | 48.35 |

Travel tick spacing improved. End-to-end travel remains slow, with
long individual ticks, and spawn tick work peaked at 7.22 seconds.
These results do not establish D34 parity or satisfy the human gate.
The replay validator now reports each stage's maximum interval from
`travel-ticks.csv`. All 59 Python tests passed and the validator still
rejected the lighting worker failure in `package-waqxjieh/`.

The full build at bc8b1c1 passed 882 Java tests with zero skipped
(`restart/time-focus/park/junit-bc8b1c1/`), M4 and spatial narrowing.
The production JAR hash matched both replays.

## P5.8 Nether block light

Reconciliation still visits positive data throughout the nine columns.
Within an installed native section, a correct emitter can support its own
light if no neighbor can make it brighter. Air can also retain light
from a strictly brighter adjacent cell with a clear face. The chain
must end at emission or a native check. A stale root triggers native
decreases. Only surviving increases can refill holes. Unknown faces
and unsupported states go through the native solver. Dark sources in
mutable FULL chunks keep the deferred state read.

The initial lava test queued 31,232 operations for a settled section.
The new tests require at most 1,352 for settled lava or magma and at
most 4,096 for dark recovery, with every value matching vanilla.
Twelve further comparisons cover removals, barriers, slabs, new
emitters and corrupted light. All 176 focused tests passed without
skips in `restart/time-focus/block/magma-edges-junit/`. All four native
light cases executed in `native-drain-v4_non0e/`. The separate
`voxel-comparison-ahk55j4l/` validation compared all 56 FULL chunks
between the control and candidate, including warmups. Block states,
biomes and published BLOCK nibbles matched exactly.

Forty alternating contiguous Nether requests at 8/5, after 16 warmups.
Times are milliseconds. CPU is the total generation JVM CPU in seconds.

| Archive under build/gates/phase5 | Generation median | p95 | Mean | CPU | Reload median | Reload p95 |
|---|---:|---:|---:|---:|---:|---:|
| `vanilla-parity-481c_f3v/` control | 255.87 | 415.47 | 272.95 | 21.76 | 126.10 | 170.73 |
| `vanilla-parity-pf0es4w4/` lava and air | 262.07 | 506.19 | 291.49 | 31.88 | 102.10 | 121.13 |
| `vanilla-parity-5_pemwfy/` including opaque sources | 193.59 | 427.92 | 219.85 | 21.28 | 53.63 | 73.01 |
| Matched vanilla for that last run | 30.83 | 128.52 | 46.60 | 5.12 | 1.12 | 1.53 |

The last run improved the median and mean but the generation p95
exceeded the earlier control. All three generation gaps and CPU still
miss D34. These server-only subsets are diagnostic and exit 2.

## P5.6 saved beacon restart

At 9c31c93 `run-o56gmigi/` stalled loading the saved beacon. Its copied
canonical dimension contained three SPAWN entries at (41,41), (42,41)
and (41,42) with isLightOn set and no saved SKY proof. The worker was
repeatedly inspecting scratch data and attempting light leases.

Scratch reads now validate the proof before offering a reusable solve.
Missing or stale authority drops the arrays and the light flag on the
decoded copy only. Native LIGHT can rebuild the proof without duplicating
entity population or replacing terrain. FULL page validation and stale
reader fencing stay in place. New saves without authority clear the flag.
All 177 focused cases passed in `restart/time-focus/block/scratch-green-junit/`.
The test covers restart, a valid lease, and a subsequent neighbor edit.
In `beacon-replay-ni24xun0/` the same saved dimension was copied into a
fresh runtime with input hashes verified. The saved-roof case executed
and passed in 14.514 seconds.

At 942682d the complete focused P5.6 run `run-4jem8iva/` passed both
server lifetimes and all 23 required cases. The verifier reached
1,000 fresh FULL pairs in each of Nether and End. Each dimension
completed three 1,024-cell checksum sweeps across the occupied frame
round trip. All four beacon cases passed. The remaining Phase 5
checks and new human review are separate.

## P5.8 contiguous generation and restart at b2d99d8

`vanilla-parity-cchgau22/` ran all eight contiguous server groups with
16 warmups and 200 measured pairs each. Both fresh processes used 3 GiB
heaps. The 1,600 paired reloads ran no generation stages. Source drift
was empty. This diagnostic exited 2 and excludes cold and rendered runs.

All values are UNBOUND minus vanilla. Times are in ms except total JVM CPU
in seconds. Memory is p95 RSS. The three generation limits are +60 ms each.
CPU, memory and I/O must each be at or below zero. Reload is separate.

| World | Distances | Median | p95 | Mean | CPU (s) | p95 RSS (MiB) | I/O (MiB) | Reload median | Reload p95 |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Normal | 8/5 | +60.69 | +218.00 | +77.72 | +35.19 | +484.16 | -6.48 | +35.38 | +201.55 |
| Amplified | 8/5 | +59.06 | +192.73 | +77.86 | +40.06 | +511.26 | -7.09 | +34.81 | +206.88 |
| Nether | 8/5 | +154.59 | +257.60 | +160.96 | +69.63 | +464.95 | -5.33 | +50.98 | +68.66 |
| End | 8/5 | +3.72 | -20.36 | +2.09 | +4.48 | +704.75 | -3.12 | +6.59 | +14.01 |
| Normal | 12/12 | +54.38 | +185.40 | +73.99 | +22.65 | +693.43 | -2.39 | +29.32 | +206.74 |
| Amplified | 12/12 | +72.99 | +216.79 | +85.30 | +44.38 | +560.54 | -3.89 | +26.47 | +197.02 |
| Nether | 12/12 | +138.89 | +182.10 | +137.15 | +88.90 | +620.55 | -2.30 | +51.75 | +73.95 |
| End | 12/12 | +9.72 | +1.58 | +8.28 | +5.80 | +548.93 | -1.16 | +6.88 | +12.58 |

Only the two End groups met all three timing limits. Every group was over
CPU and memory and under disk I/O. In Normal and Amplified, 56 of 800
requests ran FEATURES for three columns, including 37 of the 40 slowest
when taking the ten slowest per group. In the Nether the one-column
requests alone still had a median above 150 ms at both settings.

## P5.8 block-light candidate filtering

In the Nether profile `timing-profile-3_d55m9a/`, 58 of 148 sampled
reload worker stacks were in the light-source search after the positive
light scan. A fully lit magma section reproduced 8,192 block reads for
4,096 positions. Combining the scans fixed that case, but median timings
increased in the first 40-pair test. The follow-up profile
`timing-profile-t22n9ezi/` still had 45 of 133 sampled reload worker
stacks in the section scan.

The combined path now checks the sixteen X positions of each row for
positive light or an emitter. Native four-bit local palettes are checked
against the emitting IDs. Wider palettes, changing palette sizes and
nonstandard section layouts keep direct reads. Custom chunk/provider
enumeration is preserved. No row data survives the light reconciliation
call. A queued array distinct from published light still requires native
checks for positives and published-level checks for dark emitters.
Mutable FULL sources continue to use deferred checks.

Each measurement below used the same Nether 8/5 contiguous route with 16
warmups and 40 measured pairs. Times are ms except total process CPU in
seconds. These separate runs include normal run-to-run variation.

| Archive | Generation median | p95 | Mean | CPU (s) | Reload median | Reload p95 |
|---|---:|---:|---:|---:|---:|---:|
| `vanilla-parity-5_pemwfy/` earlier | 193.59 | 427.92 | 219.85 | 21.28 | 53.63 | 73.01 |
| `vanilla-parity-eb_od1f4/` one scan | 209.12 | 379.72 | 228.04 | 22.68 | 58.19 | 72.04 |
| `vanilla-parity-n9x3_e2o/` with row filtering | 187.99 | 340.22 | 207.47 | 20.00 | 37.75 | 54.82 |
| Matched vanilla for the last run | 27.88 | 128.72 | 44.57 | 5.05 | 1.24 | 2.07 |

All 184 focused cases passed in
`restart/time-focus/block/candidate-mask-green-junit/`. The row test
checks 61,440 positions against direct reads, plus fallback at the
palette width transition. `voxel-comparison-tpm54zpf/` matched all 56
FULL chunks against `vanilla-parity-481c_f3v/` for block states, biomes
and published BLOCK values. All four selected native lighting tests ran
and passed in `native-drain-1mfsckob/`. The paired diagnostics exited
2 as expected. All three generation gaps and CPU still exceed D34.

## P5.8 terrain arithmetic and frame-local allocation after 50043ed

The trial ore placement shortcut is excluded. See WALL_OF_SHAME.md for
the discarded patch and both failed timing comparisons.

For the 3D extension fields, widths that divide 256 use exact signed floor
shifts and a 256-entry table of the existing smooth weights. Other widths
retain scalar division. The interpolation order and lattice values are
unchanged. `restart/time-focus/octave/` contains 693,875 raw binary64
results for 13 widths using signed extrema and pseudorandom points. Before
and after streams matched, SHA-256
`5d363a1125ac77012d8febd77cbc94dc67b0b14b0eb55ca949145b78fb22753c`.
Median time for five field samples in the isolated loop fell from 220 to
114 ns. Whole-world timing includes other costs.

At exactly zero XYZ origin the physical offsets already have the correct
signed representation. The position stream uses the existing signed field
encoder and a per-worker output buffer. Nonzero bases still add arbitrary
precision coordinates. The generator reuses its projected minimum Y and sea
level only for the same captured frame, input and window. The canonical
source path continues to return the original Y.

The allocation tests initially measured 576 bytes per zero-origin position
and 1,236 bytes per height getter. Both now pass their respective limits
of 128 and 32 bytes. All 76 focused tests passed with the physical GPU in
`restart/time-focus/addresses/first-junit/`. A separate fresh comparison
against `vanilla-parity-481c_f3v/` matched all 56 Nether FULL chunks,
including published BLOCK values, block states and biomes
(`voxel-comparison-pokjcwpc/`).

The following JFR runs used separate UNBOUND servers, 16 warmups and
200 contiguous requests at 8/5. Allocation is the sum of sampled weights
during the request sequence, in MiB. It is neither retained heap nor RSS.
Pause time is the sum of recorded GC pauses. CPU is the sampled process
time during measured generation. The recorded runs are diagnostics only.

| World | Trial | Profile suffix | Allocated (MiB) | GC pauses (ms) | Generation median (ms) | p95 (ms) | CPU (s) |
|---|---|---|---:|---:|---:|---:|---:|
| Normal | 50043ed | `3bb186qc` | 16536 | 666 | 116.33 | 320.02 | 66.87 |
| Normal | weights | `pe67ogro` | 16565 | 1724 | 147.44 | 399.38 | 107.47 |
| Normal | combined | `5lnm2lp7` | 12907 | 1456 | 140.32 | 382.30 | 102.29 |
| Nether | 50043ed | `irdvsa3g` | 25025 | 1554 | 201.81 | 364.56 | 108.69 |
| Nether | weights | `2_yoa_ww` | 25018 | 1839 | 198.45 | 364.78 | 115.69 |
| Nether | combined | `y6j1dtvs` | 12052 | 1528 | 191.90 | 339.95 | 123.18 |

The 40-pair Nether 8/5 diagnostic `vanilla-parity-mlmns81u/` measured
196.25 ms median, 402.06 ms p95 and 218.08 ms mean against vanilla
29.50, 127.29 and 47.00 ms. Reload median was 39.01 versus 0.97 ms.
The diagnostic returned INCOMPLETE. Reduced allocation has not established
a reliable end-to-end speedup or D34 compliance.

## P5.8 tall server light snapshots after 59bcf85

The contiguous server diagnostic at 59bcf85, `vanilla-parity-nvxsuqo_/`,
finished 1,600 generation and 1,600 restart pairs without source drift
or measured generation work on reload. Only the two End groups met all
three timing limits. All eight exceeded vanilla CPU time and p95 RSS.
All eight stayed below vanilla disk I/O. The worst p95 generation gap
was 286.96 ms in Normal 12/12. Nether reload median gaps were 33.79 ms
and 35.94 ms. These partial diagnostics are INCOMPLETE by design.

Native light publication copied both full section maps on dirty updates.
A single changed section in a 42,926-section window allocated 789,224
bytes during edit and publication in `restart/time-focus/block/shards-red-junit/`.
Logical server light stores now share a 256-entry directory of tables by
column at publication. The first write after sharing clones only the
selected table. Keys retain all three packed section coordinates.
Vanilla still owns section nibble copies, sky boundaries, caches, queued
data, unloads and publication to readers. Existing nonempty maps, clients
and unrelated worlds keep the native table.

The focused suite in `restart/time-focus/block/shards-wide-junit/`
passed 182 tests including the 128 KiB single-edit ceiling, collisions,
independent snapshot writes and concurrent readers. All four selected
native tests ran in `native-drain-3anqdl35/`, including a live check of
both server stores and mixed fresh and restored neighbors.

Normal 8/5 diagnostic traces used 16 warmups and 200 contiguous requests.
Counts include allocations of at least 512 KiB outside thread-local
buffers during measurement. The last column counts only light map clones
in that size class. These are separate UNBOUND runs without vanilla.

| Revision | timing-profile suffix | Median ms | p95 ms | Mean ms | CPU s | GC pauses ms | Large allocations | Light clones |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| 50043ed | `a72hfoe6` | 122.29 | 325.13 | 149.16 | 75.52 | 837.5 | 1091 | see trace |
| 59bcf85 | `s7wbrhsi` | 140.31 | 378.25 | 165.42 | 102.17 | 1400.3 | 1119 | 998 |
| Shared columns | `s8y_fs3v` | 111.28 | 305.21 | 135.40 | 62.35 | 446.3 | 116 | 0 |

The smaller 40-pair Nether 8/5 run `vanilla-parity-lnzrvmcw/` measured
168.59 ms median, 350.46 ms p95 and 187.64 ms mean against vanilla
29.36, 128.58 and 45.95 ms. CPU time was 18.31 versus 5.33 seconds.
Reload median rose from 39.01 ms on 59bcf85 to 42.03 ms, against
1.21 ms vanilla. The strict performance target remains open.

Separate instrumented copies of 50043ed and the shared-column build
produced byte-identical data for all 56 FULL requests per profile in
`voxel-comparison-at5isz3c/` (Normal) and `voxel-comparison-mbid3t6t/`
(Nether). The streams included ordered block states, biome keys and
effective published light for every section, including sky in Normal.
These comparison runs supply no timing samples.

### Packaged and dimension regression checkpoint at 60fd6f7

The offline build and review classes completed with the physical GPU
required. All 895 default tests ran without failures or skips
(`restart/time-focus/park/junit-60fd6f7/`). The production JAR passed
the test-code exclusion check and the spatial narrowing check passed.
The replay copy and build both had SHA-256
`cb6bf858cc433fd4ddb32a776c910d1931e5c6d74497423877dbd560495a9614`.

The isolated Sodium/Iris replay `package-i1y2ip4e/` passed both commands,
flight and the held map controls, including persistence, tracking and
continuous upward adjustment. Travel took 6.855 s at 19.984 TPS with
a 557.931 ms maximum tick interval. Flight held 20.000 TPS with a
48.132 ms work p95. Initial spawn averaged 13.773 TPS and included a
6,197.819 ms interval. The offline client logged an authentication error
and lacked the flite narrator library. This automatic replay closed.

The focused P5.6 run `run-3vjonoah/` passed all 23 named cases,
including saved beacon checks and 32 by 32 occupied rebase checksums
and shifted views in both Nether and End.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

This result covers P5.6 only. The full Phase 5 gate, performance and
the new paused review remain open.

## P5.8 contiguous generation and restart at 0729c6c

`vanilla-parity-ywixuu7q/` finished 16 warmups and 200 matched
measurements per group, 1,600 pairs each for generation and reload.
Source drift was empty. Neither side entered a measured generation
stage during reload. This server-only subset returned exit 2,
INCOMPLETE. Cold generation and rendered clients are still required.

Values are UNBOUND minus vanilla. Generation median, p95 and mean
each have a +60 ms ceiling. The CPU, p95 RSS and I/O ceilings are
zero. Reload is measured separately.

| World | View/simulation | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB | I/O MiB | Reload median ms | Reload p95 ms | Reload mean ms |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| Normal | 8/5 | 59.09 | 179.65 | 75.18 | 41.79 | 380.14 | -6.76 | 33.09 | 213.72 | 64.93 |
| Amplified | 8/5 | 61.55 | 203.21 | 78.83 | 49.08 | 400.54 | -5.65 | 30.01 | 211.06 | 63.20 |
| Nether | 8/5 | 134.10 | 190.78 | 130.65 | 72.57 | 478.62 | -5.70 | 33.38 | 57.65 | 35.09 |
| End | 8/5 | 5.24 | 9.62 | 5.18 | 4.25 | 459.45 | -2.96 | 6.23 | 13.35 | 6.96 |
| Normal | 12/12 | 66.79 | 207.97 | 80.77 | 54.97 | 544.14 | -4.10 | 27.20 | 194.50 | 60.98 |
| Amplified | 12/12 | 70.28 | 209.93 | 77.11 | 61.48 | 585.50 | -3.17 | 21.92 | 191.51 | 56.06 |
| Nether | 12/12 | 107.29 | 127.09 | 104.89 | 66.57 | 686.02 | -2.43 | 34.93 | 50.65 | 35.45 |
| End | 12/12 | 11.09 | 2.40 | 7.03 | 4.68 | 556.58 | -1.05 | 5.78 | 11.77 | 6.41 |

Relative to `vanilla-parity-nvxsuqo_/`, all eight p95 RSS and median
reload gaps narrowed. Only End met every timing limit at both settings.
All groups exceeded the CPU and p95 RSS limits and stayed below vanilla
disk I/O. In each Normal and Amplified group 14 of 200 requests recorded
three GPU terrain columns. Among the ten longest UNBOUND requests in
each of these four groups, 38 of 40 recorded three. The corresponding
Nether count was 13 of 20. This correlation warrants checking the work
per column and how multiple columns are scheduled.

## P5.8 biome selection and overlapping feature owners after 650fc25

The accepted logical Voronoi query resolves one context and one Y mode
for the entire search. A table for the 64 possible subcell offsets orders
the eight corners by a lower bound on squared distance. Jitter on each
axis is bounded by 0.45. Search stops only when the next bound exceeds
the best distance so far. Exact seed derivation, sum order, ties by
original corner index and checked upper coordinates are retained.
Native queries without a logical context remain in vanilla.

The eight-corner control in `restart/time-focus/jitter/red-junit/`
required 32,768 exact derivations over 4,096 queries. The bounded search
required 22,483 for identical choices, including symbolic origins and
both Y modes. All 95 focused tests passed in `jitter/green-junit/`.

When adjacent projected recipients need the same active feature recipe,
a follower retains the original attempt and computes later independent
owners inline before waiting. The private recipient still applies changes
in (Z,X) order. No new executor, task submission or completed-cache space
is involved. Opaque sources keep the original evaluation order.
The blocked-first-owner fixture in `neighborhood/red-junit/` failed
before deferral. The fixed code passed both successful and failing
attempts with zero cache capacity. All 142 focused tests passed in
`neighborhood/green-junit/` with the physical GPU required.

Normal and Nether 8/5 diagnostic traces, 16 warmups followed by 200
requests each. Wait is the sum of logged worker park durations on the
recipe cache (at least 5 ms). Durations can overlap. These separate
UNBOUND traces are for diagnosis only.

| World | Change | timing-profile suffix | Median ms | p95 ms | Mean ms | CPU s | Recipe wait ms |
|---|---|---|---:|---:|---:|---:|---:|
| Normal | prior | `s8y_fs3v` | 111.28 | 305.21 | 135.40 | 62.35 | 1579 |
| Normal | biome | `jhpjz30c` | 123.05 | 324.18 | 147.35 | 73.72 | 1667 |
| Normal | both | `j7im5epz` | 114.83 | 288.48 | 142.52 | 68.45 | 239 |
| Nether | prior | `yc53rrae` | 178.99 | 325.71 | 188.04 | 98.15 | 1562 |
| Nether | biome | `ntzhy56r` | 169.44 | 304.30 | 179.50 | 93.73 | 1415 |
| Nether | both | `3bspn4rc` | 176.71 | 283.49 | 181.49 | 96.04 | 73 |

In the shorter 40-pair Nether runs `vanilla-parity-rfgtoznv/` and
`vanilla-parity-v86cgpyz/`, UNBOUND generation medians were 166.26
and 170.63 ms, p95 323.53 and 324.69 ms, CPU 18.01 and 20.63 s,
and reload medians 40.67 and 38.03 ms. Both were INCOMPLETE.
The combined code reproduced 56 FULL Normal and 56 FULL Nether
columns byte for byte in `voxel-comparison-z_cubc63/` and
`voxel-comparison-7sselj_n/`, against the archived shared-light build
streams from `voxel-comparison-at5isz3c/` and `voxel-comparison-mbid3t6t/`.
These streams include block states, biomes and published light.

### Contiguous comparison at f431d48

`vanilla-parity-u6nyosev/` returned INCOMPLETE (server-only contiguous
diagnostic). All eight groups finished 16 warmups and 200 generation
and reload pairs. No source drift occurred. Both sides reported zero
generation calls on measured reloads. Values are UNBOUND minus vanilla.
The final column is the UNBOUND median for the 14 requests that each
generated three terrain columns, compared to `vanilla-parity-ywixuu7q/`.
The End has no such requests.

| World | View/simulation | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB | I/O MiB | Reload median ms | Reload p95 ms | Reload mean ms | Three-column ms before → after |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
| Normal | 8/5 | 50.72 | 180.72 | 69.54 | 42.76 | 440.76 | -6.28 | 31.94 | 209.63 | 64.93 | 338.68 → 333.29 |
| Amplified | 8/5 | 53.18 | 169.32 | 66.90 | 36.43 | 462.75 | -5.92 | 30.77 | 205.85 | 62.87 | 323.88 → 283.03 |
| Nether | 8/5 | 125.27 | 170.36 | 124.04 | 59.98 | 573.89 | -4.98 | 32.20 | 48.98 | 32.96 | 308.76 → 261.59 |
| End | 8/5 | 5.09 | -36.41 | 2.29 | 4.10 | 635.80 | -3.29 | 6.03 | 13.51 | 6.81 | — |
| Normal | 12/12 | 70.38 | 193.88 | 77.54 | 54.32 | 619.88 | -4.56 | 27.32 | 199.05 | 59.24 | 386.67 → 352.38 |
| Amplified | 12/12 | 62.69 | 170.30 | 75.97 | 41.91 | 698.79 | -3.11 | 23.51 | 198.11 | 57.88 | 419.21 → 373.12 |
| Nether | 12/12 | 105.89 | 104.44 | 92.65 | 64.69 | 729.43 | -3.55 | 36.04 | 48.81 | 36.59 | 225.81 → 194.01 |
| End | 12/12 | 8.04 | -60.92 | -0.79 | 4.12 | 616.00 | -1.61 | 5.90 | 11.20 | 6.08 | — |

Four generation medians met the limit. Only both End groups met all
three timing limits. Compared with the previous run, the generation
mean gap narrowed in every group while the p95 RSS gap widened in
every group. CPU and RSS still exceed vanilla across the board.
Disk I/O was lower for all eight. The full cold, contiguous and
rendered matrix remains open.

P5.6 passed at f431d48 in `run-wtvcyhkg/` with 23 named checks,
including 1,000 fresh FULL pairs and three 1,024-cell checksum passes
per dimension in Nether and End.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

The f431d48 build and review classes passed all 898 default Java tests
with physical GPU required, zero skipped, and passed M4 and M5
(`restart/time-focus/park/junit-f431d48/`). Production JAR SHA-256
`5a6b6b8378eba4460826f8e93789eb8339817da07a1db0c108f47e517fbf0803`.

### Additional acceptance requirements D46–D50

P5.10–P5.13 now count as mandatory machine checks. All four returned
TODO and a failing verdict in `restart/requirements/P5.*.log`. They
still require implementation after the ongoing P5.8 work. The gate
runner rejects predecessor summaries missing any current Phase 5
machine check and duplicate or incomplete rows. The initial fixture
failed both checks, then all 60 Python tests passed
(`restart/requirements/tests-red.log`, `tests.log`). The historical
prerelease approval is unchanged. No independent Lean verification,
continuous numerical entry, general enrollment or universal clipboard
round-trip is claimed by this checkpoint.

### Automatic packaged replay at 28cac51

`package-5djxizd4/` used the same SHA-256 as the f431d48 build.
The fresh Sodium/Iris world passed both command paths, 400 flight ticks
and the held-map sequence including height adjustment, reopen, tracking,
held input and return to ground. Flight sustained 20.000 TPS with a
43.120 ms work p95. Travel averaged 20.005 TPS over 7.198 seconds
with a maximum tick interval of 890.407 ms. Spawn averaged 13.431 TPS
with a maximum interval of 7,124.321 ms. The offline authentication and
missing narrator messages recurred. This test closed automatically.
No clipboard behavior or human approval was exercised.

### P5.1 and P5.8 arrival checks

The production client in `package-mg9b_bk1/` at 9d5533e stalled during
PlayerEntity.updatePose at initial entry and Entity.updateSubmergedInWaterState
on remote return. The connected vanilla command fixture in
`native-drain-wz1ub34z/test.xml` counted zero of four FULL chunks at the
return packet. At a chunk corner BlockCollisionSpliterator can read the
two adjacent chunks and the diagonal even for a stationary player.

At fc4ac5b the new preparation held FULL tickets over the first pose scan
area before placement. `native-drain-m5ybx4mt/` verified the return packet
and `native-drain-cga0hhd4/` passed four selected cases. Disconnect after
the destination commit during terrain preparation prevented placement
of the stale player. The replacement session recovered the exact negative
fractional position from durable intent. The nearby same-world path still
completed synchronously and saved only the player snapshot.

In `package-98_eq4gu/` spawn now blocked on a supporting block from the
bootstrap world. The first network tick after remote return also blocked
in fluid and suffocation checks. `native-drain-4a74d2pv/` reproduced the
stale floor while all four chunks were resident. The fixture observes the
first tick manually and does not reproduce the integrated server's ticket
timing. Keep both tests.

At 54dd51e the parking and arrival paths clear the previous support before
native simulation uses the new world. Vanilla five-tick POST_TELEPORT
tickets hold only the prepared columns as normal player tickets propagate.
The two selected tests in `native-drain-udl2je53/` passed, including
`UNBOUND_RETURN_SUPPORT: stale=false retained=4` and interrupted travel.
M4 and M5 passed. Production SHA-256
`60a46a7e5f0fdc9e5e622aa0b6a8fce0d35ebeb3f208688406bfdb05c76b7841`.

Fresh automatic 3 GiB Sodium/Iris clients ran both commands, flight and
map controls. The client stage timers include screen transitions. Maximum
intervals are from consecutive server ticks in `travel-ticks.csv`. The
flight p95 measures server work per tick and excludes idle time.

| Package | Commit | Server sampler | Client spawn s | Spawn max ms | Client travel s | Travel max ms | Flight TPS | Flight p95 ms |
|---|---|---|---:|---:|---:|---:|---:|---:|
| mg9b_bk1 | 9d5533e | yes | 32.262 | 6405.352 | 8.182 | 821.582 | 20.000 | 39.603 |
| 98_eq4gu | fc4ac5b | yes | 34.291 | 3988.379 | 11.827 | 2996.189 | 19.998 | 41.311 |
| 9mmi53f1 | 54dd51e | yes | 29.715 | 793.712 | 7.309 | 163.176 | 19.993 | 39.823 |
| gp_ssi54 | 54dd51e | no | 30.332 | 659.371 | 7.564 | 185.231 | 20.000 | 43.278 |

Sampled playerTick stacks containing ServerChunkManager.getChunk fell
from 435 to one in the final sampled run. That last sample was during
map use. Sample counts do not measure call counts or establish that a
wait can never occur. The two final runs still had intervals over 250 ms
early in spawn and took over seven seconds for travel. The offline auth
and narrator warnings recurred. These automatic runs establish neither
D34 performance parity nor a human review.

At 54dd51e, `python3 scripts/gate.py 5 --only P5.1` passed in
`run-el3r1f7_/`. The archived XML contains two writers and nine
verifiers plus one server boot per lifetime. Both compact fixtures
confirmed the exact frame, relog and saved edit. The vanilla command
reported `UNBOUND_RETURN_SUPPORT: stale=false retained=4`. The
named chart test still covers chart-local movement only.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

### P5.8 private ore placement at 341eae2

In the earlier `timing-profile-3bspn4rc/` trace, 1,156 of 3,445 Nether
generation worker execution samples included ExtensionOreGeneration.
The Normal trace `timing-profile-j7im5epz/` recorded 1,226 of 2,918.
Stacks overlap and these counts do not measure exclusive elapsed time.

The former sparse overlay sampled the original host on a native read,
a subsequent section write and the final conversion to a contribution.
The 4,096-position regression recorded 12,288 host samples before the
change and 4,096 after it. OreWrites holds the original host separately
from the last replacement in first-write order. Only bounded private
placement coordinates are packed. The owner key, write radius, native
placement, random draws and 12 MiB cache budget are unchanged. In
`restart/time-focus/ore-writes/`, `red-junit/` reproduces the excess
reads and `green-junit/` records 97 focused tests with no skips. The
randomized comparison used 24,000 operations with rewrites, restorations
and halo reads. The physical GPU test used the AMD RADV VANGOGH device.

The 56 Normal and 56 Nether FULL chunks in `voxel-comparison-_cmpsge9/`
and `voxel-comparison-xt7wrw29/` matched the decompressed reference
streams for all block states, biomes, block light and available skylight.

### P5.8 underground height checks at f8f7e6a

For a private underground interpolation cell, all eight density samples
must be nonpositive. All weights are nonnegative. The weighted sum
cannot become positive in the existing scalar evaluation order. Both
ends must be in extension terrain and beyond the solid transition, so
the native join cannot add density. A proven cell therefore has only
air. Cache that result per private geometry. Check the predicate once
on air, or scan the mixed cell in native descending order. Native
terrain, the sky-island search and actual placement rules are unchanged.

The scalar and optimized queries agreed on 7,680 columns across Nether
and Overworld with partial cells, native joins and signed remote charts.
Nether predicate calls fell from 89,977 to 18,297. The 98 focused tests
passed with no skips. See `restart/time-focus/ore-writes/floor-red-junit/`
and `floor-green-junit/`.

#### Matched Nether 8/5, contiguous

Each archive has 16 warmups and 40 measured alternating pairs, separate
reload and empty source drift. The 3 GiB server-only diagnostics returned
exit 2 (INCOMPLETE). Timing columns are milliseconds. CPU is generation
JVM seconds, RSS is sampled p95 in MiB and I/O is generation MiB.

| Archive | Side | Median | p95 | Mean | CPU | RSS | I/O | Reload median | Reload p95 |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| v86cgpyz | Before | 170.63 | 324.69 | 186.28 | 20.63 | 943.48 | 3.79 | 38.03 | 64.18 |
| v86cgpyz | Vanilla | 29.69 | 142.12 | 45.47 | 5.12 | 649.79 | 0.32 | 1.10 | 1.31 |
| qgh_i4uv | 341eae2 | 167.34 | 315.23 | 180.66 | 19.53 | 909.51 | 1.09 | 40.06 | 59.64 |
| qgh_i4uv | Vanilla | 30.34 | 129.51 | 43.70 | 4.42 | 688.70 | 0.33 | 1.11 | 1.67 |
| lpg1jz9y | f8f7e6a | 196.29 | 302.71 | 204.23 | 28.65 | 943.66 | 2.50 | 42.58 | 57.58 |
| lpg1jz9y | Vanilla | 30.20 | 131.34 | 46.65 | 5.23 | 661.86 | 0.64 | 0.93 | 1.39 |

The short run with the height change regressed in median, mean and CPU.
The two frozen build inputs differ only in VerticalTerrainGeneration
and its test. In separate 200-request UNBOUND-only JFR runs with the
order reversed, all three generation times and CPU improved. Stack
samples under the ore height query fell from 259 out of 3,428 to
95 out of 3,342. These observations support reduced local work.
The conflicting durations leave the paired speedup unconfirmed.

| JFR archive | Build | Median ms | p95 ms | Mean ms | CPU s | Three-column median ms |
|---|---|---:|---:|---:|---:|---:|
| timing-profile-3bspn4rc | Earlier baseline | 176.71 | 283.49 | 181.49 | 96.04 | 282.55 |
| timing-profile-bcsj2a3s | f8f7e6a | 157.62 | 267.63 | 168.39 | 76.07 | 256.31 |
| timing-profile-nv4ac3p7 | 341eae2 | 164.14 | 281.98 | 174.86 | 85.79 | 285.57 |

At f8f7e6a the decompressed FULL streams matched the earlier reference
builds for 56 Normal and 56 Nether columns, including block properties,
biomes and light. See `voxel-comparison-m3ydm3pu/` against `at5isz3c`
and `voxel-comparison-dmjttvt_/` against `mbid3t6t`.

The standalone 200-pair Nether 8/5 comparison in `vanilla-parity-s3ftngyl/`
at f8f7e6a used 16 warmups, the same heap and no profiler. No source drift.
No measured reload invoked generation. Exit 2, INCOMPLETE.

| Side | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB | I/O MiB | Reload median ms | Reload p95 ms | Reload mean ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| UNBOUND | 166.91 | 292.34 | 178.20 | 110.70 | 1020.70 | 4.78 | 35.47 | 58.21 | 37.18 |
| Vanilla | 29.29 | 98.09 | 37.50 | 20.73 | 666.42 | 10.52 | 0.87 | 1.22 | 1.25 |

Generation missed median, p95, mean, CPU and RSS. The median gap rose
from 125.27 ms in `u6nyosev` to 137.62 ms. The earlier run had already
exercised other dimensions in the same JVM. This comparison cannot
attribute the change to ore generation or demonstrate a speedup.

#### P5.6 high island spawn investigation

At f8f7e6a `run-o8riigyd/` passed both 1,000-pair FULL comparisons
and all three 1,024-cell occupied checksums per dimension. One of the
23 requested cases failed. The high island admitted passive animals and
no monsters in 1,024 calls. The writer logged one overload warning and
the verifier logged eleven during this synchronous suite. Keep these
warnings separate from the timed command and gameplay measurements.

The original test drew from an unseeded world random stream. The native
SpawnHelper and HostileEntity paths select a random height, pack and
nighttime light threshold. In `restart/time-focus/sky-spawn/`, the
diagnostic `probe.java` used each of seeds 0–31 in a fresh sequence
on the same untouched forest island. The time was 18000, difficulty
NORMAL, sky 15, block 0 and effective light 4. Both the earlier
`vanilla-parity-v86cgpyz/` runtime (HEAD 650fc25 with local changes)
and f8f7e6a admitted monsters in 26 sequences. Seeds 0, 1, 11, 17, 23
and 26 admitted none. The 97 lines of inputs, first admissions, counts
and monster types in `before/probe.txt` and `distribution/probe.txt`
were identical. Both diagnostic runs failed the all-32 assertion.
The original failing RNG state was never recorded.

At 9a9cf06 the isolated test dimension replays the entire control set,
including the six misses. Each first admission must match the control
within the original 1,024 attempts per sequence. The test still requires
real native mobs in the expected group and altitude neighborhood and
checks every mushroom-field admission is a mooshroom. The daytime calls
use the fixture world seed. No gameplay spawn rules changed.
`fixed/executed.xml` passed boot and the selected GameTest.

The P5.6 rerun at 9a9cf06 in `run-2eazncf6/` passed the writer
(boot plus persistence) and verifier (boot plus all 23 requested cases).
The verifier logged all 32 monster trials and the mooshroom admission.
The writer again logged one overload warning and the verifier eleven.
This summary covers only `python3 scripts/gate.py 5 --only P5.6`.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

### P5.8 selection at 970f2a8

Rebuilt ac9c81a and 341eae2 from separate Git source archives and used
the repository's isolated server runner for the same standalone Nether
8/5 route as `s3ftngyl`. Each used 3 GiB per JVM, 16 warmups and 200
alternating pairs on generation and reload, without JFR. No source drift.
The controls are in `restart/time-focus/ore-writes/` under
`control-ac9c81a/build/control-3c77k34b/` and
`control-341eae2/build/control-t94q6vc5/`. All three are incomplete
server diagnostics. No release gate passed from these runs.

| Source | Side | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB | I/O MiB | Reload median ms | Reload p95 ms | Reload mean ms |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| ac9c81a | UNBOUND | 162.95 | 272.18 | 168.47 | 86.51 | 1017.64 | 4.53 | 36.14 | 58.15 | 38.27 |
| ac9c81a | Vanilla | 34.90 | 106.64 | 44.59 | 18.89 | 669.04 | 9.17 | 0.87 | 1.25 | 1.58 |
| 341eae2 | UNBOUND | 159.15 | 265.85 | 166.77 | 83.14 | 1030.41 | 4.67 | 34.63 | 55.22 | 36.13 |
| 341eae2 | Vanilla | 35.36 | 101.73 | 43.12 | 20.39 | 683.02 | 6.27 | 0.88 | 1.53 | 1.30 |

Only the private ore write change survived. It had the lowest observed
UNBOUND median, p95, mean and CPU of the three, including reload timings.
The 14 three-column requests measured 282.36, 265.05 and 310.48 ms
median for the original, ore writes and combined builds respectively.
The first 40 requests in the ore writes run were slower than the original
(186.10 vs 173.94 ms median). The next 160 were faster (145.44 vs
155.33 ms). Keep all 200 for comparison. This single set of runs cannot
establish a repeatable speedup. The retained version missed D34 by
having median, p95 and mean gaps of 123.79, 164.12 and 123.65 ms above
vanilla, 62.75 extra CPU seconds and 347.40 MiB extra p95 RSS. I/O was
1.60 MiB lower. None of the measured reloads generated terrain.

All three groups completed 200 FULL requests, 228 GPU columns, 400
private noise and 256 private feature calls. The ore writes control
reported double the entries for structure references, features, light
initialization and lighting. NativeGenerationProbeMixin observes entry
to runGenerationTask. ChunkStatusFeatureBarrierMixin can reenter that
method for these four stages. Hook order is a possible explanation.
The counts alone cannot establish whether actual native work doubled.
Preserve the raw counts and compare with dispatches to
GenerationTask.doWork before attributing timing differences.

At 970f2a8 `git diff 341eae2 -- src/main` was empty. The cell skip
experiment is retired. The independent scalar comparison now covers all
six vanilla heightmaps over the same 7,680 columns. The first Gradle
test worker exited 137. The one-worker retry with a 1,280 MiB test
heap passed all 98 focused tests including physical GPU with no skips.
See `ore-writes/selected-small.log` and `selected-junit/`. The test
heap override does not apply to Minecraft benchmarks. Remapping, JAR
cleanliness and spatial narrowing checks passed.

The selected build at 970f2a8 passed both lifetimes of P5.6 in
`run-hub7mhua/`, including 1,000 fresh FULL pairs and three occupied
checksum passes per dimension, 32 monster trials and mooshroom
admission. The two XML files held 2 writer and 24 verifier cases
including boot, with no skips or failures. One writer and eleven
verifier overload warnings remain. The following result covers P5.6 only.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

#### Counting generation dispatches

The isolated test overlay `restart/time-focus/ore-writes/dispatch.py`
replayed the archived 341eae2 production classes in a fresh Nether
server. In `stage-dispatch-2tmvqd7j/write/result.json`, all 16 warmups
and 16 subsequent requests had the same number of calls at the native
GenerationTask.doWork invocation and one of the two entry probes.
The other entry probe and the original stage counter counted twice
as many for the four reentrant stages. For the 16 measured requests,
features, references and initialize_light each had 52 entries vs 26
dispatches, light had 32 vs 16. All other native stages agreed.
This reproduces double counting without duplicate dispatch in the
diagnostic. The earlier archives lack dispatch instrumentation.
No benchmark results were adjusted. The diagnostic overlay exists only
in the separate test runtime and supplies no parity timing.

### Packaged replay at 11cbcc8

The staged and remapped production JARs matched SHA-256
`05b700204c1422a2091e4a83d6b94720e92a8f25c2927c7efd45b441c3a6a2b6`.
Both disposable clients used Sodium 0.5.13 and Iris 1.7.6 with the
separate replay harness. Neither is a human review.

| Archive | Heap | Spawn s | Spawn max interval ms | Travel s | Travel max interval ms | Flight TPS | Flight p95 work ms | Flight max interval ms |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| package-mq1yhct7 | 3 GiB | 30.072 | 964.246 | 6.374 | 134.067 | 20.000 | 42.938 | 71.697 |
| package-tdmx30_2 | 1280 MiB | 35.597 | 729.174 | 7.349 | 140.980 | 19.999 | 42.718 | 371.029 |

The first client completed both commands and 400 flight ticks. The
reserve check stopped it at map step 0. The saved travel-only receipt
validated independently. The second client passed the combined replay
including 401 flight ticks, held map, M, initial ceiling 200, raising
to 270 and reopening, tracking, held up, ground reset and reopening
at 200. It saved and exited cleanly. Its longest post-transfer interval
was 414.108 ms. The smaller heap is functional evidence only. The
strict matched matrix, sustained gameplay and review remain open.

### P5.8 biome jitter at 80a1536

The writer profile in `timing-profile-nv4ac3p7/` included 610 of 3,428
worker samples in biome jitter and 807 in lighting. In the instrumented
Nether route `jitter-probe-esdcz1rc/`, 26,291,559 lookups gave 2,669,981
misses with the previous layout and 1,897,343 with six-wide strides.
Both compare the complete key. The zero-height shortcut reuses seeds
only when both projections already share the same object. The adjacent
corner test went from 4,185 and 5,768 derivations to 935 and zero on
successive passes. All nine biome jitter tests passed. See
`restart/time-focus/jitter-cache/`. The 56 Normal and 56 Nether FULL
column streams in `voxel-comparison-fbbmwss3/` and
`voxel-comparison-s5nu_qek/` matched the existing controls after
decompression, including biomes, block states and lighting.

The contiguous Nether 8/5 server comparison used 16 warmups, 200
alternating pairs and 3 GiB per peer. Time columns are milliseconds.
The 341eae2 control is in `restart/time-focus/ore-writes/control-341eae2/build/control-t94q6vc5/`.

| Generation run | Median | p95 | Mean | CPU s | p95 RSS MiB | I/O MiB |
|---|---:|---:|---:|---:|---:|---:|
| UNBOUND 341eae2 | 159.15 | 265.85 | 166.77 | 83.14 | 1030.41 | 4.67 |
| Vanilla control | 35.36 | 101.73 | 43.12 | 20.39 | 683.02 | 6.27 |
| UNBOUND 80a1536 | 146.90 | 260.83 | 156.54 | 69.01 | 1034.23 | 4.67 |
| Vanilla 7_isqylq | 34.10 | 121.91 | 45.09 | 20.14 | 684.55 | 8.42 |

`vanilla-parity-7_isqylq/` recorded zero reload generation calls and
no source drift. Reload median, p95 and mean rose from 34.63/55.22/36.13
to 36.17/58.68/38.31 against vanilla 0.91/1.40/1.33. A single comparison
does not establish a sustained improvement. All three generation times,
CPU and RSS missed D34. The server subset exited 2 and P5.8 remains open.

### Local test data retention on December 22

Seventy older generated server world directories were compressed under
`_compact/` in four archives. Each passed tar comparison against its
original files before removal. All SHA-256 checks passed and the restored
400-file UNBOUND world from `vanilla-parity-481c_f3v/` passed comparison.
See `_compact/README.md`, the path manifests and verification logs.
Twenty disposable client Fabric caches were cleared. Preserved reports
and logs remain in place. These local archives live under build and
would be removed by a clean build that deletes that tree.

### P5.8 lighting at fd5adaf

The `light-lookup-h3867axx/` diagnostic compared both complete section
keys and array identity after native cache misses. It found 1,147,702
reusable reads among 1,224,819 on the server writer and 324,942 among
371,890 on other cached maps. These are instrumented counts only.
The selected implementation keeps 256 slots on mutable logical light
writers and private canonical solves. Entries are invalidated on writes,
cleared on native resets and dropped when caching is disabled.
Publication does not copy the mutable cache.

Under `restart/time-focus/light-lookup/`, the 27-section traversal fell
from 6,912 backing reads in `red-junit/` to 27 in `green-junit/`.
All six light table tests passed including full key collisions, reset,
writer edits, disabled views and snapshot isolation. The wider selection
in `wide-junit/` passed 267 tests with zero skips. JAR isolation and
spatial narrowing checks passed. The decompressed 56 Normal and 56
Nether FULL columns in `voxel-comparison-ifovxnzk/` and
`voxel-comparison-tp9oefuj/` exactly matched the respective
`at5isz3c` and `mbid3t6t` control streams for block states,
biomes, block lighting and applicable sky lighting.

`vanilla-parity-kdr5nhkj/` repeated the same 200-pair Nether 8/5
contiguous diagnostic with no source drift and zero generation calls
on reload. Times are milliseconds.

| Generation | Median | p95 | Mean | CPU s | p95 RSS MiB | I/O MiB |
|---|---:|---:|---:|---:|---:|---:|
| UNBOUND fd5adaf | 144.16 | 244.95 | 153.79 | 66.78 | 1156.28 | 4.97 |
| Vanilla | 35.15 | 101.56 | 44.82 | 19.18 | 654.52 | 7.39 |

Reload median/p95/mean measured 34.57/55.29/36.41 against vanilla
0.91/1.38/1.35. UNBOUND's generation and reload times and generation
CPU were lower than the 80a1536 run. However the paired generation p95
gap widened by 4.46 ms and UNBOUND generation p95 RSS rose 122.05 MiB.
These are individual observations with different peers. Repeat on
other profiles and examine allocation and memory before attributing
effects. The subset exited 2. The full matrix, rendered measurements,
steady gameplay and fresh review remain open.

The isolated P5.6 gate at fd5adaf in `run-uplj82qk/` passed 2 cases
on write and 24 on verification, including the harness. The Nether and End occupied
32×32 checksums and shifted views matched. The verification log has
all 32 monster trials. The synthetic generation load produced server
lag warnings, so this result does not establish steady gameplay TPS.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

### P5.8 timing and resource comparison at 2c36368

Timing and resource use now have equal priority. The generation limits
and the full cold, contiguous and rendered requirements remain unchanged.
The following are separate 8/5 contiguous diagnostics with matched 3 GiB
heaps. Timing columns show milliseconds. The Normal row comes from an
aborted run and is retained only for diagnosis.

| Group | Side | Median | p95 | Mean | CPU s | p95 RSS MiB | I/O MiB |
|---|---|---:|---:|---:|---:|---:|---:|
| Normal | UNBOUND | 117.90 | 321.70 | 137.97 | 80.11 | 1100.41 | 5.77 |
| Normal | Vanilla | 58.18 | 136.96 | 68.99 | 30.97 | 767.08 | 10.38 |
| Amplified | UNBOUND | 108.53 | 299.98 | 134.03 | 65.37 | 1056.79 | 5.41 |
| Amplified | Vanilla | 55.30 | 115.40 | 62.48 | 30.15 | 663.34 | 11.68 |

The memory guard stopped `vanilla-parity-jn78utqm/` after 200 Normal
generation pairs and `vanilla-parity-u5cu6lk4/` before usable End pairs.
The Amplified subset in `vanilla-parity-yqq5fl9p/` finished 200 generation
and 200 reload pairs with no source drift or measured reload generation.
Reload median/p95/mean were 34.16/225.93/68.05 vs 1.04/2.72/2.03.
Each profile's ten slowest generation requests came from the 14 requests
with three public noise columns. No requests have been excluded or combined
to obtain a pass.

A separate Amplified JVM recording in `timing-profile-tffnxosm/`
sampled 46.17 MiB per one-column generation request and 186.52 MiB per
three-column request. Reloads over 100 ms accounted for 41 of 200 calls.
The LightStorage.set callback and fastutil queue resizing accounted for
29.5% and 24.0% of sampled allocation respectively on those 41 calls.
The isolated callback probe allocated zero bytes after warmup, so the
server observation needs further investigation. The recorded allocation
weights are estimates of churn, distinct from resident memory.

### P5.8 light queue at 699d5a5

The light writer's two fastutil FIFO queues store position and flag pairs.
On large bursts, reducing capacity during every drain repeatedly copied
the remaining work. Logical writers and private solves now install the
queue only in empty, exact native slots. An oversized buffer is released
when empty. Pending work has no new length limit. Idle array retention
is at most 1,024 longs per queue. Existing nonempty and third-party
queues stay in place.

The warmed drain of 131,072 pairs fell from 4,194,544 bytes to 56 bytes.
See `restart/time-focus/resources/queue-red-junit/` and
`queue-green-junit/`. Interleaved propagation matched native order and
the wider selection in `wide-junit/` passed all 270 tests with no skips.
The production JAR isolation and logical narrowing checks passed.
The 216 decompressed Amplified FULL columns in `voxel-comparison-rnj57kg0/`
matched 2c36368 for blocks, properties, biomes, block light and sky light.

The guard stopped `vanilla-parity-xnr6oecx/` at 325,684 KiB after
200 Amplified generation pairs. There is no paired reload result.

| Partial generation | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---:|---:|---:|---:|---:|---:|
| UNBOUND 699d5a5 | 112.73 | 290.67 | 137.01 | 70.99 | 1174.86 | 5.61 |
| Vanilla | 55.82 | 112.18 | 63.12 | 34.82 | 765.97 | 11.84 |

The next table compares separate instrumented Amplified processes over
200 writes and 200 reloads each. The allocation column sums sampled
weights, including benchmark overhead. GC is total pause time during
the measured window. CPU and RSS are available for generation only.

| Trace suffix | Stage | Allocated MiB | GC ms | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| tffnxosm | Generation before | 11199.5 | 964.94 | 119.24 | 311.61 | 146.12 | 75.77 | 1155.80 |
| km3mgo4s | Generation after | 11000.0 | 636.15 | 118.91 | 293.33 | 143.51 | 69.08 | 1236.83 |
| tffnxosm | Reload before | 3302.3 | 442.55 | 34.60 | 236.35 | 72.84 | — | — |
| km3mgo4s | Reload after | 3082.1 | 389.02 | 33.95 | 219.54 | 68.88 | — | — |

Reload shrink copies accounted for an estimated 287.6 MiB before and
had no samples after. Neither reload invoked generation. Write counts
differed by two private noise and one private biome call. Generation
post-GC median heap use rose from 509.20 to 573.09 MiB and the final
post-GC sample fell from 634.93 to 624.56 MiB. Reduced churn did not
establish lower resident memory. Check live retention over longer runs
and repeat the complete paired matrix. P5.8 remains open.

The isolated P5.6 gate at 699d5a5 in `run-3a2asono/` passed 2 cases
on write and 24 on verification, including the harness. Both Nether and End
occupied checksums and shifted views matched. All 32 monster trials
ran. This check does not clear P5.8 or either human review.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

### P5.8 initialized dark skylight at 0a5997d

D53 now treats equality as a failure for resident RAM. The comparator
test uses the 190th of 200 raw byte readings for each of 16 generation
groups. It checks a one-byte advantage, exact equality and one group
one byte over. All 61 Python tests passed.

The native SKY source domain previously allocated a 2,048-byte payload
for every explicitly dark layer. The new layer preserves the initialized
flags used for column enabling, packet inclusion and saving. The native
writer allocates a private array on first mutation or byte access.
A copy of an untouched layer stays compact. Native clear semantics apply
after clearing. The allocation test for 4,096 created and copied rows
fell from 8,759,440 bytes to 354,744 bytes. See
`restart/time-focus/resources/sky-{red,green}-junit/`.

The regular Java suite passed 910 tests with no skips, including all
272 intended cases. The broader run came from a mistyped local
selection glob. The original count assertion failed after Gradle
succeeded. The independent XML check compared class and test names
and found all 270 previous cases plus the two new ones. See
`restart/time-focus/resources/sky-wide-junit/` and `sky-verified.txt`.
Spatial narrowing and production JAR isolation passed.

The retained-memory runs forced GC for heap inspection with Java native
memory tracking enabled. They give no parity timing.

| Amplified 8/5 run | Live heap at start MiB | After 16 | After 116 | After 216 |
|---|---:|---:|---:|---:|
| retained-memory-n8hlcl__ | 259.8 | 340.6 | 456.1 | 558.8 |
| retained-memory-okvwciuh | 259.7 | 316.4 | 401.4 | 475.3 |

The final live heap fell by 87,485,632 bytes. The second run had
42,850 compact dark layers. Process residency still needs work.
The following are separate unprofiled UNBOUND processes, 16 warmups
and 200 measured Amplified contiguous requests each. Neither can
substitute for the full matched comparison.

| Process | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---:|---:|---:|---:|---:|---:|
| ram-solo-i_mx031u before | 111.15 | 301.52 | 136.67 | 69.40 | 1063.93 | 5.81 |
| ram-solo-giln0ye0 after | 111.82 | 307.91 | 136.51 | 71.56 | 1085.32 | 5.45 |

`sky-validation-kygrlm91/` compares the 216 instrumented FULL columns
with `voxel-comparison-rnj57kg0/after/`. The generation streams matched
byte for byte after decompression. Both separately restarted worlds also
matched across builds for all 216 columns, without regeneration. Within
each build 213 first-generation streams differed from their own first
reload. Inspection found zero block state and biome differences.
Skylight differed at 678,066 positions in 185 chunks and block light at
31,712 positions in 166 chunks. Keep this open until the cause is
established against equivalent neighboring light sources.

In `pinned-layers-fq3blap6/` the diagnostic kept all 216 columns FULL.
Each lifetime was stable for 30 additional ticks. Comparing those final
snapshots still found changes in 193 columns. Skylight was brighter on
reload in 178, including interior columns. Differences concentrated in
the bottom sections of 256-block island groups. Block light changed
in 45 outer columns. These counts overlap. The diagnostic did not prove
which snapshot has correct lighting or identical outer source coverage.

The new matched Amplified 8/5 attempt `vanilla-parity-jy58diny/` stopped
during startup. MemAvailable minus SReclaimable was 326,700 KiB, below
the 327,680 KiB reserve. No timing or resource verdict.

### P5.8 Zig batch comparison

The 216-request Amplified live heap histogram in
`retained-memory-okvwciuh/write/216-heap.txt` showed 397,354 palette
containers and as many lock helpers. A separate diagnostic JVMTI walk
in `array-probe-kfzqxyuy/write/console.log` found 34,047 arrays of 256
longs (70,273,008 bytes). Array length alone cannot establish ownership.

For a measured sample of actual block palettes, see
[the standalone replay](../scripts/ram/README.md). The inputs come from
`layer-probe-1yrp0o01/` and `pinned-layers-fq3blap6/`, each with 23,678
fresh sections and 23,693 reloaded sections. The two reload captures
have identical SHA-256. All 24 processes in `build/ram/compare-OAU3UtoR/`
passed the width, scalar index and checksum checks. Here are medians
across those four inputs at batch size 16.

| Implementation | Median pass ms | p95 pass ms | CPU for 64 passes ms | p95 RSS KiB |
|---|---:|---:|---:|---:|
| Java 17 | 13.918 | 14.949 | 975 | 94,076 |
| Zig 0.17.1 via JNI | 12.378 | 13.222 | 875 | 92,626 |

No observed JNI copies or physical I/O during the warmed measurement.
The default 257-record fixture passed all six configurations in
`build/ram/compare-dohbHqot/`. A 2,047-byte file was rejected.
The first fresh capture had 3,166 one-bit, 5,385 two-bit and 15,127
four-bit sections. These widths could save 9.90 MiB of index data before
headers. The harness still allocates full-width scratch. Integration
would need to preserve mutable array access, palette resizing, copying,
serialization, networking and renderer behavior. No native dependency
ships. This is a CPU comparison for a single operation. GPU performance,
live RAM and parity remain unproven.

### P5.8 host memory reserve

D55 sets a 2 GiB floor. On the Linux test host the supervisor subtracts
SReclaimable from MemAvailable, budgets the peak before admission and
stops at 3 GiB to allow for bursts. It samples at 50 ms intervals.
There is no system-wide page reservation or delegated memory controller
on this host. Use the wrapper only for disposable jobs. It can terminate
its entire child tree, including detached workers.

`restart/time-focus/resources/zig/reserve-integration.log` records
65 Python tests. They include the GC-independent reserve boundary,
missing counters, admission refusal, command exit propagation and a
simulated pressure abort with a detached stopped worker. The paired
Amplified 8/5 server run in `vanilla-parity-113btreq/` reported a
minimum passing sample of 8,535 MiB after the slab deduction. See
`restart/time-focus/resources/zig/guard-paired.log`. This was a
diagnostic run with the pending palette changes and a frozen source
manifest. Both server stages finished without source drift.

### P5.8 palette guards

Yarn 1.20.1 PalettedContainer has three constructors and a private
LockHelper field used in lock and unlock. The original detector includes
a semaphore, a reentrant lock and two synchronizers. A fresh palette now
has a single independent state slot. A successful atomic acquire and
release need no new objects. On collision, publish a native detector
with the owner's permit already acquired. Future calls use this same
detector, including its crash reporting. The shared field marker is
never acquired. Subclasses retain their native helper. Invalid unmatched
unlock on the fast path raises an error. Third-party access to the private
field and mixed renderer installations still need compatibility review.

The original 32,768-detector allocation test failed at 4,194,360 bytes.
The compact path used 524,344 bytes. Two writer threads saw the same
native crash exception, including on a real transformed palette and its
copy. Independent palettes can be held simultaneously. See
`restart/time-focus/resources/zig/guard-{red,green3}-junit/`.

The retained heap comparison used the same forced-GC histogram protocol
as the dark skylight test. The new `retained-memory-7oa_k2zm/` final
histogram had 397,320 PaletteGuard objects and one LockHelper.

| Amplified 8/5 build | Start MiB | After 16 | After 116 | After 216 |
|---|---:|---:|---:|---:|
| Before dark layers | 259.8 | 340.6 | 456.1 | 558.8 |
| Dark layers | 259.7 | 316.4 | 401.4 | 475.3 |
| Dark layers and palette guards | 247.1 | 299.1 | 373.0 | 436.0 |

Each unprofiled fresh process ran 16 warmups and 200 measured contiguous
Amplified requests at 8/5. The repeat reversed the order. The previous
classes came from `sky-validation-kygrlm91/fresh/` for the repeat control.

| Process | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---:|---:|---:|---:|---:|---:|
| ram-solo-giln0ye0 before | 111.82 | 307.91 | 136.51 | 71.56 | 1085.32 | 5.45 |
| ram-solo-u8fxdhk6 after | 108.42 | 292.57 | 133.83 | 64.58 | 918.41 | 5.27 |
| ram-solo-zhi860cm after | 111.04 | 296.33 | 135.23 | 68.54 | 1013.36 | 5.48 |
| ram-solo-ob3vk5tc before | 111.36 | 297.58 | 139.11 | 74.22 | 1043.23 | 5.74 |

The p95 RSS reductions were 166.91 and 29.87 MiB. These single-process
runs do not measure the gap to vanilla. In `guard-validation-lfbog0n3/`
all 216 FULL streams matched the previous build on fresh generation
and all 216 matched on restart. Reload had no generation stage calls.
The same 213 first-generation versus reload differences remain.

The first full test job stopped during the structure-density test.
The D55 replay passed 913 regular Java tests with no skips. The XML
identities cover all 910 preceding cases and three new tests. Minimum
available memory after the slab deduction was 8,332 MiB. See
`restart/time-focus/resources/zig/guard-replay-junit/` and
`guard-replay-reserve.log`. JAR isolation and spatial narrowing passed.
The JAR SHA-256 was
`16ceb00e1bae8e43d6b65b7e112da29de9e15b457512dc3a61cc6b50482e40ed`.

In `vanilla-parity-113btreq/`, both stages completed 16 warmups and
200 alternating pairs with identical frozen inputs to the tested tree.
No generation calls occurred on reload, including during warmup.

| Amplified 8/5 | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---:|---:|---:|---:|---:|---:|
| Vanilla generation | 55.765 | 112.172 | 63.780 | 31.60 | 724.641 | 10.840 |
| UNBOUND generation | 104.876 | 270.198 | 131.994 | 65.34 | 1067.453 | 5.367 |
| Vanilla reload | 0.977 | 1.930 | 1.798 | — | — | — |
| UNBOUND reload | 32.353 | 220.409 | 67.813 | — | — | — |

D53 missed by 342.812 MiB. Median generation and disk I/O met their
thresholds in this group. Mean, p95 and CPU time failed. The diagnostic
exited 2 as expected for one profile and no rendered clients. The full
P5.8 gate and the D43 review remain open.

### P5.6 island atmosphere boundaries

An isolated roof over the first row of a sky group started at level
zero. A native check on that row caused a decrease to consult daylight
from the group below and refill the shaded position to 14. See
`restart/time-focus/resources/zig/floor-red-junit/`. The native SKY
increase, decrease and sparse downward paths now use the same logical
atmosphere boundaries as the source sweep. BLOCK retains native
propagation across those floors. All 24 focused tests passed in
`floor-green-junit/`, including the check and roof removal and
replacement at positive and negative group floors.

The Amplified diagnostic kept each of 216 contiguous FULL columns
resident with a ticket on receipt. In each lifetime it captured the
effective block and sky light after all requests and 30 ticks later.
Both captures agreed within each lifetime. Counts below compare the two
settled snapshots across restart. Columns can differ in both fields.

| Local run | Different SKY | Different BLOCK | Different in either |
|---|---:|---:|---:|
| pinned-layers-fq3blap6 before | 178 | 45 | 193 |
| pinned-layers-25csij1i after | 2 | 45 | 46 |
| pinned-layers-hkebgurc after with identical FULL neighbors | 0 | 0 | 0 |

After the fix all 158 interior columns matched even without forcing
neighbors. The last diagnostic loaded the 66 surrounding columns in
both lifetimes and awaited the native lighting barrier over each 3 by 3
neighborhood. All 216 settled columns matched exactly. At initial
receipt 196 columns still differed between lifetimes in that run.
Do not extend the settled result to first arrival. Capture diagnostics
are excluded from performance results.

P5.6 alone in `run-1a4d65y8/` passed 2 cases on write and 24 on
verification, including the harness. Nether and End each generated 1,000 FULL pairs and
matched the occupied rebase checksum and shifted views. The gate logged
ten server lag warnings across both lifetimes. The largest was 427 ticks
during the Nether generation stress workload. This does not establish
normal-play TPS. Minimum sampled available RAM after slab was 8,163 MiB.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

The D55 admission check refused the subsequent-build comparison
before launch. At 10,424,220 KiB usable, the host was 61,540 KiB short
of the paired 7 GiB peak budget plus 3 GiB for the reserve and headroom.
See `restart/time-focus/resources/zig/floor-paired.log`. The earlier
paired result predates this lighting change.

The single-server `ram-solo-qlpoja_j/` run completed 16 warmups and
200 measured requests at 114.56 ms median, 303.70 ms p95, 137.81 ms
mean, 71.39 s CPU, 1,094.39 MiB p95 RSS and 5.25 MiB I/O.
The higher RSS versus the two previous isolated samples warrants a
repeat. This result cannot establish a causal regression or replace a
matched pair. Source manifests for this run and both post-fix lighting
diagnostics matched the working sources. Both diagnostic reloads had
zero measured generation calls. Production isolation, spatial narrowing
and gate-definition checks passed. The tested build SHA-256 was
`039dd59f0d8158ab5574d171b49f0c196a586cdc77bdc77ecd6aa822e6d4fb92`.

### P5.8 shared palette metadata

The chunk palette Data record now reuses the standard factory and
bit-count pair for local widths. Only exact native EmptyPaletteStorage
instances of size 64 or 4096 are shared. Their only instance field is
the size and native copy returns the same object. Writable indices,
palette entries, registry references, listeners and guards stay per
owner. The table has nine slots and holds no world or registry.

The unmodified build failed the zero-bit identity check. All 34 focused
tests passed after the change, including packet replacement, growth,
private writable words and custom storage. See
`restart/time-focus/resources/zig/metadata-{red2,green}-junit/`.
JAR isolation, spatial narrowing and docs sync passed.

The forced-GC Amplified 8/5 live heap comparison after 216 requests
used `retained-memory-7p1jm_ne/` and `retained-memory-nivjpt2r/`.
DataProvider count fell from 383,247 to 7 and EmptyPaletteStorage
from 284,184 to 2. Total live bytes fell from 457,095,528 to
443,285,696. The timing runs below omit the heap walk. They each ran
16 warmups and 200 measured contiguous requests in a fresh server.

| UNBOUND process | Median ms | p95 ms | Mean ms | CPU s | p95 RSS MiB | I/O MiB |
|---|---:|---:|---:|---:|---:|---:|
| ram-solo-qlpoja_j before | 114.56 | 303.70 | 137.81 | 71.39 | 1094.39 | 5.25 |
| ram-solo-ry84z6rf after | 108.63 | 313.04 | 135.49 | 64.37 | 925.02 | 5.23 |

p95 timing worsened in this sample. The RSS difference exceeds the
13.17 MiB live heap change. Keep the two measurements distinct.
The full matched result remains outstanding.

All 216 settled light fields in `pinned-layers-u2joqin2/` agreed on
restart and with `pinned-layers-hkebgurc/` in both lifetimes with
66 extra neighbors. A fresh four-bit capture differed by one record.
In `metadata-voxel-ttj1pfih/`, isolated servers ran the same classes
with either the previous mixin list from cef3d0d or the new list.
All 216 decoded FULL streams agreed across builds for generation and
all 216 for restart, with no reload generation calls. The supervisor
recorded a minimum 7,881 MiB available after slab on this comparison.

### P5.13 coordinate copy and command dispatch

D58 permits this work alongside the remaining P5.8 validation. The original
`/unbound tp` accepted whole numbers only. A new real dispatch check in
`clipboard-dispatch-et7ujkn3/` failed at `-0.125 81.5 4.25`. The corrected
`clipboard-dispatch-xzg5iwbv/verify-executed.xml` includes the server harness
and `teleportCommandDispatch`. This diagnostic used a fresh world and a
2,304 MiB heap. Permission checks, vanilla relative travel, signed logical
fractions, retained exact thirds, refusal without pending travel and
dimension-qualified copy commands passed. A clipped command, ellipsis
and zero denominator all failed without moving the player.

The inspector now offers exact axis or whole position copies. Save axis
is a separate file action. F3+C hooks Keyboard.processF3 after native debug
restrictions. The write and readback happen on the client thread after
background formatting. The token stores floor and fraction independently.
An incomplete or damaged token must fail decoding. A dimension-qualified
command quotes all arguments so truncation inside the last one is invalid.

In `restart/requirements/clipboard/`, `full-junit/` has 74 focused cases
across 15 suites. These cover compact integers, named chart offsets,
rational fractions, decimal runs around the former 65,536-character
budget, simulated clipboard errors, selection timing, client-thread
publication and application of the keyboard mixin. The remapped JAR
in `tested/` has SHA-256
`49d823c6deb893f2a0f7d484e68a12c893b734fdc5e04f6b99aacde7c17929be`.

P5.13 remains TODO. Verify actual OS clipboard behavior on the rendered
client, stale origin transitions and long paste transport past the
256-character chat limit. Audit the debug block/entity command copies
and all text actions. Test very large descriptor resource use, platform
limits, cross-dimension arrival and persistence after restart. Repeat
performance checks on the combined build. Named chart round trips cannot
supply the independent numerical entry and equality evidence for D46.

### P5.13 inspector paste

The inspector reads the clipboard only after a Paste click. It parses
one canonical axis or the entire quoted Copy XYZ format on a worker.
A single axis replaces the selected component of the inspector snapshot.
Only confirmation starts an upload. No general command dispatcher receives
clipboard input through this route. The server checks the active player,
world, connection and logical teleport permission before granting credit,
on every page and after asynchronous decoding. One credit allows one
page of at most 8,192 payload bytes. Multi-page uploads use a server-owned
temporary file with delete-on-close. No client path is opened.

In `paste-travel-zstuit5o/verify-executed.xml`, the harness and the two
selected tests passed in a fresh 1,920 MiB verification server. The
captured connection delivered real Fabric packets. A guest got no credit,
revocation after one page cancelled a second upload, and the authorized
retry reached the exact negative X and 4,400-digit fractional Z with no
pending travel. `teleportCommandDispatch` passed in that same lifetime.
P5.1 now requires `coordinatePasteTravel`. This diagnostic does not cover
the entire gate or prove recovery after a subsequent restart.

Run `python3 scripts/clipboard/run.py` with Xvfb and xclip on PATH for
an isolated Linux clipboard check. It starts a private authenticated X
server, verifies the socket owner, then opens a hidden GLFW window with
no graphics context. Minecraft's Clipboard writes and reads each value.
A separate xclip process retrieves the selection for comparison and
parsing. In `restart/requirements/paste/x11b-junit/`, all eight selections
matched, including a 70,260-character command and a 70,086-character
single axis. No interactive display or existing save was used.

Source inventory found keyboard F3+C and inspector copy calls, plus a
recall command action that carries no coordinates. Vanilla Keyboard
`copyBlock` and `copyEntity` still format physical F3+I coordinates. The
latter rounds to two decimals. P5.13 remains open for these paths, a
rendered-client run through the controls and network together, platform
failure cases, stale origins, large descriptor memory and disk pressure,
cross-dimension reload and crash recovery. Bounded packets alone do not
bound the clipboard string or the final decoded representation. Remeasure
integrated performance before review.

The same paste evidence directory includes `wide-junit/` with 86 tests
in 19 suites, no failures or skips, and the remapped JAR under `tested/`
with SHA-256
`52de5d94405408f7439ead05cef3d6ac3218683d7fa9a2e5554dbf07afb10330`.
GameTest and review classes compiled. The D55 preflight for the full
P5.1 invocation declined the 4,096 MiB job with 6,582 MiB available
after slab and 7,168 MiB required. See `p51.log`. No full result was
produced. The interactive review build remains separate.

### P5.13 native inspection and rendered clipboard

Keyboard.copyLookAt captures an immutable native position before the
optional NBT request. UNBOUND adds that displacement to the exact
terrain frame origin. The player-only residual is excluded for blocks
and other entities. A newer copy invalidates an outstanding query.
Publication checks the frame, connection, world, player and debug
permissions again. The inspection command quotes the entire action
to prevent executing an accidentally clipped command. Native setblock
and summon receive relative coordinates only after exact projection
and recapture in a loaded frame. Inspector Paste extracts the position
without executing the quoted action.

In `inspect-dispatch-7vvmpzoi/verify-executed.xml`, the three selected
GameTests and harness passed on a verification server. The added
`exactInspectionDispatch` case checks a barrel's facing and lock, a
summoned marker's tag and exact position, no guest placement, no
execution on truncation, and refusal of an unrepresentable fraction,
a remote window, fractional block placement and an unrelated command.
P5.1 now requires this case too.

For a packaged diagnostic use `python3 scripts/clipboard/rendered.py`
with a fresh staged Phase 5 package directory containing the offline
Fabric `launch.json`, exact mod hashes and review helper. It requires
Xvfb and xdotool. The wrapper creates a private X server and checks
the peer credentials. The replay drives native F3+C, F3+I and I,
clicks rendered buttons, cancels an inspection paste, checks axis and
XYZ copies, then confirms a long paste. Both server authority and
client HUD must match before copying the complete command back.
No performance verdict or human acceptance is issued by this launch.

The first rendered run in `package-1voo_0bp/` took about 44 seconds
from confirmation to HUD equality and about 66 seconds to copy back.
The live server stack at 22:55:06 CST was in SafetyEvents.remember,
RecallLocationIndex.add, LogicalProximity.within and exact decimal
multiplication. A separate JUnit reproduction measured 19.785 seconds
inside a single proximity check.

For integral radii through 2^30, the new comparison uses checked local
sector differences. For each absolute difference of block floors d, the
absolute coordinate difference is strictly less than d + 1 and strictly
greater than d - 1. Reject if any d exceeds the radius. Accept if the
sum of the three squared upper bounds is at most the squared radius.
For unresolved local differences with terminating scales up to 8,192,
multiply exact BigDecimals without rounding. Larger scales and explicit
ratios keep the general exact path. Those thresholds select algorithms
and impose no coordinate limits. The remaining general path can still
be expensive near boundaries.

The repeat in `package-e900yez9/` used the same 1,600 MiB heap and the
same 70,162-character command. Confirmation at 22:59:55 CST, HUD match,
server check and exact copy back by 22:59:57. These logs resolve whole
seconds. Peak sampled client high-water RSS was 1,581,868 KiB. The
13.589-second setup lag warning preceded confirmation. Both packages
used Sodium 0.5.13 and Iris 1.7.6, Mesa llvmpipe for rendering and
the AMD terrain compute path. Offline account authentication and
the flite narrator library were unavailable. Both clients shut down
normally and saved all dimensions.

Under `restart/requirements/debug-copy/`, `proximity-junit/` passed
105 tests in 24 suites. The grounded regression took 0.011 seconds
including setup. Signed sector crossings and a sphere test differing
only in the 4,400th digit passed. The JAR in `proximity-tested/` and
the second client have SHA-256
`71d3633d9c40e8a15ed82be75c939ad4d2869c1e55b19d86ce55da51cd765c52`.
P5.13 still needs rendered entity and local-data shortcuts, client
disconnect and stale-origin transitions, additional platform limits,
multiplayer and restart checks. The server marker case verifies action
execution separately. Client inspection uses the observed entity pose,
which does not prove server-authoritative residuals for other players.

### Connection ownership and exact clipboard transfer

P5.2 now requires eight suites. The player UUID previously selected
the server's origin stream. A reconnect in the same frame could reuse
a completed transfer, and a delayed disconnect could remove a newer
one. Each live play handler now owns its sender and page credits.
Disconnect retires only that handler. The client checks ownership and
transfer ID before submitting a page and again before acknowledging
it. New origin announcements invalidate the old position immediately.
Pending F3+C and inspector copies, paste confirmation and upload replies
must still belong to the captured view or live connection.

Evidence in `build/gates/phase5/restart/requirements/connections/`:

- On a JVM with three active processors, the reconnect test with a
  multi-page residual timed out before reading the first page.
  `dump.log` recorded both common pool workers blocked on full sender
  pipes. The blocking writers now use Minecraft's cached I/O executor
  and closing the sender wakes the pipe. The page size stays at 8 KiB.
  The same 10-second check passed in `independent-junit/` (0.792 s)
  and `pipeline-junit/` (0.093 s).
- `pipeline-junit/` passed 65 tests in 19 suites. One drives the real
  HUD receiver, clipboard formatter and parser, sender and server upload
  codec with a command longer than 65,536 characters. The selected
  position contains signed physical displacements, a long fractional
  residual, googolplex and a TREE chart offset. An old copy finishing
  after disconnect cannot overwrite the newer text. The test uses
  controlled executors, in-memory clipboard callbacks and connection
  tokens. It does not run a real reconnect or prove numerical chart entry.
- `verify.log` records 90 Python tests and static checks. The production
  JAR SHA-256 is
  `2b5eb6e6a1e71d4ff8fdc0ee521f1254be15369d0b2bde2ace099da02fe62ae3`.
  Revalidate the packaged client, real disconnects, restart, stalled
  peer resource costs and D34 before accepting P5.13.

### Regular suite after HUD and arena changes

At `320d1fc`, `connections/all-gpu-junit/` passed 968 tests in 205
suites with no skips. `connections/all-gpu.log` records the AMD Custom
GPU 0405 (RADV VANGOGH) for four native base-noise checks and one
terrain grid check. The 10,000-boundary test included 628 corners and
found no field or reconstructed surface disagreements. The run took
11m 59s with one 512 MiB test worker, a 256 MiB Gradle heap and three
active processors per JVM. D55 minimum after slab was 3,836 MiB.
The regular suite excludes the separate slow tests and server lifetimes.

The combined P5.6 writer in `run-2swzifwt/gametest-wkbssstf/` archived
the harness, dimension baseline, mineshaft and registered patch.
The verifier never started. The D55 check after Gradle export found
5,008,716 KiB available after slab against 5,111,808 KiB required.
Do not use the partial run to approve the branch or to report parity.

### P5.13 standalone axis clipping

The old writer detected truncation during readback, but the inspector
could still use the resulting shorter decimal. In `axis-red-junit/` a
simulated clipboard kept 80 from 80.5. The writer now includes both
quotes on standalone axes. The existing XYZ and inspection commands
keep their original grammar. Legacy bare arguments are still accepted.
The new protection covers loss of a suffix. It cannot detect arbitrary
edits to an otherwise valid decimal or recover missing legacy digits.

Evidence under `build/gates/phase5/restart/requirements/connections/`

- `axis-final-junit/` passed 67 tests across 19 suites with zero skips.
  Six sample axes include signed fractions, a rational, an integer,
  a shifted googolplex and a shifted TREE(3) descriptor. Each complete
  argument round-tripped through both the raw parser and Brigadier.
  The inspector replaced only the selected axis. Every nonempty proper
  prefix of those six copies failed all three readers.
- `axis-private-cut-junit/` used Minecraft Clipboard on an authenticated
  private Xvfb display. A deliberately clipped write left `"81` in the
  X selection. An independent xclip process read it and Paste refused it.
  All eight intact selections matched, including a 70,088-character axis
  and a 70,260-character command. Additional prefix checks covered cuts
  around chat and export lengths on the long axis. Clipping was injected
  before GLFW, not caused by an observed X11 limit. This run used
  `compact-x11.sh` with 256 MiB Gradle and 384 MiB test heaps under a
  1,792 MiB D55 job guard. The minimum after slab was 4,048 MiB.
- `axis-tested/` holds the remapped production JAR with SHA-256
  `09236395fdf7accff673f9313914badfdd47d791fcc2a3c2a7dc206af30746ae`.
  This is build evidence. The expanded server test and packaged replay
  compiled but still require execution. Check player immobility on a
  clipped argument and arrival on a complete argument in P5.1. In the
  packaged replay, confirm an X-only replacement, compare the HUD and
  server with the new point, then copy the original long Z back. Rerun
  the combined tests and performance measurements before D43.

### Isolated gameplay heap and D55

`UNBOUND_PARITY_LOW_MEMORY=1 UNBOUND_COMPACT_GAMETEST=1` opts isolated
GameTest JVMs into a 1,920 MiB maximum, including the D35 single sessions.
The default is still 3 GiB. Keep the same methods, worlds, restart order,
tick limits and filtered report checks. P5.8 never uses this heap override.
The wrapper retains both the original export and each executed command.
On Linux the compact mode waits for the exact exporter PID to exit before
a fresh server admission check. The 3,200 MiB job budget includes 1,280 MiB
outside the game heap. Keep the 3,072 MiB D55 reserve including burst
headroom and supervise the whole command through shutdown.

```sh
export UNBOUND_PARITY_LOW_MEMORY=1 UNBOUND_COMPACT_GAMETEST=1 MALLOC_ARENA_MAX=2
export JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=4
export UNBOUND_GRADLE_ARGS="--offline --max-workers=1 -Dorg.gradle.jvmargs=-Xmx512m"
python3 scripts/memory_reserve.py --peak-mib 3200 -- python3 scripts/gate.py 5 --only P5.1
```

For P5.9 use the same settings and replace `--only P5.1` with
`--only P5.9`. Keep the outer supervisor in place during export and JVM
shutdown. The isolated runner checks the server budget before export
and again before starting the server. Count the selected heap plus
1,280 MiB, including when using the full 3 GiB heap. A D55 abort
ends the batch without trying another save. Retain all previous logs.

The D35 driver calls the Gradle helper directly. It must reject compact
mode without isolation. Each single-session export must select one
method. The two googolplex walks require that exact selector at bootstrap
to load the intended worlds. Compare the exported phase, selector and
report path to the request before changing the heap. Reject conflicting
arguments and parity launches. Run the three single sessions and three
write/verify pairs in six isolated saves, checking all nine reports.

On 2026-12-23 inspection of all nine archived `d35-fokjol34/` commands
found that the old compact filter at `bbda7b1` excluded the single
sessions for signed, googolplex and cold googolplex portal walking.
The older results used the standard heap. See
`restart/requirements/connections/d35-compact/archive-phases.json`.
This is a comparison of archived arguments only. D55 refused the new
runner tests in `red.log` and `runner.log`. The later run at `54450aa`
passed all 113 Python tests, including the single-session selector checks,
in `restart/requirements/connections/resume-54450aa/python.log`. Keep the
nine actual P5.9 lifetimes separate from this launcher result.

The first compact run lost admission while Gradle was exiting. In
`run-gx1wk42_/` recovery left the player far from sector zero and two
travel checks observed a transfer in progress. Establish the command
fixture with a real absolute trip. Wait for the original dimension,
an idle frame and a clear travel journal in both cases. Preserve the
exact destination and credit assertions. The repeat in `run-q5d63hcd/`
passed both lifetimes, including the paste from the remote starting
frame and a native inspection dispatch. The minimum available memory
after slab was 4,917 MiB. P5.2 also passed against the focused JUnit run.

P5.5 in `run-mk_urc6_/` passed the three JUnit suites. D55 refused
the verifying server after export, 42,324 KiB below admission. Both
native recall checks still need a complete repeat on this build.

For the smaller isolated profile also set
`UNBOUND_GAMETEST_HEAP_MIB=1536` and use a 2,816 MiB job estimate.
The actual maximum Java heap and the admission budget both decrease
by 384 MiB. Keep 1,280 MiB of non-heap allowance and the 3,072 MiB
system and burst reserve unchanged. The runner records the executed
command separately from the unmodified export and rejects other heap
values. Neither setting applies to client benchmarks.

On the fresh 1,536 MiB run `run-_ooeqkg_/`, P5.5 passed both lifetimes.
The archived verifier executed the boot harness, `voidPolicy` and
`namedChartSafeGroundAndRecall`. The minimum after slab was 5,274 MiB.
This is gameplay evidence only. No resource parity result follows.

### P5.13 native placement and stale HUD views

A reconnect check alone missed native corrections and respawns. In the
pinned 1.20.1 sources, `ServerPlayNetworkHandler.requestTeleport` sends
a position/look packet. `PlayerManager.respawnPlayer` can keep the old
play handler. A pending inspection or copy can therefore outlive its
view even when the connection, dimension and physical pose compare equal.

Under `build/gates/phase5/restart/requirements/connections/placement/`,
`baseline-2/result.log` reproduces four failures in 16 tests with no-op
placement hooks. `first/result.log` passes those 16 by retiring the
whole stream. That repair made every repeated correction proportional
to the encoded origin size.

The server now sends a negotiated invalidation before native placement
on its ordered play connection. A matching client hides the origin,
frame and pose immediately. Respawn or missing final credit discards
the transfer. For a correction after the last acknowledgement, the
client can hold the immutable coordinates privately. To publish them
again the server must match both the frame and bound origin, then send
a fresh pose under the replacement ID. New view objects prevent old
clipboard and inspection callbacks from becoming valid again. A changed
binding starts a new stream. Late credits and stale invalidations are
scoped to their handler and transfer.

The payload probe serializes the local pose, pages, acknowledgements and
invalidation using the packet codecs. It repeats two identical corrections
after acknowledging the initial origin. The extended case uses
`10^(10^100)`, a negative fraction with 4,400 digits and `TREE(3)-2`.
These counts exclude framing and vanilla packets. They compare two
repairs, and establish neither network latency nor D34 performance.

| Origin | Initial payload | First repair per correction | Reuse per correction |
|---|---:|---:|---:|
| Zero | 186 bytes | 202 bytes, one page | 72 bytes, no pages |
| Extended | 53,290 bytes | 53,306 bytes, seven pages | 72 bytes, no pages |

`volume-before.log` and `private-small.log` contain the measured byte
counts. In the latter both diagnostics passed on a private authenticated
X11 display. A separate reader recovered the intervening text after a
delayed copy was rejected on the same handler, then the 70,325-character
entity inspection command. The parser recovered the exact destination,
and the old native NBT position was absent. The test constructs the
inspection action without a live entity or keypress.

`resumed.log` and `final-remap.log` record successful compilation of the
test, game test and review sources and production remapping. The JAR in
`final-build/` has SHA-256
`cff7b94791e7c5f3d6c9dcd32249aa3e1389088bf7c179dc4fdd880836c87ab8`.
Its refmap targets `method_14369`. The transformed development class
in `handler.txt` invokes the placement hook before `ClientConnection.send`
in the two-argument overload. `final-affected.log` passed all 101 tests
across 19 suites on a 256 MiB Java heap. The two separate diagnostics
used an 80 MiB heap. Neither run is a full phase gate.

Rerun P5.1, P5.2, P5.6 and the performance matrix. Exercise actual
F3+I entity inspection, repeated corrections, respawn and reconnect
on packaged clients with independent players. Off-thread placement
sends trigger a warning and schedule retirement on the server thread,
which cannot guarantee packet order. Direct connection sends that
bypass the play handler and peers without the negotiated channel also
lack this guarantee. Keep these compatibility cases open.

### P5.2 temporary HUD storage and receive timing

Under `build/gates/phase5/restart/requirements/connections/transient/`,
`red/result.log` shows four failures in 23 tests at c84e587. A partial
transfer whose next ID referred to an unrelated test record deleted that
record on cancellation. Two receivers sharing the same wire IDs collided.
A corrupted page prevented cleanup of both pages. Even a malformed
single packet created the spool directory. Production already keeps
HUD scratch space separate from world saves. These were isolated
storage fixtures, with no evidence of a lost player save.

The receiver now decodes complete packets directly on its serial worker.
Both paths use the same exact descriptor reader and reject trailing bytes.
A longer transfer uses a private temporary directory with bounded pages,
exclusive creation, checksums and the existing chain reader. Completion
and cancellation delete its own pages without following the chain.
A client process killed mid-transfer can leave scratch files. A later
transfer gets a different directory. It cannot resume a stale view.
The durable address writer still forces the file before publication
and the directory after the move. No save format changed.

`ReceiveProbe.java` timed only the receiver, from its first input page
to the decoded origin. Each JVM used a 128 MiB heap, two processors,
four warmups and 32 measured transfers per input with exact equality
checked each time. The extended origin used `10^(10^100)`, a negative
4,400-digit fraction and `TREE(3)-2`. The second comparison reversed
the JVM order. Times are in milliseconds.

| Input | Old median / p95 | New median / p95 | Old repeat median / p95 | New repeat median / p95 |
|---|---:|---:|---:|---:|
| 80 bytes, one packet | 9.894 / 11.555 | 0.060 / 0.088 | 9.770 / 12.016 | 0.052 / 0.073 |
| 52,685 bytes, seven packets | 63.852 / 70.856 | 4.618 / 9.320 | 66.713 / 75.573 | 3.970 / 9.888 |

See `old/`, `new/`, `new-repeat/` and `old-repeat/` for the untraced runs.
Separate syscall traces in `old-trace/` and `new-trace/` include warmups.
Across 36 receives per input, the small case dropped from 72 fsync calls
to zero and created no files. The extended case dropped from 504 fsync
calls to zero, still writing 252 temporary pages. This measures neither
chunk generation nor end-to-end frame time, memory or D34 disk parity.

`isolated/result.log` passed 23 tests after the fix. The wider standalone
run in `affected.log` passed 176 tests in 27 suites. `classes.log` and
`remap.log` cover the Gradle builds. The production JAR in `build/` has
SHA-256 `db22a4c5dd018f2bb3fb06543c268f08b52e9630f5337cd921c1a1f17b2c6eb8`.
In `reopen.log` it read an eight-page, 57,585-byte fixture from the
preceding production JAR in `../placement/final-build/`, then that JAR
read a new fixture in reverse. The four separate JVMs verified the bytes
and EOF. Each writer made 16 successful fsync calls and eight renames
(`write-old-durable.trace`, `write-new-durable.trace`).

The Gradle rerun in `fresh-junit/` passed 83 tests in 16 suites without
skips. It used a 128 MiB Gradle heap, a 224 MiB test heap and one worker.
D55 recorded a minimum 3,522 MiB after slab. These tests overlap the
standalone run. `fresh-gate.log` records `python3 scripts/gate.py 5 --only P5.2`
against those XML files. The nine required suites passed. The other
results include P5.1 unit prerequisites only. Live server verification
and the full gate remain open.

The authenticated private X11 replay on the rebuilt classes passed both
diagnostics in `../placement/transient-copy.log`, including independent
readback of the 70,325-character inspection command, stale write rejection
and both repeated corrections at 72 bytes each.

`../transient-static.log` passed the seven static and packaging checks
and 92 Python tests. `server-admission.log` recorded 4,075 MiB after slab
against 4,992 MiB required for the 640 MiB GameTest heap with the full
1,280 MiB native allowance and D55 reserve. No live server was launched.

### P5.13 inspection write order

The December 23 replay held the first F3+I result between formatting
and the client write. After another selection the old text was still
published. The second copy was rejected as busy. See `before.log` under
`build/gates/phase5/restart/requirements/connections/inspection/` for
the failure and the following files there for the repair.

- A ticket now spans selection, NBT reply, formatting and publication.
  Before the native write the client rechecks world, connection, player,
  frame identity, permissions and the selected block state or entity
  binding. Moving the same entity keeps its sampled position. Removal
  or reuse of its network ID invalidates the copy. No target or world
  access runs in the formatter.
- One formatter runs at a time. There is one waiting slot. New inspections
  retire old inspection tickets and drop superseded waiting work. An
  accepted direct copy also retires outstanding inspections. Repeated direct
  copies still report busy while another direct copy is active.
- `combined.log` built the production JAR and the review, GameTest and
  test classes offline. The JAR SHA-256 was
  `8b981818a9daf013b227b994c76fac96faf6787c08d19ff840742e835f94fd40`.
  The build used 430,860 KiB peak child RSS and D55 recorded at least
  3,275 MiB available after slab. M4 passed in `M4.log`.
- `affected.log` passed 53 JUnit Platform cases across 13 suites, including
  the nine P5.2 suites, three parser suites and PagedValueStoreTest.
  This includes 500 replacements, direct copy during inspection, target
  invalidation, failed executors and retry. This standalone execution
  does not refresh the Gradle XML used by the P5.2 gate.
- `final-native.log` used Minecraft's clipboard, a hidden GLFW window on
  a private Xvfb server and independent xclip reads. The delayed block
  write left the intervening text intact, then the 70,325-character
  entity inspection parsed back to the exact target. This test injects
  the inspection data. It does not exercise a live server reply.
- The packaged replay now spawns a stationary armor stand at three
  fractional coordinates within survival reach. Disjoint command tags
  distinguish the F3+I server query from the Shift+F3+I client snapshot.
  The replay checks exact coordinates, reads the quoted summon argument
  with Brigadier, parses its SNBT and checks for leaked Pos, Dimension
  and UUID fields. It removes only the fixture on the server before
  continuing with cancellation, long paste and axis replacement.
  `replay.log` checked the verifier against synthetic valid and invalid
  results. The launcher requires the complete matching console and file
  receipts for both inspection routes and both long copies.

D55 declined the integrated client and GameTest preflights in
`admission.log` with 3,647 MiB available after slab. They require
6,400 and 4,992 MiB respectively. Run the expanded packaged replay
on a fresh disposable world when admitted. Live entity, block replacement,
native correction, permission and reconnect coverage remains open.
The previous block-only result cannot verify these changes. The full
P5.13 gate and post-integration performance comparison remain pending.

The seven repository checks and all 94 Python tests passed in
`connections/inspection-final.log`. The two added launcher tests reject
a block-only or mismatched receipt and a shortened paste. The targeted
P5.13 invocation still reports TODO in `inspection/P5.13.log`.

### P5.13 inspection text filters

F3+I preserves the original native SNBT inside the final quoted action.
Minecraft 1.20.1's NbtString.escape quotes literal backslashes and delimiters
but leaves control characters in the value. Clipboard.setClipboard writes
NUL-terminated UTF-8. TextFieldWidget.write strips invalid characters and
ChatScreen.normalize folds whitespace before the chat length check.

InspectionText now escapes only affected UTF-16 units in quoted SNBT
strings, including keys, before applying outer Brigadier quoting. Ordinary
text and valid supplementary characters retain their original spelling.
A literal backslash is already escaped in SNBT and consumed as a pair.
An escape can restore a filtered character or an additional space. It
cannot introduce a quote, backslash, identifier, coordinate or operation.
The inspector validates the argument and returns only the exact position.
The command handler decodes it after permission and frame checks, then
requires exact projection and recapture before invoking vanilla. Long
copies still require the inspector for position-only paste. Vanilla's
chat limit is unchanged.

Evidence under `build/gates/phase5/restart/requirements/connections/inspection-text/`

- `fixed.log` passed 18 tests after the regressions in `before.log` and
  `unsafe.log`. They cover the original failure, literal escapes, mixed
  quotes, malformed input, every clipped prefix of a signed symbolic
  inspection, permission-independent parsing and stale selections.
- `argument.log` passed InspectionArgumentTest. In 256 batches, it
  passed each of the 65,536 UTF-16 code units through block and entity
  inspection. It independently checked UTF-8, native character filtering,
  whitespace normalization, coordinate paste, Brigadier string parsing,
  the Minecraft block argument parser and the summon NBT parser. These
  batches deliberately exceed chat length. They check the filters and
  parsers independently of actual chat delivery.
- `native.log` passed the isolated X11 test. Independent xclip reads of
  the 186- and 70,365-character inspections recovered the complete label
  and exact logical position. The old 70,325-character race case still
  passed. This is a private GLFW clipboard test without a rendered world.
- `combined.log` built the production JAR, GameTest, review and test
  classes. Peak child RSS was 425,180 KiB and the minimum D55 sample
  was 3,235 MiB after slab. The remapped production SHA-256 was
  `cde27dd19386c0e895aba58f780737d95316bb650fd1068cffdc01db96605e47`.
  `test-compile.log` additionally compiled the exhaustive argument test.
- The server fixture checks the changed barrel lock and refusal of
  an escaped quotation mark. The packaged client checks distinct server
  and local tags containing filtered characters. Neither new live replay
  ran. D55 found 3,600 MiB after slab in `admission.log`, below the
  respective 4,992 and 6,400 MiB launch requirements.

#### P5.2 evidence after the filter repair

P5.2 now requires InspectionArgumentTest and InspectionCoordinateTest
alongside the previous nine suites. With `UNBOUND_REQUIRE_GPU=1`,
`runtime-export-light.log` recorded the project's Gradle test runtime,
classes, working directory and filters. The classpath matched the earlier
standalone runs byte for byte. After Gradle workers exceeded the available
budget, two sequential JUnit Platform launches ran the compiled classes
using this runtime and the matching 1.10.2 JUnit Platform reporting module.
No build or runtime dependency was added to the mod.

In `inspection-text/`, `hud.log` passed 56 cases and `parsers.log`
passed one. `verify.log` shows all 14 suite names and 57 unique tests.
The three extra suites cover exact text, inspector paste and paged
storage. The reports in `hud-xml/` and `parsers-xml/` were produced by
JUnit's LegacyXmlReportGeneratingListener. The previous reports are in
`archived-gradle-xml/`. The gate input contains only the two fresh,
byte-identical copies of the JUnit XML. P5.2 and M4 passed separately.
These are targeted results. The full phase, P5.13, native server
dispatch, packaged replay and performance revalidation are still open.

### P5.13 paste view ownership

A confirmation belongs to one completed logical HUD view. On ordinary
walking the pose changes but the HUD still has the same view ID. A native
correction retires that ID even if the connection, world, frame, binding
and numerical pose are all unchanged. Respawn, another frame or a new
residual binding also invalidates the old view. These changes must take
effect before starting travel from any delayed paste.

The inspector captures the view with the paste selection. The client
checks it again on confirmation, on credits, after asynchronous page
reads and at the end of the tick. The server accepts START only after
the last HUD page has been acknowledged and a matching pose published.
It checks the session on each tick, before accepting a page and again on
the server thread after decoding. An expired or rejected session cannot
issue credit or call TeleportCommand.travel. A closed session drops any
late callback, including when a new upload reuses its transfer ID.

Both sides must support `unbound:coordinate_paste_v2`. START now carries
the upload UUID and the HUD view UUID. This adds 16 bytes per confirmed
paste. PAGE, CANCEL and the server's single-page credits retain their
payloads. No packet is added to walking. The v1 development channel
could not identify a stale confirmation. Mixed builds do not negotiate
paste and show an unsupported-version message. Copy, chat commands and
stored coordinates do not change. The 5.7.8 prerelease did not include
the paste channel.

Evidence under `build/gates/phase5/restart/requirements/connections/paste-lifetime/`

- `before.log` reproduced delivery across the old view boundary using the
  previous upload decoder and HUD streams with a delayed callback. The
  test held the remaining authorization conditions constant. No live
  server was involved.
- `expanded.log` passed 19 tests. The session fixture holds the final
  multi-page result until after the correction. It checks a second
  connection, a delayed START, the replacement pose, ordinary movement
  and exact retry. It also covers idle expiry at the 30-second boundary
  with a controlled clock, revocation, connection retirement, explicit
  cancellation, replay and a late worker on a reused transfer ID.
- The P5.1 coordinatePasteTravel fixture now acknowledges HUD pages,
  sends a same-pose native correction while a credit is outstanding,
  checks refusal of both a stale page and delayed START, then retries
  with the new view. Its earlier guest and permission cases remain.
  `compile.log` compiled the production, GameTest, review and test classes.
  The minimum D55 sample was 3,155 MiB after slab.
- `remap224.log` completed the separate remap after the 184 MiB attempt
  failed. The JAR passed ZIP verification and contains the versioned START
  payload, client and paste session. Production SHA-256 from `digest.log`
  is `1a62c2459883fbcc3c84c16e7361f9db6e4a445748fb73023730db2f12267f2a`.
- `admission.log` recorded 3,548 MiB after slab against 4,992 MiB for
  the server and 6,400 MiB for the packaged client. P5.1 later passed
  the server fixture in `run-pqn_2s6w/`. Packaged v2 Fabric exchange,
  client correction, cross-dimension restart and performance remain open.
- `hud.log`, `parsers.log` and `verify.log` cover all 12 P5.2 suites
  plus three clipboard and storage suites. All 62 unique cases passed.
  As in the [previous run](#p52-evidence-after-the-filter-repair), the
  JUnit Platform reporter used the project's compiled classes and test
  runtime. P5.2 passed against the two fresh, unedited XML files.

### Checkerboard walk clearance

At `51d50fd`, 161 standalone Java tests across 29 suites passed with no
skips or aborts. See `build/gates/phase5/restart/requirements/connections/resume-54450aa/travel-51d50fd.log`.
The isolated gates read a byte-identical copy of the XML in
`travel-51d50fd-xml/`. P5.2 passed in `run-vgmocxuy/`. The first P5.1
writer failed after exact arrival in `run-d9lxxyk6/`. The isolated
`board-path-red` probe reproduced a collision during the native move.

Minecraft 1.20.1 Yarn sources define the standing dimensions in
`PlayerEntity` line 140 and center the footprint in `EntityDimensions.getBoxAt`
lines 24–27. `Entity.move` line 928 resolves movement against collisions.
The test walks from physical (−1, 80, 8) to (0, 80, 8). Its swept box
extends from approximately −1.3 to 0.3 in X and 7.7 to 8.3 in Z.
The earlier two-column test path left four intersecting columns untouched.
Use `BlockPos.stream` over the swept standing box after both FULL and
biome checks. Verify the live player's path with `isSpaceEmpty` before
the original native move. Production teleportation and terrain are unchanged.

The 768 MiB run in `run-a0oxtp20/` completed the corrected walk but
exhausted the Java heap while saving a later world. The repeat in
`run-pqn_2s6w/` with an 896 MiB gameplay heap passed P5.1 in both
lifetimes. The filtered writer and verifier reports contain 9 and 18
executed cases respectively, including a boot check in each. All eight
compact worlds recorded and reopened their logical frame, edited block
and exact player position. They include the parent and child, short
noise, both checkerboards and custom flat terrain. The verifier also
passed both command paths, coordinate paste, direct inspection, named
chart movement and interruptions before and after frame commit.
This proves the selected walks within their prepared frames. General
numerical entry into symbolic coordinates remains open under P5.11.

The D55 minimum after slab was 4,058 MiB. The largest server lag warnings
were 83,298 ms during the writer and 2,369 ms during verification.
These synthetic workloads include synchronous FULL and save operations.
Investigate retained and queued save memory separately from normal-play
TPS. The replay cannot establish either TPS or vanilla parity.

### D35 server replay at 2547722

P5.9 passed on December 23. See `build/gates/phase5/run-in637bi9/P5_9.log`
and `build/gates/phase5/d35-7678uerc/`. Each of the nine executed commands
used the requested phase and exactly one named fixture. Each filtered
report contained its own fixture once and a boot check. Six separate
saves were used. The three write/verify pairs reopened their own saves.
The 768 MiB isolated gameplay heap ran under the 2,048 MiB job budget,
with a minimum 4,000 MiB after slab. This is separate from P5.8.

- Near and far portal walks on both signs reused existing apertures.
  The prepared and cold googolplex walks used survival ignition and
  exact bidirectional scaling. These tests start in selected frames and
  cannot prove P5.11 numerical entry.
- Native login, return and a second save preserved the portal residual.
- Both Normal and Amplified sky fixtures reopened the saved player,
  roof, emitter and light in a separate process.

### Missed inspections and replaced block entities

At `cf3501e`, all 1,080 regular Java cases passed with physical GPU
coverage, including 10,000 distinct boundaries. See
`build/gates/phase5/restart/requirements/connections/resume-54450aa/cf3501e-regular.log`.
That run preceded the following fix.

The native F3+I hook now starts a new selection even if the crosshair
misses or is absent. It retires old queries and queued native writes.
For a block with data, the client captures the actual block entity and
checks its identity and removal flag as well as the block state at
reply and publication. This leaves the client's original entity position
intact when the same entity moves. No additional polling runs while walking.

Evidence in `resume-54450aa/inspection-binding/`

- `red-test.log` exercised the extracted previous predicates. Both new
  cases failed. The first attempt in `red.log` also needed a Minecraft
  registry bootstrap for the independent chest test.
- `green.log` passed all 163 focused Java tests. P5.2 passed against the
  unchanged standalone XML in `run-xzqc5u1v/`. The headless X11 replay
  in `private-native.log` saw the original selection after the miss,
  and parsed independent clipboard reads up to 70,365 characters.
  This replay injects the hit results and uses a real native clipboard.
  The first launch in `private.log` lacked Xvfb on PATH. The repeat
  used the isolated X11 tools in `restart/requirements/paste/usr/bin/`.
- Gradle built the release JAR with SHA-256
  `02bb8609734c1d0d2af6c01e95c534dfe29ed64a8e4c9c630600b504e2b51c23`.
  Packaging checks passed. The 5.7.8 storage fixture reopened in both
  reader processes in `packaged-storage-13yie0ee/`.
- Repeat target replacement, reconnect, paste and corrections through
  the rendered client. The packaged diagnostic needs D55 admission.
  No P5.13 pass or performance verdict follows from the isolated checks.

### P5.5 at 512 MiB

For small isolated GameTests, set `UNBOUND_GAMETEST_HEAP_MIB=512` with
[the isolated launch](#isolated-gameplay-heap-and-d55) and a 1,792 MiB
job budget. The same 1,280 MiB non-heap allowance and 3,072 MiB system
reserve with burst headroom apply. No change to P5.8 or client settings.
In `run-7i7sfru4/` both lifetimes passed, including the void policy and
named-chart recall. Minimum after slab was 4,177 MiB. All 113 Python
tests passed in `connections/resume-54450aa/compact/512-green.log`.
Admission covers the selected process size. It cannot guarantee a
sufficient Java heap for other workloads.

### P5.3 native respawn and chunk completion

The failed verifier in `run-mqly9gum/` reached native player construction
inside the landing task. In the pinned 1.20.1 Yarn sources,
`ThreadExecutor.execute` may run its argument immediately on the server
thread. `PlayerManager.respawnPlayer` constructs a `ServerPlayerEntity`,
whose spawn search can wait for a chunk. The two dumps show this wait
nested inside the chunk task. The tick loop could no longer advance.

Queue both initial travel and its continuation on the existing end-of-tick
snapshot. Check cancellation and current player identity when draining.
Resolve the original logical anchor in the current frame without sampling
the player's later position or using an inexact spawn placeholder. Keep
anchor charge consumption in native respawn. Complete the future after
clearing native projection guards. Cancel pending futures at server stop.
The bed and recovery-compass fixtures check that their futures cannot
finish while the test server is pumping its native task queue.

In `connections/resume-54450aa/compact/respawn-green.log`, 171 focused
JUnit cases passed. The remapped JAR under `respawn-recheck/` passed the
palette, density and shipping checks. In `packaged-storage-jn91emdr/`
the 5.7.8 fixture reopened all 36 records twice with all 91 original
and 93 copied file hashes unchanged. These checks cover storage and
projection separately from the live server replay.

#### Isolated 512 MiB servers with capped JVM pools

The regular 512 MiB launch still requests 1,792 MiB. With the additional
`UNBOUND_GAMETEST_NATIVE_LIMITS=1` option, use the following command for
a small isolated gameplay replay. Keep the same phase filters and world
sets. The runner rejects mismatched exports and waits for Gradle to exit
before admitting each game process.

```sh
export UNBOUND_PARITY_LOW_MEMORY=1 UNBOUND_COMPACT_GAMETEST=1
export UNBOUND_GAMETEST_HEAP_MIB=512 UNBOUND_GAMETEST_NATIVE_LIMITS=1
export MALLOC_ARENA_MAX=2 JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=4
export UNBOUND_GRADLE_ARGS="--offline --max-workers=1 -Dorg.gradle.jvmargs=-Xmx320m"
python3 scripts/memory_reserve.py --peak-mib 1536 -- python3 scripts/gate.py 5 --only P5.3
```

The exported Java command keeps its original copy. The executed one caps
direct buffers at 128 MiB, metaspace at 256 MiB and compiled code at
96 MiB. The 1,536 MiB job estimate allows another 544 MiB above those
pools and the heap for other resident memory including supervision.
This is an estimate for these isolated jobs, not a hard RSS limit. D55
still requires 3,072 MiB after slab in addition to the job budget.
No benchmark uses these overrides.

The first limited run `run-71n_5sra/` completed both respawns.
The supervisor's minimum after slab was 3,960 MiB. Sampled aggregate
resident memory peaked at 873 MiB from early writer startup through
verifier shutdown (`compact/p53-respawn-rss.tsv`). Sampling began after
the first export. The gate failed on the legacy fixture below. The new
profile's admission, archived flags and rejection paths are covered in
`compact/limited-green.log` with all 114 Python tests passing.

#### Player and boat after a symbolic frame

The legacy fixture previously constructed its input by concatenating
three display strings. After recovery-compass travel, the sector text
was abbreviated. Both load hooks correctly rejected this malformed
integer in `run-71n_5sra/`. Preserve the inherited frame in a separate
format 3 round trip using the production stamp writer. Then use the
engine to select sectors (7, −3, 0), load a literal historical
`6,-3,0` stamp and restore the inherited frame. Each load goes through
the native save handler with a copying data fixer. Require translation
of both player and returned RootVehicle, idempotence and equality of
the entire reread on-disk compound. No production parser changes.

The full isolated P5.3 replay in `run-ksfdhkpj/` passed. Filtered XML
contains the boot case on both launches plus one writer and five
verifier cases, including both native respawns and the historical
player load. Minimum after slab was 3,947 MiB. This run exercised the
reverse fixture order. The inherited X/Z sectors for the player test
were 7,629,395 and −7,629,395. It does not establish native player-file
reload from the earlier symbolic frame. The separate 12-case JUnit
run in `compact/respawn-frames.log` covers symbolic frame stamps,
vehicles and passengers, including the expected unsafe shift refusal.
The test-server login transition from 20:00:40 to 20:01:31 waited on
841 loaded chunks. The largest lag warning was 7,621 ms. Retain both
as performance findings. The gameplay run cannot establish parity.

### Catch-up at ab0b940

P5.7 passed in `run-ay0fsipq/` with the isolated 512 MiB heap and
capped JVM pools. The filtered writer XML contains the boot check.
The verifier ran the native furnace and crop comparisons, elapsed
farm and timer reload, and pending piston ownership after changing
windows. The farm test requires a different FULL chunk object on
return and an unchanged furnace until activation. This tests pager
unload and reload within the verifier. The farm itself does not
cross a process restart. Minimum after slab was 3,948 MiB.
The largest server lag warning was 3,013 ms.

### Player tickets during remote login

The native join callback precedes world registration. Keeping the actual
teleport at the end of the tick avoids duplicate registration. However,
the previous implementation admitted generation tickets for the player
at the physical pose saved in another logical frame. In the pinned Yarn
sources, `ThreadedAnvilChunkStorage.handlePlayerAddedOrRemoved` uses
`doesNotGenerateChunks` to record a disabled watch. The enabled path
calls `ChunkTicketManager.handleChunkEnter`, which can start a generation
request before placement. Removing a player with a disabled watch skips
the corresponding leave. The native `updatePosition` path also reconciles
a changed watch flag without a section crossing.

The login hook checks the saved projection before registration. Hold an
inactive native watch only for the joining player object in the stale
world. Ordinary logins, native spectators and other players retain the
vanilla rules. An early disconnect must save the logical address from
the file. An explicit travel publication still owns its new position.
At tick end discard a replaced object, restore the current player in
the existing recovery order and reconcile a remaining same-world watch.
Parking and arrival use normal native removal and registration.

- In `connections/login-cb9982c/red-xml/`, the verifier failed on a
  stale entry in the ticket manager's player set. In `run-yuggd01_/`,
  P5.3 passed all six selected cases across both server lifetimes.
  It checks an in-memory save, disconnect and replacement before
  the restoration tick, the native ticket after arrival and a later
  matching-frame login. The recovery compass ran first, as in
  `run-ksfdhkpj/`. At tick 100 the old frame had zero holders and
  zero tickets, previously 841 holders and 25 LIGHT tickets.
- The observed login rebase ran from 08:54:52 to 08:55:01. The earlier
  one lasted 51 seconds. The new run used 896 MiB and the older run
  used 512 MiB with separate native limits. These are diagnostic
  observations only. The verifier still logged a 5,683 ms tick delay.
  Minimum after slab was 5,308 MiB.
- All 190 focused cases in `connections/login-cb9982c/focused-xml/`
  passed, including four portal scaling tests. P5.2 passed in
  `run-tzeomvug/`. The remapped JAR
  `b954008e1e58387305916a90795e32ceaaa24cb384873e260d2a5bf9539c1595`
  maps the new hook to `class_3898.method_18722`. The storage-only
  replay in `packaged-storage-4ln79edm/` verified 36 records per restart
  and unchanged hashes for 91 original and 93 copied files.

### Portal retry with the login repair

After the 512 MiB failure in `run-jzdy_ex5/`, the host had room for
the standard isolated 1,280 MiB heap plus 1,280 MiB outside the heap
and the D55 reserve. P5.4 passed in `run-s5p2_m1t/`. The filtered XML
retains one passenger writer, seven verifier methods and the two
server boot cases. Both expected passenger failures occurred. The
verifier completed cold recovery, gateways, signed symbolic Nether
scaling, dragon lifecycle, native credits returns, scheduled fire and
portal ignition. The four JUnit cases in PortalScalingTest include
100,000 random signed three-axis positions in both directions.

The minimum after slab was 4,714 MiB. From writer startup through
shutdown, 527 half-second samples of combined process RSS peaked at
1,382.32 MiB in `connections/login-cb9982c/p54-rss.tsv`. The maximum
reported heap occupancy immediately after a collection was 911 MiB
in `p54-gc-6116.log`. This includes short-lived survivors. The
verifier logged a 2,319 ms delay. This replay covers gameplay only.
It does not establish an improvement in memory consumption or resolve
D34, D53 or D57.

### Travel replay after the login repair

At `5ac6866`, isolated P5.1 passed in `run-p5fas_9j/` with a 1,280 MiB
heap and a 4,307 MiB minimum after slab. The filtered reports contain
eight writers and 17 verifier cases plus one boot in each lifetime.
All eight exact frame, native relog and saved edit markers were present.
The harness also registered unselected cases, so its broader count
does not describe coverage. The matching JUnit selectors are in
`P5_1.log`. This is a branch checkpoint. P5.8 and P5.10–13 remain open.

The two checkerboard worlds took 60 and 61 seconds from login to the
writer marker. Thirteen worker stacks across six thread dumps reached
`DecimalPowerBinary.leadingMagnitude` through terrain seeds, clipping
or hashing. The compact numeric verifier took 90 seconds from login
to the reader marker. All nine workers sampled across three more dumps
were in sky roof index or section reads. See both console logs under
`gametest-aratm3f8-launch/`. These samples only identify candidate
costs and may themselves affect timings.

### P5.13 native clipboard at the export boundary

The isolated X11 replay now exercises complete UTF-8 commands of
65,535, 65,536 and 65,537 bytes. Only the legal dimension suffix varies
to reach the exact sizes. The coordinates include a negative rational,
an offset from negative googolplex and a long decimal fraction.
An independent xclip read matched the writer byte for byte. The
inspector and the Brigadier string arguments used by TeleportCommand
followed by CoordinateText.parse recovered each exact position.
Removing the last quote failed on both paths.

The single isolated JUnit case passed in
`connections/login-cb9982c/threshold-xml/`. The private Xvfb run
also read inspection text of 70,365 characters. See `threshold.log`.
This verifies native clipboard and argument parsing in a hidden GLFW
window. Full command execution, rendered interactions and the other
P5.13 requirements still need end-to-end evidence.

### Pager regression checks after the decimal terrain and flush changes

At `c4081cb` the standalone JUnit run with `UNBOUND_REQUIRE_GPU=1`
and a 448 MiB heap passed all 1,087 regular tests in 222 containers.
No tests were skipped or aborted. This excludes the separate slow tag,
Minecraft clients and native server replays. The AMD Custom GPU 0405
matched native base noise in the End, Amplified, Normal and Nether.
All 10,000 boundaries including 628 corners agreed on the production
fields and reconstructed surface. The structure density and village
comparisons passed. D55 minimum after slab was 4,372 MiB. See
`connections/login-cb9982c/flush-regular.log` and `flush-regular-xml/`.

P2.1, P2.2, P2.4 and P5.2 passed individually with those reports.
P2.7 exposed the earlier POI region worker hook in the frame package.
Only the package and mixin registration changed. The hook still
implements the frame cache contract and waits for pending POI writes
before eviction. P2.7 then passed. The new packaged JAR has one
registration for the hook in the pager and SHA-256
`9ebfc77ed3da9eaf467aabcea0f52b67c52404d7644eb1f5d232651a64f2fce5`.
Both refmap checks passed. The packaged storage replay
`packaged-storage-h82u27t3/` verified 36 records on each restart
and unchanged hashes of 91 original files and 93 copied files.
The 1,087-test run preceded the hook relocation.

The isolated P5.3 replay after relocation passed in `run-itlkq4v8/`.
The writer and verifier used 896 MiB heaps. Both booted and closed
cleanly and all six selected methods ran, including the remote POI
purge, map and compass persistence, bed and death recovery and vehicle
restoration. The bed, death, home and return probes each saw zero
holders and no tickets at tick 100. The verifier still reported a
2,765 ms lag warning. The minimum after slab was 4,776 MiB.

### Pager crash replay after the flush change

On December 31 the Linux driver ran the compiled classes from the
POI relocation at `b1c852c` with one disposable case at a time.

```sh
python3 scripts/memory_reserve.py --peak-mib 896 -- python3 scripts/crash_fuzz.py --no-build --cases 1000 --jobs 1
```

All 1,000 cases passed. Of 871 process kills, 417 occurred during
an operation. The driver damaged 305 uncommitted tails. These counts
overlap. Each verifier required the old value or the complete new
value for the in-flight key, checked other acknowledged data and
verified a new write across another restart. In 23 cases it saw the
complete new value in place of the old one. The test alternates
write-through with explicit warm flush. This covers pager recovery,
not physical power loss or the entire Minecraft save lifecycle.
The minimum after slab was 5,352 MiB. See
`connections/login-cb9982c/crash-check.log` and
[`gates/results/crash_fuzz.json`](../gates/results/crash_fuzz.json).

### P5.13 copy retries and page worker lifetime

At `1a06042` the clipboard checked ownership before writing but a
direct copy still occupied the slot after its owner retired. During
a same-pose correction the new view's first copy could fail even
though the previous write would never be valid. A cancelled result
could also leave the native callback live. See `red.log` under
`build/gates/phase5/restart/requirements/connections/clipboard-1a06042/`.

The inspector now cancels its copy when removed. This includes the
transition to confirmation, which can return to the same screen.
A cancelled write cannot publish or replace the status of a later
copy. A live direct selection stays protected. A retired direct
selection can yield its waiting slot, and at most one formatter runs
while its replacement waits. All nine HUD and queue checks passed
in `green.log`.

On a single logical processor, Fabric exposed a separate failure
in `HudStreamsTest` after the first fix. See `fabric.log`. Consecutive
credits can run on short-lived workers. Java's pipe interpreted the
previous worker exiting as loss of the reader. The sender now hands
off one 8,192-byte buffer per stream. The writer waits for room and
the reader waits for a full page or writer completion. Disconnect
wakes both sides. The last read checks the producer result before
delivering a terminal page. Wire framing and persistence are unchanged.
The transfer tests exercise worker replacement, a slow peer, correction
with pending credit, and a payload ending on a full page followed by an
empty terminal credit for both HUD and paste. See `handoff-fabric.log`
and `boundary.log`.

The hidden GLFW replay used a private Xvfb server and separate xclip
reads in `x11.log`. It submitted a corrected copy while the previous
write was still queued, read the untouched intervening selection after
the stale callback, then recovered all 70,260 characters of the new
command and parsed the exact position. It also verified 65,535,
65,536 and 65,537 byte commands and inspection text through 70,365
characters. This replay injected the HUD changes. A rendered reconnect,
server restart, platform limits, and performance revalidation remain open.

After adding the exact-boundary case, direct javac compilation against
the named runtime and a single-processor Fabric run with a 174 MiB heap
passed 66 tests in 15 suites. See `boundary-build.log`,
`full-clipboard.log` and `full-clipboard-xml/`. The old test directory
is archived as `prior-test-results/`. P5.2 passed with a copy of the
unchanged fresh XML in `p52.log`. The gate requires ClipboardLifetimeTest.
All 35 report tests passed in `gate-coverage.log`. These are focused
development classes, with packaging and the whole Phase 5 run pending.

### P5.13 packaged restart and stale confirmation

The opt-in `scripts/clipboard/rendered.py` run retains an unsubmitted
confirmation for a third destination. After replacing only X, it saves
and disconnects from the integrated server. It requires the first
server thread to exit, no active client HUD, a distinct connection and
the previous channel closed. It reopens only the world just created
by the review helper. When vanilla presents its experimental-world
backup prompt it selects backup and load. The ordinary paused human
review never enters this test.

On reconnect the helper waits for rendered terrain and checks the
restored position on the server and HUD before delivering the old
button click. It requests a new native F3+C copy, checks all three
axes against the exact expected text and parser, checks the server
again and confirms a new paste. The receipt reader requires an ordered
pair of native starts, player joins, server stops and completed saves.

Evidence under `build/gates/phase5/`

- `restart/requirements/connections/restart-clipboard-1276d3b/` contains
  the initial receipt failures in `red.log` and all 124 Python tests
  passing in `green.log`. The initial client in `package-ukpdhihp/`
  stopped at the backup prompt. It was never reused.
- `package-gtw1fye4/rendered.log` and `clipboard-result.txt` passed the
  block, server entity and local entity inspections with different
  tags, cancellation, the 70,162-character XYZ copy and a 70,094-character
  Z preserved across X replacement. After restart F3+C produced exactly
  70,164 characters including the 4,400-place Z fraction. The stale
  confirmation did not move the player. The new paste matched server
  and HUD. The helper's SHA-256 was
  `c68d4ecf22eb506f0002d6bea0a22625d9e88b0d3eba6c31dfb3556d4c7b9aeb`.
- The production JAR at 68e0864 had SHA-256
  `7efca3148f7c311153e20c9c10b04bbb8673a1b50417edf24bd21e8b33e36608`.
  `packaged-storage-o1fo1fpm/` reopened 36 prerelease records twice,
  detected missing region data and preserved all 91 source and 93 copy
  file hashes. M2, M4, M5, M6 and M8 passed individually.
- These results use a private X11 display with llvmpipe, Sodium 0.5.13
  and Iris 1.7.6. Sampled peak client RSS was 1,762,760 KiB. Offline
  authentication, icon, resource pack and narrator errors occurred.
  No vanilla performance comparison or human review follows from this.
  The fixture travels in `unbound:overworld`. The three vanilla IDs
  remained bounded. P5.12 stays open. P5.13 remains TODO, including
  other platforms, larger inputs, same-pose corrections, delayed
  transfers, cross-dimension persistence and multiple active clients.

### P5.13 corrections and End restart

The private rendered replay now follows the Overworld restart and
successful retry with a second unsubmitted confirmation. While that
confirmation is detached, the integrated server sends two native
position corrections with unchanged position and rotation. Before each
one, the client view must be current on the server. Each correction must
immediately retire that view. The same connection must establish three
distinct views with identical exact coordinates. The replay then clicks
the old button, checks F3+C and the server position, and requires a
separate fresh paste into the End. Only the disposable client's
cross-dimension portion uses spectator to avoid falling or collisions
at an arbitrary destination.

The real End save closes, reopens, and supplies the exact position to
the HUD and server. F3+C must round-trip through the clipboard and
parser. The original Overworld copy then returns through the inspector,
confirmation, server and a final independent F3+C read. The verifier
requires three starts, joins, stops and ordered save completions plus
the correction and travel receipts. The probes live only in the review
source set. Neither the probes nor the review entrypoint ship.

Evidence under `build/gates/phase5/`

- `restart/requirements/connections/clipboard-2287b29/` has two initial
  receipt test failures against the previous verifier and 125 passing
  Python tests in `green.log`. The old receipt cannot attest to this run.
- `package-qy7_iqiy/rendered.log` and `clipboard-result.txt` passed all
  three lifetimes on private X11 with Sodium and Iris. The initial
  complete copy had 70,162 characters. X replacement preserved the
  70,094-character Z. The Overworld and End restarts copied 70,164
  and 70,162 characters respectively. The review helper SHA-256 was
  `629c2f4f9ecfedd460f320851dab1ab695765c58c2b0d3a86b21b281e5f5df82`.
- The production JAR SHA-256 was
  `ab2ece738316ecb0bda7c443b2b994c8af0fdd844b16581619209fa5fa051a6d`.
  `packaged-storage-sfiguisr/` recovered 36 published records twice,
  rejected missing region data and retained 91 original and 93 copy
  hashes. This is separate storage evidence.
- Sampled peak client RSS was 1,691,784 KiB. The server logged a
  13,774 ms backlog just before clipboard step 0. Offline authentication,
  icon, resource pack and narrator errors occurred. This run measures
  neither performance parity nor human acceptance. The worlds were
  UNBOUND's own Overworld and End. Real delayed page delivery, unrelated
  active clients, platform limits, broader coordinate inputs and the
  rest of the P5.13 matrix still require independent evidence.

At 16122fa, M1 passed all 1,156 regular Java cases across 227 suites
with zero skips, errors or failures. The five physical GPU tests ran.
See `run-eptp66ve/M1.log` and `clipboard-2287b29/regular-xml/`. All
10,000 terrain boundaries including 628 corners had zero field and
reconstructed surface disagreement. Both structure populations passed
for villages, desert pyramids, jungle temples and mineshafts. The JAR
hash was unchanged. M2 and M4 through M8 also passed individually.
The first admission attempt at 6,500 MiB was denied before starting.
The admitted build used one Gradle worker, a 1 GiB build heap, three
active processors, serial GC and a 128 MiB code cache per JVM under a
5,700 MiB estimate. D55 sampled at least 7,189 MiB after slab deduction.
This excludes the separate slow suite and the full Phase 5 gate.

### P5.13 delayed play messages

The opt-in clipboard diagnostic in `scripts/clipboard/` now stages a
fresh Linux package using the local Prism 1.20.1 Fabric instance. The
production JAR is copied byte for byte. Only the diagnostic helper
registers the delivery mixin. The ordinary review and production mods
never register it. From the repository root, with Xvfb and xdotool on
PATH, run these steps sequentially. Use the fresh directory printed by
the staging step as the last argument of the replay.

```sh
python3 scripts/memory_reserve.py --peak-mib 4096 -- ./gradlew --offline --no-daemon --max-workers=2 '-Dorg.gradle.jvmargs=-Xmx1100m -XX:ActiveProcessorCount=3' -I scripts/clipboard/stage.gradle clipboardClasspath
python3 scripts/memory_reserve.py --peak-mib 1792 -- python3 scripts/clipboard/stage.py
python3 scripts/memory_reserve.py --peak-mib 4610 -- python3 scripts/clipboard/rendered.py --private-display "$fresh_package"
```

Each of three new attempts starts at the same exact fractional position
and clicks Teleport on a fresh confirmation for a different destination.
The private client wraps the production Fabric handlers before joining.
The helper delays one control message or one final decoded callback.
It never grants credit or decides travel. Each attempt uses the same
connection, requires a new acknowledged view after a same-pose correction
and verifies that both server and HUD retain the original position.

- A START held until just after server placement received a terminal
  response and zero page credits.
- A credit retained across the view change and released on the client
  admitted zero pages.
- A transfer of more than two pages decoded to the requested exact
  destination. Its original callback ran on the server immediately after
  correction, before the ordinary end-of-tick cancellation. No travel
  started. All three attempts got exactly one terminal reply apiece.
- A new confirmed paste reached the End. All three server lifetimes,
  both restarts, exact clipboard readbacks and the return passed.

Evidence in `build/gates/phase5/package-19fyi2i6/` includes
`rendered.log`, `clipboard-result.txt` and hashes in `launch.json`.
Helper SHA-256 was `3720d4f0ab598085415efbf0c68c78326f25b883e19471a46f133b586f785cfe`.
Production retained `ab2ece738316ecb0bda7c443b2b994c8af0fdd844b16581619209fa5fa051a6d`.
The old verifier failed two receipt cases. After the change all 126
Python tests passed under `restart/requirements/connections/delay-e4feee7/`.
The diagnostic sampled 1,693,064 KiB peak RSS and logged a 14,384 ms
setup backlog. It used private X11, llvmpipe and the local Sodium/Iris
assets with the same missing icon, pack, offline authentication and
narrator errors. It is a single-player correctness test. P5.13 and
performance revalidation remain open.

### P5.13 concurrent pastes

The previous P5.1 selector list omitted concurrent paste coverage. See
`build/gates/phase5/restart/requirements/connections/isolation-5e4d560/red.log`.
The gate now requires both `coordinatePasteTravel` and
`coordinatePasteIsolation`. All 126 Python tests passed in `python.log`.

The isolation case registers two separate server players and captures the
play packets on their connections. Both players confirm initial placement
and obtain a second credit for a destination with a 4,400-place Z fraction.
The peer moves a quarter block via the native movement handler. A same-pose
correction retires the first player's view. Both players send their next
page with the outstanding credit. Only the first player's paste must end.
The peer must finish without reconfirming while the corrected player's
retry waits, then retain its exact destination through the other arrival.
This exercises Fabric handlers on a shared server with captured connections.
It does not exercise two external clients or their operating system clipboards.

The P5.1 replay in `run-8ykbt2sl/gametest-slywbmle/` passed 9 writer
and 19 verifier cases including one boot per lifetime. Both paste names
are in the filtered verifier XML. All eight relog and edit markers were
present. The verifier reported a 2,668 ms backlog, and D55 sampled a
minimum of 7,022 MiB after slab adjustment. This covers correctness only.
P5.1 and P5.2 used existing JUnit results for unchanged production and
unit sources. Each individual gate reported the following in `p51.log`
and `p52.log` under `isolation-5e4d560/`.

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

### P5.13 rendered inspection ownership

Run the private packaged clipboard procedure under [delayed play
messages](#p513-delayed-play-messages). The diagnostic helper alone
installs the extra delay mixins. In the mapped 1.20.1 client,
DataQueryHandler.handleQueryResponse (method_1404) checks the transaction
before invoking the callback. Hold that invocation or the formatted
task submitted to the client executor. Release the actual callback or
task on the render thread. Keep the production selector, formatter,
view checks, write and readback. Count native writer calls, including
any transient stale write. Capture the retained native text as well.

| Case | Trigger before release | Expected writes |
|---|---|---:|
| Reply | Shift+F3+I replaces the server query on the same stand | 1 local |
| Write | Shift+F3+I queues behind the held server write | 1 local |
| Miss | F3+I on empty space while the old write waits | 0 |
| Removed | Server discards the stand and client loses the binding | 0 |
| Reused ID | Client binds another stand with the same ID and position | 0 |
| Block | Server replaces the selected stone bricks with a barrel | 0 |
| Block entity | Client replaces the barrel object under the identical block state | 0 |

The last four cases distinguish real server changes from deliberate
client-side object substitutions. Both replacement fixtures operate only
in the disposable test world. Restore the floor before the original
inspection paste and cancellation checks. No native writes may occur in
the last five cases. The preceding exact local entity command must remain
available for Paste. Both successful local copies must parse with the
sampled fractional position and local tag, excluding UUID, Pos and Dimension.

The independent hidden GLFW test uses a separate xclip reader. In
`build/gates/phase5/restart/requirements/connections/inspections-e0b32b0/extended.log`,
three signed positions passed as full commands and as three individually
copied arguments joined for the command parser. The compact sparse input
with a negative million-place fraction used 594 characters for XYZ.
All three 65,535–65,537 byte commands passed. Larger Z copies contained
279,304 and 1,217,185 characters. Their XYZ commands contained 279,408
and 1,217,289. Both consumers rejected cuts at 256 KiB and 1 MiB.
These sizes are test points. The native platform maximum is unknown.

The four-case development run `package-jbefpxf9/` and the complete
seven-case run `package-aewxlwdw/` both passed with production SHA-256
`b93ea7337bdbb959a27a8b99d13dd07578203d7036d874a6c069e296c02f15e8`.
The latter used helper
`d101ae3de2d2d9de1d7d99628233b6dc682a2a2f5dcd79a47166c4edf106df28`.
See `rendered.log`, `clipboard-result.txt`, `launch.json` and the
`replace.log` supervisor output. Three integrated lifetimes retained
70,164 characters on the first restart and 70,162 after End restart.
The delayed START, credit and decoded destination were rejected and
the return verified. Peak client RSS was 1,644,196 KiB. D55 minimum
after slab was 4,990 MiB. Setup logged 11,995 ms of backlog.

The diagnostic runs in the bundled test dimensions. It still reports
bounded vanilla controllers on startup and explicit migration required
on reopen. This is separate from automatic primary creation. Keep P5.12
open. Missing local textures, offline authentication and narrator errors
remain. This replay covers Linux X11 and an integrated connection.
Other platform limits, live independent multiplayer clients, the full
P5.13 gate and integrated performance remain open.

P5.2 now requires the display, parser and paste suites separately.
Under `inspections-e0b32b0/`, `focus-xml/` has 70 passing tests in
16 classes, no skips. See `p52.log` and `final-python.log` for the
individual gate and 129 passing Python checks. The report reader matches
complete class names, so the display suite cannot mask an absent parser.
