# Phase 5 restart evidence

The last combined run at `2014049` in `run-jrxfhuv_` reported

`GATE 5: FAIL (15 pass, 1 fail, 0 todo) | human gate: PENDING`

P5.8 remains open. The diagnostics below cover different revisions and cannot
be combined into a passing gate. Paths refer to local archives under
`build/gates/phase5/`. The new human review is still required.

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
