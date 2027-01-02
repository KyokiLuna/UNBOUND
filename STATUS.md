# STATUS
**Phase 5 from 5.7.8. D58 opens D46–D50 and D56. Rerun all gates and obtain fresh D43 approval before Phase 6.**
Kyoki accepted Phase 5 again on 2026-12-01 after playing the packaged Iris/Sodium prerelease.
At 842dfc9 P5.1–7 and P5.9 passed. `vanilla-parity-z5j2lxof/` stopped after 3,062 generation pairs on loss of peer isolation. See [earlier evidence](docs/phase5-resume.md).
P5.8 at 03153ca: `vanilla-parity-8f7uc293/` 3200 pairs validated, 7/16 timing misses, 16/16 over RSS. Vanilla reload heap failure. Matching write waits passed `reload-pair-7jcbsmpy/` and 59 Python tests.
P5.8 FAIL. [D121](docs/phase5-performance-priorities.md#d121-generating-dark-sky) saved 516 KiB per deep column in isolation. [D55](docs/phase5-performance-priorities.md#d122-matched-admission) refused the full and server-only comparisons. [Performance history](docs/phase5-checkpoints.md#performance)
[v2 steering](docs/UNBOUND-v2-Steering.md) is recorded for later under [D51](PLAN.md#v2-architecture-directive-d51). The proposed limits audit and travel stats tests have not started.
## Phase table

| Phase | Machine | Human | Evidence |
|---|---|---|---|
| 0 Ground truth | PASS, 14/0/0 | n/a | gates/results/phase0.json |
| 1 Logical core | PASS, 16/0/0 | n/a | gates/results/phase1.json |
| 2 Pager | PASS, 15/0/0 | n/a | gates/results/phase2.json |
| 3 Frame/rebase | recorded PASS, 16/0/0; limits below | ACCEPTED | acceptance/phase3.md |
| 4 Logical generation | PASS, 16/0/0 | n/a | gates/results/phase4.json; build/gates/phase4/run-ceq_2hc6/ |
| 5 Gameplay | D122 [P5.1–7 and P5.9](docs/phase5-coverage.md#d122-remaining-focused-gameplay-at-31b4114) passed individually, including all nine D35 lifetimes. D55 refused the full rerun. P5.1 restart and P5.8 FAIL, P5.10–13 TODO. | PENDING new review | acceptance/phase5-d34.md |
| 6 Seamless client | paused after initial horizontal retained translation | PENDING | P6.1–P6.5 in GATES.md |
| 7 Multiplayer | not started | pending | stop before this phase |
| 8 Soak/release | not started | pending | — |

## Phase 5 evidence and open requirements (see GATES.md)

| Check | Latest focused evidence | Still open |
|---|---|---|
| P5.1 PASS ca54441 | [D169](docs/phase5-clipboard.md#fresh-linked-replay-on-ca54441) 19 travel selectors, recovery and both restart fields matched. | coordinate-chain-49jzp830. Preserve [D168 failure](docs/phase5-clipboard.md#d168-checkerboard-block-light-across-restart). |
| P5.2 PASS ca54441 | [D147](docs/phase5-clipboard.md#d147-assembling-exact-selections) mixed large writer allocations fell 33–43%. [D169](docs/phase5-clipboard.md#fresh-linked-replay-on-ca54441) M1 1,321 passed. | HUD, clipboard, independent X11 and private rendered replay passed. |
| P5.6 PASS | [D158 at c564793](docs/phase5-worldgen.md#d158-fresh-restart-at-c564793) 7 writer and 29 verifier cases, both 91-entry plans and 12 restart files. Each dimension matched 1,000 FULL pairs and three checksum passes. | 10,247 ms batch backlog. Active TPS and D34 remain separate. |
| P5.8 FAIL | [D152](docs/phase5-performance-priorities.md#d152-resource-margins) verified six margins on 3,200 historical pairs. [D126 serial 896 MiB](docs/phase5-performance-priorities.md#d126-generation-and-reload-results) 8/5 p95 gaps +180/+196 ms, RSS +301/+261 MiB, I/O lower. | CPU needs 59.66% and 62.87% cuts on that build. Full paired D34, stable D57 and hardware evidence pending. |
| P5.8 diagnostic | [D163](docs/phase5-performance-priorities.md#d163-island-repairs-on-reload) The 41 perimeter requests among 200 carried 95.96% / 95.93% of SKY increases in forward / reverse order. Both runs queued 17,953,899 neighbor corrections. | Compare classification, FIFO and propagation through publication. D55 declined the pair, P5.8 and full gate. [D161](docs/phase5-performance-priorities.md#d161-reload-perimeter-and-g1-pauses) G1 pauses insufficient to explain misses. |
| P5.8 repair trial | [D170](docs/phase5-performance-priorities.md#d170-direct-sky-propagation) 107 open sections, six forks, Java UNBOUND vs Zig-assisted 90.13 → 32.08 ms. CPU −64.43%, process p95 RSS +16.3 MiB. | Only 8/41 perimeter counts match. Test mixed neighbors, decreases and RSS before adoption. [D167](docs/phase5-performance-priorities.md#d167-tall-neighbor-propagation) queue alone regressed. |
| P5.8 packed trial | [D171](docs/phase5-performance-priorities.md#d171-packed-secondary-light-updates) mixed west face, 1,248,897 ordered pairs. Six forks 147.11 → 90.07 ms, CPU −38.76%, allocated bytes −84.09%. | Process p95 RSS −4.55 MiB with overlapping ranges. Java UNBOUND control. [D172](docs/phase5-performance-priorities.md#d172-real-sky-repairs-at-the-loaded-perimeter) handled 11,730,600 interior sources per order on real reloads. Operations and FULL snapshots matched. Publication differed on 16 control, 15 forward and 35 reverse requests. |
| P5.6 / P5.8 candidate | [D145](docs/phase5-performance-priorities.md#d145-private-light-snapshots) compact private snapshots. [D157](docs/phase5-performance-priorities.md#d157-staging-only-mixed-island-light) 512 grids, 3,840 Zig layers and two preparation series. Sealed and daylit fixtures saved 1,384 bytes per column. | Run signed refresh, three-group edit regression, restart and paired RSS. |
| P5.6 / P5.8 candidate | [D144](docs/phase5-performance-priorities.md#d144-freezing-feature-writes) replayed 757,404 ordered writes with 66% lower packing allocation. 202 P5.1 unit tests, 574 worldgen tests and 64 overlapping focused tests passed. | Capture slower. First layout hit heap exhaustion at tagged save. Revised restart, CPU and process RSS remain open. |
| P5.6 / P5.12 | [D135](docs/phase5-performance-priorities.md#d135-private-ore-callback-compatibility) retired production D131 after 3,944 missed callbacks. Four veto probes, 312 units and six focused restart fixtures passed. | D55 declined remap. Both cursor fixes failed the performance screen. |
| P5.6 / P5.8 diagnostic | [D136](docs/phase5-performance-priorities.md#d136-matched-ore-evidence) Java and Zig matched five FULL chunks, 89 ordered positions and 13 extension records across restart. | [D137](docs/phase5-performance-priorities.md#d137-vein-process-costs) elapsed −21.96%, CPU −16.43%, p95 RSS +13.56% vs stock method. [D138](docs/phase5-performance-priorities.md#d138-heap-residency) isolated heap expansion. Opt-in only. |
| P5.1 / P5.8 diagnostic | [D127](docs/phase5-performance-priorities.md#d127-flight-on-ffd67d8) both commands, 212-block flight and map controls passed. 20 TPS flying with 17.2 ms p95 work margin. | 233 ms pre-command gap. Software rendering only. |
| P5.8 experiment | [D162](docs/phase5-performance-priorities.md#d162-bounded-zig-queue-in-the-engine) 800-span Zig worker saved 2,944 bytes. 3,239,663 standalone events and 53,418 engine events matched. Mixed engine CPU −15.39% / −8.92%. M1 passed 1,320 tests and 216 Python checks passed separately. | Sparse, blocked and open CPU +7.76%, +1.34%, +4.90%. Keep experimental. Restart, RSS and game parity pending. |
| P5.6 / P5.8 candidate | [D123 light queues](docs/phase5-performance-priorities.md#d123-light-queue-growth) matched 24 light fields. Striped scene caller allocation −36.1%, CPU −6.27%, p95 −4.41%. | [Restart passed](docs/phase5-coverage.md#p56-restart-on-d123). Check process costs. |
| P5.6 / P5.8 candidate | [D124 descending columns](docs/phase5-performance-priorities.md#d124-descending-columns) matched 72 fields. Six-scene combined caller CPU −23.5%. | [1,294 tests including five physical GPU checks](docs/phase5-performance-priorities.md#d124-build-evidence). [Packed writes rejected](docs/phase5-performance-priorities.md#d124-packed-writes-rejected) on striped p95. Recheck generation against vanilla. |
| P5.6 / P5.8 candidate | [D126 island ore searches](docs/phase5-performance-priorities.md#d126-build-and-server-checks) passed 55 focused tests and four upper-world servers. p95 RSS fell 5.5–7.6% against the prior build. | CPU and reads rose in both pairs. D55 declined M1, P5.6 and P5.8. |
| P5.6 / P5.8 candidate | [D128 pending light scans](docs/phase5-performance-priorities.md#d128-pending-light-sections) 85 focused tests. CPU −7.85% SKY and −8.24% BLOCK at 8,192 queued sections. | Single BLOCK p95 +100 ns on repeat. Recheck reloads and RAM. |
| P5.10 TODO | [169 modules rebuilt and linked](docs/phase5-coordinate-alignment.md#d107-fresh-index-control-and-rebuild), wrong index and boundary rejected. [42 finite owners](docs/phase5-coverage.md#p510-and-p511-finite-product-owners-on-d122) reopened twice. | General equality proofs, independent predecessor and identity across representations. |
| P5.11 TODO | [D129](docs/phase5-coverage.md#d129-signed-scheduler-records) 1,168 signed movement steps. All 64 scheduled edits including 32 mixed priorities matched on restart. | Continuous numerical entry, persistent edits and independent player envelopes across the matrix. |
| P5.12 TODO | [D122 primary](docs/phase5-coverage.md#p512-integrated-primary-on-d122) two boots. [D158](docs/phase5-worldgen.md#d158-registered-placement-restart-evidence) 76 focused tests, three historical replays and ten corruptions rejected. | Named restart passed. Presets, custom generators, dynamic dimensions, safe migration and performance. |
| P5.13 TODO | [D173](docs/phase5-clipboard.md#d173-isolated-clipboard-prerequisites) 299 isolated tests in 43 suites. [Earlier linked replay](docs/phase5-clipboard.md#fresh-linked-replay-on-ca54441) matched 52 selections and 208 fields. | D55 declined the new linked replay. Full copy-path and native movement matrix pending. |

See [enrollment and clipboard history](docs/phase5-checkpoints.md#enrollment-and-clipboard) and [earlier gameplay results](docs/phase5-checkpoints.md#gameplay-and-restart). Historical prerelease approval covers an earlier build. The fresh paused D43 review is pending.

## Phase 5.3 skylands checkpoint

- Amplified uses separate logical island bodies, surface climate and trees. Upper atmosphere
  follows D30. Private light preparation reads through the clipped group using saved section owners.
- Extension mineral palettes cover eight Overworld ore families plus Nether quartz, gold and
  debris. Custom noise settings retain their declared native generation band and biome source.
- Initial spawn searches from the exact anchor on native chunk futures. Extension GPU jobs share
  bounded batch submissions. Coordinate inspection exports exact digits or a named chart expression.
- The packaged Sodium/Iris review rendered at X320/Y2050/Z299999872 with an open sky
  horizon. Kyoki approved the skylands and clouds in that client. The diagnostic arrival recorded 45.7 s,
  median 22.6 ms and p95 51.3 ms for 180 ticks alongside a gate run. P5.8 remains open.
- Focused 67 units, physical GPU parity and M4 passed. First P5.6 attempt failed on
  Nether edge lighting and an unload fixture. The corrected 64-pair Nether replay passed.
  Evidence is retained in `build/gates/phase5/skylands/` and the Phase 5.3 review bundle.
- Phase 5.4 keeps the confirmed Overworld deposits and uses netherrack hosts for Nether
  gold and quartz. The same fresh-chunk cohort reduced lower Nether debris from 5,848
  to 125 and upper Nether debris from 4,399 to 43. See `build/gates/phase5/ores/`.
- Kyoki authorized the next slice. Multi-envelope ownership precedes resuming seamless
  movement. The Phase 5.4 JAR is separate from Phase 6 work.

## Phase 5.5 GPU synchronization

- Double-buffered Vulkan submissions retain the existing bounded request budget. Native workers
  consume completed output on their own executor and fall back to scalar terrain on device failure.
- The packaged Sodium/Iris client submitted batches of one and four columns on the AMD GPU.
  It rendered the existing Amplified fixture at 8/5. The 180 tick samples measured 23.4 ms median
  and 53.8 ms p95, with catch-up during arrival. Full P5.8 timing remains open.
- Phase 4's recorded gate is 16 PASS and Phase 5 human acceptance is recorded. The Dec 3 P5.6 gate
  passed 1,000 fresh FULL pairs and both occupied 32×32 checks per dimension in `run-mjo0xa2w/`.
  The candidate recheck also passed in `run-851v9bh_/` with 2 writer and 24 verifier cases.

## Phase 5.7 sky terrain

- Kyoki's Phase 5.6 review found the islands too uniform and too small for exploration.
  D31 calls for varied terrain landmasses, rare large islands, separated elevations,
  and upper variants of Overworld biomes including taiga and mushroom fields.
- Content version 9 uses overlapping noisy coastline lobes, interior relief, and biome
  surfaces with native plants and spawn entries. The full initial altitude group above
  the original Overworld is open. Focused 23 units and seven native cases plus boot passed.
  Native forest and mushroom terrain admitted cows, zombies, and mooshrooms.
  Balanced terrain sampled 12.1% land coverage and 288-block median substantial island width.
  The same survey measured 144 blocks in 5.6 and 368 in 5.7. See `build/gates/phase5/island-balance/`.
- Phase 5.7.2 fixes premature symbolic travel rollback and runs the legacy login case in its own
  native batch. See `build/gates/phase5/travel-drain/`. The full dimension and timing gate is pending.
- Phase 5.7.4 restricts exact voxel rounding to gameplay arrival. See `portal-scale/projection-fix.log`.
- Phase 5.7.5 prefers dry open ground near logical Y60 for initial Overworld spawn and safely reroutes hazardous Nether exits. Native evidence: `build/gates/phase5/spawn-portal-safety/`.

## Current repairs and evidence

| Area | Implemented / evidence under build/gates/phase6 unless noted |
|---|---|
| P5.1/2 | P5.1 passes in `run-obsgpifq/` with occupied recovery and live TREE(3) chart walking. HUD paging retains earlier evidence |
| P5.3 anchors | `phase5/run-uprb1jkl/` passed both server lifetimes including Y 60–200, island, tracked and locked maps, restored ground colors and remote edit rejection |
| Recovery compass omission | `recovery-compass-native-red/` reproduces missing logical direction after real death/remote respawn; `recovery-compass-native-green/`:2 actual PASS, source/runtime drift empty; exact symbolic death anchor, native replacement, player-file save/read, return travel and native death controls;3 direction units pass |
| P5.4 Nether | [D151](docs/phase5-coordinate-alignment.md#d151-compact-binary-grid-steps) 30 arithmetic, 122 consumer and 87 script tests passed. 52 archived selections and 223 previous X11 texts matched. | Isolated grid-only sparse p95 +102%. Combined timing and D35 four signed walks, fractional reopen and fire in `d35-fire-spread.hf3F1Xfp/` need recheck. |
| P5.5/6 dimensions | Fresh island lighting and native pursuit pass in `d35-live-sky-survival.1LAOatoa/`. Both presets reopen with exact position and edits in `d35-login-reuse.eWEVid06/` |
| P5.7 catch-up | Native furnace/crop oracles, saved elapsed clocks, pending piston events retained |
| Cap follow-through | No mixin limit; M3 retired without renumbering; hooks thin. POI, piston events, containers/maps/raids, spawners, criteria, dimension properties/music, fluid colors, slime predicates, beacons and recovery compass have concrete repairs; historical cap causation is not assumed |
| Shared native template cache | Natural parallel ocean-ruin CME reproduced; per-palette lazy publication fixed. Four focused native concurrency/semantics units +5 native integration cases pass; failed natural client workload now completes in zukcqvl6 |
| Exact climate reuse | Native quart whole-leaf cache, unchanged atlas blend/order;24 related units/5 native cases, then4 sampling-lifetime guard tests pass. Final guard also runs in completed zukcqvl6 |
| Generation allocation/ownership | Shared immutable stages, private ordered feature writes, COW palettes, own-CARVERS admission, completed LIGHT/population spill, coalesced background canonical IO and final-tree publication; targeted evidence/history in WALL_OF_SHAME.md |
| Vertical packed sections | `vertical-palette-focused/`:22/23 PASS (bad marker setup); corrected6 scalar/count/identity cases PASS in `vertical-palette-fixture-corrected/`. Related nine-case native integration passes below; no timing claim |
| Feature postprocessing | `post-prefix-focused/`:20 actual PASS/all source sets/JAR. Primitive native-prefix diff preserves duplicates/order, owned baseline and custom iterator fallback. `post-prefix-native/`:4 actual PASS/source/runtime drift empty; saved pending queue, translated and symbolic FULL/entities |
| Population LIGHT on demand | `population-direct-sky-native/`:4 actual PASS/source/runtime drift empty. Real sunlit animals match eager native NBT/order with zero private solves; shaded animals use one exact fallback. Generic/eager APIs unchanged; translated/symbolic FULL entities retained |
| Native lighting | `light-notification-native/`10 actual PASS; `fresh-light-final-native/`10 actual PASS, independent BLOCK/SKY/restored/fresh/serialization oracles. FULL33/INIT34 fixture residency is explicit; no sleeps/retry-based pass |
| Header/seed allocations | `allocation-removals-focused/`50 units and `allocation-removals-native/`2+8 native cases over2 JVMs PASS;9 saved FULL owners regenerate zero stages, all vertical profiles and symbolic equality retained |

## Last complete gate — historical, before review defects/new P5.8

`GATE 5: PASS (15 pass, 0 fail, 0 todo) | human gate: PENDING`

- Java17, command `python3 scripts/gate.py 5`, tested ed2b94b59ec7cf1aa0f80d816a37048dcdec94d3.
  Archive `build/gates/phase5/run-823qk5qw/`, frozen-o7r0uarn; runner0/source drift empty.
- 418 unit tests,4 actual native writer cases/24 verifier cases pass. Filtered complete() entries
  are excluded. Nether and End each include1000 strict FULL/generated-entity pairs and three
  occupied1024-cell photographs. Full build1h41m27s; baseline native case5575.593s.
- Phase4 archive run-ceq_2hc6 retains1000 frame pairs, magnitudes through10^30,10000 seam
  boundaries/628 corners (zero density/climate/surface disagreement), real overlaps, biome/structure/
  stronghold/vertical checks,200 near/far pairs (median ratio0.984618). Atlas seed version2;
  current content/pager revision4. Natural cliffs and square lazy outer stronghold rings approved.

## Accepted decisions and limits that remain open

- Existing saves untouched; fresh worlds are allowed. Four original dirty files remain byte-identical
  to `build/gates/phase6/user-changes-before.json`: phase3 acceptance/result and RebaseFixture/RebaseGameTest.
- Logical axes remain exact paged/symbolic values in spatial; vanilla physical positions stay bounded.
  No logical build floor/ceiling or bedrock barriers, no void damage. Default and Amplified Overworld
  have underground strata and sky islands. Nether extends both ways. End retains terrain and vertical void.
- Canonical storage format2, section owners/body/header/roof/catalog/clocks and saved-light leases
  have targeted/native/restart proofs. **D19 is not closed:** occupied live translation still absent.
- Production/full-height worlds still use4064 blocks;1536 canonical paging is opt-in until safe
  live translation exists. D17 bulk A/B uses512 blocks, not254-section production volume.
- Approved new window1536[-768,768), six256 pages, shift256 at absY128; prefetch64 plus velocity/
  measured latency. Retain five pages, prepare incoming strip fully, fence unsaved edits and old jobs.
  Logical Y unit2048 unchanged; frame page offset/storage versions separate; no automatic save conversion.
- Accepted P3 still journals, parks in limbo, drains/flushes, commits, purges/reloads and restores.
  It is **not seamless**. Chaos covers horizontal axes only; tick comparisons remain incomplete.
  The older unexplained IO-worker CME is distinct from the diagnosed/fixed native template race.
- Pristine elision stays conservative; uncertain/default aquifer terrain persists. ARCHIVE/HOT loader
  integration and outside-envelope cases retain D14/D15 limits. No broadened completion claims.
