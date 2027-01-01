# Phase 5 checkpoint history through D121

This is the evidence index from [STATUS.md](../STATUS.md) at
`7e5c4aa`. Individual results cover different builds and scopes.
Refer to [GATES.md](../GATES.md) for the current requirements.

## Performance

- P5.8 FAIL.
- [D121](phase5-performance-priorities.md#d121-generating-dark-sky) deep SKY retained 516 KiB less per column. 87 lighting and 42 packaged tests passed, two fresh readers matched.
- [4e37064](phase5-performance-priorities.md#d121-admission-on-4e37064) D55 refused eight jobs including the vanilla and full gameplay reruns.
- [0ea8371](phase5-performance-priorities.md#d120-admission-on-0ea8371) D55 refused M1, P5.1, P5.6, P5.8–9 and full rerun.
- [D116](phase5-coordinate-alignment.md#d116-packaged-coordinate-reader) packaged parser 52 positions, 208 paste and 156 argument refusals, earlier X11 replay and 156 Python tests passed.
- [Column encoding](phase5-performance-priorities.md#column-encoder-at-89878b6) rejected at the live save stage.
- [Worker groups](phase5-performance-priorities.md#synchronous-worker-groups-at-86af5bf) isolated after CPU and RSS rose.
- [7b06460](phase5-performance-priorities.md#d115-admission-on-7b06460) D55 refused M1, P5.1, P5.8 and full run.
- [Early generation](phase5-performance-priorities.md#early-generation-records-at-7b06460) 4409 of 5382 region writes, all 368 repeated starts slots changed.
- [D115](phase5-performance-priorities.md#d115-region-durability) dirty eviction and staged retries repaired, 82 tests and diagnostic packaged reopens passed.
- [Six teleports](phase5-performance-priorities.md#six-teleport-save-waits) passed, 36.1 s forcing queued appends. DSYNC rejected.
- [b8a7d1b](phase5-performance-priorities.md#d114-gate-admission-on-b8a7d1b) D55 refused M1, P5.1–2, P5.4–5, P5.8 and full run.
- [Smaller section cache](phase5-performance-priorities.md#ore-section-cache-screen-at-b8a7d1b) rejected.
- [42c064f](phase5-performance-priorities.md#d113-admission-on-42c064f) D55 refused M1, P5.1, P5.6, P5.8 and full run.
- [Vertical corner reuse](phase5-performance-priorities.md#vertical-corner-reuse-on-d112) rejected after longer warm-up.
- [D112](phase5-performance-priorities.md#d112-regular-test-suite) direct JUnit 1268/1268 with physical GPU, diagnostic JAR storage and X11 passed.
- [57d066b](phase5-performance-priorities.md#d111-admission-on-57d066b) D55 refused M1, P5.4–5, P5.8 and full run.
- [Placement streams](phase5-performance-priorities.md#placement-stream-allocation-on-57d066b) rejected.
- [2151601](phase5-performance-priorities.md#ore-host-forwarding-at-2151601) P5.6 nested guards passed.
- [Helper rejected](phase5-performance-priorities.md#reversed-native-helper-pair) on order reversal.
- [42d174c](phase5-performance-priorities.md#d109-admission-after-gameplay) matched and M1 rerun refused by D55.
- [C2](phase5-performance-priorities.md#c2-strip-reuse-at-0888b27) keep D92 strips.
- [C1](phase5-performance-priorities.md#c1-sparse-private-sections-at-842fa04) rejected, at most 1.50 MiB on sampled bodies.
- [842fa04 solo](phase5-performance-priorities.md#first-referrers-at-842fa04) p95 RSS 957 vs 1,035 MiB, reversed from prior solo run. CPU and latency tails over. Matched matrix open.
- [January solo control](phase5-performance-priorities.md#january-1-amplified-control) Amplified 8/5 generation p95 270.058 vs 110.415 ms, RSS 1212424192 vs 828112896 bytes. Pair refused.
- [D104](phase5-coordinate-alignment.md#d104-clipboard-to-storage) Gradle writer allocation 6,978,328 bytes, 1,255 regular tests with GPU passed. See [replay](phase5-coordinate-alignment.md#replay-at-de3e00d).
- [D102](phase5-performance-priorities.md#d102-compact-region-lookups) Shuffled ordinary region probes fell from 36.90 to 6.72 ms and 19.72 to 1.48 MB allocated.
- [D101](phase5-coordinate-alignment.md#d101-signed-leaf-encoding) Large copy and paste median 39.54 to 26.10 MB allocated, 42.10 to 39.27 ms.
- [D100](phase5-worldgen.md#d100-random-spread-candidates) registry spread scans cut caller allocation 62–63% in rows and 10–11% permuted.
- [D99](phase5-worldgen.md#d99-end-center-and-island-sampling) six distant End columns, median BIOMES caller allocation 13,536,036 to 45,920 bytes.
- [D98](phase5-worldgen.md#d98-authored-end-biomes) warmed 8,192-call biome and native band probes fell from 4.65 and 16.51 MB to zero measured bytes. Full vanilla comparison open.
- [D97](phase5-coordinate-alignment.md#live-page-metadata) 24 mixed suites passed 170 cases on a 208 MiB heap. The isolated 224-candidate heap fell from 59.7 to 27.0 MB.
- [D96](phase5-worldgen.md#d96-amplified-biome-sources) isolated 128-chunk sky scan 104.1 to 86.0 ms and 8,631,024 to 7,862,464 bytes.
- [D95](phase5-coordinate-alignment.md#contiguous-fractional-endpoints) mixed 208 MiB G1 replay passed 149 tests. Megabyte command allocation fell from 49.1 to 39.5 MB.
- [D94](phase5-coordinate-alignment.md#high-zero-padding) periodic sum allocation fell from 20,108,296 to 977,160 bytes.
- [D93](phase5-performance-priorities.md#native-ring-searches) native ring metadata alone allocated 2,144 bytes. A full list still costs about 46.6 MB and 5 seconds in isolation.
- [D92](phase5-performance-priorities.md#private-feature-bands) overlapping nine-owner sweep 18.31 to 3.35 ms and 765,288 to 125,744 bytes. Isolated startup backlog 42–50 ticks. 596 Java and 141 Python cases passed.
- [D91](phase5-performance-priorities.md#mixed-terrain-seams) mixed seams dropped from 400–631 to 64 bytes per point. Grid time rose 3.1%, per-block time fell 1.3%.
- [D90](phase5-performance-priorities.md#native-ore-floor-queries) removed 120 bytes per ore floor query in a controlled scan. Whole-writer sampled allocation and GC pauses increased.
- [Private placements](phase5-performance-priorities.md#private-placement-pages) and [pager compression](phase5-performance-priorities.md#uniform-lighting-during-pager-compression) cut isolated allocations. After two failed returns, the [D82 route](phase5-performance-priorities.md#integrated-route-with-the-parked-drain) passed, with peak RSS up 125 MiB vs D79 and an 8,441 ms backlog.
- [P5.1 tracking recovery](phase5-performance-priorities.md#travel-gate-with-an-occupied-stale-column) passed in `run-7iwn92cj/`.
- [P5.6](phase5-performance-priorities.md#dimension-gate-after-compression-and-tracking-changes) passed in `run-fuwugaq6/`. All 326 focused and 129 Python tests passed at D82.
- [D83](phase5-performance-priorities.md#native-portal-preload) passed P5.4 in `run-1249rlcm/` after the fixture timeout. Cold search took 27 ticks with zero synchronous misses. Seven focused Java and 130 Python tests, M4 and two published storage reopens passed.
- [D83 replay](phase5-performance-priorities.md#d83-packaged-return) passed in `package-quk2jamy/`. No Nether backlog warning, roughly 9 s between entry and return, peak RSS 2,082,092 KiB. Server allocation and GC pauses rose.
- [Earlier evidence](phase5-performance-priorities.md#earlier-p58-checkpoints). Stable 60 FPS, generation and vanilla resource targets remain open.

## Arithmetic and movement

- P5.10–11 TODO.
- [D118](phase5-coordinate-alignment.md#d118-ordered-nether-division) 70,000-place Nether scaling median 82.3 → 9.0 ms. Mixed sparse p95 rose.
- [D113](phase5-coordinate-alignment.md#d113-sparse-dyadic-reference) signed shifts and owner controls passed. 479/479 P5.1 and P5.6 Java cases.
- [D111](phase5-coordinate-alignment.md#d111-explicit-reduction-refusals) 26 tests and four server selections passed.
- [68b50a9](phase5-coordinate-alignment.md#signed-server-replay-on-68b50a9) eight signed routes, 52 server selections, 5.7.8 storage replay passed.
- [D2](phase5-coordinate-alignment.md#d2-finite-product-owners-on-d109) on 42d174c, 40 compact and two legacy records, two clean reopens after eight edits.
- [Portal counterexamples](phase5-coordinate-alignment.md#signed-portal-counterexamples-at-8f016a6) 15,744 bounded checks, 576 signed axis phases and 256 private X11 reads. 1,255 regular Java, 5 physical GPU and 155 Python passed.
- [D108](phase5-coordinate-alignment.md#d108-java-17-divisor-trial) Charged TREE query reduced median argument parsing from 16.93 to 11.41 µs. 1,256 GPU-enabled regular tests and 154 Python tests passed. P5.1, P5.2, P5.4, P5.5 and all nine P5.9 lifetimes passed individually. Writer backlog 22,742 ms.
- [D107](phase5-coordinate-alignment.md#d107-binary-tower-threshold) Both standalone compilers and the linked divisor proof passed.
- [D105](phase5-coordinate-alignment.md#d105-player-fractions-at-scaled-anchors) Both standalone Lean checks, linked 4.19.0 replay and signed residual Java controls passed. Numerical entry and equality remain open.
- [D102](phase5-performance-priorities.md#d102-compact-region-lookups) Signed grid splits and decimal/radix compact owner reuse passed.
- [D101](phase5-coordinate-alignment.md#d101-signed-leaf-encoding) Signed byte oracles and 136 parsed quarter-step poses passed.
- [D100](phase5-coordinate-alignment.md#d100-signed-structure-cells) 4,096 signed grid widths and named chart controls passed.
- [D99](phase5-coordinate-alignment.md#d99-signed-end-center-crossings) signed center crossings and distant low-word controls passed.
- [D98](phase5-coordinate-alignment.md#d98-signed-end-clipboard-crossings) 60 signed End poses across three frames with independent cell residues.
- [D97](phase5-coordinate-alignment.md#signed-high-cancellation) 134 signed cancellation and borrow checks, changed frames and 16 corner lookups. No new live traversal evidence.
- [D94](phase5-coordinate-alignment.md#high-zero-padding) 144 signed sums matched independent integers and exact serialized bytes.
- [D93](phase5-coordinate-alignment.md#signed-diagonal-paste) verified 272 signed synthetic poses against independent integer ownership and fractions.
- [D92](phase5-coordinate-alignment.md#clipboard-ownership-after-restart) checked independently derived slab and region keys after scaled and unscaled paste.
- [D91](phase5-coordinate-alignment.md#reopened-checkerboard-selections) adds a separate googolplex eighth and scaled quarter steps.
- [D90](phase5-worldgen.md#reopened-checkerboard-columns) reopened both googolplex expressions and walked back and forth in quarter steps after login.
- [D89](phase5-coordinate-alignment.md#signed-scaled-selections) checked both scales across 1,168 signed steps including restart and mounted travel. 581 Java and 135 Python tests passed, then 29 focused cases including googolplex region edges. General equivalence and numerical TREE entry remain open.
- [D88](phase5-coordinate-alignment.md#signed-position-seed-fields) matched 35,840 routing fields and 17,920 seeds, plus eight terrain and coordinate receipts after restart.
- [D87](phase5-performance-priorities.md#frame-local-terrain-projection) reduced allocations for 1,024 owner/window pairs from 19.88 to 1.14 MB. 558 Java and 135 Python tests passed. Shutdown wait rose to 27.4 s.
- [D86 signed restarts](phase5-coordinate-alignment.md#integrated-restart-checks) retained deadline and order for 32 edits and verified 64 lamp transitions.
- [Corrected P5.1](phase5-coordinate-alignment.md#corrected-travel-replay) passed on 896 MiB after heap failures at 512 and 768 MiB. Writer backlog reached 25,695 ms.
- [Allocation probes](phase5-performance-priorities.md#d86-saved-ticks-and-local-movement) fell 56% for tick metadata and 63–65% for movement. 449 Java and 135 Python tests passed.
- [Expanded P5.7](phase5-performance-priorities.md#generation-and-gameplay-timer-isolation) passed after repairing mixed block and fluid metadata. Published storage reopened twice.
- [D85 paged shifts](phase5-coordinate-alignment.md#periodic-stronghold-pages) cut one shift from 375,756,384 to 10,390,328 allocated bytes. 371 Java cases passed on 256 MiB, 131 Python checks passed and published storage reopened twice. P5.1 passed in `run-r53ywv61/` with 23,931 ms writer backlog.
- [D84 signed finite crossings](phase5-coordinate-alignment.md#signed-finite-crossings) passed two JVMs in `boundaries-d8f2e1b/vehicle-launch/`, 1,168 steps, 32 edits and queued ticks. One conversion dropped from 402,567,712 to 22,480 allocated bytes. 369 Java and 131 Python cases passed. Expanded P5.1 passed in `run-s2qvfkfc/`, writer warning 27,605 ms behind. Both published storage reopens passed in `packaged-storage-n35u4gaa/`.
- [Lean replay and D50 queries](phase5-coordinate-alignment.md) cover signed TREE phases, portal lifts, tower and Graham reductions. 954 regular Java tests with GPU passed in `restart/requirements/residues/regular-junit/`. General numerical entry, equality, migration, unrestricted evaluation and the remaining gameplay matrix stay open.

## Enrollment and clipboard

- P5.12–13 TODO.
- [D120](phase5-performance-priorities.md#d120-saving-dark-sky) compact SKY on save, 86 lighting and 22 packaged cases passed.
- [D119](phase5-worldgen.md#d119-active-dimension-types) stale registry guard, 65 packaged tests passed.
- [D117](phase5-coordinate-alignment.md#d117-compact-paste-scratch) XYZ paste −914,276 allocated bytes, 86 HUD and clipboard tests, X11, archive and storage replay passed.
- [D114](phase5-coordinate-alignment.md#d114-exact-paste-ranges) XYZ paste allocation −14.35%, six X11 altered selections rejected. Six live cases and 109 Java tests passed. Fresh writer passed, D55 refused reader.
- [D112](phase5-performance-priorities.md#d112-development-runs) fixed reentrant noise ownership. Fresh noise restart passed.
- [D110](phase5-worldgen.md#d110-delayed-flat-layers) reef attribution and off-band controls passed in isolation.
- [X11](phase5-coordinate-alignment.md#product-selections-through-x11) 48 product reads and four owners.
- [D109](phase5-performance-priorities.md#c3-island-light-at-fbdc0ff) fixes stale island light on both sides of a loaded edge. 1,264 build tests and [P5.6, P5.9](phase5-performance-priorities.md#d109-gameplay-evidence) passed. 31,254 ms worst warning. D109a rejected.
- [842fa04](phase5-performance-priorities.md#gameplay-follow-up-on-842fa04) P5.3, P5.7 and P5.6 passed individually, 2,000 FULL pairs and 91 Nether assignments.
- [D106](phase5-coordinate-alignment.md#d106-frozen-server-selections) P5.1 and P5.2 passed individually. X11 matched 52 server selections and reopened 48 edits. Three packaged lifetimes passed in package-9jvgtrqn. Startup backlog 10,037 ms.
- [D102](phase5-performance-priorities.md#d102-compact-region-lookups) Both 5.7.8 reopens, two-way owner replay and private X11 passed.
- [Compact crash replay](phase5-performance-priorities.md#d102-compact-crash-replay) interrupted after 639/1,000 data checks.
- [D103](phase5-performance-priorities.md#d103-crash-outcomes) found two kill requests after DONE. Both corrected 1,000-case runs passed with 866 confirmed kills each. All 2,000 receipts matched the seeded schedule.
- [D101](phase5-coordinate-alignment.md#d101-signed-leaf-encoding) 48 owner payloads in each cross-version direction and 192 new X11 reads passed.
- [D100](phase5-worldgen.md#d100-random-spread-candidates) 1,769,472 candidate outputs identical. 1,152 signed placement comparisons after paste passed.
- [D99](phase5-worldgen.md#d99-end-center-and-island-sampling) 12 End BIOMES and NOISE columns byte-identical. 384 new X11 reads passed.
- [D98](phase5-worldgen.md#d98-authored-end-biomes) fixed and ordered End sources matched 786,432 NOISE states. 240 new X11 readbacks passed. FULL and live crossings open.
- [D96](phase5-worldgen.md#d96-amplified-biome-sources) 36 focused tests passed for Amplified sources, sky geometry and storage. FULL, migration and unsupported palettes remain open.
- [D95](phase5-coordinate-alignment.md#contiguous-fractional-endpoints) all 1,504 signed and receipt readbacks passed again.
- [D93](phase5-worldgen.md#d93-native-ring-demand) all 128 native positions matched with explicit biomes. Spawn exhausted heap before the server check. X11 passed 1,088 new and 416 receipt-backed reads.
- [D92](phase5-worldgen.md#d92-edited-terrain-before-save) both edited captures matched across restart. 416 X11 readbacks passed.
- [D91](phase5-worldgen.md#d91-seam-and-clipboard-replay) four server lifetimes passed. Both reopened captures matched D90.
- [384 X11 readbacks](phase5-coordinate-alignment.md#reopened-checkerboard-selections) passed against 48 server receipts.
- [D90](phase5-worldgen.md#reopened-checkerboard-columns) matched two reopened chunks across builds, verified 65,024 direct and tagged biome cells and checked axis and XYZ pastes.
- [D89 columns](phase5-worldgen.md#signed-flat-columns-and-light) matched 126,976 samples after restart. 64 signed and 80 page-edge selections passed.
- [Large copies](phase5-performance-priorities.md#large-coordinate-copies) allocated 27.4% less at 21.0% lower median latency.
- [D88](phase5-performance-priorities.md#shutdown-io-and-numeric-position-seeds) reduced allocation for 1,024 biome lookups from 18.42 to 1.73 MB. All 112 X11 selections passed again. D87 reopened three worlds from each writer and passed [80 X11 edge selections](phase5-coordinate-alignment.md#copied-page-edges). D55 blocked the combined P5.1 replay.
- [D86](phase5-coordinate-alignment.md#signed-x11-selections) compared 131,072 states with light, 2,048 biomes and 126,976 column samples in the datapack Superflat world. All 32 X11 copies matched signed login receipts. P5.2 passed with 70 tests.
- [Inspection races](phase5-resume.md#p513-rendered-inspection-ownership) passed all seven cases in three-lifetime replay `package-aewxlwdw/`. Independent X11 readback through 1,217,289 characters passed. Expanded P5.2 passed with 70 tests, plus 129 Python checks. Other platforms and live multiplayer remain open.
- [Native End arena](phase5-worldgen.md#native-end-arena) passed dormant restart, gateway order, platform, credits and return in `package-ez2iy28g/`. P5.4 passed in `run-5nj23fy9/` including the separate save check. End entry logged 20,906 ms behind.
- [Native Nether pair](phase5-worldgen.md#native-nether-pair) passed exact linked travel both ways after restart in `package-jrlcewvf/`. P5.4 passed in `run-w2q8ocpu/`.
- [Primary noise spawn](phase5-worldgen.md#primary-noise-spawn) passed in `package-_5v2pwd7/` with exact restart, remote edit and return.
- [Concurrent pastes](phase5-resume.md#p513-concurrent-pastes) passed with two captured connections, exact movement, correction and retry in P5.1 `run-8ykbt2sl/` (9 writer and 19 verifier cases including boot).
- [Delayed paste](phase5-resume.md#p513-delayed-play-messages) passed START, credit and final delivery across corrections in `package-19fyi2i6/`, plus 126 Python checks.
- [Corrections and End restart](phase5-resume.md#p513-corrections-and-end-restart) passed three integrated lifetimes in `package-qy7_iqiy/`, 1,156 regular Java cases with GPU at 16122fa in `run-eptp66ve/`, 125 Python tests and two storage reopens in `packaged-storage-sfiguisr/`.
- [Primary creation](phase5-worldgen.md#primary-save-creation) passed 57 focused checks under `connections/primary-9771ac2/`. Bundled controllers still open.
- [Packaged reconnect](phase5-resume.md#p513-packaged-restart-and-stale-confirmation) recovered all 70,164 characters, rejected stale travel and accepted a fresh paste in `package-gtw1fye4/`. Vanilla IDs remained bounded.
- [D70 ground conflicts](phase5-worldgen.md#nether-plant-support) fixed plants over basalt and fire over lava on fresh v12. 106 Java cases and both selected server lifetimes passed in `connections/ground-1276d3b/`. All 91 assignments matched on both live frames. P5.6 failed at 9771ac2 in [Nether pair 12](phase5-worldgen.md#nether-pair-12).
- [Extension light repair](phase5-worldgen.md#extension-boundary-light) passed 119 Java and 124 Python cases in `connections/halo-bb6349a/`. P5.6 passed at 2287b29 in `run-a46qcu1i/` including 2,000 pairs and both occupied checksums. Performance revalidation pending.
- [D68–69 integrated build](phase5-worldgen.md#integrated-nether-checks-at-91abd9d) passed 1,147 Java tests with GPU, 123 Python tests and two packaged storage restarts at 91abd9d. Both vanilla registries matched 91 slots.
- [Translated plan check](phase5-worldgen.md#translated-nether-inventory) rejected five unbound slots in the older D62 archive.
- [Basalt Deltas](phase5-worldgen.md#basalt-deltas) selected 90/91 assignments across five Nether biomes in a split registry diagnostic. D67 matched 99,871 changes. 17 native, 21 registry, four ownership and 119 Python tests passed in `connections/deltas-dc55000/`. Two storage reopens in `packaged-storage-9dwig0b5/`. Twisting vines, stock forest selection and live verification remain open.
- [Huge fungi](phase5-worldgen.md#nether-huge-fungi) passed 50 Fabric tests, 119 Python tests and two storage reopens in `connections/fungi-dd9aefb/` and `packaged-storage-ltcm_fd3/`. D66 selects 53/53 assignments on the three-biome registry board. 512 controlled cases matched 40,431 writes.
- [Weeping vines](phase5-worldgen.md#nether-weeping-vines) passed 87 intermediary tests in `connections/vines-eda05cb/` and two storage reopens. D65 selects 52/53 checkerboard assignments in the registry test.
- [Basalt pillars](phase5-worldgen.md#nether-basalt-pillars) passed 55 development and 68 intermediary tests under `connections/nether-9cb347c/`. The D64 registry test selects 51/53. D62 at 48/53 remains the last live result. D63–D67 need server replay. P5.6 also requires fungus, contribution and delta tests.
- [Nether floors and vegetation](phase5-worldgen.md#nether-ground-and-vegetation) passed 41 development, 55 packaged and 119 Python tests. Controlled replay matched 81,186 writes. D55 declined the full writer. D63 selects 50/53 in the registry test.
- [Nether mushrooms](phase5-worldgen.md#nether-mushroom-patches) raised checkerboard selection to 48/53. Two translated frames gained 39 mushrooms each. All 45 center mushrooms in the independent registered-patch replay matched on restart. Five assignments remain open in `connections/mushrooms-4d35497/inventory.md`.
- [Nether fire](phase5-worldgen.md#nether-fire-patches) raised checkerboard selection to 42 of 53. Two translated frames each gained 152 fires. Separate servers matched five soul and six ordinary fires in an authored biome. In `connections/placement-c683a78/` 123 focused, 47 packaged and 119 Python tests passed. Inventory exits 2 with 11 gaps. Upper Nether case 20.843 vs 17.483 s with changed assertions.
- [Nether springs](phase5-worldgen.md#nether-lava-springs) raised checkerboard selection to 37 of 53. Two translated centers matched 207 lava ticks each. The negative board retained 194 after restart. In `connections/springs-503fd7b/` all 113 focused, 42 packaged and 119 Python checks passed.
- [Native flow](phase5-worldgen.md#natural-flow-after-restart) reached both natural outlets on restart and scheduled both follow-ups in `connections/flow-3ca49c0/board-verify.log`.
- [Live placement inventory](phase5-worldgen.md#live-extension-inventory) matched five dimensions after eviction and restart in `features-2dc51d1/live/`.
- [Nether glowstone](phase5-worldgen.md#nether-glowstone-extensions) raised board selection from 22 to 28 of 53 slots. Both processes matched 31 emitters and 114 lit faces, including four across chunk edges. Across 18 FULL chunks only 616 air blocks became lit glowstone. All 110 focused, 29 packaged and 119 Python tests passed in `connections/glow-0c097cd/`.
- [Density dispatch](phase5-worldgen.md#density-dispatch-in-packaged-worlds) fixed 0/11 runtime name matches and a foreign class collision. In `automatic/density/` 17 named tests passed, 11 repeated on the intermediary diagnostic JAR. The [rebuilt production JAR](phase5-worldgen.md#candidate-replay-at-54450aa) passed density-remap and reopened all 36 published fixture records twice in `packaged-storage-x35ze8i7/`.
- [Density ownership](phase5-worldgen.md#density-provenance-on-reopen) in `automatic/density-ownership/` matched 900 original samples after 411 changed. P5.6 passed both lifetimes in `run-sv5boh8v/` including 1,000 FULL pairs per dimension, occupied checksums, fountain retirement and live placement checks. The [published 5.7.8 replay](phase5-worldgen.md#published-578-storage-replay) in `packaged-storage-blak2ygs/` retained 36 translated records across two diagnostic reader JVMs, 91 original hashes and 93 copy hashes. Withheld End data detected. FULL seams and performance reruns remain open.
- [Vanilla baseline](phase5-worldgen.md#vanilla-registration-baseline) matched 489 static resources and 2,491 assignments in `connections/vanilla-features/inventory.json`. At 54450aa all 1,080 regular Java tests with GPU and 12 packaged tests passed.
- [Bound placements](phase5-worldgen.md#bound-extension-placements) passed 89 focused Java tests, 12 packaged cases and the storage replay in `connections/resume-54450aa/placement/`.
- [D48/D56](phase5-worldgen.md#fixed-source-adapter) fixed-source fixture retained 346 patch blocks and 331 ores through eviction and restart in `features/fixed-PpZaSO4I/`.
- [Normal mineshaft](phase5-worldgen.md#ore-conflicts-at-a-mineshaft) preserved 152 pieces and four carts including consumed loot through a shift, return and restart in `guarded-Yf7yF5DD/`.
- [Storage ownership](phase5-worldgen.md#storage-ownership-before-enrollment) passed 170 focused tests including a store reopen after clearing caches and 13 new regressions in `connections/route-final-junit/`.
- [Nested paths](phase5-worldgen.md#nested-dimension-paths) passed 7 isolated cases before the ancestor link guard in `automatic/nested/overlap-green.log`. All 14 offline copy tests passed in `copy-nested-green.log`. Parent GameTest compiled.
- [Late reader checks](phase5-worldgen.md#storage-paths-on-later-opens) passed the focused suite. P5.1 server replay passed.
- [Foreign keys](phase5-worldgen.md#logical-generators-in-other-namespaces) passed 189 tests in `connections/foreign-replay-junit/` and P5.2.
- [Automatic noise](phase5-worldgen.md#automatic-noise-enrollment) selected compatible tall profiles.
- [Registry reload](phase5-worldgen.md#preset-and-foreign-registry-reopen-at-d6797e8) preserved 18 preset edits and two foreign edits across JVMs.
- [Short windows](phase5-worldgen.md#registered-runtime-windows) passed the join packet check and all 1,007 regular tests with GPU in `connections/automatic/windows/after-compile.log`.
- [Checkerboards](phase5-worldgen.md#checkerboard-biome-sources) passed 96 focused tests in `connections/automatic/checkerboard/reduced-junit/`. Separate JVMs matched signed remote cells and reopened four valley records. D55 refused server admission at 4,021 MiB.
- [Single Biome](phase5-worldgen.md#single-biome-creation-screen) creation and Re-create passed in 101 focused tests in `connections/automatic/primary/recreate-junit/`.
- [Custom Superflat](phase5-worldgen.md#custom-superflat-worlds) passed all eight new checks in 109 focused tests under `connections/automatic/superflat/corrected-tests-junit/`. Three processes matched saved settings. Server preflight found 3,828 of 4,992 MiB required.
- [Datapack Superflat](phase5-worldgen.md#automatic-flat-dimensions) retained layers, light and saved records across separate processes in `connections/automatic/flat-dimensions/native-{write,read}.log`. All 189 focused tests passed in seven sequential processes (`flat-dimensions/summary.log`).
- [Tagged biomes](phase5-worldgen.md#checkerboards-from-biome-tags) passed 65 P5.1 JUnit checks and five registry reopens in `automatic/tagged/`. D55 declined live tests at 3,464 MiB. P5.1 and P5.6 subsequently passed on servers. Native primary keys, custom generators, live clients, portal graphs, wider structures and D19 overlap remain open.
- [D49](phase5-resume.md#p513-native-inspection-and-rendered-clipboard) passed 105 focused tests and packaged Sodium/Iris block inspection and 70,162-character copy back.
- [Quoted standalone axes](phase5-resume.md#p513-standalone-axis-clipping) passed 67 focused tests and private X11 readback including 70,088 characters.
- [Inspection lifetime](phase5-resume.md#missed-inspections-and-replaced-block-entities) passed 163 focused tests, P5.2 and private X11 readback through 70,365 characters after fixing stale writes. The prior cf3501e build passed all 1,080 regular tests with GPU.
- [Inspection data](phase5-resume.md#p513-inspection-text-filters) passed both native parsers on all UTF-16 units and private X11 copies up to 70,365 characters.
- [Confirmed paste](phase5-resume.md#p513-paste-view-ownership) now requires paste protocol v2 on both ends. P5.2 passed with 62 tests in 15 suites under `connections/paste-lifetime/`. P5.1 server paste and inspection passed.
- [Clipboard retries and page handoff](phase5-resume.md#p513-copy-retries-and-page-worker-lifetime) passed P5.2 with 66 Fabric tests and a separate 70,260-character corrected X11 copy in `connections/clipboard-1a06042/`. Platform limits and client reconnect/restart remain open.

## Gameplay and restart

- D35 storage: 9 chunks, 4 owners, 4 logs after reopening at zero and both signed googolplex windows. See `build/gates/phase5/restart/footprint.log`. [P5.9 compact launch](phase5-resume.md#isolated-gameplay-heap-and-d55) corrected three excluded single-session selectors. All 113 Python tests passed in `connections/resume-54450aa/python.log`, including the selector checks. [P5.9 passed all nine lifetimes](phase5-resume.md#d35-server-replay-at-2547722) in `d35-7678uerc/`.
- [P5.1 at 9894e74](phase5-performance-priorities.md#restart-replay-at-9894e74) passed 91 unit cases and three selected restart worlds. D55 declined the full server replay.
- [P5.1 after login repair](phase5-resume.md#travel-replay-after-the-login-repair) passed in `run-p5fas_9j/` at 5ac6866.
- [P5.1 with both optimizations](phase5-performance-priorities.md#two-server-replay-with-both-changes) passed at 6f5421c in `run-_qzm897z/`. Shutdown reached 1,278 MiB of 1,280 MiB.
- [P5.13 boundary](phase5-resume.md#p513-native-clipboard-at-the-export-boundary) private X11 readback passed at 65,535–65,537 bytes.
- [P5.1 corrected walk](phase5-resume.md#checkerboard-walk-clearance) passed `run-pqn_2s6w/` with eight compact worlds reopened, 896 MiB heap. Writer lag warning 83,298 ms. The 768 MiB save exhausted heap. P5.2 passed `run-vgmocxuy/` with 161 focused JUnit tests across 29 suites available. Earlier P5.1 passed `run-m8xkmy6h/` including numerical command dispatch, restart, paste and inspection. Lag warnings 2,189 and 2,598 ms.
- [Heap profiles](phase5-resume.md#isolated-gameplay-heap-and-d55).
- [P5.2 and P5.13](phase5-resume.md#p513-native-placement-and-stale-hud-views) passed 101 focused tests in `connections/placement/final-affected.log`.
- [P5.2 passed](phase5-resume.md#p52-temporary-hud-storage-and-receive-timing) against fresh reports in `connections/transient/fresh-junit/`. Both JARs reopened the other's eight pages. Live placement pending.
- [968 regular tests with GPU](phase5-resume.md#regular-suite-after-hud-and-arena-changes) passed at `320d1fc`. D55 declined P5.6 verification in `run-2swzifwt/`. Real reconnection remains open.
- [P5.3](phase5-resume.md#p53-native-respawn-and-chunk-completion) passed both server lifetimes in `run-ksfdhkpj/` after tick-boundary respawn and legacy stamp repairs.
- [Pager and POI checks](phase5-resume.md#pager-regression-checks-after-the-decimal-terrain-and-flush-changes) passed 1,087 regular tests with GPU before hook relocation. After relocation P2.7 passed and P5.3 passed in `run-itlkq4v8/`.
- [Pager recovery](phase5-resume.md#pager-crash-replay-after-the-flush-change) passed 1,000 cases, 871 process kills and 305 damaged tails.
- [Remote reconnect](phase5-resume.md#player-tickets-during-remote-login) passed P5.3 again in `run-yuggd01_/`. Zero holders and tickets at tick 100, previously 841 and 25. Login 9 s, lag warning 5,683 ms. 190 focused tests and P5.2 passed.
- [P5.4](phase5-resume.md#portal-retry-with-the-login-repair) passed in `run-s5p2_m1t/` with a 1,280 MiB heap after the 512 MiB failure in `run-jzdy_ex5/`. P5.5 passed `run-7i7sfru4/` at 512 MiB after the 384 MiB writer exhausted heap.
- [P5.7](phase5-resume.md#catch-up-at-ab0b940) passed in `run-ay0fsipq/` including piston ownership. All 10 crash restarts passed earlier in `native-recovery-rb3f5rd2/`.
- P5.1 passed at 54dd51e in `run-el3r1f7_/` including interrupted arrival. [Packaged flight and maps](phase5-performance-priorities.md#packaged-playtest-at-930e3a2) passed at 930e3a2 in `package-i193j4ju/` after fixing the 1/3 palette constructor mapping. [Interactive setup](phase5-performance-priorities.md#interactive-performance-review-on-december-22) reached pause in 85.7 s, including a 25.76 s stall. P5.9 at 350ffa5 in `run-73x1ag1k/`.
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
