# STATUS

**Phase 5 from 5.7.8. D58 opens D46–D50 and D56. Revalidate P5.8 and rerun all gates before D43 review.**
Kyoki accepted Phase 5 again on 2026-12-01 after playing the packaged Iris/Sodium prerelease.
At 842dfc9 P5.1–7 and P5.9 passed. `vanilla-parity-z5j2lxof/` stopped after 3,062 generation pairs on loss of peer isolation. See [earlier evidence](docs/phase5-resume.md).
P5.8 at 03153ca: `vanilla-parity-8f7uc293/` 3200 pairs validated, 7/16 timing misses, 16/16 over RSS. Vanilla reload heap failure. Matching write waits passed `reload-pair-7jcbsmpy/` and 59 Python tests.
P5.8 open. [Nether profile](docs/phase5-performance-priorities.md#nether-spring-generation-profile) measured 17.450 s with springs vs 14.963 s under D59 in one pair. Save reached 446/448 MiB. [Dense seed fields](docs/phase5-performance-priorities.md#dense-position-seed-fields) passed the allocation regression, 108 focused tests and 54 packaged tests. Four fresh deep Overworld runs vs eebddac averaged 18.86 MiB lower end RSS, 3.0% longer elapsed and 8.7% more CPU. [Frame-local seeds](docs/phase5-performance-priorities.md#frame-local-terrain-seeds) passed 102 focused and 32 packaged tests plus 5.7.8 storage replay. Four deep Overworld runs saw 8.9% lower mean elapsed and 15.4% lower CPU but 25.21 MiB higher mean end RSS. A proto skylight mismatch resolved on FULL promotion in two copied worlds. [Direct ore encoding](docs/phase5-performance-priorities.md#direct-ore-contribution-encoding) cut allocation 77.26% and CPU 22.13% during isolated construction only. All 64 focused tests, 29 packaged tests, six P5.6 fixtures and the archived storage check passed. Server lag warnings reached 9,342 ms. [Ore writes](docs/phase5-performance-priorities.md#private-ore-write-index) passed 62 focused tests including the AMD GPU, 27 packaged tests, native ore and patch fixtures and 5.7.8 storage replay. Replaying 5,192,468 operations matched 1,844,729 ordered entries and reduced table allocation 26.53% and thread CPU 32.90%. Whole-game parity unverified. [Live sky saves](docs/phase5-performance-priorities.md#keeping-live-sky-layers-compact-during-saves) passed 130 focused and 21 packaged checks plus two native lighting cases. Three-world restart passed at 640 MiB with three full writer collections. [Queued light](docs/phase5-performance-priorities.md#uniform-queued-light) passed 53 focused, 75 wider and 19 packaged tests. Three-world post-compaction heap 535 MiB vs 573 with palette change alone. [Mixed palettes](docs/phase5-performance-priorities.md#mixed-section-palette-saves) passed 19 focused tests. Two-state save allocation fell from 19,312 to 2,352 bytes in isolation. Three-world shutdown still reached 766 of 768 MiB. [Decimal terrain](docs/phase5-performance-priorities.md#repeated-decimal-powers-in-compact-terrain) matched 4,096 samples per input. Reject `run-izu8f_hy/` despite green XML due to writer heap errors. 39 runner tests passed. [Warm cache flush](docs/phase5-performance-priorities.md#warm-cache-flush-and-publication) passed 349 focused tests and packaged storage replay. [Sparse position seeds](docs/phase5-performance-priorities.md#sparse-position-seed-retention) matched 32,768 outputs in both orders. Isolated legacy heap growth fell from 246 to 2.3 MiB, compact from 201 to 1.3 MiB. All 990 regular tests with GPU passed at 320 MiB in `connections/seed-regular-junit/`. Paired gameplay RSS remains open. [Light callbacks](docs/phase5-performance-priorities.md#light-notification-callbacks) reduced sampled reload allocation weight by 20.4% in solo diagnostics. RSS mixed. [D57 playtest](docs/phase5-performance-priorities.md#active-play-at-88) 48.5–49 median sampled FPS in the two longest segments, 2.84 GiB peak. [D57 packaged flight](docs/phase5-performance-priorities.md#d57-packaged-frame-comparison-at-99e8015) reached 58.70 FPS, 26.78 FPS 1% low, 2.43 GiB peak with trial G1. Stable 60 and 30–50% lower generation latency remain open. [Zig ore trial](docs/phase5-performance-priorities.md#d54-private-ore-vein-trial) matched 216 FULL chunks per lifetime but missed timing. D55 reserves 2 GiB with a 3 GiB stop. [Section dictionaries](docs/phase5-performance-priorities.md#in-game-section-dictionary) saved 30.39 MiB live after generation. [Aquifer noise reuse](docs/phase5-performance-priorities.md#aquifer-barrier-noise-allocation) passed 925 regular Java tests with GPU and 216 FULL comparisons per lifetime. Two solo comparisons saw lower p95 RSS with mixed timing. [Paired Amplified at a183f95](docs/phase5-performance-priorities.md#standard-paired-amplified-replay-at-a183f95) missed RSS by 378.08 MiB, CPU, mean and p95. [Ore profiling](docs/phase5-performance-priorities.md#repeated-private-work-and-transient-allocations) and the [sky floor trial](docs/phase5-performance-priorities.md#private-sky-ore-heights) found no generation win from either cache change. [Tile blending](docs/phase5-performance-priorities.md#terrain-tile-blending-at-70c04e1) reduced allocation but lost both timing comparisons. Trial reverted. First-arrival lighting still differs. [Expanded P5.6](docs/phase5-worldgen.md#combined-gate-and-end-arena-writes) passed individually in `run-sv5boh8v/` after two heap failures and D55 admission stops. All 289 End arena storage reads passed in a separate diagnostic.
[v2 steering](docs/UNBOUND-v2-Steering.md) is recorded for later under [D51](PLAN.md#v2-architecture-directive-d51). The proposed limits audit and travel stats tests have not started.
## Phase table

| Phase | Machine | Human | Evidence |
|---|---|---|---|
| 0 Ground truth | PASS, 14/0/0 | n/a | gates/results/phase0.json |
| 1 Logical core | PASS, 16/0/0 | n/a | gates/results/phase1.json |
| 2 Pager | PASS, 15/0/0 | n/a | gates/results/phase2.json |
| 3 Frame/rebase | recorded PASS, 16/0/0; limits below | ACCEPTED | acceptance/phase3.md |
| 4 Logical generation | PASS, 16/0/0 | n/a | gates/results/phase4.json; build/gates/phase4/run-ceq_2hc6/ |
| 5 Gameplay | P5.1–7 and P5.9 passed individually across builds, P5.8 FAIL, P5.10–13 TODO. Historical 15/1/0 at 842dfc9 | PENDING new review | acceptance/phase5-d34.md |
| 6 Seamless client | paused after initial horizontal retained translation | PENDING | P6.1–P6.5 in GATES.md |
| 7 Multiplayer | not started | pending | stop before this phase |
| 8 Soak/release | not started | pending | — |

## Phase 5 evidence and open requirements (see GATES.md)
- P5.10–11 TODO. [Lean replay and D50 queries](docs/phase5-coordinate-alignment.md) cover signed TREE phases, portal lifts, tower and Graham reductions. 954 regular Java tests with GPU passed in `restart/requirements/residues/regular-junit/`. Numerical entry, equality, migration, unrestricted evaluation and signed gameplay remain open.
- P5.12–13 TODO. [Nether springs](docs/phase5-worldgen.md#nether-lava-springs) raised checkerboard selection to 37 of 53. Two translated centers matched 207 lava ticks each. The negative board retained 194 after restart. In `connections/springs-503fd7b/` all 113 focused, 42 packaged and 119 Python checks passed. [Native flow](docs/phase5-worldgen.md#natural-flow-after-restart) reached both natural outlets on restart and scheduled both follow-ups in `connections/flow-3ca49c0/board-verify.log`. [Live placement inventory](docs/phase5-worldgen.md#live-extension-inventory) matched five dimensions after eviction and restart in `features-2dc51d1/live/`. [Nether glowstone](docs/phase5-worldgen.md#nether-glowstone-extensions) raised board selection from 22 to 28 of 53 slots. Both processes matched 31 emitters and 114 lit faces, including four across chunk edges. Across 18 FULL chunks only 616 air blocks became lit glowstone. All 110 focused, 29 packaged and 119 Python tests passed in `connections/glow-0c097cd/`. [Density dispatch](docs/phase5-worldgen.md#density-dispatch-in-packaged-worlds) fixed 0/11 runtime name matches and a foreign class collision. In `automatic/density/` 17 named tests passed, 11 repeated on the intermediary diagnostic JAR. The [rebuilt production JAR](docs/phase5-worldgen.md#candidate-replay-at-54450aa) passed density-remap and reopened all 36 published fixture records twice in `packaged-storage-x35ze8i7/`. [Density ownership](docs/phase5-worldgen.md#density-provenance-on-reopen) in `automatic/density-ownership/` matched 900 original samples after 411 changed. P5.6 passed both lifetimes in `run-sv5boh8v/` including 1,000 FULL pairs per dimension, occupied checksums, fountain retirement and live placement checks. The [published 5.7.8 replay](docs/phase5-worldgen.md#published-578-storage-replay) in `packaged-storage-blak2ygs/` retained 36 translated records across two diagnostic reader JVMs, 91 original hashes and 93 copy hashes. Withheld End data detected. FULL seams and performance reruns remain open. [Vanilla baseline](docs/phase5-worldgen.md#vanilla-registration-baseline) matched 489 static resources and 2,491 assignments in `connections/vanilla-features/inventory.json`. At 54450aa all 1,080 regular Java tests with GPU and 12 packaged tests passed. [Bound placements](docs/phase5-worldgen.md#bound-extension-placements) passed 89 focused Java tests, 12 packaged cases and the storage replay in `connections/resume-54450aa/placement/`. [D48/D56](docs/phase5-worldgen.md#fixed-source-adapter) fixed-source fixture retained 346 patch blocks and 331 ores through eviction and restart in `features/fixed-PpZaSO4I/`. [Normal mineshaft](docs/phase5-worldgen.md#ore-conflicts-at-a-mineshaft) preserved 152 pieces and four carts including consumed loot through a shift, return and restart in `guarded-Yf7yF5DD/`. [Storage ownership](docs/phase5-worldgen.md#storage-ownership-before-enrollment) passed 170 focused tests including a store reopen after clearing caches and 13 new regressions in `connections/route-final-junit/`. [Nested paths](docs/phase5-worldgen.md#nested-dimension-paths) passed 7 isolated cases before the ancestor link guard in `automatic/nested/overlap-green.log`. All 14 offline copy tests passed in `copy-nested-green.log`. Parent GameTest compiled. [Late reader checks](docs/phase5-worldgen.md#storage-paths-on-later-opens) passed the focused suite. P5.1 server replay passed. [Foreign keys](docs/phase5-worldgen.md#logical-generators-in-other-namespaces) passed 189 tests in `connections/foreign-replay-junit/` and P5.2. [Automatic noise](docs/phase5-worldgen.md#automatic-noise-enrollment) selected compatible tall profiles. [Registry reload](docs/phase5-worldgen.md#preset-and-foreign-registry-reopen-at-d6797e8) preserved 18 preset edits and two foreign edits across JVMs. [Short windows](docs/phase5-worldgen.md#registered-runtime-windows) passed the join packet check and all 1,007 regular tests with GPU in `connections/automatic/windows/after-compile.log`. [Checkerboards](docs/phase5-worldgen.md#checkerboard-biome-sources) passed 96 focused tests in `connections/automatic/checkerboard/reduced-junit/`. Separate JVMs matched signed remote cells and reopened four valley records. D55 refused server admission at 4,021 MiB. [Single Biome](docs/phase5-worldgen.md#single-biome-creation-screen) creation and Re-create passed in 101 focused tests in `connections/automatic/primary/recreate-junit/`. [Custom Superflat](docs/phase5-worldgen.md#custom-superflat-worlds) passed all eight new checks in 109 focused tests under `connections/automatic/superflat/corrected-tests-junit/`. Three processes matched saved settings. Server preflight found 3,828 of 4,992 MiB required. [Datapack Superflat](docs/phase5-worldgen.md#automatic-flat-dimensions) retained layers, light and saved records across separate processes in `connections/automatic/flat-dimensions/native-{write,read}.log`. All 189 focused tests passed in seven sequential processes (`flat-dimensions/summary.log`). [Tagged biomes](docs/phase5-worldgen.md#checkerboards-from-biome-tags) passed 65 P5.1 JUnit checks and five registry reopens in `automatic/tagged/`. D55 declined live tests at 3,464 MiB. P5.1 and P5.6 subsequently passed on servers. Native primary keys, custom generators, live clients, portal graphs, wider structures and D19 overlap remain open. [D49](docs/phase5-resume.md#p513-native-inspection-and-rendered-clipboard) passed 105 focused tests and packaged Sodium/Iris block inspection and 70,162-character copy back. [Quoted standalone axes](docs/phase5-resume.md#p513-standalone-axis-clipping) passed 67 focused tests and private X11 readback including 70,088 characters. [Inspection lifetime](docs/phase5-resume.md#missed-inspections-and-replaced-block-entities) passed 163 focused tests, P5.2 and private X11 readback through 70,365 characters after fixing stale writes. The prior cf3501e build passed all 1,080 regular tests with GPU. [Inspection data](docs/phase5-resume.md#p513-inspection-text-filters) passed both native parsers on all UTF-16 units and private X11 copies up to 70,365 characters. [Confirmed paste](docs/phase5-resume.md#p513-paste-view-ownership) now requires paste protocol v2 on both ends. P5.2 passed with 62 tests in 15 suites under `connections/paste-lifetime/`. P5.1 server paste and inspection passed. Platform limits and client reconnect/restart remain open.
- D35 storage: 9 chunks, 4 owners, 4 logs after reopening at zero and both signed googolplex windows. See `build/gates/phase5/restart/footprint.log`. [P5.9 compact launch](docs/phase5-resume.md#isolated-gameplay-heap-and-d55) corrected three excluded single-session selectors. All 113 Python tests passed in `connections/resume-54450aa/python.log`, including the selector checks. [P5.9 passed all nine lifetimes](docs/phase5-resume.md#d35-server-replay-at-2547722) in `d35-7678uerc/`.
- [P5.1 at 9894e74](docs/phase5-performance-priorities.md#restart-replay-at-9894e74) passed 91 unit cases and three selected restart worlds. D55 declined the full server replay. [P5.1 after login repair](docs/phase5-resume.md#travel-replay-after-the-login-repair) passed in `run-p5fas_9j/` at 5ac6866. [P5.1 with both optimizations](docs/phase5-performance-priorities.md#two-server-replay-with-both-changes) passed at 6f5421c in `run-_qzm897z/`. Shutdown reached 1,278 MiB of 1,280 MiB. [P5.13 boundary](docs/phase5-resume.md#p513-native-clipboard-at-the-export-boundary) private X11 readback passed at 65,535–65,537 bytes. [P5.1 corrected walk](docs/phase5-resume.md#checkerboard-walk-clearance) passed `run-pqn_2s6w/` with eight compact worlds reopened, 896 MiB heap. Writer lag warning 83,298 ms. The 768 MiB save exhausted heap. P5.2 passed `run-vgmocxuy/` with 161 focused JUnit tests across 29 suites available. Earlier P5.1 passed `run-m8xkmy6h/` including numerical command dispatch, restart, paste and inspection. Lag warnings 2,189 and 2,598 ms. [Heap profiles](docs/phase5-resume.md#isolated-gameplay-heap-and-d55). [P5.2 and P5.13](docs/phase5-resume.md#p513-native-placement-and-stale-hud-views) passed 101 focused tests in `connections/placement/final-affected.log`. [P5.2 passed](docs/phase5-resume.md#p52-temporary-hud-storage-and-receive-timing) against fresh reports in `connections/transient/fresh-junit/`. Both JARs reopened the other's eight pages. Live placement pending. [968 regular tests with GPU](docs/phase5-resume.md#regular-suite-after-hud-and-arena-changes) passed at `320d1fc`. D55 declined P5.6 verification in `run-2swzifwt/`. Real reconnection remains open. [P5.3](docs/phase5-resume.md#p53-native-respawn-and-chunk-completion) passed both server lifetimes in `run-ksfdhkpj/` after tick-boundary respawn and legacy stamp repairs. [Pager and POI checks](docs/phase5-resume.md#pager-regression-checks-after-the-decimal-terrain-and-flush-changes) passed 1,087 regular tests with GPU before hook relocation. After relocation P2.7 passed and P5.3 passed in `run-itlkq4v8/`. [Pager recovery](docs/phase5-resume.md#pager-crash-replay-after-the-flush-change) passed 1,000 cases, 871 process kills and 305 damaged tails. [Remote reconnect](docs/phase5-resume.md#player-tickets-during-remote-login) passed P5.3 again in `run-yuggd01_/`. Zero holders and tickets at tick 100, previously 841 and 25. Login 9 s, lag warning 5,683 ms. 190 focused tests and P5.2 passed. [P5.4](docs/phase5-resume.md#portal-retry-with-the-login-repair) passed in `run-s5p2_m1t/` with a 1,280 MiB heap after the 512 MiB failure in `run-jzdy_ex5/`. P5.5 passed `run-7i7sfru4/` at 512 MiB after the 384 MiB writer exhausted heap. [P5.7](docs/phase5-resume.md#catch-up-at-ab0b940) passed in `run-ay0fsipq/` including piston ownership. All 10 crash restarts passed earlier in `native-recovery-rb3f5rd2/`.
- P5.1 passed at 54dd51e in `run-el3r1f7_/` including interrupted arrival. [Packaged flight and maps](docs/phase5-performance-priorities.md#packaged-playtest-at-930e3a2) passed at 930e3a2 in `package-i193j4ju/` after fixing the 1/3 palette constructor mapping. [Interactive setup](docs/phase5-performance-priorities.md#interactive-performance-review-on-december-22) reached pause in 85.7 s, including a 25.76 s stall. P5.9 at 350ffa5 in `run-73x1ag1k/`.
- Save drain: 870 units PASS in `run-9_rpucad/`, 7 cases + boot in `native-drain-4ojf4clk/`. `tps-05qsqe1_/` travel 6.45 s at 19.99 TPS, worst tick 1491 ms.
- Remote spawn checks and local projection avoid rebuilding enormous absolute differences.
  Matched 180-tick clients at X=`2^(2147483647)-61402` recorded median/p95 of 408/624 ms before
  and 41/70 ms after the first repair. See `build/gates/phase5/symbolic-release/ticks/`.
- P5.1 passed with authoritative command travel, survival placement and frame saves on signed
  named axes. The packaged Sodium/Iris client restored the exact TREE(3) address and floor
  after restart. Its arrival used Vulkan terrain work and seven native generation workers.
  The packaged trial at the reported scale recorded 30.6 ms median and 56.8 ms p95.
  See `build/gates/phase5/symbolic-release/native-package/` and `build/gates/phase5/run-pwnq_qcd/`.
- D45: 874/874 including GPU in `run-rn02ii6a/junit/`, M4 `run-t83_w0ki/`, 58 Python tests. `travel-replay-vuy80b6c/` both commands, 400 ticks at 20 TPS, both slider ends, tracking, no map pause. Travel max tick 3175 ms.
- Phase 5.2 fixes the mixed-chart safe-ground crash in Kyoki’s client. P5.5 now verifies recording
  and recall across a named-chart arrival. See `build/gates/phase5/recall-repair/p5.5.log`.
- **P5.8 matrix deferred for the prerelease (D39).** `post-carver-cold.3BQgsYEI/` records four cold 8/5 pairs per profile. Normal median 2875.75/784.15 ms, Amplified 3699.90/808.61, Nether 805.23/414.39 and End 124.55/151.30 (UNBOUND/vanilla). End still used more CPU.
  `tall-visible.O5g7nM18/` renders the shipping Normal 8/5 preset: cold 119.309/23.530 s, adjacent 6.451/1.570 and 7.131/0.946 s. 313 columns, two presented frames, 13 cold GPU fills and seven workers.
- D35 fresh Normal tall preset: signed googolplex XYZ, FULL, a native block crossing and restart pass in `compact-tall-preset.E81miXor/`. Paged compact FULL passes in `compact-googolplex-live.jwIEkeWH/`.
  Cold survival portal scaling passed both ways in `prerelease-cold-arrival.n02lt4uQ/`, and the exact symbolic TREE(3) walk passed in `prerelease-d35-native.RWXVK2O4/`. Numerical entry is now mandatory under D46.
- Earlier shared source, saved-light and native initialization diagnostics are preserved in the
  Phase 5.2 history. Those timings predate the upper terrain correction.
- D28: 23 unit/8 native PASS; Amplified client cold and two adjacent GPU terrain requests, seven workers. Unprofiled cold 59.115s/22.929s, both runtimes exit 0.
- Packaged client: user accepted at X40,000,000/Y−4,000 with Iris/Sodium, including build at Y355. Artifact fingerprint in `acceptance/phase5.md`.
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
| P5.4 Nether | Four signed portal walks and fractional save/reopen pass in the D35 portal archives. Native ignition and scheduled fire spread pass in `d35-fire-spread.hf3F1Xfp/` |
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

Phase 6 awaits the full Phase 5 gate and fresh approval.
