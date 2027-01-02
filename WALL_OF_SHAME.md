# WALL OF SHAME

Failed approaches, with evidence, so nobody retries them. Read before choosing an approach.
Format: **date · phase · what was tried · what happened (evidence) · do not retry unless …**

## Inherited from attempt 1 (see SALVAGE.md)

- **2026-10-24..26 · whole project · proof-machinery before function.** 196 commits built exact-migration code for individual
  entity types (Arrow, Cow, Chicken), tick-collector order admission and checkpoint-process verifiers before any live rebase ran.
  Its own acceptance doc: live origin "stays zero". Do not retry unless a single end-to-end rebase already works.
- **2026-10-24..26 · governance · 807 KB `STATUS.md`.** Unreadable as agent context and a source of drift. Cap is 150 lines (`M2`).
- **2026-10-24..26 · architecture · 8,192-block sectors with a 6,144 threshold.** Forces a rebase every ~6k blocks, so only a perfect
  invisible rebase is viable. Use the widened frame (`D6`).
- **2026-10-24..26 · architecture · 376 mixin files.** Maintenance and compatibility cost. Historical remedy was a60-mixin budget (`M3`); Kyoki fully removed that restriction on2026-10-31, so it is not an active rule.

## Attempt 2

- **2026-10-28 · Phase 0 · Loom 1.6.12 on Gradle 8.14.3.** `Could not create an instance of type LoomProblemReporter`
  (`Problems.forNamespace` missing). Use the pinned 8.8 wrapper (`D7`), never the system Gradle.
- **2026-10-28 · Phase 0 · Maven Central HTTP 429 in the cloud container.** `repo.maven.apache.org` and `repo1.maven.org` throttled the shared
  egress IP mid-build (LWJGL, JUnit). Not a project defect. Workaround was a user-level Gradle init script pointing Central at Google's mirror
  (`maven-central.storage-download.googleapis.com`), kept out of the repo. On a normal machine this does not apply.
- **2026-10-28 · Phase 1 · gate `P1.7` asked for ≤ 24 bytes per position at magnitude ≤ 2^63.** Not achievable: 3 × 64 bits = 24 bytes with zero
  bytes left for lengths or framing. The gate target was written without doing that arithmetic. Amended to 26 (`D12`) and flagged for Kyoki; do not
  "fix" it by dropping length information (non-canonical, ambiguous).
- **2026-10-28 · Phase 2 · crash fuzz found a real durability bug.** With warm budget 0, zero-length chunks and delete markers weighed 0 bytes and were never
  evicted, so reverts/deletes were not durable. Fix: every warm entry weighs >= 1 byte. Lesson: size accounting must never be 0 for a live entry.
- **2026-10-28 · Phase 2 · fuzz harness ran ahead of the parent's reads.** First "failures" were the model being out of sync, not the pager. Fixed with
  lock-step (worker blocks on "go" after each ack). Do not remove the lock-step.
- **2026-10-28 · Phase 2 · GameTest server never creates datapack dimensions.** Vanilla `TestServer` builds only the flat-preset dimensions with an empty
  existing registry, so `unbound:overworld` did not exist and P2.6 failed. Fix is a test-only mixin (`src/gametest`, `SaveLoadingMixin`) merging the datapack
  dimension; M4 keeps it out of the production JAR. Do not weaken the test to the vanilla overworld.
- **2026-10-28 · Phase 2 · `PhysicalChunkPosition` threw for edge neighbours.** Vanilla reads and saves chunks past +-30M next to edge chunks. Reads now return
  absent, writes are dropped and counted (`D15`).
- **2026-10-28 · Phase 2 · fuzz does not catch a skipped tail truncation** (salvage masks it). `RegionLogRecoveryTest` does. Do not rely on the fuzz alone.

- **2026-10-28 · Phase 3 · tall dimension ran the gametest JVM out of heap.** A 4,064-block dimension with ~1,024 loaded chunks (254 sections + light each) OOMs at
  -Xmx2g. The shared fixture world now uses the standard overworld type; only `verticalRebaseFall` uses `unbound:testtall`. Measured, recorded in `D17`.
- **2026-10-28 · Phase 3 · GameTest server generated no structures.** `GeneratorOptions.shouldGenerateStructures` is off in the test server, so the fixture had zero
  structure starts. Mixing `StructureAccessor` is not enough (`STRUCTURE_STARTS` reads the options). Fixed by a test-only `GeneratorOptionsMixin` (M4 keeps it out).
- **2026-10-28 · Phase 3 · GameTest drops a re-added Runnable.** `GameTestState` keys scheduled runnables by identity, so a step loop re-scheduling itself stalls after
  one tick. Always schedule a fresh lambda each tick (`RebaseHarness.run`).
- **2026-10-28 · Phase 3 · stale `build/gametest/world`.** A world from a different dimension type produced bogus heightmap warnings and "UUID already exists".
  Delete it before direct dev runs (`run_gametest.py` and the kill/reopen scripts do).
- **2026-10-28 · Phase 3 · GameTest runs every test at once; they all rebased the same world.** The first full run showed identical +-N sector rebases looping
  (tests undoing each other). `RebaseHarness.run` now holds a global lock so the heavy tests run one at a time; their tick limits are raised because queued tests burn ticks.
- **2026-10-28 · Phase 3 · loader waited on `getLoadedChunkCount()` alone.** Player and forced-chunk tickets inflate the count, so the snapshot raced chunk loading
  ("chunk -8208,-16 is not loaded"). The fixture now waits for every chunk of the square to be FULL.

## Phase 3 observation: ConcurrentModificationException in an IO worker (unresolved, not fatal)
- Seen once in a full gate-3 run: `Failed to store chunk [-4, 6]`, `NbtCompound.write` -> `RegionBasedStorage.write` (vanilla path, on IO-Worker).
- A compound was mutated while the IO thread serialized it. It did not fail any test in that run. Cause not yet found; candidates: a save racing a rebase purge, or a vanilla entity-save race.
- Evidence: build/gates/phase3/GAMETEST_RUN.log around 21:33:24. If it recurs, capture which dimension and whether a rebase was mid-flight.

## 2026-10-29 · handoff / verification provenance
- The gate archived its main GameTest XML but checkers still read shared `build/gametest/junit.xml`, overwritten by restart/kill runs. Filtered methods call `complete()` and therefore appear PASS without executing.
- Evidence: `build/gates/phase3/GAMETEST_JUNIT.xml` contains the real ~44-minute suite; final shared XML reports the same heavy methods in ~1.7 s. Do not treat those filtered completions as evidence or rerun expensive suites to diagnose report routing.
- Source review also found P3.3 chaos is horizontal only and snapshot diffs omit stored tick problems. Keep those gaps visible; do not infer coverage from method names.

## 2026-10-29 · Phase 4 · first live generation smoke
- Creating a new `StructurePlacementCalculator` for every chunk repeated vanilla's 128 biome-adjusted stronghold searches. The first FULL chunk spent its workers in `BiomeSource.locateBiome`, not useful chunk progress.
- Captured `build/gates/phase4-first-smoke.threads.txt` (server waiting in placement discovery; workers computing ring biome adjustment) and stopped the disposable test JVM with SIGTERM. Main log: `build/gates/phase4-first-smoke.log` (exit 143). Reuse calculators per immutable frame and use lazy logical stronghold discovery before retrying.
- Second smoke reached both FULL chunks in 10.844 s; the only differing NBT field was `PostProcessing`. Source review (`ThreadedAnvilChunkStorage.makeChunkTickable:653-658`, `WorldChunk.runPostProcessing:451-466`) shows FULL precedes queue execution. Compare both chunks after the same post-processing lifecycle step, retaining resulting blocks/ticks and the queue; do not sort or discard pending fluid updates merely to pass. Evidence: `build/gates/phase4-second-smoke.log` and its archived XML.
- Feature-noise runtime tests found an inherited-field mixin error: shadowing `seed` directly in `DualNoiseBlockStateProvider` fails because the field is declared in `AbstractNoiseBlockStateProvider`. Java compilation alone does not validate mixin shadows. Evidence: `build/gates/phase4-feature-compile.log`, `FeatureNoiseTest` XML. Use an accessor at the declaring class or a matching superclass hierarchy.
- Third smoke retained all state after matching post-processing lifecycle: only block/fluid tick list order differed (183/183 and 16/16 entries, exact record multisets equal). `ChunkTickScheduler.toNbt:105-115` writes heap iteration; `disable:118-125` recreates tie order from list order, so silently sorting test NBT is unsafe. D24 makes fresh generation order deterministic and saves established execution order. Raw evidence: `build/gates/phase4-third-smoke.log`, `build/gates/phase4-third-smoke-diffs/`, `build/gates/phase4-third-smoke-junit.xml`.
- Fourth smoke passed strict chunk/entity comparison (18.742 s), but wider samples found real decorated-block differences: frame sample 0 (1012,1015) has 48 granite/andesite differences and five kelp blocks; positive 10^9 run 2 has 20 diorite/andesite differences; the first server border overlap differs in lush-cave plants. These are not palette ordering differences. Retained: `build/gates/phase4-frame-scale.log`, `phase4-frame-scale-junit.xml`, `phase4-frame-scale-diffs/`, and `analyze_snbt.py`. Diagnose the generation stage/randomness/order; do not normalize away blocks or ticks in comparisons.
- Initial P4.4 failed with near p=2.9607e-7 and far p=4.5361e-12. Tile-seeded full noise configurations change the world seed's fixed climate Y phases; source investigation and a focused regression precede any production correction. Initial P4.5 villages passed (232/211), but desert pyramids had only 12/8 eligible candidates: the rare-structure sample is inadequate for a stable ±15% density comparison. Keep the seeds and thresholds fixed and improve coverage. Evidence: `build/gates/phase4-production-statistics.log`, `phase4-statistics-initial-xml/`.
- The bounded stage probe confirmed all nine native CARVERS neighbors are identical between frames. FEATURES executes center-before-west in one frame and west-before-center in the other, and mutable cross-chunk writes change the final blocks. Evidence: `build/gates/phase4-feature-stage-probe/` (stage snapshots and `order.txt`), `phase4-feature-stage-probe-junit.xml` (11.938 s failure). D25 fixes production inputs/order; serializing worker execution alone cannot establish a canonical order for future neighboring chunks.
- The first isolated-input live probe found native `PalettedContainer.copy()` retains palette resize listeners: `SingularPalette.copy()` returns itself, and `ArrayPalette.copy()` retains its listener. Expanding a copied AIR palette resized the source and then failed in `EmptyPaletteStorage.swap` (range 0..0); this is not an independent mutable generation input. Evidence: `build/gates/phase4-isolated-feature-probe.log:187` and the following unrecorded-mutation guard. Reconstruct fresh palettes with listeners bound to the new container; cover empty-palette and capacity-growth mutations before retrying.
- Ordinary pristine baselines alone do not prove safe future regeneration. `ChunkRegion.isValidForSetBlock:250-266` permits feature writes into FULL neighboring chunks (`setBlockState:274-295`), and features also read mutable neighbors. Regenerating an elided chunk could therefore overwrite a neighboring build or change its own output after that build. `PristineTerrainChunk` keeps its source-backed pre-access baseline and entity-empty regression tests, but ordinary elision remains behind the hard capability guard `REGENERATION_NEIGHBORS_ISOLATED=false` until generation reads/writes are isolated and real regenerated overlaps pass. Do not enable it merely because snapshot equality tests pass. Proven all-VOID elision remains enabled; ordinary terrain and uncertain protochunks still persist (D3/D14 gap in progress).
- The first strict vertical overlap failed at logical (497,16,592) in slab +1 (32.687 s): generating a clipped source band loses terrain below its physical window, which changes features inside the visible overlap. Evidence: `build/gates/phase4-vertical-overlap-first.log` and its archived XML. Generate the complete finite source band privately, merge feature owners there, then project blocks/state and native lighting; do not loosen overlap assertions or generate ghost blocks beyond packed BlockPos Y.
- The fixed statistical run computed passing biome/seam results and structure counts (villages 225/245, desert pyramids 1501/1465, jungle temples 2503/2504, mineshafts 4148/4117), but its structure method exceeded its 20-minute timeout (whole invocation 27m28s). This remains failed evidence: `build/gates/phase4-production-statistics-fixed.log`, `phase4-statistics-fixed-xml/`. Avoid expanding every village's child graph merely to test nonempty-start eligibility: prove the native initial-piece equivalence against actual starts before optimizing that redundant work. Keep the fixed sample, seeds and thresholds.
- Isolating blocks without structure-piece state drops native FEATURES mutations: `ShiftableStructurePiece` stores adjusted `HPos`/`BB`, huts persist Witch/Cat flags, temples persist chest/trap flags. Its average-height adjustment also samples only the current owner chunk, letting private owners choose different heights for one straddling piece. Preserve generic per-piece NBT changes and derive average-height geometry from the complete bounded piece footprint during generation. Capture header-only structure lookups as well as terrain chunks. Identical final chunk bytes alone cannot prove this state was retained.
- Fresh generated entities can inherit live clock inputs: ocean-ruin drowned consume time/moon-dependent `LocalDifficulty`; cats consume moon and can bypass the private region through `toServerWorld().getStructureAccessor()`; zombie/skeleton initialization reads `LocalDate.now()` for Halloween gear. Use the scoped generation environment and generic region query routing, leaving ordinary gameplay unchanged. Source pointers are recorded in the production helpers and hook tests; do not rely on calm test-world time as a determinism guarantee.
- The bounded ordinary-pristine live probe rejected all eight fixed default-terrain candidates; it did not prove ordinary elision. Evidence: `build/gates/phase4-ordinary-elision-first.log`, `phase4-ordinary-elision-first-junit.xml`. The immutable classifier requires empty post-processing, BEs, generated entities and upgrade work; vanilla aquifer fluid blocks create post-processing work. Do not search indefinitely for a passing coordinate or loosen the classifier without a regeneration proof. A separate dry, undecorated test profile can exercise the safe nonvoid subset without claiming default aquifer terrain is pristine.
- The first guaranteed-placement temple fixture failed because placement alone does not imply a valid native start. Retained FULL chunk data at (0,0) has ocean surface 63 and floor ~48; `BasicTempleStructure:28-30` rejects ground below sea level, and `getHeightInGround` subtracts one from the surface. Evidence: `build/gates/phase4-straddling-structure-live-junit.xml` (32.606 s), its log and retained pager records. Preflight a bounded fixed list through actual source start validation before decorating; keep the four-chunk/state assertions unchanged. No engine regression was established by this fixture failure.
- A validated real temple retained initialized bounds/height/chest flags and identical four chest loot seeds, but its brushable block used `pos.asLong()` as the archaeology loot seed (144585781207101 vs -35884210700885955 across frames). Native `DesertPyramidStructure.placeSuspiciousSand` calls the setter through `method_51182`; fix that seed call using logical addressing, never remap physical BlockPos packing globally. Evidence: `build/gates/phase4-combined-fixture-live-junit.xml` (49.988 s), `phase4-combined-fixture-live-diffs/2185140616/`.
- First completion-gate attempt intentionally stopped with SIGTERM (143) during M1 after the scope audit found two real source gaps: projected tall chunks have no STARTS until INITIALIZE_LIGHT, breaking fresh structure lookup; direct monument piece decoding omits the native Base's internal room graph, which vanilla restores in `OceanMonumentStructure.modifyPiecesOnRead`. Retain `build/gates/phase4/run-xmbxrkoz/` and `phase4-completion-gate.log`; partial progress is not a completed gate. Publish projected headers at STARTS and preserve vanilla monument reconstruction under the captured logical context before retrying. Both server/benchmark runners now fail closed if old-world cleanup fails.
- The early STARTS live regression reached a valid projected header but immediately queried the locate cache before vanilla's queued publication (`ServerWorld.cacheStructures:1490-1492`). Evidence: `build/gates/phase4-early-starts-live.log` and its XML. Yield for that native task, then still require START_PRESENT before FEATURES; do not change production or weaken the cache assertion. The first retry used an older isolated test binary (`phase4-early-starts-stale-binary.log`); it is not evidence for the corrected test. Recompile the diagnostic classpath explicitly after source edits.
- Full gate `run-77dh125r` failed before the scale suite: M1's test worker exited 137 during seams, then the GameTest Gradle daemon disappeared and the benchmark launcher exited -9. There is no Java exception or accessible kernel OOM evidence; do not claim a diagnosed engine or heap failure. Cgroup peak memory was 14,464,061,440 bytes on the shared 14-GiB machine. Preserve `build/gates/phase4-final-gate.log` and the invocation directory. Retry with a 1-GiB Gradle orchestration heap through GRADLE_OPTS; leave the 2-GiB test and 3-GiB server heaps, sample counts and checks unchanged.
- Full gate `run-0nyk5vul` completed FAIL (10 pass, 6 fail, 0 todo). M1 passed all 287 tests; all meta/biome/density checks passed. Real generation exposed two new defects: magnitude -10^6 run 1 differs in 12 oak-leaf distance states; frame sample 4 differs in five (native TreeFeature HashSet iteration depends on physical coordinates). Border and vertical generation instead trip the structure-clone serialized-state guard. Benchmark also hits that guard during warmup, so it provides no performance verdict. Retain the gate's unique unit/XML/log archive and fresh raw snapshots `401521402`/`3819911313`; never normalize these leaf states or drop clone validation merely to pass.
- After tree/bounds fixes, `run-jiaht1li` passed M1 (294 tests) and all meta checks, then passed the former -10^6 failure but found 138 actual cave-vine differences at -10^9 run 1, with resulting light differences. VegetationPatchFeature traverses a position HashSet while consuming nested-feature randomness; the waterlogged subclass feeds the same loop. Stopped the invalidated gate/server with SIGTERM (143) during the 1,000-pair run to avoid duplicating expensive verification. Retain `build/gates/phase4/run-jiaht1li/`, `phase4-vegetation-ordering-interrupted.log`, raw `629209533`, and the frame thread capture. The first focused flat-floor fixture unexpectedly passed unchanged production (`phase4-native-vegetation-inadequate-fixture-xml/`); it did not reproduce the hazard and cannot validate a correction. Strengthen the fixture's actual hash-layout precondition before applying the fix.
- **2026-10-30 · P4.1/P4.2 · native leaf propagation order.** The actual private `TreeFeature.placeLogsAndLeaves` regression reproduced different leaf distances after translating a fixed canopy/trunk world (`build/gates/phase4-native-leaf-order-red.log`, `phase4-native-leaf-red-xml/`). Native distance buckets pop a physical-hash-dependent position and can lower the active distance while scanning neighbors; equal-height decorator inputs also inherit hash order. Logical generation now uses a hash membership index plus a coordinate-ordered tree index for these native tree sets, including collection-array copies and real iterator removal. All four active-Mixin native/helper/decorator tests pass (`phase4-native-leaf-order-fixed.log`, `phase4-native-leaf-fixed-xml/`). The full magnitude/frame proof still must rerun; no comparison discards or normalizes leaf states.
- **2026-10-30 · P4.3/P4.7/P4.8 · native structure cloning discarded jigsaw reservation bounds.** The diagnostic isolated the guard failure to `minecraft:jigsaw` at start [24,29]: saved BB maxY 68 became 66; other starts lost 12 and 2 blocks (`build/gates/phase4-clone-state-diagnostic.log`). `StructurePoolBasedGenerator:249-257` deliberately expands a piece's reservation, but `PoolStructurePiece:60` recomputes its template box on read. Two native-template regressions failed first (`phase4-native-jigsaw-bounds-red.log`, `phase4-native-jigsaw-red-xml/`). Logical clones and captured disk reads now restore the complete saved box through one generic accessor, retaining decoded fields, monument room reconstruction and strict full serialized-state validation; ordinary native reads remain unchanged. All 17 focused bounds/serializer/monument/projection/metadata tests pass (`phase4-native-piece-bounds-fixed.log`, `phase4-native-piece-bounds-fixed-xml/`). Full gate rerun remains required; do not remove the guard or replace a decoded piece with a partial field copy.
- **2026-10-30 · P4.1/P4.2 · native structure-reference order feeds shared decorator randomness.** `StructureAccessor:73-80` visits packed chunk references in physical hash order; `ChunkGenerator.generateFeatures:287-291` supplies one decorator RNG to all starts of that structure. Actual accessor tests with native temple starts reproduced different per-start draws after translation, retaining the missing/DEFAULT filtering and ordinary native path (`build/gates/phase4-native-vegetation-fixed-structure-red.log` and its XML directory). The first fixture failed on `getStructureReferences().put` because vanilla exposes an unmodifiable view; this was a test setup error, corrected with `Chunk.setStructureReferences`, not an engine defect (`phase4-native-position-order-red.log`). Logical generation now sorts a private copy of bounded physical references by signed chunk X/Z through the existing query hook; native gameplay iteration is unchanged. All 11 active-Mixin tree/vegetation/structure/region tests pass (`phase4-native-position-order-fixed.log`, `phase4-native-position-order-fixed-xml/`). Full live gate remains required; do not sort test output or reseed individual starts to hide this chain.
- **2026-10-30 · P4.2 · native vegetation position order.** A strengthened 144-position/four-height ceiling fixture using the exact native `moss_patch_ceiling` config reproduced 82 cave-vine state differences (`build/gates/phase4-native-position-order-red.log`, `phase4-native-position-order-red-xml/`). The earlier 36-position set stayed below the bucket capacity where the one-sector hash perturbation changes traversal. The shared dry/waterlogged `generateVegetation` argument now gets canonical position iteration in logical generation, using the renamed shared `GenerationPositionOrder`; ordinary native input identity and original sets stay intact. All six tree/vegetation cases pass, including actual native column/berry/age providers (`phase4-native-vegetation-fixed-structure-red.log` and its XML); the two separate structure-order cases in that invocation intentionally remain red. Full magnitude/frame proof still must rerun; no vine state or resulting light is normalized away.
- **2026-10-30 · P4.8 · private STARTS clones lost vanilla's carver-settings memo.** `NoiseChunkGenerator.carve:228-233` visits 289 neighbor headers per raw column; fresh header clones discarded `Chunk.getOrCreateGenerationSettings` and repeated the same native biome selection. A registry-backed near/far regression failed first because header capture performed zero selections rather than retaining one (`build/gates/phase4-native-carver-settings-red.log`, `phase4-native-carver-settings-red-xml/`). Each existing cached header now retains the exact native immutable `GenerationSettings` reference selected under its captured source context and installs it on independent clones. All 15 active-Mixin source/snapshot/monument/bounds tests pass (`phase4-native-carver-settings-fixed.log`, `phase4-native-carver-settings-fixed-xml/`); cache bounds, palette and mutable piece ownership are unchanged. No timing improvement or P4.8 pass is claimed; the matched live benchmark remains required.
- **2026-10-30 · P4.6 · outer rings omitted preferred-biome adjustment.** Completion audit found `LogicalStrongholds.query` adjusted only the finite vanilla candidates, then added raw outer keys directly; existing tests covered geometry/laziness only. Two new native search/placement regressions fail at ordinary and 10^100 rings while both inner-candidate goldens pass (`build/gates/phase4-outer-biome-adjustment-red.log`, `phase4-outer-biome-adjustment-red-xml/`). Stopped `run-wdizzgix` (143) before its old 1,000-pair run; preserve its 299-case unit archive and live magnitude progress through both signed 10^9 cases in all three stores. Add bounded native 112-block adjustment in an exact candidate chart, expand raw queries for moved-in starts, and explicitly include adapter coverage in P4.6. Do not accept geometry-only coverage as proof of the complete stronghold requirement. Log: `phase4-outer-adjustment-audit-interrupted.log`.
- **P4.6 correction:** outer candidates now run vanilla's bounded 112-block reservoir search in an exact candidate-anchored chart, with canonical candidate seeds and a 256-entry adapter cache. Raw queries include an eight-chunk adjustment margin and filter the adjusted positions afterward. All 15 active-Mixin adapter/ring/chart cases pass, including independent 10^100 frames, moved-in zero-radius placement, reservoir stability and no-preferred fallback (`build/gates/phase4-outer-biome-adjustment-fixed.log`, `phase4-outer-biome-adjustment-fixed-xml/`). Inner vanilla geometry/split seeds are unchanged; the full gate remains required.
- **2026-10-30 · P4.1/P4.3 · wider live comparisons find pending-work and bee-nest defects.** `run-j32lb7df` passed M1 (304 tests), all meta checks, all three-store magnitude comparisons through signed 10^30, strict vertical overlap, fresh STARTS and the straddling temple. Frame sample 51 then failed: snapshot `2453133791` has identical blocks and exactly 154 equal fluid-tick records, but a different execution order. Border chart 1 chunk (2048,-1) failed with two bee-nest positions and downstream leaf-tick/height differences (`1006863475`). Retain the invocation's XML, raw snapshots and thread capture. The benchmark continues independently; no scale or performance pass is claimed. Native `BeehiveTreeDecorator.generate:56` uses unseeded `Collections.shuffle`; investigate it with an actual decorator regression. For tick order, check save/reload before first post-processing, not test-output normalization or a relaxation of established scheduler order.
- **Completed invocation:** `GATE 4: FAIL (11 pass, 5 fail, 0 todo) | human gate: n/a`. The shared GameTest prerequisite fails closed for every dependent check because two methods failed; individual passing methods above are diagnostic evidence, not a complete gate. P4.8 independently completed all 200 fresh alternating FULL pairs: near median 2652.427 ms, far 2730.236 ms, ratio 1.029335 PASS (`build/gates/genperf-xkbefs3m/`, source e5fc3a7). No source correction was applied during measurement. Retain this first complete benchmark; rerun after the diagnosed correctness changes for final-source evidence.
- **P4.3 bee-nest correction:** actual `BeehiveTreeDecorator` red reproduced the missing supplied-RNG shuffle deterministically (expected first bound 3, got bee-count bound 2), with complete native nest/resident-bee snapshots (`phase4-native-bee-shuffle-red.log`, `phase4-native-bee-shuffle-red-xml/`). One thin call-site hook now supplies its existing generation RNG to a generic Fisher–Yates helper; ordinary vanilla retains its original global shuffle. Both native decorator cases and four scheduler-order cases pass (`phase4-bee-pending-fixed.log`, `phase4-bee-pending-fixed-xml/`). No seed search or output normalization was used. Full live border/frame rerun remains required.
- **P4.1 pending-update correction:** native `ChunkSerializer` reloads FULL via the base `WorldChunk` constructor, losing the transient fresh flag even if generation post-processing has not run. The actual save-before-activation regression failed with 15 equal water ticks in different future execution order (`phase4-saved-pending-red.log`, `phase4-saved-pending-red-executed.xml`). Logical chunks now order remaining generation positions under captured context after reload as well; fresh block-entity/upgrade scope is retained and loaded pending tick queues are untouched. The same native regression passes, including unchanged saved block-tick ties and input NBT (`phase4-saved-pending-fixed.log`, `phase4-saved-pending-fixed-executed.xml`). P4.1 explicitly requires it. No comparison normalizes tick output; the 1,000-pair and full gate must still rerun.
- **2026-10-30 · P4.1 · sample 154 skylight mismatch.** Source-frozen `run-75vdc54p` passed 306 unit tests/all meta checks, all three-store magnitude cases through signed 10^30, all four live border charts, vertical overlap, both elision lifetimes, temple, fresh STARTS and the native saved-pending regression. Frame pairs passed 150, then sample 154 (logical chunk 1028,1005) differed only in 30 SkyLight bytes: 40 nibbles at local XZ (9,15)/(10,14)/(10,15)/(11,15), Y69–78, brighter by 1–2 in frame B. Blocks, biomes, entities, structures and 316 ordered block ticks match. Raw `3032699821`, native XML and a zero-drift source manifest are retained in that invocation. Orchestration intentionally stopped (143) after the failed live suite archived, before repeating an obsolete benchmark; this is not a completed gate. Source review finds post-processing queues asynchronous light work while the snapshot serializes immediately; native published-array timing and complete queue barriers need focused proof before any correction. Do not omit light or normalize its values.
- **2026-10-30 · P4.1 · CFR rendered native light publication in the wrong order.** During the frame154 skylight-only diagnosis, decompiled `ChunkLightProvider.doLightUpdates:150-162` appeared to publish before brightening and suggested an extra production drain pass. Actual named-runtime bytecode executes darkening, brightening, cache clearing, storage updates, then publication; the CFR return-side compound assignment had moved the side effect. Reject that hypothesis and leave production lighting unchanged. Exact classpath/container/class hashes, the actual bytecode and contradictory source are retained in `build/gates/phase4-native-light-runtime-bytecode.txt`. Both native lighting tests pass unchanged production, including the new block-only publication invariant (`phase4-native-light-publication-diagnostic.log`, matching `-xml/`); this is not evidence of a reproduced publication defect.
- **P4.1 snapshot lifecycle correction:** a held native PRE worker and an explicit queued server release task reproduced stale actual snapshot nibbles deterministically: real GLOWSTONE was present, but old `generated()` serialized source/neighbor block light 0/0 instead of 15/14 (`phase4-snapshot-light-red.log`, `-executed.xml`, 34.259 s). The test-only snapshot helper now waits for genuine native POST_UPDATE futures for all nine loaded chunk keys after post-processing, pumping native server/chunk tasks. The unchanged held-task fixture passes with real 15/14 NBT and the release task completed (`phase4-snapshot-light-fixed.log`, `-executed.xml`, 33.757 s). Production light, tickets and captured light bytes are unchanged; no sleep-based settling or output normalization. A test-only reflection bridge avoids defining a Mixin package over native classes. P4.1 explicitly requires this regression. Full scale proof remains pending; do not call the original frame154 result resolved until that rerun passes.
- **2026-10-30 · P4.1 · sample 252 persistent boundary block light.** Source-frozen `run-xmbkugsf` passed 307 units/all meta checks, signed magnitude comparisons, 250 frame pairs (including former154), all other live checks and the held-worker regression. Sample252/logicalchunk(1025,1018) differs only in16BlockLight bytes/24nibbles atlocalX0–1,Y24–28,Z5–9, peakA4/B1. Blocks/biomes,44fluidticks,4blockticks and entities match. After the failed server completed its other fixtures and saved, all nine neighboring chunks still have equal blocks/biomes; west(1024,1018) has equal block/sky arrays and the same waterlogged glow_lichen source atrelative(-3,27,8). The saved center retains the same16-byte delta. This after-save evidence is not a same-capture trace, but rules out absent saved emitter geometry. Retain raw3032700780, complete XML, zero-drift manifest and `saved-neighbors/` under that invocation. Stop143 occurred after archive and before an obsolete benchmark. No source correction yet: investigate native edge reseeding/column initialization before extending barriers or switching lighting implementations.

- **2026-10-30 · P4.1 · native cached-FULL light restoration reproduces sample252.** Append-only saved history proves frame B already saved its center FULL/isLightOn with stale edge1 before later activation, while frame A saved edge4. The new native regression unloads the real lighting column, retains the neighbor halo, introduces west waterlogged-UP glow_lichen7, and restores the cached FULL through INITIALIZE_LIGHT and LIGHT. First fixture setup incorrectly unwrapped the required WrapperProtoChunk (`phase4-restored-light-red.log`, cast failure); corrected fixture then genuinely fails expected4/actual1 (`phase4-restored-light-wrapper-red.log`, `-executed.xml`, 34.406 s), with unchanged geometry and immutable saved input. Do not repair only fresh LIGHT or recompute loaded edited/slab chunks from pristine generation. Source-backed boundary reconciliation must preserve native executor ordering and projected light from sources outside partial-Y windows.
- **P4.1 cached-FULL correction:** the existing LIGHT load hook captures immutable logical context; generic block-edge checks run on the native PRE executor via one thin scoped queue hook (60/60 production mixins). They retain cached edits, sky light and outside-slab source halos. The unchanged actual restore regression passes in 36.717 s (`phase4-restored-light-fixed.log`, `-executed.xml`), and both canonical lighting cases pass after checking every SKY/BLOCK voxel before and after repair in both partial slabs (`phase4-restored-light-halo-fixed-xml/`). No sleeps, light normalization, synthetic publication rounds or pristine regeneration of loaded chunks. Complete 1,000-pair and final-source performance evidence remains pending.
- **2026-10-30 · P4.1 · sample260 sparse skylight encoding.** Source-frozen `run-6wa01occ` passed 307 units/all meta checks, signed magnitudes through10^30, former frame252, all other live fixtures and the native cached-FULL regression. Sample260/logicalchunk(1026,1010) fails only sectionY6 SkyLight: A writes2048 bytes0xFF; B omits that key. The section is allAIR; neighboring sectionY7 omits SKY in both. All remaining blocks/biomes/BLOCK/ticks/structures/heightmaps match. Native ChunkSerializer writes allocated arrays while SkyLightStorage can supply an identical effective field from sparse upper-column fallback; omission alone is not darkness. Raw3032700809, both lifetime XML, 307-case archive and zero-drift324-filemanifest retained. Orchestration intentionally stopped143 after native archive and before obsolete benchmark. Prove actual sparse/dense serialization and load equivalence before canonical production encoding; do not normalize comparison NBT, replace missing SKY with assumed15, or omit actual light.
- **P4.1 sparse-light native reproduction:** `genSparseLightSerialization` builds real floor/roof geometry in an empty stratum, requires a genuinely absent middle SKY array with an XZ-varying non15 field, then allocates native storage using public setSectionStatus. All effective SKY/BLOCK voxels (including halos), geometry and saved inputs survive both sparse/dense FULL native unload/read/load round trips. Only final actual sections-NBT equality fails (1.771 s, `phase4-sparse-light-red.log`, `-executed.xml`). This establishes representation instability without treating absent arrays as zero/15. Production canonical serialization must read native sparse answers; no test-output normalization is permitted.
- **P4.1 sparse-light correction:** a plain helper at the existing native serializer RETURN materializes omitted effective SKY/BLOCK data over the bounded real+halo section range for logical already-lit chunks only. Existing arrays/other fields and live provider storage stay untouched; missing SKY samples the actual native XZ fallback (not assumed15), missing BLOCK follows native zero semantics. The unchanged gradient/all-voxel/two-load regression passes1.683s (`phase4-sparse-light-fixed.log`, `-executed.xml`), including strict actual section equality. Mixin count remains60. Full scale/final-source benchmark still required.
- **2026-10-30 · P4.1/P4.7 · sample269 north-edge skylight and reverted-VOID persistence.** Frozen source5f2a98e `run-ac6f0qab` passed307units/meta/magnitudes, former252/260 and every live fixture except frame269 and reverted-VOID elision. Raw3032700818 has15actual SKY nibble differences atlocalX4–6/Y62–66/Z0–1 under an oak canopy; B is1–2 darker. AllotherNBT agrees. Both arrays exist, so this is not sparse encoding. P4.7 retained a saved record after the diamond block was reverted; do not relax the conservative classifier or assume the rejection is harmless. Native main suite/archive completed, orchestration stopped143 before obsolete benchmark, source drift[] across327files. Inspect real neighbor/history and void payload, reproduce SKY restore natively, then run the direct1,000-pair check before another formal statistics/performance gate.
- **P4.1 north-edge saved history/native reproduction:** CRC-validated append records retain the same15-nibble center mismatch after terminal save; all eight neighboring chunks match in blocks/biomes/SKY/BLOCK. Both centers previously saved FULL/pending1731/sky12; activation yieldsA14 butB12 while northincoming15 is identical in every retained record (`run-ac6f0qab/saved-neighbors/`). Actual fixed-center-geometry roof/canopy fixture reproduces lost incoming SKY10→0 after provider unload and native cached-FULL INIT/LIGHT restore (1.982s, `phase4-sky-native-red-executed.xml`). Do not call physical SKY checkBlock on clipped slabs: it recomputes source heights from missing external geometry. Use native boundary propagation, preserving outside-Y halos.
- **P4.7 effective-sky encoding reproduction:** saved VOID content is allAIR/the_void with empty work/zero heightmaps, but raw SKY column(8,8),Y−2032..79 retains14 while the live getter’s upper-column rule returns15. Existing raw arrays can be inactive/stale and must not bypass effective serialization. Initial native fixture accidentally retained serializer live-array aliases; detach the save immediately to model persisted bytes (NbtByteArray stores its provided array). Detached actual native load/remove-diamond reproduction then fails exactly getter15/serialized14 at(312,−80,344), input unchanged (1.056s, `phase4-empty-column-sky-red-executed.xml`). Preserve conservative classifier and sample every actual effective SKY value, including present arrays.
- **P4.1/P4.7 SKY corrections:** loaded boundaries now scan once on the native PRE executor, use actual effective neighbor SKY values, and enqueue native directional brightening with live opacity/culling. They never rebuild clipped source heights or regenerate edited chunks. One base-provider invoker replaces a redundant serializer host, preserving60/60. The strengthened two-slab guard projects a real west neighbor, forces staleSKY2 versus required14, requires positive queuedSKY work and compares both complete SKY/BLOCK fields/halos;2cases PASS (`phase4-sky-clipped-guard-fixed-xml/`). All five actual native snapshot/BLOCK/empty-column/sparse/SKY regressions PASS (`phase4-sky-native-fixed-executed.xml`). Serializer now captures EVERY effective SKY voxel, even if a raw array exists; native BLOCK handling is unchanged. Two-JVM VOID edit/revert/elision PASS with classifier and fixture unchanged (`phase4-void-sky-fixed/`). Next proof is direct1,000framepairs, then the formal complete gate/benchmark.
- **2026-10-30 · P4.1 · direct scale sample434 callback deadline aging.** Source8b25891 direct frame run passes all former51/154/252/260/269 defects and reaches350pairs, then fails434/logical(1003,1006). Raw3032702642 has identical six unique ordered water records, but north-boundary source water atlocal(11,36,0) has t−45 versus−8; remaining five t5 are identical. Every other NBT field matches. Native first-wins(pos,type) dedup retains the absolute deadline from an earlier neighboring post-processing callback; FULL schedulers register before initial activation. This is not list order. Retain `phase4-frame-sky-fixed-{log,junit.xml,executed.xml,source-manifest.json,source-drift.json}` and `-diffs/`; zero drift330files, terminalfailure. Keep initial-generation callbacks relative only while their recipient still has native pending ticks; never reset established queues or normalize overdue test output. A real delayed-neighbor/full-reload regression must fail before correction.
- **P4.1 callback lifecycle native reproduction:** actual source runPostProcessing flows across a chunk boundary into two fresh native FULL recipients. A waits37real ticks beforeB; both wait13, B also uses actualFULL save/read. Same two flowing-water ticks serialize as live t−45 versus saved t5 (1.645s, `phase4-pending-neighbor-tick-red-executed.xml`), after all setup, geometry, saved-input, already-activated fluid-deadline and ordinary block-deadline controls pass. Native schedulers expose an existing relative list until disable(time) activation; preserve source generation delays there rather than changing absolute queues. No clock reset or output normalization.
- **P4.1 pending-callback correction/fixture discipline:** generic initial-postprocessing time scope now appends native relative Tick entries only to logical recipients whose native pending list is still nonnull. Native first-wins membership, immutable loaded lists, checked time conversion and activation are retained; absolute queues and ordinary/activated callbacks are untouched. Seven focused native scheduler cases PASS (`phase4-pending-neighbor-tick-unit-fixed-xml/`). One combined native attempt observed an empty receiving queue; an isolated identity diagnostic passed, so ticket expiry is NOT a confirmed cause. The fixture now explicitly pins native FULL33 with nonexpiring radius0 tickets and asserts installed/registered identities throughout37+13real ticks; it never upgrades to BLOCK_TICKING. Same stabilized fixture hash591d4833b1d104399858dfa21675ecbefdb3b5e83a47b21f0d78e8c3c96b6d75 fails old production at−45/5 (1.471s) and passes current production alongside the existing saved-pending regression (`phase4-pending-neighbor-ticket-{red,fixed}-executed.xml`). Old/new source hashes and exact restoration are retained in `phase4-pending-tick-counterfactual-production/`. No weakened deadline/control assertions or NBT normalization.
- **Direct scale correction verified:** sourcecbad4b7 completes all1,000framepairs in1209.777s with zero drift333files (`phase4-frame-callback-fixed-executed.xml`, source manifest/drift). Every former failure is included. Formal complete Phase4 gate and final-source benchmark remain required; this direct proof does not replace them.
- **2026-10-30 · Phase4 complete:** `python3 scripts/gate.py 4` exits0: `GATE 4: PASS (16 pass, 0 fail, 0 todo) | human gate: n/a`. Frozen sourceb668720 has zero drift333files. Retained `run-ceq_2hc6/` contains310unit cases (0failed/skipped), both executed-only native lifetimes (4/17cases), all1,000framepairs, magnitudes, seam/biome/structure/ring/vertical/restart checks. Final-source benchmark `genperf-e_p7j1_7/` completes200alternating FULL pairs after16warm, near2799.041ms/far2755.986ms, ratio0.984618 PASS. Console, source manifest/drift, raw samples, raw+executed benchmark XML and summary are retained. Earlier failed evidence remains; D19, P3 horizontal/tick coverage, memory, limbo and conservative elision limits are unchanged.

- **2026-10-30 · P5.1 starting proof:** the actual `/unbound tp` command rejects a native connected player at magnitude10^12 because the command is absent. Expected red evidence: `build/gates/phase5/teleport-red.log`, `teleport-red-executed.xml`. Implement remote travel through the existing journaled drain/flush/commit path; never narrow a huge origin delta or set a live frame directly.

- **2026-10-30 · P5.5/P5.7 first native slices:** exact teleport through10^100 and real15s void/recall/unstick pass. Far reload catch-up fails its independent continuous furnace oracle (one missing product); `build/gates/phase5/first-native-slices-executed.xml`. A native boundary fixture reproduces at201elapsedticks (CookTime0 vs1), `dimension-smoke-furnace-red-executed.xml`; recipe completion was misclassified as idle. Fix the skip rule, retain exact inventory/progress checks.
- **2026-10-30 · P5.6 first dimension smoke:** actual fresh Nether FEATURES projection fails a leftover Overworld-only complete-band precondition; `build/gates/phase5/dimension-smoke-furnace-red.log`, executed XML, native stop exception. Generalize the source-height precondition using the selected dimension profile; do not reduce the sample or discard generated fields.

- **2026-10-30 · P5.6 feature-window correction:** native Nether/End noise ends at128 but their dimension build window ends at256. A focused red catches the clipped feature band (expected256/actual128); `build/gates/phase5/nether-end-feature-height-red.{log,xml}`. Full-source projection now uses the complete profile window and retains features, BEs, entities, ticks and post-processing above128; targeted guards pass. NoSky fixture initially omitted native ChunkSection's mandatory PLAINS palette entry, corrected without changing production light (`integration-focused-unit-xml/` red, `integration-focused-green-fixed-unit-xml/` green).
- **2026-10-30 · P5.6/P5.7 native integration:** real portal collision/creation/return and dragon-fight pause/resume pass. The unchanged far catch-up fixture still fails the two-tick fuel timing limit although inventory matches and the native event-skip boundary oracle passes. Four Nether chart pairs agree, but its occupied rebase times out at950loadedchunks after1200ticks. Retain `build/gates/phase5/native-integration-first-{executed.xml,threads.txt}` and `.log`; diagnose native activation/tickets before widening or retrying the full phase. Heap old occupancy80.71%, zero FullGC at the captured observation; do not assume view-distance10 caused this (native TestServer view0 clamps to2).
- **P5.7 activation correction:** the native reload fixture exposes actual furnace work before chunk catch-up activation (BurnTime1600/CookTime1 and consumed coal versus the saved idle state). Retained `halo-and-activation-red.log`/`activation-red-executed.xml` proves the ordering defect. The existing native block-entity eligibility hook now excludes only catch-up-pending chunks until activation. The unchanged inventory and two-tick fuel/progress assertions pass (`activation-green-nether-probe-executed.xml`); no tolerance was widened. The independent 768-crop native random-tick distribution oracle also passes (`native-gateway-crop-settled-probe-executed.xml`).
- **P5.6 private-source halo:** native structure/feature dependencies cross the old sampling boundary; the focused red is retained in `halo-red.xml`. A distinct private bounded sampling coordinate supports the complete 42-chunk dependency chain; engine chunk addresses retain the original strict envelope. Focused boundary/live-envelope guards pass (`halo-42-gateway-unit-xml/`). Do not widen vanilla live positions or narrow logical axes to work around this.
- **P5.6 occupied Nether diagnosis:** retained ticket dumps show genuine generation advancing from FEATURES/INIT_LIGHT to SPAWN while LIGHT tickets are released; this is not a demonstrated production ticket leak. Native TestServer omits the ordinary 50ms task window, so1200 accelerated ticks expired while asynchronous generation was still progressing. The fixture now awaits25 real native entity-ticking futures and pumps actual server/chunk tasks at vanilla cadence. The occupied probe passes144.248s (`native-gateway-crop-settled-probe-executed.xml`); production rebase timeout1200, ticket handling and checksum contents remain unchanged. The large baseline is still required.
- **2026-10-30 · P5.3 restart writer:** native compass interaction leaves the original item without NBT, causing the lodestone assertion to fail. Entity-transit and both far-edge dimension writers pass in the same lifetime. Retain `build/gates/phase5/anchors-transit-dimensions-restart.log` and `build/gates/gametest-s_9hn9qn/GAMETEST_JUNIT_WRITE.xml`; diagnose native item replacement before rerunning the small restart proof. No verify lifetime ran, so none is claimed.
- **P5.3 fixture diagnosis:** native TestServer creates a creative LevelInfo; CompassItem.useOnBlock intentionally creates a separate bound compass in creative. The anchor fixture now explicitly enters survival, selects the held stack and asserts accepted native interaction before inspecting exact metadata. Production compass behavior is unchanged; the two-JVM rerun remains required.
- **P5.6 generated gateway identity:** a focused independent-chart red exposes generated gateway return metadata containing its storage-world id (`end-gateway-chart-metadata-red-unit-xml/`). Generated returns now persist exact coordinates plus explicit `self:true`, resolved against the actual gateway world at use; explicit runtime links retain absolute dimensions. The unchanged red and round-trip/clone guards pass (`end-gateway-chart-metadata-green-unit-xml/`). Do not bind cloned dimensions to the production End or remove gateway fields from FULL comparisons.
- **2026-10-30 · P5.4 cold native entity cache:** survival anchor, entity-transit and dimension writers pass (`gametest-9y__nbtk/GAMETEST_JUNIT_WRITE.xml`); verify stalls waiting for a cold boat UUID after a real source/destination revisit. That run was intentionally terminated, not counted as verification; thread dump and native entity store are retained under `phase5/anchors-survival-restart-*`. A bounded native-load assertion reproduces terminal failure in13.115s (`gametest-9wahs2ap/GAMETEST_JUNIT.xml`), after durable mailbox restart and both injected admission/proof rollback cases. Native EntityChunkDataAccess keeps a physical `emptyChunks` cache for the world lifetime; reading empty source slot(17,19) makes later destination slot(17,19) skip its real entity data. The existing completed-rebase purge now clears that cache via a plain helper and field access widener. No new mixin or ordinary-read bypass. Focused green remains required.
- **P5.4 admission transaction:** audit found a server-turn gap between native destination admission and asynchronous durable readback, allowing uncommitted entities to simulate. Readback/COMMITTED now finish in the admission turn; native entity `awaitAll(false)` drains its deserializer mailbox before joining, without general server ticks/player tasks. Naked join was rejected after checking ServerWorld's executor construction; it is not used. Native manager.flush already ends with awaitAll(true), reaching the pager's durable sync. The native fixture asserts same-tick admission/proof and injects a second failure after actual saved UUID readback; final-source restart proof remains pending.
- **P5.4 cache/durability green:** the unchanged bounded native passenger-tree proof passes12.758s after the production cache purge, including both injected rollback boundaries, source revisit and actual cold destination reload (`gametest-v4gudsay/GAMETEST_JUNIT.xml`). Both dimension persistence checks also pass across JVMs21.253s. Anchor verify now reaches its first login-frame restoration and fails after a1200-accelerated-tick drain with1089holders (~13s wall time), before its exact-position assertion; `anchors-transit-dimensions-cache-fixed.log`. Apply the already source-verified native TestServer task-window fixture to gameplay waits; do not increase the production timeout or claim anchor restart success yet.
- **P5.3 login lifecycle diagnosis:** native task pumping does not fix anchor login (`anchors-transit-native-window-fixed.log`, `gametest-_9ccy8x2/`). Unlike the Nether generation case, native diagnostics at100/1100 retain one world player and25 nonexpiring PLAYER tickets, with no pending generation LIGHT tickets (`anchor-native-window-red-diagnostics/`). Fabric fires JOIN during PlayerManager's brand packet construction, before native players.add/playerMap.put/world.onPlayerConnected. Synchronous logical restoration parks the player, then the remainder of native connection re-adds the object to its captured old world. Defer the complete recovery chain until END_SERVER_TICK, preserving recovery priority; require explicit native world membership during the restart regression. Do not retry the task-pump hypothesis or lengthen the rebase timeout for this failure.
- **P5.3 deferred-JOIN green:** both independent native lifetimes pass (`anchors-join-deferred-fixed.log`, `gametest-3w0pbg3t/`). Anchor verify37.653s retains exact logical login, native replacement bed respawn, saved home/spawn, lodestone and chart assertions, plus deterministic remote parking and one-world native player/UUID membership. Tick100 now has zero players/only progressing LIGHT work in the old world; its drain completes normally. Passenger-tree restart/cold-revisit proof also passes16.130s. Production1200-tick timeout and recovery priority are unchanged.
- **2026-10-30 · P5.6 combined smoke stall:** focused24units pass; Nether four translated FULL/entity pairs and both occupied2x2 rebase directions pass (`dimension-smoke-final-targeted.log`). End reaches its player setup after four pairs/central spike, then no progress is observed. The run was intentionally interrupted, not counted as completed evidence; End stores, thread dumps and status are retained in `dimension-smoke-interrupted/` and matching thread files. A fresh End-only diagnostic run reuses the same four-pair/2x2 helper and passes74.613s (`single-paenl767/executed.xml`, `end-smoke-stage-diagnostic-red.log`; despite that filename, this run is GREEN). Its sentinel is initially admitted with native accessible future pending, then becomes visible168ms later; the player cluster settles10.330s later. The earlier stall is not reproduced or claimed resolved by logging. Protect the fixture's documented FULL-residency precondition during asynchronous entity reads, release fixture tickets before transactions, and retain bounded native stage diagnostics. The1000-pair/32x32 baseline remains required.
- **P5.6 fixture residency:** the checksum now retains one actual native FULL33 cell while awaiting its sentinel/entity state or photographing it; it releases all fixture tickets before each rebase and on every error path. This holds the documented GeneratedEntitySnapshot precondition without making pictured chunks simulate or changing Snapshot fields. Per-poll CSV I/O is removed; full native evidence is captured only on bounded timeout. Fresh End-only four-pair/spike/occupied2x2 proof passes76.251s (`end-smoke-pinned-final.log`, `single-cjd3a75x/executed.xml`). This establishes the final fixture's small proof; it does not retrospectively diagnose the interrupted combined run. Full-scale gate remains required.

- **2026-10-30 · P5.6 full-scale template-position precision:** frozen HEAD `9c41b1a` has zero source drift; `python3 scripts/gate.py 5` exits1 with `GATE 5: FAIL (9 pass, 6 fail, 0 todo) | human gate: PENDING`. M1 has346 passing unit cases; all four writer cases and twelve verify cases pass. One actual native failure (shared prerequisite causes six failed gate rows) stops the large baseline at Nether pair14: two striders match and every saved bastion piglin field matches except translated X `1.5734280153046711` versus `1.5734280152973952` (~7.28e-12). Retained invocation `build/gates/phase5/run-clhk4e9g/`; exact raw NBT, note, unit XML and source manifest in `frozen-hmip2r7l/`. Native `StructureTemplate.spawnEntities` adds physical integer placement to authored fractional Vec3d before serialization; addition at different exponents loses different low bits. Do not normalize comparator output, loosen equality, or snap only after the lossy addition. Prove a common binary lattice at the local template geometry boundary before applying the frame-dependent offset, scoped to logical generation. No complete1000-pair/32x32 claim is made.

- **P5.6 template geometry red/green:** the unchanged native template fixture fails27.587s before correction (`phase5/single-1xk4a9c6/executed.xml`, raw entity NBT retained) and passes26.018s after correction (`single-00stlz8i/executed.xml`; use XML for exact duration). Fresh template-local entity positions select a2^-24 binary lattice within their original voxel before physical integer translation; no position snapping occurs at save or comparison boundaries. Ordinary runtime template control retains native arithmetic. Content/pager revision3 keeps atlas seed identity2; 12 focused geometry/version/structure-state units and review compilation pass (`template-geometry-focused.log`, matching unit XML). Replacing one one-field accessor with equivalent access widening keeps60mixins. Source fixture/version hashes match across the small red/green runs. Full-scale Phase5 remains required.

- **2026-10-30 · P5.6 generated self-dimension identity:** frozen source3b80bb7 completes351units andM2–M8, four writer and thirteen verify cases. Earlier template geometry correction passes. Large Nether comparison reaches50matching FULL/entity pairs, then fails pair77 (1377.255s for the full queued native baseline): seven entities per chart, all data identical except two brute home GlobalPos.dimension values contain cloned storage ids unbound:test5nethera/b. Exact raw diff and zero-drift manifest retained under `phase5/frozen-m858xmst/`; invocation `run-i_1ywj_3/`. Summary remains `GATE 5: FAIL (9 pass, 6 fail, 0 todo) | human gate: PENDING`. This is one actual native failure, propagated through the shared prerequisite. Correct generic scoped generation dimension identity with a focused native initializer test; do not remove Brain fields or normalize comparison output. Expanded user terrain/numeric work arrived afterward; no broad suite rerun until relevant implementation is ready.

- **P5 exact numeric kernel:** first focused huge odd-grid quotient run was stopped after a repeated equivalent-subtree walk (not a pass). Hash-consing and interval extraction passed the unchanged case in127.034s and104.987s, still too slow. Canonical dyadic subtree boundaries reduce the same exact quotient/reassembly/stream regression to4.549s (`phase5/exact-kernel-dyadic/console.log`). Focused33 spatial cases then pass20.490s, including scales/bit indices beyond Java limits and retained finite oracles (`exact-spatial-focused/console.log`). Whole-package discovery was stopped before completion to keep this iteration targeted; it supplies no evidence. First integration compiles retain old-type call-site and native registry-wrapper diagnostics; correct callers rather than weakening the numeric assertions.

- **P5 symbolic stronghold inversion:** original circular outer-ring lookup requires floor(sqrt(x²+z²)) and per-ring hashing; a diagonal2^(10^100) chart forces an astronomically dense intermediate. This is a practical production-generation blocker, not fixed by larger counters or more tests. Kyoki explicitly approved square outer rings on2026-10-30; D22 records the changed shape while retaining vanilla128/count/radius/jitter. Native focused boot then stopped before tests because EndFountainMixin's native pattern injection matched0targets (`phase5/single-y93y0zva/console.log`); no executed native evidence is claimed from that run. Diagnose the actual target instead of making injection optional.

### Phase 5 expanded presets — customization scope (2026-10-30)

The six shipped default preset selections now embed logical dimensions and use the deferred survival-entry path. Native Superflat layer editing and Single Biome editing currently replace only the hidden primary generator; they do not update the embedded logical generator. Defaults are the supported configurations until configuration forwarding is implemented. Debug preserves its native block-state gallery with a mineable glass floor; this does not claim native `DebugChunkGenerator` tick-suppression/options identity. Do not describe these default presets as fully supporting native customization or debug runtime semantics. Existing saves have no persisted `preset` marker and retain their original login routing.

- **P5 symbolic native placement:** `single-ewvay13v/` was stopped after the frame commit while IO workers rebuilt sparse region-grid intervals; it is not passing evidence. Actual captured-key regression passes0.504s after occupancy/low-bit fixes; exact bounded quotient and real gateway direction pass0.576s/1.068s; six core oracle cases pass2.067s (`exact-native-grid-fixed/`). Next native run `single-mkr63q8f/` completes all four requested cases, including actual survival placement/player+frame save at2^(10^100), generated logical HOME, six-preset decoding and breakable fountain respawn (exit0; executed-only XML archived). It used the harness default view/simulation10, which queued hundreds of tall symbolic columns and prolonged shutdown. Subsequent teleport fixture runs scope/restore2 for every magnitude, matching existing P5/D17/review conditions; coordinate/placement/persistence assertions are unchanged.

- **P5 expanded FULL diagnostics:** `single-9o63xjiz/` logs matching deep Overworld, upper Nether and End-void FULL pairs, but was intentionally stopped during symbolic generation after7minutes; it has no completed XML/pass claim. Retained thread dumps show repeated interval allocation and heavy concurrent GC. The exact-node weak-value interner retained strong child graphs through its keys, requiring cascading collections; fix key ownership before repeating symbolic generation. Separate unchanged Amplified-only `single-s_ryp4ge/` fails9.157s with actual assertion `distant infinite columns have no false physical-window skylight`. Native column enable replaces uninitialized zero SKY arrays above the last physical surface with15; preserve explicit zeros rather than relaxing the native-light assertion.

- **P5 symbolic FULL follow-up:** `single-kw29f4ud/` logs the unchanged Amplified FULL/light assertion passing (350110solid/690274air/35171ore blocks), then was intentionally stopped after4minutes during symbolic FULL generation; no completed XML is claimed. Weak-key retention is corrected (seven core cases2.601s; three native lighting units pass), but captured stacks now isolate periodic structure-cell quotient reconstruction and near-power Anvil region shifts. Preserve the exact native keys `x=2^(10^100+13)+13`, `z=-2^(10^100+13)+17` in the next focused regression. Do not treat the cache fix as a complete production performance proof.

- **P5 captured arithmetic green:** symmetric zero-bit occupancy preserves huge borrowed all-one intervals without realignment; structure-cell bases now use coordinate minus the already-computed Euclidean remainder, retaining exact seeds/geometry. The unchanged captured Anvil/translated-cell regression across8 spacings passes1.331s, and seven exact integer cases pass2.137s (`phase5/exact-borrow-fixed/`). Actual symbolic FULL regeneration is still required; no broad-suite pass is inferred from these units.

- **P5 native symbolic reuse:** c7c5331 run `single-cpd99mll/` was stopped after11minutes still doing structure placement, not counted as executed/pass evidence. Its numeric core/IO now use stable~1.8GiB RSS; retained stacks identify repeated checked-coordinate cancellation and repeated raw stronghold candidate reconstruction. Its exact compiled source/class hashes are archived before later source-only edits. Cache immutable raw candidates before huge index reconstruction, use already-checked local cell coordinates directly, and avoid an unused branch split. All24 unchanged focused cases pass (`exact-local-reuse-fixed/`:7kernel,8Anvil,7stronghold,2projection); stronghold class38.980s. No sampling/count/comparison requirements were reduced.

- **P5 finite stronghold bounds:** `single-i5jz51wh/` was stopped after5minutes, with retained profile showing128 finite inner-candidate subtractions dominate symbolic generation; no completed native XML is claimed. An exact inclusive native AABB check skips only that impossible finite set, retaining outer rings and the8-chunk biome margin. Nine native adapter units pass82.504s, including an actual+7/-7 biome adjustment beyond raw bounds and empty placement (`expanded-native-bounds-unit-xml/`). GenerationHalo initially fails one BI-vs-ExactInteger Object comparison, corrected with a checked finite oracle adapter; three matching End-feature comparisons are corrected too. Focused halo/End rerun exits0 (`expanded-finite-oracle-bridges-unit-xml/`).

- **P5 symbolic surface seeds:** `single-p28dnuku/` (7e09e03) reaches actual FEATURES/surface building after structure/storage fixes, but was stopped after15minutes with retained stacks showing repeated exact X/Z offset reconstruction in BiomeAccess position seeds. No completed native XML is claimed. Captured PositionSeeds now memoize sparse per-axis offsets in bounded eviction caches; dense addresses retain direct arithmetic. Hash domain/order/version and TLS canonical-Y semantics stay identical. Nine pure direct-oracle/eviction/frame/symbolic tests pass1.483s; two native context/ore units and native/review compilation pass (`expanded-position-context-unit-xml/`). Final actual symbolic FULL proof remains pending.

- **P5 symbolic native FULL green:** frozen compiled f56df0c `single-0nfwz86q/` exits0; executed-only XML has two passing cases (harness and actual genSymbolicMagnitudeFull634.173s). Both fresh logical routes were absent, real journaled frames at2^(10^100) committed, strict translated FULL/NBT/light and generated-entity snapshots match. Source-only follow-up neighborhood/grid caches were prepared during this run; its archived source/class hashes identify the f56 variant. Subsequent12 pure grid/Anvil cases pass (`exact-captured-grid-fixed/`); native cached-placement comparisons remain in progress. No stopped predecessor is retroactively counted as pass.

- **P5 full native heap exhaustion:** frozen3937048 build passes408units (0failures/errors/skips), all8meta checks and four executed native writer cases; zero source drift. Full gate `run-p8l3511b/` returns `GATE 5: FAIL (9 pass, 6 fail, 0 todo) | human gate: PENDING`. Verify worker exhausts unchanged3GiB heap at15:26:31 in `BlockLightStorage.Data.copy`/`Long2ObjectOpenHashMap.clone`, before the50Netherpair checkpoint. Captured histogram contains2,071,150ChunkSections,4,142,300PalettedContainers and5,695,079FeatureIsolation.Change records. After retaining histogram/threads, native JVM receivedSIGTERM; no completed verifyXML/pass is claimed. Full source/unit/report/world evidence: `frozen-_ly8gqlp/`. Native UNKNOWN expires1tick with strictageDelta>1; queue pumping alone does not run ticket purge and native unload retirement. Diagnose real bounded residency and no-sky task overhead, retaining all1000pairs/32x32/allNBT+light+entity assertions. Do not blindly repeat the full suite or merely increase heap.

- **P5 native retirement red/green:** added an actual zero-holder/no-pending-unload/light assertion after the original4strict Nether comparisons; it fails136.188s on the old queue-only lifecycle (`single-a8hnl53o/`,2executed cases,one expected failure). `compareFresh` now stops renewing finished-sample UNKNOWN tickets, runs public native chunk-manager ticks with a bounded unload window, and waits for zeroholders plus `!shouldDelayShutdown()` before a next natural world tick and sample. It neither deletes tickets nor clears native caches. The same assertion passes419.416s (`single-xy2c1dp_/`,2executed cases), including all4strict Nether and End pairs, native central spike and occupied2x2 rebase checks both directions. Separate no-sky optimization passes4lighting units9.737s while unchanged true-SKY PRE/column-enable regression remains. Counts1000/32x32 and all snapshot fields stay unchanged. Retirement is a native-memory/lifecycle condition, not an IO durability fence; frame changes keep existing save/completeAll/rebase fences. Full gate retry remains required.

- **P5 second full native heap failure:** frozen0f867d1 passes409units (no failures/errors/skips), all8meta checks and four executed writer cases, with empty source-drift lists. Full gate `run-1zp4pv6t/` returns `GATE 5: FAIL (9 pass, 6 fail, 0 todo) | human gate: PENDING`. Real native retirement/no-sky changes pass the old failure point and200strict Nether pairs, including former pair77 HOME. At17:41:53 native lighting worker exhausts unchanged3GiB heap in `LightStorage.updateLight:181`; no completed verifyXML. Default-live HPROF (3,922,782,972bytes), histogram and threads retained in `frozen-un67eb_v/`. Live heap has1,398,946ChunkSections/10,033ChunkHolders and9,343,688FeatureIsolation.Change records. Zero visible holders plus `!shouldDelayShutdown()` after each small sample is insufficient to prove no hidden strong references. Recipes are count-bounded only and separately consume~463MiB before metadata. Diagnose actual heap inbound paths; do not raise heap, weaken comparisons or blindly repeat the2hour run.

- **P5 heap owner diagnosis and focused green:** default-live HPROF maps account for all10033holders exactly. Five OLD worlds retain6470ready unload callbacks (testflat2000, netherpersist2000, limbo961, geometryb783, geometrya726), each with completed saving-source future and pending dependent future. Current NetherA/B have1354holders and no unload backlog; primaryspawn has2209. Native `unloadChunks:460` processes only overflow above2000 when its budget is false. Prior per-pair checks on A/B therefore missed old-world queues. Regression `idleDimensionUnloadsRetire` creates a zero-visible-holder chart with genuine pending unloads: red18.502s (`single-m32_b6mf/`), green22.727s (`single-scj4yd34/`) after giving all idle charts native manager ticks/unload windows. Primary spawn and occupied/forced charts remain untouched. Recipe byte-budget cases separately pass4cases8.421s. Full proof is still required; no retrospective claim for the stopped run.

- **P5 final bounded-fixture smoke:** `single-bz2skmi8/` exits0 with three actually executed cases: harness0.376s, idle-chart unload regression23.404s and all-dimension smoke325.394s. The smoke exercises four adjacent FULL/NBT/light/entity targets under real FULL33 leases in each dimension, native central End spike, then occupied2x2 checks/rebases both directions. The full baseline now groups only its original first1000seeded samples by4x4tile, preserving original ordinals and all comparisons; release/real-native-retirement occurs at each tile boundary and on every error path. Native occupied photographs receive unload windows without waiting for zero or removing player tickets. This reduces redundant halo regeneration while retaining required volume. Full1000/32x32 proof is still pending.

- **P5 active fixture lease stolen:** frozen4eb135e passes413units/92XML, all8meta checks and four actual writer cases; source drift remains empty. Full invocation `run-d3m99_ke/` logs50matched Nether FULL/entity pairs at18:36:06, then LogicalPortal starts18:37:55 while allDimensionsBaseline is incomplete and its fixtures remain resident. No comparison assertion/heap failure is observed. Native test ownership in `RebaseHarness.acquire` uses a300second wall-clock expiry, refreshed before a step, so a long native generation step can return with an apparently expired active owner; another test takes the shared-world lock. The runner was intentionally terminated and returns `GATE 5: FAIL (9 pass, 6 fail, 0 todo) | human gate: PENDING`; no completed verifyXML is evidence. Retained source/unit/report/profile/logs in `frozen-r6e0thu_/`. Native GameTestState.isCompleted must govern abandonment rather than a larger timeout. Add an aged-active-owner regression and preserve ordinary completed-owner handoff. A30second JFR has1895execution samples, only202inside snapshot copying (~10.7%); do not disrupt this correction for a speculative palette rewrite or weaken sample counts.

- **P5 native lease red/green:** unchanged focused `activeFixtureLeaseDoesNotExpire` fails0.348s before correction (`single-3at9y0nv/`) and passes0.354s after (`single-u1nvqzq6/`), with2actual executed cases including native server boot. It ages the active owner's diagnostic timestamp by6minutes and verifies another fresh native state cannot acquire its lock; original owner/timestamp are restored in finally. Harness admission now uses actual NativeGameTestState.isCompleted(), including native failures/timeouts; heartbeat age no longer grants admission. TestContext's actual state is read once per script. No production code, test counts or comparison fields changed. Full gate still required.

- **P5 baseline fixture volume decision:** completion-owned source796982a invocation `run-b7sdod6m/` intentionally stopped after the first matching Nether pair; no assertion/heap failure was observed, and no completed verifyXML is claimed. Frozen archive `frozen-fr89xuco/` has empty before/after drift and the formal9pass/6fail result. D17 permits fixture-specific windows, following accepted Phase4 A/B charts. Only the four bulk Nether/End A/B charts now use512blocks[-128,384),32sections, preserving the native256block feature band, original1000samples, occupied32x32 and every snapshot field. This no longer volume-tests254sections in those bulk charts; production, full-height D2/symbolic and persistence worlds retain4064blocks. Portal fixtures will explicitly scope2/2 before connection and restore originals; native TestServer defaults0/0 with storage clamp2, but earlier fixtures can restore10, so properties alone were not runtime evidence. No thresholds/counts are reduced.

- **P5 scoped fixture smoke green:** `single-2y_9flbb/` exits0 with exactly4actual cases: boot, allDimensionsSmoke, logicalPortalTravel and logicalEndFightLifecycle. Both512block chart profiles pass unchanged four-pair FULL/NBT/light/entity comparisons, central End spike and occupied2x2 rebases both directions. Portal/fight cases keep actual production4064block worlds with explicit2/2view/simulation settings and restoration. Full1000pair/32x32 verification remains required.

- **P5 actual completed failure and prior diagnosis correction:** frozenf5f17ad full invocation `run-0ynznzwb/` completes both lifetimes with empty source drift,8meta passes,4actual writer passes and24actual verify cases:23pass, only allDimensionsBaseline fails `nether FULL frame pair 200: generated NBT differs in [sections]` (826.665s native elapsed). Formal summary remains9pass/6fail because the shared prerequisite failed. Full-height D2/symbolic, portals/fight, anchors, recovery, void and catch-up cases all pass in that actual report. Raw exact decoder proves256BLOCK-light differences, allA>B,maxdelta8, localX7..15,Z8..15,Y48..73; all target blockstates/biomes/SKY/otherNBT equal. Ordinal200 mapsA(1028,1018),B(-7164,9210), executionindex67 after batching. Archive `frozen-bso3hwwb/nether-pair200-analysis/`. Native saved lectern in earlier `frozen-r6e0thu_/native-world` has the same pair200 assertion: the earlier invalid-lease-handoff interpretation was incorrect; that baseline had actually failed. Do not repeat that inference from later fixture progress. Completion-owned admission has its separate actual red/green regression, but does not fix this lighting discrepancy. Reproduce the concrete edge-light failure before another bulk run; do not drop lights or normalize their values.

- **P5 focused emission red/green:** fresh standalonepair200 (`single-n5onkshq/`,39.112s) and minimal warm/unload/east/target replay (`single-m9gf1w1l/`,58.131s) pass unchanged; neither reproduces original68execution history. First probe compile attempt `single-hi768bzo/` fails checkedException use in BooleanSupplier (no executed native report), corrected to actualStep. Focused native JUnit `newlyProjectedBlockEmissionReachesAnAlreadyLitNeighbor` genuinely fails9.142s at whole-field index9871expected1actual0 (`new-column-emission-unit-red-xml/`): actualeastglowstone/canonicalarrays are correct but fresh projection does not illuminate an already-lit west neighbor. New BLOCK-only native propagation reuses existingPREexecutor and one originalLIGHTcompletion/ticket, with no SKYheightmap rebuild. All5lighting cases pass10.050s (`new-column-emission-unit-green-xml/`), including full65536voxel oracle/unchangedgeometry, excludedclip sources and nativeSKYbatch-boundary guards. This repairs a demonstrated behavior; the originalsample200sequence and full1000volume remain unproved on this change.

- **P5 original prefix still red after fresh-emission repair:** `single-qr6qge09/` executes boot plus the unchanged first68entries from the complete original1000selection/grouping. The original ordinal200 still fails after652.608s. Geometry/biomes/SKY match;440BLOCKnibbles differ, allB>A,maxdelta10. Real native log history (`pager-forensics/`) proves target originally saves correct identicalFULL light atLastUpdate40; firstsaved east neighbors are identicalINITIALIZE_LIGHT. Finaltarget159 regresses inA whileBretainscorrectincoming11→10. This is a restoration/lifecycle defect; standalone/minimal green probes did not reproduce it.
- **P5 queued donor source fix, focused unit evidence:** correct donor arrays are queued but old mutable field0; boundary checks erase a correct installed target. `queued-donor-edge-unit-actual-red-xml/` fails the complete65536voxel field8.627s. Queue-only directionalSOURCE_FLAG carries authoritative incoming levels into the current native update, guarded by allocated storage; published old fields are never forced. Initial bootstrap-error archive is not behavioralred. Appended darkening initially failed because a direct ProtoChunk edit omitted nativecheckBlock(emitter); bothboundarypasses alone cannot replace the source decrease wave. With actualnative notification, all6cases pass9.498s (`queued-donor-edge-unit-source-event-xml/`), including unchangedwholefield, full0darkening, geometry and queued-unallocated safety. Prior failed continuations retained. Runtime-bytecode correction: checks→decreases→increases→queuedinstallation→publish; CFR renders the increase in the return expression misleadingly. The earlier install-before-increases explanation was incorrect. Original68replay remains required before another fullgate.

- **P5 original68prefix green:** queued-only donor repair4796363 passes the unchanged original selection/order through ordinal200 (`single-sw13nn0x/`, exactly2actual cases: native boot and sequence replay). Full snapshots retain blocks, biomes, SKY/BLOCK, otherNBT and generated entities. Native world/log/raw and executedXML retained. This resolves the reproduced integration failure; it does not establish the remaining1000pair/32x32 volume. Full Phase5 gate is next.

- **P5 queued-only repair insufficient for next adjacent target:** full5ff9454 invocation `run-xlf1x69y/`, frozen`frozen-d2zh7bb7/`, has empty source drift,415actual units/92XML and all8meta PASS;4actual writer PASS. Native saved lectern proves new ordinal474 mismatch after originalpair200: executionindex70,A(1028,1019),B(-7164,9211). Exactly94BLOCK nibbles differ, allB>A,maxdelta6; geometry/biomes/SKY/otherNBT match. Archived saved target fields are identical and equal strongliveB; liveA later weakens. Detailed records `pair474-analysis/` and copied native failurebook/snapshots retained. Verify JVM subsequently exits137; no finalXML and no claim that all other current verify cases passed. Formal `GATE 5: FAIL (9 pass, 6 fail, 0 todo) | human gate: PENDING`. Do not repeat the full gate on queued-source forcing alone; test queued target installation overwriting mutable edge repairs, then replay through71entries.

- **P5 queued target overwrite red/green:** focused `queuedDarkTargetCannotOverwriteIncomingBlockRestoration` queues genuinely dark target data plus correct donor data while prior target10 is still published. Current queued-onlyforcing repairs mutable data, then nativequeuedinstallation overwrites it: actualred7cases/1fail atindex10943expected1actual0, `queued-target-import-unit-red-xml/`. One BLOCK engine update atPREstart installs imports before checks, and nativelevel-one decrease events re-seed ordinary published incoming light. Removed BLOCKforcedsources and twoAWfieldexposures; SKY untouched and oneoriginalLIGHTfuture/ticket retained. All7lighting cases pass (`queued-target-import-unit-flush-green-xml/`), including completefield/darkening and queuedunallocatedguard. Original71entry integration proof still pending; no claim yet for fullvolume.

- **P5 original71prefix green:** BLOCK-import ordering repair68db126 passes `single-id9jgr_l/` with exactly2executed cases (boot and cached-light sequence), including originalordinal200/474 and every strictchunk/entity snapshotfield. Completeconsole/rawXML/nativeworld retained. This establishes the targeted71history, not full1000/occupied32x32 volume; complete Phase5 gate remains next.

- **P5 import flush still insufficient in full lifecycle:** completec7a6b14 invocation `run-n5mblb5i/`, frozen`frozen-rjumcx87/`, passes416actual units/92XML,8meta and4writer cases with empty source drift. Native failure book confirms the samepair474; all94coordinates andA/Bvalues exactly match priorfailure (`pair474-analysis/comparison-with-original.json`). The narrow71replay had passed660.326s, so its timing did not exercise this full-lifetime ordering. After immutable book/SNBT evidence, root deliberatelySIGTERMsthe confirmed nativeJVM21743 instead of finishing unrelated cases; parent recordsformal9pass/6fail/PENDING, no finalverifyXML. Do not retry on import flush alone. CenterLIGHT depends on9INITgeometry, butfreshneighbors can still have disablednativeemission; cached boundary decreases need actual source authority. Fresh re-emission can also stop at already-correct interior gradients, requiring an outward-boundary regression. Initial newfixture incorrectlysetProtoChunkINITwithouta provider, causingNPE; retainedsetup failures are not behavioralred.

- **P5 missing source authority and fresh plateau, actual two-case red/green:** `initialized-donor-and-fresh-plateau-actual-red-xml/` has8executed/2failed: cachedcorrecttarget+realdisabledinitializeddonorgeometry losesfield(index10943expected1actual0); freshdonorwithalreadycorrectinterior neverlightsdarkwest(index9871expected1actual0). Bothcasesusecompleteindependentnativefieldoracles andunchangedgeometry. Restore nowflushesBLOCKimports, enables/propagatesreal3x3sources onlyforLIGHT_AND_DATAcolumns, thenrunsnativeboundarychecks. BothfreshandcachedLIGHT have9INITdependencies, so geometryisready; ordinarynativeunloadunconditionallydisablesthesecolumns. FreshprojectionalsoreconcilesitsoutwardBLOCKfaceswithSKYdisabledforthispath. All8cases pass10.072s (`initialized-donor-and-fresh-plateau-green-xml/`), preservingfull0darkening, outside-Yemitters, orphanhalo guard andSKY/clipping. InitialProtoChunk-providerNPErunsretainedassetuperrors, notbehavioralproof. Earlier71prefixdidnotreproducethefulltiming; nextintegrationcheckiscompletegate, notanotherprefixrepeat.

- **P5 initialized-source integration fails earlier:** frozen`d617c7d` in `frozen-y455r4cm/`, invocation `phase5/run-1ctakdpp/`, empty source drift;417actual units/92XML, all8meta and4writer cases PASS. Native failure book proves originalordinal146, executionindex2:70BLOCK nibbles allA>B,maxdelta6; geometry/biomes/SKY/otherNBT match. After retaining the book/raw snapshots, root deliberately SIGTERMed native JVM28199; no final verifyXML/pass is claimed. Formal `GATE 5: FAIL (9 pass, 6 fail, 0 todo) | human gate: PENDING`. Current A/B pager regions contain no saved chunks, so current nine-neighbor geometry is unavailable. Clearly labeled older saved controls show all70 brightA values equal unobstructed decay from a fully netherrack-enclosed lava source; this suggests leakage but does not prove current geometry/timing. Capture actual neighbors in the unchanged original three-entry prefix before another production patch or full retry. Eight green unit cases do not establish safe native activation timing.

- **P5 obsolete neighbor light, native red/green:** current full pair146 cause is not completely recovered: its3entry replay passes76.752s (`single-e4f6o9d5/`), but saved9neighbor geometry matches both charts and older control, while an unasserted SEneighbor has13separateBLOCK differences. Target matches failingB, all70zeros; allnearbyL15sources remain enclosed. New focused native regression queues an obsolete open-lava field beside a correct dark target with completed six-wall geometry. Same48-block fixture genuinely fails both restore and fresh paths on a168a43 (wholefieldindex4351expected0/actual1, wall14), and passes after checking every positive real3x3BLOCK voxel plus actual emitters through native decreases/increases. Full9case suite passes11.127s; native/review compile. Artifacts `obsolete-cage/{final-fixture-red-xml,final-green-xml}`. Skip compactzero arrays; preserve excluded-Y authoritative halos; unwrap native read-only FULL views for source enumeration. First fix exposed one old no-SKY fixture that supplied a blank target while expecting light from a nonexistent source; its actual floor/emitter are now installed before projection, all old assertions retained. That setup failure is retained in `first-fix-xml/`. The earlier16-block red fixture is retained separately; final48-block fixture places all obsolete light inside real sections, so no excluded-Y inference is required. This repairs a demonstrated native maintenance defect, not yet proof of the fullrun origin or full1000/32x32 integration.

- **P5 native revalidation focused green:** a1c43c7 `single-4frmyyl8/` exits0 with exactly2actual cases (boot0.340s and original3entry replay71.588s). This version also compares unmodified serialized snapshots of all9existingFULL neighbors around146, preserving every block/biome/light/BE/tick/heightmap/structure field exceptLastUpdate/InhabitedTime. It performs no extra post-processing. Full1000sample/occupied32x32 remains required; this small green is not a phase-completion claim.

- **P5 owned real-air correction before broad verification:** read-only review found positive LIGHT_ONLY sections inside real bounds were omitted, including initialized empty owners with no own DATA. Frozen192cac3 attempt `frozen-h_cbxa8p/` / invocation `run-wf7up5ox/` was deliberately SIGTERMed during M1 seam3600/10000, before anynativeJVM; runnerexit-15, sourceDrift{}, no newformalGATEsummary or completeunitproof. Existing connected-cage AIRvariant passes8.736s (`connected-real-air-green-xml/`); it is NOTred evidence. Extending that same case with an old native glowstone at(20,94,17), removed before restoration, genuinely fails both paths atwholefieldindex3071expected0/actual1 (`removed-air-source-red-xml/`,8.842s). All prior light reach remains inside80..128, preserving excluded-Yauthority. Correct ownerstatus>=INITIALIZE_LIGHT (or standaloneDATA), nonnull unwrapped geometry, and scanning all nonEMPTYreal sections now pass all9cases9.964s (`owned-real-air-green-xml/`), including complete9neighborfields, source15, darkwalls and immutablegeometry. Native/review compilation passes; final peer source review reports no remaining concrete issue. Test-only failure capture reads only retained chunks and limits baseline dumps to actual NBT assertion failures. Next broad gate must use this final source.

- **P5 final full integration green (2026-10-31):** tested `ed2b94b59ec7cf1aa0f80d816a37048dcdec94d3`, invocation `run-823qk5qw/`, archive `frozen-o7r0uarn/`; runner exit0 and source drift{}. Exact summary: `GATE 5: PASS (15 pass, 0 fail, 0 todo) | human gate: PENDING`. All418 actual units/92XML, four actual writer cases and24 actual verification cases pass with zero failures/errors/skips. Both Nether/End retain all1000 seeded FULL chunk/entity comparisons, separate End central-spike pair, and allthree1024-cell occupied snapshots across both rebase directions. Original146/200/474 histories now pass; native world and final executed reports retained. Full-height D2, symbolic2^(10^100), portals/fight/gateway/transit/recovery/anchors/void/catch-up also pass in that actual report. Bulk A/B remains D17's512-block window; production/full-height/persistence remain4064. Human acceptance and D19 remain pending; this does not retroactively erase earlier failures or expand P3 coverage.

- **P5.H first review launch discarded (2026-10-31):** production gate was already green. `build/review-client-phase5-ed2b94b-20261031T193311Z/launch-console.log` proves `GameOptions` rejects helper simulation2 and uses12. An absolute Loom runDir argument also created a nested project-relative directory; no existing save was used. Kyoki interacted before readiness and increased render8. A native stack (`review-client-1936-threads.txt`) proves `ReviewClient.prepare` was waiting in flush-save with ongoing terrain generation, not completed READY. After SIGTERM did not terminate within30s, that verified disposable client15225 was deliberately SIGKILLed; its world/logs remain. Corrected review-only simulation to native minimum5 (read GameOptions slider source) and relaunched a fresh relative runDir at render2/simulation5. Native machine evidence is unchanged; never count the interrupted client as a human review.

- **P5.H fresh client ready (2026-10-31T19:44:22Z):** corrected review helper compiles in actual `runReviewClient` launch; native log confirms render2/simulation5 and the correct isolated relative directory `build/review-client-phase5-20261031T194037Z/`. Actual `UNBOUND_REVIEW_READY`, atomic READY/REVIEW files and visible Game Menu screenshot agree: survival/alive, production logical Overworld, exact received HUD `1000000000037.5 64 -1000000000018.5`, received stone-brick floor, rendered terrain and confirmed pause. Native window PID16902 and its actual cwd were checked. Leave open; human acceptance staysPENDING. Only review setup/default options and documentation changed after the frozen production gate; no repeated expensive suite was run for those low-impact changes.

- **P5 human review found two missed defects (Kyoki, 2026-10-31):** Nether portals cannot be lit; previous native portal test/review fixture directly placed NETHER_PORTAL and never exercised AbstractFireBlock's dimension-ID ignition checks. Normal AND Amplified chunk generation/waits are unacceptable; the prior near/far-only benchmark (~2.8s/chunk historically) established no actual vanilla baseline. Kyoki accepted the functioning survival mechanics once loaded, explicitly authorized recording human approval, and requires both defects repaired before Phase6. Add real item ignition and strict matched-vanilla performance evidence; do not use prelit portals or far/near ratios as substitutes. Mixin cap fully removed by user; it is not a constraint on these repairs.

- **P5/P6 first focused prerequisite run:** `build/gates/phase6/first-reuse-page-focused.log`,29tests/2fail, actual XML in `first-reuse-page-red-xml/`. Completed FEATURES snapshot handoff genuinely fails because current capture accepts CARVERS only; this reproduces the missing immutable LIGHT→SPAWN handoff before production reuse. FramePageOffsetTest's symbolic direct JSON assertion incorrectly omitted the required durable world context; corrected to actual temp-directory encode/decode without reducing magnitude. Other27cases pass. No phase completion or performance gain is inferred.

- **P6 coordinate and first generation reuse focused result:** `reuse-page-sky-actual.log` completes50tests/49pass; only the new effective-SKY cost guard fails, actual73728 native voxel queries for18sections. Its first fixture compile attempt incorrectly subclassed a final nativeprovider and passed section objects to a packed-longAPI; retained `reuse-page-sky-focused.log`, no behavioralred claimed for that compile failure. The corrected fixture uses native SkyLightStorage/realpublished answers and has whole-field byte equality before the query-count assertion. All page-offset/frame persistence tests and native lighting/snapshot/reuse/recipe tests pass; XML in `reuse-page-sky-red-xml/`. No full native frame proof or performance gain claimed yet.

### P5 repair checkpoint: deep ignition setup still blocked by old-frame residency (2026-10-31)

- `phase6/native-fixes-green/`: 57 focused units pass; actual native executed XML has boot, FULL frame smoke, normally lit portal travel and copied-datafix legacy login passing. Exhaustive ignition advances through normal far ignition, then fails before deep ignition because the old Overworld cannot unload: 2031 holders initially, 1070 remain at the existing 1200-tick PARKED timeout. No complete ignition claim.
- Keep this failure; diagnose generation/admission and holder retirement before another full matrix. Do not raise the timeout, heap, worker count or cache budget to hide the work. The requested cached-light name was misspelled and skipped; this invocation supplies no cached-light replay evidence.

### Cap-removal audit: actual native POI and pending piston red (2026-10-31)

- `phase6/tick-poi-event-red/executed.xml`: remote POI selection retains phantom village distance0 and skips preload (0calls), expected7/1. Source pending piston retraction fires in an unrelated destination at the reused physical position. Thin owner-specific hooks now reset the full derived POI closure and preserve transient events at exact logical addresses; green pending.
- Tick page assembly red is separate actual native scheduler activation: original deadline1000/order3 becomes5100/order-2; relative pending order flips with page iteration. Metadata hook must preserve native order/deadline before page publication. Unit XML in the same archive. Earlier fixture bootstrap/lambda and Gradle option errors are setup failures, never behavioral proof.

- First green POI attempt passed the actual remote7/preload1/restored0 assertions; its final cleanup wrongly expected7 after native removal. Native `LevelPropagator` clamps visited sections tolevel6 while untouched absent sections default7. Retain that failure (`stage-tick-cache-green/executed.xml`); compare cleanup with an actual pre-travel add/reserve/remove oracle, without changing the remote assertions. Pending piston source/destination/return passes in that same invocation.

### Canonical native admission must precede vanilla IO fallback (2026-10-31)

- `phase6/canonical-native-red/executed.xml` contains exactly boot PASS and `canonicalNativeWindowOverlap` FAIL45.663s: saved overlap chest geometry is lost after a real +256-page save/drain/reload. Native IO logs `IncompleteWindowException` for incoming sections32..47, then vanilla regenerates the whole target. The adapter correctly refused incomplete FULL; refusing alone does not preserve edits because native load swallows IO failures. Keep the asynchronous admission hook before that handler. No native D19 closure is claimed yet.
- `pages-biomes-focused/unit-xml/`:64 actual units pass with0failures/errors/skips, including prior98,304-read vertical cost red and exact output oracle. Main/GameTest/review compile after correcting two source compile errors (final-class Mixin interface cast; benchmark own `run` shadowing imported harness). Root also repeated an invalid Gradle option placement once before compilation; retained CLI log supplies no behavioral evidence.

### Cap-removal audit: landmarks, feature snapshots and inactive tick saves (2026-10-31)

- Map centers alone were insufficient: native banner/frame maps retained old physical positions/keys. Exact landmark ownership now has5focused passing cases in `source-palettes-marker-red/unit-xml/`, preserving native map/icon/tracker collections and disambiguating reused slots. Historical landmark maps without trustworthy logical metadata remain viewable but frozen; their colors/landmark data are retained, with no guessed frame or automatic conversion. Native live migration remains Phase6 work.
- Packed palette cost guard genuinely failed2source voxel reads even for a uniform section, then passes all native palette kinds with0reads;7existing snapshot/ownership cases pass in `palettes-contributions-focused/`. Contribution reds in that archive show8192block reads and mutable entity-NBT aliasing; metadata-only baselines + recorded writes now pass4cases, with actualNativeOre recorder coverage and existing recipes/writes/repository tests green in `io-contributions-tick-red/`. No vanilla-speed ratio is inferred.
- Same latest30case run has only2expected inactive-resave reds: an assigned deadline1000 is removed, and retained pending order is replaced by page iteration. Native IO3cases pass (delayed old/new/null/read/scan, failed flush/exact retry, stale publication). Preserve retained canonical scheduler stamps through preactivation serialization; green/native integration pending.

### P5 repairs/native paging checkpoint and native SKY oracle (2026-10-31)

- `phase6/canonical-native-green/executed.xml`: exactly10 actual cases pass, including exhaustive ignition, normally lit travel, strict original3entryNether/light9neighbors, legacyplayer, POI cleanup, piston event, saved+256overlap and pageclock integration. Filtered completions excluded. This fixes the reproduced admission/lost-chest and ignition failures; no vanilla parity or seamless live migration claim.
- `roof-boundary-seed-focused/unit-xml/`:29tests/1actualRED. A bottom slab above a wholly empty section gives native SKY cutoff16, helper32: vanilla skips empty sections and resets upper-interface state. Corrected summary matches both native cases; `cow-roof-native-summary-focused/unit-xml/` has18tests/0failures, including6COWroot tests and10adapter cases. Later shared body/root integration remains separately unverified; do not apply these results to untested source.
- JFR from that native correctness run has158/2619 top samples in ThreadLocalMap.cleanSomeSlots (126 context lookup,26 write recorder). Per-leaf CURRENT.remove followed by native null get repeatedly reinserts entries. Keep stable null slots with no retained world owner; exact nested/exception scopes and later actual benchmark remain required. This profile is diagnostic, not a vanilla performance comparison.

- `cow-boundary-biome-focused/unit-xml/`:42tests/0failures/errors/skips with compiled main/GameTest/review. Initial compile failed solely because new container test imported package-private WorldgenSampling; corrected to standard native Bootstrap, no helper widening. `cow-native-and-parity-diagnostic/native-executed.xml`: boot +version2overlap41.143s +pageclocks86.763s PASS; read-only container smoke times out86.271s waiting behind shared fixture lease before assertions. Remove its unnecessary harness lease and run synchronous assertions; retain1000tick timeout. This is setup failure, not a factory behavioral red or green.
- Benchmark client path review caught the already-known Loom absolute-runDir trap in the new parity invocation. Pass project-relative path and make existing full-run regression assert it; all18Python runner tests pass. The small diagnostic is explicitly sample1/warmup0/no client and cannot establish P5.8 parity.

### Fresh generation cost and native SKY deletion checkpoint (2026-10-31)

- `phase6/cow-native-and-parity-diagnostic/`: small sample1/warmup0 server-only diagnostic completes all16profile/settings/mode groups; no reload/client or P5.8 verdict. Raw old Normal cold12.912s vsnative2.508s; End cold6.184s vsnative0.197s. Stage counts prove obsolete publicFEATURES25vsnative9. Removing that live-neighbor dependency preserves private deterministic inputs; compact STARTS headers and biome call-site redirect remove measured allocation work.
- Canonical fresh load formerly probed98section slots perabsentcolumn; its authoritative root absence now avoids window-height scans. `absence-batch-light-header-focused/unit-xml/`:57tests,56pass; only new native SKYroof deletion oracle fails expected15/actual0. Native propagateLight writes dirtyarrays without queue events, so hasUpdates-only drain skipped publication; unconditionalnative update before normal drain is implemented but not yet verified. All13index,14adapter,3header,4biome/nativehook and4barrier tests pass. Main compiles; GameTest/review compile in separate frozen-main invocation.
- `native-and-absence-diagnostic/native-executed.xml`: exactly4actual cases pass (boot, actual container factory, FULL frame smoke, unchanged strict Nether cached-light/all9neighbors); earlier container timeout was removed by synchronous assertions, no timeout increase. The second sample1 diagnostic completes16groups; End cold1.106s/1.059s, Normal cold7.888s/5.117s at8/12settings. Cold still exceeds native; no resampling/median/p95/parity claim. Both raw datasets/logs/compiled bytecode retained. First diagnostic includes30sJFR at its tail; estimated allocation weights and CPU samples are distinct.
- First-save light witness race identified before rollout: first persistence of identical generated bodies must not invalidate neighbors simply by changing coverage UUID0. Trusted native LIGHT baseline is compared exactly for newly absent owners; actual edits and existing-body replacements still invalidate. Index-only proof and backend9column reopen tests do not establish native fresh LIGHT/restart behavior; that remains required. Cached proof stays column-header-only; never duplicate it96times perwindow or regenerate inside a serializer.

### Fresh LIGHT authority setup and concurrent snapshot readers (2026-10-31)

- `phase6/fresh-light-baseline-focused/unit-xml/`:51tests/14common mixin-setup failures. CanonicalSkyLightProviderMixin incorrectly shadowed inherited LightingProvider.world on ServerLightingProvider; using its actual superclass/protected field fixes setup. `fresh-light-blend-focused/unit-xml/`:77tests,0failures/errors/skips, including actual roof deletion, nine-owner baseline/reopen, native lighting and bit-exact blend checks; main/GameTest/review compile.
- `phase6/fresh-light-native/console.log`: multiple immutable snapshot readers acquire native PalettedContainer LockHelper concurrently during canonical page preparation. LockHelper is a fail-fast exclusive-access detector; the readers poison it and stall. Run terminated; no complete XML and no passing native claim. Keep immutable/worker-confined packed-data copying independent of the native exclusive guard; never serialize generation behind a global computation lock to hide this.

- Palette correction `palette-readers-focused/unit-xml/`:18tests,0failures/errors/skips, including parallel immutable readers and independent native palette resize listeners; main/GameTest/review compile. Initial Gradle filter attached to wrong task is retained as `gradle-option-error.log` (no behavioral evidence). `fresh-nine-restart/` has two clean actual native lifetimes: writer completes nine FULL chunks before explicit save; reopened reader retains markers and reports `generation_stage_calls:{}` / `target_noise_calls:0` across all nine loads. Each executed report contains exactly boot plus its actual writer/reader case; filtered completions excluded.

### Live Amplified SKY domain checkpoint (2026-10-31)

- `phase6/sky-raid-handoff-focused/unit-xml/`:65tests/64pass; new real native incremental Amplified test fails source cell(8,16,8), expected15/actual0. Domain routing must preserve native source updates, not just mask extension answers. Keep the exact independent native opacity oracle; fix production before a rerun. Other5lighting cases, all17canonical storage/3IO/4authority cases,4raid-anchor cases,2foreign-dimension storage cases,13position rules and native sampler ownership/reuse pass. Main compiles; GameTest/review task did not run after this test failure.

- Amplified cell(8,16,8) failure diagnosed as native oracle's newly allocated empty section inheriting15 after its check, while actual imported source rows were already ready. Match only readiness on both independently solved source charts; preserve all opacity/deletion assertions. Separate production gap: upward native sweep starting at MIN below the source domain stopped before entering it. Clamp its start to the lower light halo and stop only at the upper bound. `sky-domain-targeted/unit-xml/`:all6lighting tests pass, including new last-blocker hole/remove/reopen oracle; main/GameTest/review compile.
- `raid-native/executed.xml`: exactly boot+native raid ownership case pass (actual Raid/RaidManager constructors, native setters/getters, identity-preserving purge, NBT reopen, suspension/native control); no engine live-migration claim. `feature-cow-focused/unit-xml/`:22tests/0failures/errors/skips, including native OreFeature complete eager/COW contribution+block equality and concurrent private views. Native checkpoint remains separate.

- `cow-native-checkpoint/executed.xml`: five actual cases pass (boot, FULL frame smoke, unchanged strict Nether cached-light sequence, canonical overlap and page simulation clocks), with frozen bytecode and compiler/resource tasks excluded. Runtime4m50s includes native durability/unload work; per-case durations include queued fixture time and are not generation latency. No P5.8 timing verdict.

### Biome-only terrain promotion and SKY completion ordering (2026-11-01)

- `phase6/offset-cow-performance-diagnostic/` completes all16writer groups,2measured pairs after1warmup. Cold Normal4.3–5.9s versus actual native0.9–1.2s; writer-only/JFR-contaminated small diagnostic, never P5.8 evidence. Exact native probe reports49private noise runs per cold target. Full-depth JFR has739/2124CPU samples entering private CARVERS via native `ChunkGenerator.method_39787`, which reads only neighboring biome palettes. Preserve real terrain reads and feature ordering while routing this exact prepass to immutable BIOMES; no smaller light halo or larger cache/heap workaround.
- `phase6/sky-decrease-focused/unit-xml/`:20tests/19pass; strict clipped SKY comparison source(0,-63,0),negative frame,expected6/actual0. New native decreases run before later manual neighbor arrays are installed; the oracle's manual neighbor import omitted the completion repair that production `Snapshot.projectTo` always schedules after imports. Both import orders are now covered with unchanged body/halo expectations; correction still awaits verification.

- `phase6/biome-sky-completion-focused/unit-xml/`:30tests/29pass, including2actual native biome-prepass tests,3raw-stage scopes,3stage-DAG/concurrency cases and2sampler-handoff cases. Strict SKY now fails the positive clip at source(0,15,7),expected0/actual13; original negative case reaches past its previous failure. This cell is an excluded opaque glowstone in the lower light halo: native revalidation sees out-of-window geometry as AIR. Both authoritative boundary palettes must accompany cached light before native decreases are safe; retain full body/halo comparisons in both import orders. Main compiles; GameTest/review compile separately succeeds against frozen main.

- SKY boundary correction: `boundary-spawn-blender-focused/unit-xml/` has58passes, including unchanged strict9source light/body/halo comparisons in both clip and completion orders,8native-window cases and18storage cases. `boundary-native-control-focused/` has25passes after preserving ordinary native geometry identity and nearby-spawn native distance semantics. A subsequent source review caught native palette codec serialization acquiring an exclusive LockHelper on shared immutable input; independent packed copies plus deterministic two-reader regression now pass in `boundary-parallel-readers-focused/` (14tests). Actual edited restart remains separate.
- `biome-prepass-diagnostic/`: all16writer groups complete with1measured pair/1warmup, no parity verdict. Normalcold retains49privateNOISE calls (4.909s versusnative0.825s); real ore height/dungeon reads later demand deferred terrain. Endcold reduces to25/26privateNOISE calls. Wait JFR identifies unused public projected-stage legacy-Blender scanning; exact callsite bypass/native controls are implemented but fresh actual fixture/timing remain pending. Never infer removed total work from the earlier biome-prepass CPU samples alone.

- `fresh-nine-edited-restart/`: writer completes9freshFULL/save/unload PASS50.060s; secondJVM initial9savedFULL loads report zero generation. Extended edited reload FAIL103.827s: target_noise_calls0 but private_window97/private_noise501. Original fixture saved only3x3BODY owners; corner relights need a5x5 source geometry union after9proofs invalidate. Separate known-body reuse from genuinely absent halo generation before changing the fixture; failure retained with world. New spawn/Blender cases did not execute: root excluded processGametestResources before copying their new registrationJSON. Correct resource staging and actual executed reports are required; no native pass is claimed for those cases.

- `spawn-blender-native/`: corrected resource staging executes exactly boot +native spawn view/packet +projected/native Blender controls, all PASS. Earlier filtered/resource omissions remain above. `projected-blender-normal-diagnostic/`: 6 measured Normal8/5 cold pairs after4warmups, no profiler; medians native890.0314855ms/logical5402.5651ms (~6.07x). This is incomplete diagnostic evidence and fails the intended performance requirement; do not claim parity or infer saved total noise from deferred BIOMES work.
- `complete-halo-edited-restart/`: writer65.903s and reader165.662s PASS in separate actual JVMs. Original nine FULL/save/restart zero-generation assertions are unchanged. Edited reload now starts with real saved5x5BODY owners (all25x96 metadata validated), retains roof/14-level shadow, original markers/FULL and zero all-generation stages. Previous red saved only3x3 while invalidated corner-light proofs legitimately needed absent outer geometry; no timeout/cache increase. Deep JFR stronghold-biome samples all precede GameTests; never attribute startup work to timed private chunk generation.

- `semantic-light-lease-red/unit-xml/`: actual delayed worker regression reproduces needless rejection after a neighboring metadata-only save (4tests/1fail). `async-feature-lease-focused/unit-xml/`:19tests pass after keeping recipient any-write fence and validating all9exact geometry/SKY witnesses before publication. Changed neighbor geometry still retries; failed writes remain visible. Source review found no new publication race.
- `async-feature-normal-diagnostic/`: completed6measured Normal8/5 cold pairs after4warmups with independent FEATURES roots admitted on native workers; medians logical4694.8329815ms/native1038.7709785ms (~4.52x), still misses parity. No profiler, incomplete diagnostic, no full P5.8 verdict. Later INITIALIZE_LIGHT/root and CARVERS-biome reuse changes are not measured by this result.
- `async-initialize-gameplay-focused/`:22tests/21pass; new siege test passed FrameState.moved arguments as(X,Y,Z) although API is(X,Z,Y), so correct projection refused the unintended−2048Yshift. Correct only argument order, retain signed expected positions and full symbolic magnitude. Other7barrier/8snapshot/4IO tests pass. `overworld-gameplay-corrected/`:all3special-spawner/trader/exact-siege units pass; main/GameTest/review compile and gametest resource copying pass. Actual native behavior remains separate.

- `async-gameplay-native/executed.xml`: exactly boot0.412s, `genFrameSmoke`16.430s and `logicalOverworldNativePropertiesAndSpawners`16.170s all PASS; latter duration includes shared fixture waiting, not generation timing. Actual constructor installs independent five-spawner list; native explicit sleep/weather callbacks and /time commands update one authority; real trader countdown persists separately. Complete fresh FULL blocks/features/entities agree after async FEATURES+INITIALIZE and retained CARVERS-biome reuse. No live seamless transaction claim.
- Broader native hook audit also finds dimension advancement predicates rejecting logical worlds and actual runtime biome/Voronoi/temperature/sea-level queries using physical coordinates without captured context. Semantic predicate/travel publication repairs are in progress; runtime query ownership belongs in the Phase6 transaction/client work. Do not claim all native systems are covered solely by earlier registry/NBT tests.

- `all-density-memo-focused/unit-xml/`:7passes (4native raw-noise memo,1blend,2climate) after extending exact sampler reuse within unchanged32KiB/worker. `all-density-normal-diagnostic/`:6measured Normal8/5cold pairs/4warmups, no profiler; logical median3077.752898ms/native1038.626093ms (~2.96x), still fails parity. No full P5.8 verdict. `current-pipeline-profile/` separately records65sdepth256JFR; timing from that profiler run is never parity evidence.
- `dimension-predicates-focused/`:2setupfailures because the new standalone test omitted native Bootstrap before RegistryKeys initialization; original XML retained. Added standard version/bootstrap setup only; corrected unit execution pending. `dimension-predicates-native/`:exactly boot0.442s+actual semantic/custom-dimension criterion0.095s PASS.
- `travel-biome-hooks-focused/`:compile-onlyRED9errors from three predicate classes incorrectly imported under predicate.entity rather than native predicate package. No behavior tests ran. Corrected exact imports from mapped sources; all main import paths re-audited before next focused run.
- Current source/JFR diagnosis: WorldView.getBiomeForNoiseGen requests BIOMES for native BiomePlacementModifier, but IsolatedRegion.getChunk promotes that read toCARVERS. Exactly20recorded waits/1.411overlapping thread-seconds are proven on this biome-only path; earlier102/5.289s figure includes allCARVERSwaits and must not be attributed wholly tobiomes. Keep actual terrain reads unchanged; repair this exact point lookup before another performance conclusion.

### Exact travel and runtime query checkpoint (2026-11-01)

- `phase6/travel-biome-hooks-fixture-corrected/`:14tests/13pass; remaining fixture asks ProtoChunk biomes before setting BIOMES status. `runtime-biome-query-ready-focused/`:3setup failures from missing standalone native Bootstrap; no production assertion ran. Correct only fixture status/bootstrap; `runtime-biome-query-bootstrapped/`:3passes. Final `location-biome-memo-focused/`:19tests/0failures/errors/skips, main/GameTest/review/resources compile.
- `semantic-travel-native/executed.xml`:exactly6actual cases PASS; filtered completions excluded. Genuine native grants/player predicates, duplicate/recovery replay, normally lit outbound/return travel, ignition, existing injected crash recovery and fresh FULL blocks/features/entities run successfully. Expected injected journal errors remain in console; no live seamless transaction claim. `location-ranges-native/`:exactly boot0.447s+semantic location/dimension/native geometry0.115s PASS. Original user files remain excluded from commits.

- `public-dependency-focused/`:22tests/0failures/errors/skips, main/GameTest/review/resources compile. `public-dependency-native/executed.xml`:exactly5actual cases PASS, including complete Nether3-entry/all9cached-light replay and edited canonical overlap/return; original LIGHT/native/legacy margins remain. Nether map icon time/yaw/NBT native controls pass. Public ticket propagation still allocates EMPTY holders; no zero-holder or live-transaction claim.
- `public-dependency-normal-diagnostic/`:6measured Normal8/5cold pairs/4warmups, no profiler. Logical median1853.5740115ms versus native1173.0021415ms (~1.5802x), still fails required parity; privateNOISE49 unchanged while public STARTS529→9 and BIOMES49→9. Raw timings/world/actual2caseXML/compiled inputs retained. This incomplete diagnostic cannot satisfy P5.8.
- Remaining hook audit confirms static-frame runtime Voronoi, weather and sea-plane predicates lack logical ownership, even after deliberate distant travel. Focused narrow server repairs are in progress; client frame metadata and cached Drowned/sculk/End-fight live state remain Phase6 obligations. The omitted map hook is demonstrated, but its historical cause cannot be proven to be the old numerical cap.

### Runtime climate and completed-source reuse checkpoint (2026-11-01)

- `runtime-climate-focused/`:19units/0failures/errors/skips, then native fixture compile RED due inherited ambiguous GlowSquid.canSpawn overload. Widen only its EntityType variable to select the audited native GlowSquid overload; `runtime-climate-compile-corrected/` main/GameTest/review/resources succeeds. Production behavior did not change for that correction.
- `completed-carvers-biomes-focused/`:19units PASS with main/GameTest/review/resources. New lower-stage source view retains AIR-only blocks, independent biome palettes and deep-cloned native starts/references; no sampler/terrain/entity/tick leak. Existing snapshot/handoff/source units pass. Native/source-Y weather uses the native predicate directly; nonzero/symbolic altitudes use exact float-rounding comparison.
- `runtime-climate-native/executed.xml`:exactly6actual cases PASS, including strict fresh FULL output, unchanged Nether3-entry/all9cached-light replay, native World sea/getter and real water/glow-squid predicates, actual ServerWorld biome access and ice/snow/rain. Captured fixtures never mutate the live frame; this is not a movement transaction claim.
- `completed-carvers-normal-diagnostic/`:6measured Normal8/5cold pairs/4warmups, no profiler, medians logical1876.4346625ms/in-mod native1092.016325ms (~1.7183x). No clear improvement over prior logical1853.574ms; do not resample or claim the speculative savings. Existing raw/biome/worker limits stay unchanged.
- Fairness audit: the old native NoiseChunkGenerator controls still execute inactive UNBOUND production hooks. JFR proves their presence, not an elapsed correction. Never subtract sampled CPU fractions or claim pristine vanilla parity from those runs. Extend the existing benchmark with a no-production-transform native boot and alternated quiescent peer requests; client visibility needs the same control profile.

- `phase6/height-memo-clean-control-focused/`:9focused units PASS, main/GameTest/review/native-control compilation and production JAR exclusion PASS. Per-STARTS immutable answer memo preserves native near/far height/column output and independent mutable caller arrays within a32KiB transient worker scope. Do not infer timing savings from fewer retry factories alone.
- Verification setup mistakes retained: `height-memo-clean-control-python.log` used module execution without scripts import path; corrected direct script passes25tests. `genperf-qixl2wym/` was accidentally launched by legacy `gen_perf.py --help`, which treated unknown args as P4.8; root stopped its exact process tree before Minecraft. Only disposable build/gametest/world scratch was reset. No executed native evidence; CLI parsing now rejects unknown flags before scratch mutation. Existing saves/user changes remain untouched.
- Actual isolated native control `phase5/vanilla-parity-y58s2ruz/` fails before native admission: its mixin config reserves `dev.kyoki.unbound.*`, so Mixin rejects the native test entrypoint as a direct load from a mixin package. No measurements or parity verdict. Narrow the test-only config to `perf.mixin` and load the existing separate `review.mixin` accessors; never reserve ordinary implementation/entrypoint packages to combine mixins. All children were resumed/terminated by the driver; logs, prepared launches and frozen inputs remain.
- `leaf-identity-focused/` compile-only RED: test directly referenced protected native Beardifier; no assertions executed. `leaf-identity-corrected/` uses a public zero Beardifying fixture, preserving the actual native cache constructor and map probes. Cached Leaf hash retains all original equality fields, signed-zero/NaN/collision behavior and native sharing; production blend/climate/raw-noise checks pass. No production access widening or timing claim.
- Corrected `phase5/vanilla-parity-urppmeev/`:all4isolated server lifetimes exit0; each native executed XML contains its1actual benchmark case, each logical XML boot+benchmark (6actual cases total PASS). Native runtime confirms production mod/configs/initializer/AW absent; same Fabric/Minecraft dependencies and3GiB heap. Both actual restarts have zero generation stages. Only1cold target/0warmups: INCOMPLETE, no parity pass or warmed speed comparison. Raw cold native1999.980ms/logical7030.889ms and reload459.971/469.547ms retained; do not compare these first-JIT values to warmed earlier diagnostics. Client rendering path has not yet run. Final runner regression set26PASS; original4dirtyfiles hash drift{}.
- `native-chart-light-focused/`:38tests PASS, main/GameTest/review/native-control/JAR compile PASS, production JAR exclusion/exact-coordinate checks PASS. Verified native tile graphs retain CURRENT and mark only their own native density samplers; unknown density and opaque custom math-spline graphs keep the old raw scope. Bound surface samplers remain separately mapped; original leaf identity and32KiB memo budget unchanged. Separate light-only geometry/BE shells omit unused metadata; full feature/population ownership stays complete. Lazy extension material/mineral interpolation matches the accepted independent scalar blocks/biomes/heightmaps across profiles/joins/pages. Do not infer timing savings or a live-rebase claim from these focused passes.
- `native-chart-light-native/`:exactly4actual cases PASS (boot0.660s, FULL frame equality20.072s, unchanged complete Nether3-entry/all9light replay28.755s, edited canonical overlap/return97.081s), Gradle exit0. Durations include fixture waiting and are not generation measurements. Frozen source/runtime inputs and filtered XML retained.
- Actual isolated warmed diagnostic `phase5/vanilla-parity-38_hd0lt/`:all4server lifetimes exit0,6actual cases PASS,6measured Normal8/5cold pairs after16warmups. Cold logical/native medians3889.684089/4206.1333185ms, p9511561.988704/4320.672268ms, throughput0.213132778511/0.239339794255chunks/s. Saved reload medians1992.8153625/139.1819615ms and p958973.250694/852.331529ms, with zero generation on both sides. P95/throughput and reload parity FAIL; INCOMPLETE subset never satisfies P5.8. Do not compare against the old in-mod controls or hide sustained native unload/save cost.
- Exact single-coordinate replay `phase5/vanilla-parity-ckgo3h9w/`:4lifetimes/6actual cases PASS,166filtered completions excluded, sourceDrift{}. Cold(4480,4224):151privateNOISE calls,120unique,31addresses repeated twice;49unique in normal7x7 input and71outside it. Structure-piece metadata extends legitimate owner work, while raw-stage eviction also repeats work. First-JIT cold15.017721724s logical/2.240247619s native and reload546.444908/374.439839ms are diagnostic only; both restarts execute zero generation. Preserve full native feature/structure order; remove unnecessary work rather than increasing cache/heap/worker constants.
- `phase6/metadata-reload-focused/` compile-only RED: optional heightmap decoding caught checked IOException although the decoder wraps it in IllegalArgumentException. `metadata-reload-compile-corrected/` compile-only RED: new native fixture imported StructureTerrainAdaptation from the wrong mapped package. `metadata-reload-test-import-corrected/` compile-only RED: native StructureStart is final and the final counting fixture needed an Object bridge to its mixed-in interface. Correct exception/import/cast and use an actual final StructureStart with an overridable native corridor; no production final widening or test assertion relaxation.
- `metadata-reload-fixtures-corrected/`:101actual units/100PASS/1FAIL, zero errors/skips. Sole failure: native callback guard rejects part of the installed vanilla placed-feature graph; optimization safely falls back, but is not complete. Installed native loop order/RNG and bounded cache tests pass. Saved-window20, real IO6, lease2, native SKY/BLOCK9, window-light8 and serializer2 pass, including exact-window heightmap reuse, queued-array/effective SKY masking and changed recipient blocks/ticks/clocks/source witnesses forcing fresh admission. Main/test compilation succeeds; later GameTest/review/control compilation and actual native integration did not run after unit failure. No speed/parity claim.
- `metadata-native-graph-focused/`: diagnostic rejection traces identify native Property.type class tokens and final FluidState's internal State table. Pinned native sources establish both as inert data; allow only trusted represented class tokens and native FluidState alongside BlockState, keeping actual registered fluid/block callback guards. Final clean3tests PASS with all original unknown inline decorator/provider/predicate/Structure assertions, diagnostics removed. `metadata-reload-all-source-sets/` main/GameTest/review/native-control/JAR compilation PASS; JAR exclusion PASS. Do not repeat unrelated storage units after this isolated guard correction; the complete Phase5 gate remains required.
- `metadata-reload-native/`:exactly6actual cases PASS, filtered completions excluded, sourceDrift{}, Gradle exit0/2m44s. Boot0.458s, FULL frame equality18.095s, native temple prefix/full NBT18.743s, native mineshaft full-bbox80owners vs selected6/prefix29.641s (real hps change required), unchanged complete Nether3-entry/all9light replay38.015s, edited canonical page shift/return110.267s. Case durations include fixture waiting and are not generation latencies. Frozen runtime/source/world/report artifacts retained at tested92fd64d. No timing, P5.8 or seamless-live-transaction verdict.

- `phase5/vanilla-parity-nd9ziewh/`: all4isolated server lifetimes exit0,6actual cases PASS, sourceDrift{}. Same exact seed0 cold target(4480,4224) now executes60privateNOISE calls/60unique/0repeats, versus prior151/120/31. First-JIT cold8076.425904ms/logical versus2225.481948ms/native; reload559.966197/422.181492ms with zero all generation on both. Sample1/warmup0/ordinal19 is diagnostic INCOMPLETE(exit2), not a warmed speed comparison or P5.8 pass. Retained raw worlds/launches/bytecode/reports and executed-summary.json; filtered completions excluded. Still remove unnecessary work; do not raise caches/heaps or trim deterministic light/feature halos.

- `phase6/static-hooks-witness-focused/`:39focused units PASS, zero failures/errors/skips; allsourceSets/resources/JAR compile and JAR/exact-coordinate checks PASS. Native `static-hooks-native/` at3c2cd57 executes exactly3cases: boot0.468s PASS; actual normally lit portal/native+logical first/repeat credits, real ClientStatus acknowledgement, inventory/survival/home membership70.627s PASS; gateway30.770s FAIL at retained `native forward mob lands on the generated island, outside the gateway bedrock cap` assertion after automatic discovery was moved from flat to actual logicalEnd. Keep real native End control and original landing assertions; diagnose actual generated landing, never call a filtered completion executed evidence. Root fixed inventory fixture setup before execution because survival ignition replaces the selected hand slot. Frozen sources/runtime/world/XML retained.

- Gateway retained-world diagnosis: `static-hooks-native/gateway-retained-{entity-positions,frame-geometry}.json` places gateway at(1055,74,-1), pig at(1054.5,76,-0.5), actual supporting OBSIDIAN frame at(1054,75,-1). Bedrock removal made native BEDROCK-only landing exclusion miss its cap; prior Flat generator left literal BEDROCK and masked this. Scoped BlockView now presents only the actual gateway authored replacement frame to unchanged native landing search; physical blocks remain breakable. Native-NBT explicit links also bind only after exact world/frame ownership, custom descriptors retain priority. New native oracle/ordinary-obsidian/link assertions await actual execution.
- `climate-heightmap-gateway-focused/`:18actual units PASS, zero failures/errors/skips; allsourceSets/resources/JAR compile and JAR/exact-coordinate checks PASS. Climate-only native constructor preserves all six double bits/every biome cell across profiles/signed/symbolic/page frames and conservative full handoff/custom controls; before-terrain projection final6heightmaps agree with independent native geometry, including End void fallback. One mistyped GenerationRawSourceScopeTest filter names no existing class and supplies no executed evidence; actual5classes are enumerated in unit-summary.json. No unrelated repeat; full gate later covers the real RawSource tests. No timing or P5.8 verdict.

- `climate-heightmap-gateway-native/`:exactly5actual cases PASS atb0d1e2b, source/runtimeDrift{}, Gradleexit0/2m51s:boot0.573s, FULLframe19.269s, completegateway48.798s, unchangedNether3-entry/all9light60.146s, editedcanonicalpageoverlap/return121.830s. Gateway test now retains original below-cap assertion and equals independent native BEDROCK-frame landing, preserves unrelated obsidian, actual native/logical End discovery, non-End no-discovery, linked/mailbox/pearl and native-NBT explicit links. Frozenruntime/source/world/reports retained, filtered completions excluded. Durations include queuedfixturetime and are not generation measurements; no P5.8 or seamlesstransaction claim.

- Actual visible-client diagnostic `phase5/vanilla-parity-45bxfupi/` at9ac5fb9: all4server lifetimes/6actualcases PASS, sourceDrift{}; sample1/warmup0 cold6349.518ms logical/native2249.633ms, savedreload441.803/560.612ms with zero generation. Native watched313columns become GPU-complete/presented in23.928s; UNBOUND never reaches its endpoint after>6minutes. Root aborts diagnosed attempt(exit130), existing driver finally resumes/stops both owned peers; no UNBOUND visible pass. Retained30sJFR5480CPU samples:2983containprivateCARVERS,2161nativeNOISE, mostly ore/dungeon neighbor reads; this is not repeated-address proof. Idle project Gradle daemon was stopped under host memory pressure; SIGQUIT and JFR also intervene, so this elapsed run is excluded from comparative parity. Frozen source/runtime, executed-only server XML, native visible measurement, thread dump, profile and interventions remain archived. Do not rerun this expensive attempt blindly or infer the client delay is merely presentation.

- `phase6/jigsaw-effective-light-focused/unit-xml/`:18actual units PASS, no failures/errors/skips; main/GameTest/review/native-control/JAR compilation and JAR/exact-coordinate checks PASS. Exact final Jigsaw/all exact PoolStructurePiece metadata owners skip only with trusted native callback graphs, including every actual TEMPLATE_POOL entry; subclass/foreign/false-proof fallbacks remain. Source LIGHT extraction reuses already tested effective native serialization instead of a separate queued-array/fallback implementation. This removes proven unnecessary work and duplicate light interpretation, but provides no timing, actual native integration or P5.8 verdict.

- `phase6/deferred-packed-feature-focused/unit-xml/`:28actual units PASS, no failures/errors/skips; allsourceSets/JAR compile and JAR/exact-coordinate checks PASS. Ordered write storage now owns packed bounded physical positions and native registry references instead of per-block Change/BlockPos objects; input mutation/equality/order/application/packing rejection and actual OreFeature eager/COW output remain covered. Projected public FEATURES no longer warms unowned recipes, preserving native/private/blending/retrogen paths.
- `deferred-packed-native/executed.xml`:exactly5actual cases PASS at4667b15, sourceDrift{}/runtimeDrift[] and Gradleexit0:boot0.450s, actual nativeFEATURES deferral2.009s, strictFULLframe16.559s, unchanged completeNether3-entry/all9light24.006s, editedcanonicalpageoverlap/return88.663s. Raw87caseXML retains82filteredcompletions; executed-only archive excludes them. Source/runtime/worlds retained. Native case durations include fixture waiting, not generation latency. No timing, P5.8 or live transaction verdict.

- Client-only diagnostic `phase5/visible-focused-kiqiawvd/` atd057830 uses existing paired-runtime driver, matched3GiB/Normal8/5,1sample/0warmups, no profiler or host intervention. Native313columns become GPU-complete/presented in21.779607969s; logical timeout120.045549771s retains224FULL,289INITIALIZE and1534privateNOISE calls for441unique columns:1093repeat calls,7columns generated7times,26six times,72five times. SourceDrift{}/originalUserDrift{}; driverexit1, bothownedJVMsgone, exactcompiledinputs/source/rawcounts/worlds retained. Native completed one request but peer/wholeclient job incomplete; no P5.8/visible pass. Removing eager warmup and packing writes preserves all focused output checks but does not solve stage lifetime. Next eliminate repeated CARVERS and MERGED work across bounded-cache eviction through a separate disposable derived pager; never source pristine generation from player-edited canonical owners or raise caches/heaps/workers.

- `phase6/derived-stage-focused/unit-xml/`:43actual units/42PASS/1FAIL. Complete native snapshot byte round-trips (temple/monument/live+pending BEs/queues/palettes), exact MERGED eviction reuse, original raw/recipe/isolation tests and BATCH cache/durability tests PASS; corrupt derived NBT throws native CrashException wrapping EOFException instead of the promised UncheckedIOException. Retain rejection expectations; normalize only native NbtIo.read corruption into IOException, without converting corrupt data into a cache miss. `derived-stage-error-corrected/unit-xml/`:6actual store/repository cases PASS; allsourceSets/JAR compilation, JAR exclusion and exact-coordinate checks PASS. Other37already passing cases were not repeated after this isolated read-error correction.
- Private stage retention now pages CARVERS and MERGED payloads into a unique repository-owned temporary Pager, with warmBudget0/BATCH and unchanged decoded LRU limits; writes finish inline before stage publication. Exact source owner/sampling lifetime/physical stage/native band/seed/dimension/content identity are checked; malformed data or failed IO propagates. Server-stop cleanup removes these derived directories after native shutdown, never authoritative saved owners. No hard disk quota or post-SIGKILL temp-directory scavenging is claimed. Existing BATCH index admission formerly retained dirty regions beyond its configured limit; it now syncs before bounded admission and keeps the prior index on sync/scan failure. Focused100-region/cap2 and failed-fsync/retry tests pass. Native output and timing remain pending.

- `phase6/derived-stage-native/executed.xml`:exactly5actualcases PASS atb8ce428, sourceDrift{}/runtimeDrift[], Gradleexit0/2m20:boot0.519s, actualFEATURESdeferral2.150s, strictFULLframe18.455s, unchangedNether3-entry/all9light26.163s, editedcanonicalpageoverlap/return85.602s. Frozenruntime/source/worlds retained;82filteredcompletions excluded. Durations includefixturewaiting, not generation latencies; no P5.8 verdict. Subsequent review found stop-registry strongreferences would keep oldframe store indexes alive throughout travel; weak registration plus referent-free JDKCleaner ownership now retires unreachable stores, with active-operation reachability fences. Focused lifecycle checks pending; no native-output change claimed.
- Read-only watch/ticket cap audit: native PlayerManager forwards exact view/simulation settings, ThreadedAnvilChunkStorage retains native supported[2,32]/rounded watch shape, and ClientChunkManager retains max(2,distance)+3. No production override clamps these; D17 tuning is fixture/docs only. Lower short-run generation-stage totals cannot establish missing coverage because prepared FULL admissions can bypass generation counters. This is a source audit, not a live distance32 compatibility result or proof of historical cap causation.

- `derived-lifetime-focused/unit-xml/`:7actual store/repository cases PASS,0failures/errors/skips; allsourceSets/resources/JAR compile PASS. Registered Cleaner action deterministically removes a real spilled store, closed reads reject, explicit close stays idempotent and retains actual failed-sync IO errors. Action holds only Pager/Path/lifetime lock/closed state, no context/store/world; operations use reachability fences. Server-stop registry now holds weak references, preventing inactive frame index retention without prematurely retiring captured asynchronous work. This isolated ownership change does not rerun the already completed native generation batch; actual client/native benchmark remains next.

- `phase5/visible-focused-y1h6sgtw/` at49ddca7: matched paired3GiB/Normal8/5/singlecoldvisible request, no profiler/intervention; native313columns are GPU-complete/presented in22.799621494s, logicaltimesout120.018584663s with252FULL and503privateNOISE/503unique/0repeats (versus prior1534/441/1093). Bothpeersretired/driverexit1, sourceDrift{}/originalUserDrift{}, exactruntime/source/world/counts retained. Actual native payload completes individually; pairedclient job remains FAIL/INCOMPLETE. Paged stage retention eliminates the observed repeated NOISE, but is not sufficient for visible parity; do not infer speed from lower counters alone or discard this failure. Next single-runtime diagnostic reuses the existing frozen launch/control/client workload and captures30sJFR; its elapsed values are excluded from comparative performance evidence.

- **P5.8 remaining visible timeout and ordinary-save amplification:** `phase5/visible-focused-y1h6sgtw/` completes native313visible columns in22.800s; logical times out120.019s despite503privateNOISE/503unique/zero repeats. Separate profiled single-runtime `visible-profile-3bwnmxz2/` retains120.057stimeout/216FULL and2674CPU samples;900 include CanonicalWindowStorage.write through CanonicalIo.enqueueWrite,312 specifically copy entire accumulated rollback sets. Native ThreadedAnvilChunkStorage incremental saves are legitimate, not unconditional private preparation: do not skip absence/authority checks or native saves. Replace only global-set copying with batch membership deltas. `phase6/roof-rollback-delta-focused/`:42actual tests PASS/0failures/errors/skips; allsourceSets+JAR compile, JAR cleanliness and exact-coordinate checks PASS. Actual failed cleanup IO stays suppressed under the original failure; pending/durable target and unrelated roots survive flush/reopen. No post-fix timing or Phase5 pass claim yet.

- **P5.8 private-node batch arena:** `phase6/arena-slime-focused/` runs20actual tests:19PASS/1FAIL,0errors/skips. The new partial-node-persistence fault case incorrectly expects checkedIOException; Pager.store already wraps backend faults inUncheckedIOException. Correct only that expectation/cause assertion; `arena-node-fault-corrected/` reruns only the affected method:1PASS, with allsourceSets/resources/JAR compile PASS. Other16index cases and3actual native slime-predicate cases already passed and are not rerun. Batches now preserve ordered per-section comparisons/revisions while retaining intermediate private nodes, persisting final reachable nodes postorder only; durable owner/mask/cycle checks remain, staged nodes bind an exact captured column, and public mutation/flush reentry rejects before work. The new native-body fault proves rollback after one actual node save and preserves prior bodies/catalog/revisions plus unrelated pending work through reopen. JAR/exact-coordinate checks PASS. No performance claim from structural write reduction.

- **P5.6 no-cap spawn audit:** native SlimeEntity.canSpawn still used physical height bands and physical slime-chunk seed, so the same logical position changed spawn eligibility after selecting another frame. Thin runtime hooks now capture one logical world owner and preserve the original native branch/draw order and physical support position. Exact Y comparisons use a finite equivalent representative; original bounded native-chart coordinates retain native RNG overflow semantics, all other logical coordinates use canonical exact-address seeding. No address is rejected at the chart boundary. `phase6/arena-slime-focused/` has3actual native SlimeEntity.canSpawn/RNG units PASS; signed XZ/page translations, symbolic signed Y, private canonical Y, exceptional restoration and native/random-stream controls pass. Historical cause from the removed mixin cap is unproven; this is a concrete audited omission, not a causal claim.

- **P5.1/P5.8 unnecessary whole-world travel save red/green:** `phase6/travel-save-scope-red/executed.xml` has bootPASS plus actual nearbyTravelSavesOnlyPlayerSnapshotFAIL(1.471s): old persistPlayer saves unrelated dirty PersistentState just to publish integrated host data. Native sources confirm MinecraftServer.save performs world loops then border/boss metadata/session.backupLevelDataFile; IntegratedPlayerManager.savePlayerData already captures current host userData. Replace only the unrelated world loop with a thin session accessor plus the exact native metadata tail for the host; player/stat/advancement saves, readback/exact-coordinate verification, file/directory fsync and pending-intent removal ordering remain. Coordinate pages and remote frame commits retain their independent durable publication; old flush=false world loop was not an awaited chunk barrier. `travel-save-scope-build/` compiles allsourceSets/resources/JAR. `travel-arena-native/executed.xml`:exactly6actual cases PASS, sourceDrift{}/runtimeDrift[]: boot0.480s, strictFULL/entities18.996s, originalNetherlight27.121s, new player-only save27.664s, original injected travel recovery33.559s and edited canonical overlap/return65.388s. Case durations include fixture waits and are not latency results. P5.1 now requires the new native save-scope case. Integrated host save is source-reviewed, not claimed client-executed until the benchmark; generation parity remains open.

- **No-cap remaining native/client audit, source-only:** no additional MobEntity spawn-predicate fixedY/chunkseed omission found beyond repaired Slime; Drowned, GlowSquid, Bat, Ocelot, WaterCreature and Turtle use the existing projected sea-plane getter (largest compared margin33). Drowned TargetAboveWaterGoal cached constructor minY is a Phase6 live-AI migration obligation. Client HUD carries exact origin address but lacks ordered sampling authority, original seed material/version and per-mesh transaction binding: remaining Phase6 hooks cover BiomeAccess jitter for tint/particles/water fog, RuntimeTemperature client precipitation fallback, physical swamp FOLIAGE_NOISE color and sea-plane/horizon visuals. Received quart-palette sky/fog/ambient lookups retain native semantics while their chunk indexing migrates. Do not construct client authority from asynchronous HUD or borrow integrated-server state. This inventory is not implemented Phase6 evidence.

- **P5.8 post-arena/travel completed visible diagnostic still fails parity:** `phase5/visible-focused-22sqocyg/` at4cbcbe0 completes both actual client requests with sourceDrift{}/original-userDrift{} and no profiler/intervention. Native23.270912500s, logical93.844291795s; each receives313/313requiredcolumns and two GPU-complete presented frames. Logical438FULL/529publicNOISE and732privateNOISE/732unique/zero repeats; native442FULL/650NOISE. Actual render-candidate sections1062logical/1084native; rendering scope is preserved. Logical server-ready2.831718677s includes production exact player/host-level verified saving, versus native0.397094255s. This one-request/zero-warmup diagnostic completes but remains about4.03x slower, not a P5.8 pass or prescribed200sample evidence. New profiled single-runtime diagnostic is separate and cannot supply comparative elapsed results. Do not rerun expensive full gates until remaining production costs are diagnosed.

- **P5.8 remaining CPU/profile and private-locator probes:** single-runtime `phase5/visible-profile-kgmnlidn/` at4cbcbe0 completes with sourceDrift{}; JFR35–65s intervention means its113.474s request is not comparative timing. Retained execution samples3581 and wait export: canonical writes518/index410; transient node unused probes135, SKY summary68. Native fluid rendering~616/biome-color595 dominate a separate client slice; all366SeedMixer-exclusive samples are client color/display, not logical sampling. StageWork60waits total10.276aggregate thread-seconds over~29.945s, overlapping~4.847wallseconds; max430ms/atmost4waiters, ownercomputesinline/directNative deps. No evidence supports worker-count increases, single-flight removal or scheduler rewrite.

- **P5.8 transient references without storage probes:** private batch nodes now use negative exact ordinals, disjoint from durable locators already rejected by the input codec/recordKey. Only final reachable nodes run unchanged exact collision probes, remap children and persist postorder before pendingroot switches to a real locator. Explicit serializer/persistence/missing-arena guards reject negative escape; prior-root rollback and public no-arena paths retain their behavior. `phase6/transient-fluid-focused/`:22actualunits PASS/0failures/errors/skips, including17index and5directNative-fluid cases; allsourceSets/resources/JAR compile PASS. Existing partial-write fixture now observes exactly one allocation probe plus one store per actual final node and inspects persisted references for negative leakage. `transient-node-native/executed.xml`:exactly boot0.475s+editedcanonicaloverlap/return41.552s PASS/sourceDrift{}/runtimeDrift[]. Case time includes fixture waits; no parity claim or format change. Native fluid optimization is not yet claimed effective in initialized Fabric: its later default-handler color override would move the cold lookup; a targeted initialized-handler regression is required before timing.

- **P5.8 initialized Fabric fluid-color gap:** skipping only vanilla's early water-color lookup leaves Fabric's default tint callback performing the same cold lookup before native visibility tests. `phase6/fluid-fabric-red/` reproduces this with the actual pinned resource-loaded handler:8actual cases,7PASS/1FAIL (expected zero color queries, actual one). The thin renderer hook now covers the sole merged `(I)I` tint callback with a single descriptor selector and priority1100 (pinned Mixin0.8.5; wildcard selectors exclude merged methods). Its ordinary helper skips only the known default water implementation and six exact matching-fluid faces. No cancellation/global color-API change; native face predicates and Fabric cleanup/custom callbacks remain. `fluid-fabric-focused/`:8actual cases PASS/0failures/errors/skips, sourceDrift{}, allsourceSets/resources/JAR compile PASS. Direct API colors, supplied rendered-fluid identity, still/flowing/waterlogged neighbors, custom callbacks and exposed-face native color paths are covered. Actual client timing is still required; no parity claim from unit results.

- **P5.8 contiguous visible delay remains:** `phase5/visible-focused-3rs4o5s0/` atd4b9be5 completes5matched paired requests (2warmups/3measured), sourceDrift{}/originalUserDrift{}, no profiler/intervention. Initial logical80.406681314s/native24.942670046s. Adjacent logical13.996548257/12.228828715/13.689767415s versus native1.128470451/2.060085594/1.710887113s; medians13.689767415/1.710887113s, about8x slower. Every endpoint has313received columns and2GPU-complete presented frames. Only24–30privateNOISE calls/unique addresses per adjacent step, zero repeats. Both owned clients retire normally; diagnosticexit2/INCOMPLETE is intentional and never P5.8 evidence. Do not infer acceptable performance from the lower first-load time or noise counts.

- **P5.8 foreground canonical saves:** separate single-logical `phase5/visible-profile-xu6181gf/` completes all5requests/runtimeexit0/sourceDrift{}; retained30sJFR covers measured adjacent requests only. Profiler intervention excludes all comparative timing. An interstitial driver grant was needed to release the existing completed() acknowledgment before waiting for the next acquire boundary; retained driver-boundary-note.json records this diagnostic coordinator correction. Of2367execution samples, canonical writes518/index370/SectionStore230, native raw input356; FluidRenderer36/biomecolor6/privateLIGHT5. No evidence supports extending fluid heuristics or changing light solves now. Source review identifies actual scheduling defect: native StorageIoWorker records saves in FOREGROUND then publishes one result per BACKGROUND task; CanonicalIoWorkerMixin instead runs the whole96-section publication in FOREGROUND, ahead of incoming reads/inspection/light witnesses. A background repair must preserve earlier pending owner/neighbor writes, coalescing fences, actual publication lease/revision changes and asynchronous flush barriers; simply lowering priority is unsafe. Fresh sorted column batches also reconstruct discarded tree paths repeatedly despite private node locators; no timing benefit claimed before repair.

- **P5.8 fresh tree assembly and native priority first checks:** `phase6/canonical-priority-red/` has3actual real-worker tests,1PASS/2expectedFAIL with sourceDrift{}: old foreground saves finish before unrelated inspection, and flush blocks the later read. The first native-background repair passes all10IO cases in `canonical-priority-fresh-focused/`; same invocation has18index+20window+17light tests,65actual PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compile PASS. Fresh nonempty sorted unique section batches with no prior tree now write BODY records in original order, then build legal16-entry leaves/branches once. Previous metadata-only roots, mixed proven baselines, all96body owners/highest SKY values, malformed-later rollback and restart are covered. Empty/unsorted/duplicate/nonfresh updates retain the original mutation path; record format, collision checks and postorder publication are unchanged. The first IO repair's conservative consecutive-only coalescing still duplicates cyclic saves; actor-side exact-owner coalescing and actual native/client measurements remain required before a completion claim.

- **P5.8 native background publication and safe coalescing:** CanonicalIoWorkerMixin now uses pinned native writeResult BACKGROUND callback, one whole canonical column at a time; normal native run() remains quick FOREGROUND admission. Actor-resolved stamped logical owners select prior dependencies (REGION3x3, entities/POIs one column), including saved-light lease barriers. Reads can overtake unrelated saves while materializing all earlier owned edits. completeAll snapshots/seals prior futures and asynchronously awaits them before checking current unsaved errors and syncing; no actor join/new executor/priority constants. Caller inputs freeze at admission; only the latest pending same-owner/full-frame/physical-position/stamp save can absorb another. Unrelated operations preserve this native coalescing; differing windows and flush seals preserve ordering. Discarded payloads release immediately and follower callbacks hold only futures. `canonical-priority-coalescing-focused/`:11actual real-worker tests PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compile and JAR/exact-coordinate/docs checks PASS. The durable-value continuation sees the final coalesced chicken before flush, then pig after the sealed flush and reopen; earlier differing-window order, captured nulls, neighbor edits, failures/retry and stale-light checks remain unchanged. Unique native ingress has no invented hard cap; no larger heap/cache/worker count or benchmark workload change. Actual native generation/recovery and matched client timing remain required.

- **P5.8 background native integration and remaining timing failure:** `phase6/canonical-priority-native/executed.xml` at335d4f1 contains exactly5actual PASS/sourceDrift{}/runtimeDrift[]: boot0.463s,FULLframe16.329s,unchangedNetherlight24.651s,injectedtravelrecovery29.393s,editedpageoverlap54.213s; durations include fixture waits and are not latency measurements. The completed disposable world is retained in actual-run (workdir-note.json records Loom's interpretation of the supplied absolute path); no test rerun for the archive relocation. Actual paired `phase5/visible-focused-1r0l6wv5/` completes all5requests (2warmups/3measured), sourceDrift{}/originalUserDrift{}, no profiler/intervention. Initial logical74.102551635s/native23.496936296s. Adjacent logical3.352758868/2.311832758/2.342622970s versus native1.043331932/1.154978659/0.851015489s; medians2.342622970/1.043331932s. Each endpoint retains313received columns/twoGPU-complete presented frames. Native background ordering materially reduces the previous13.689767415s adjacent median, but current parity still FAILS (~2.25x adjacent,~3.15x initial). Diagnostic exit2 remains INCOMPLETE; both clients retire normally. A separate first-request-only profile targets the remaining cost, not another full gate or comparison with profiler intervention.

- **P5.8 remaining cold dependency/lighting cost:** separate initial-request-only `phase5/visible-profile-212ag74v/` at335d4f1 completes/runtimeexit0/sourceDrift{}, with30sJFR beginning17.483s after request. This profiled run is excluded from comparative timing. Of6388CPU samples, canonical writes225 are224background/1foreground; no storage parks are recorded. Fluid66/biomecolor7 no longer justify extending color heuristics. Private CARVERS1889/populateNoise1367 dominate a generation slice.121StageWork parks span17.441of30.030captured wall-seconds,27.599aggregate worker-seconds/peak5waiters; all7workers also do generation CPU, so there is no proof of globally serialized execution. All529publicNOISE addresses occur within732privateunique addresses/zero repeats. A bounded earlier-own-CARVERS scheduling experiment is justified, with benefit unmeasured. Private nativeLIGHT567samples split280first-LIGHT/287SPAWN;543includeactualsolveProvider. LIGHT is only in the evictable decoded cache, so actual population repeats completed private light solves. Preserve the first result through the pipeline within the existing byte budget; do not increase workers/heaps/cache constants or repeat full gates before a relevant repair.

- `phase6/early-source-boundary-focused/`: isolated CanonicalSkyBoundaryTest selection fails6/6 at shared static initialization: its preexisting parallel-reader case constructs native block palettes before calling WorldgenSampling.registries; previous grouped runs initialized Minecraft incidentally first. Add the existing native bootstrap call before that palette construction. No production failure is inferred from the missing fixture setup; retain all6failures. AllsourceSets/JAR tasks after test were not executed.

- `phase6/early-source-boundary-bootstrap-corrected/`:6actual CanonicalSkyBoundary units PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compilation PASS. Native lighting consults the attached proof and row first; only an actual prepared-row match performs the original native bounds check. Missing proofs/rows retain original block lookup, interior fromSection proofs cannot override live blocks, and excluded lower/upper rows remain immutable authority. The profile has89inclusive boundaryState samples,57exclusiveChunk.getBottomY; no timing benefit claimed. Native integration will accompany the separate pipeline repairs; the earlier fixture bootstrap failures remain retained.

- **P5.8 earlier own-source preparation:** public fresh projected NOISE with an intersecting native band now queues only its own CARVERS root on the existing native worker pool, under its captured context/repository. Descending dependencies stay inline; no halo warming, FEATURES work, new pool/cache or constants. `phase6/light-population-handoff-native/executed.xml`:exactly5actual PASS/sourceDrift{}/runtimeDrift[]/Gradleexit0:boot0.587s,newownNOISEcase1.668s,strictFULL17.851s,unchangedNetherlight25.381s,editedpageoverlap50.170s. Native case durations include fixture waits and are not performance measurements. New case proves a non-live captured chart, one private own noise address, unchanged public sections, reuse after future completion, symbolic extension-only skip and original native-height direct generation. Same source invocation also contains the separately reviewed population handoff; frozen source/runtime and exact combined provenance are retained. No parity claim.

- **P5.8 first-LIGHT population handoff:** `phase6/light-population-handoff-focused/`:33actual units PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compilation PASS. First private LIGHT immediately prepares immutable population from its same completed terrain/engine after LIGHT single-flight returns; actual public SPAWN still admits entities later. Only the small entity-list result spills through the existing disposable pager/warm0, with exact scope/context/seed/dimension/profile/column/version/native-band/stage checks; empty lists remain completed results. Same decoded byte budgets/backpressure remain, failed IO cannot publish a successful stage, and cached/disk hits avoid the lazy LIGHT fallback. Focused real-engine/one-entry eviction test proves one population build and no engine reacquisition, independent nested NBT and failed publication/retry. Combined actual native5case proof above preserves output/lighting/edited overlap; no timing claim. Honest tradeoff: LIGHT-only recipients can now prepare unused disposable population, but its9terrain inputs are already complete and it admits no live entities or new private RAW work. The repeated full solve was measured under actual SPAWN; do not replace this with unaccounted Completed pinning or larger caches.

- **P5.8 own-NOISE/population timing still fails:** actual paired `phase5/visible-focused-pku98qji/` at6efda5c completes5requests/2warmups+3measured, bothclientscomplete/retired/sourceDrift{}/originalUserDrift{}, no profiler/intervention. Initial logical67.372353662s/native23.001251293s. Adjacent logical2.501205360/1.938361471/2.743162126s vs native1.117227263/0.955872671/0.869774152s; medians2.501205360/0.955872671s. Eachendpoint313receivedcolumns/twoGPU-complete presentedframes; initial732privateNOISE/732unique/zero repeats, adjacent23–27unique/zero repeats. The small change in adjacent median from prior2.343s is not a proven gain/regression from three samples. P5.8 remains FAIL/INCOMPLETE; diagnosticexit2 is intentional.

- **P5.8 follow-up warm profile:** separate single-runtime `phase5/visible-profile-0pckknzd/` at6efda5c completes5requests/runtimeexit0/sourceDrift{}; retaineddriver starts30sJFR before ordinal2 and acknowledges exact next grants without the earlier waiting-boundary mistake. Profiler intervention expands that request to32.981s and is excluded from every comparative timing claim.5710CPU samples: privateLIGHT57/allfirst-LIGHT,55actualsolveProvider, zeroSPAWN-reacquisition samples; privatepopulation1/spill0. The handoff removes the observed repeated solve. RawSource1997/Noise1378 still dominate another slice; concurrent new private strips are2chunks beyond the already-ready public strip, so advancing OWN NOISE cannot remove these contiguous dependencies.50StageWork parks cover19.425/30.024wallseconds,51.146aggregate worker-seconds/peak6; only1.003s overlaps an idle nativeworker, no justification for larger pool/queue. Canonicalwrites547(460BG/72dependentforeground/15other); fresh snapshot UUIDs force byte differences even for otherwise identical saved pages, but existing mixed-window/tick/heightmap provenance depends on them. Any reuse must preserve all semantic fences. Density record structural hashing is separately under source review. Do not repeat the expensive full gate on this failed parity state.

- **No-cap registration audit:** all120production @Mixin source hooks are registered; active configurations retain defaultRequire1, no zero-required hooks found. Active AGENTS/PLAN/GATES/DECISIONS/STATUS and scripts contain no mixin-budget checker/restriction; M3retirement remains documented and historical reports untouched. Bounded native identity/height/RNG source audit finds an additional saved-roof beacon omission: native BeaconBlockEntity.tick scans only local WORLD_SURFACE and ignores authoritative opaque roofs above the current window. A narrow exact saved-page query/native beam/effect fix is in an isolated worktree, not yet compiled/executed or claimed complete. Unknown procedural upward rays and below-window bases remain separate explicit gaps. Historical cap causation is unproven.

- **P5.6 no-cap beacon saved-roof repair:** new CanonicalBeacon queries one exact indexed saved section per native IO turn, uses SKY only as a candidate locator, verifies authoritative FULL bodies and native Stainable/BEDROCK/opacity rules, and never walks empty logical distance or opens uncertain geometry. Server beam/effect state and native client beam/sound reads stay closed until a valid exact column lease certifies OPEN; query IO failures log once and retry on the existing native80tick cadence. Ordinary and old-frame receipted saves invalidate only their actual logical column before actor admission; unknown unreceipted paged stamps conservatively fence all. Only canonical serializer roots get a nonserialized receipt through ordinary NbtCompound subclass/copy; no global NBT fields/registry. Original serializer RETURN hooks compose through noncancelling MixinExtras ModifyReturnValue/priority900. Initial global invalidation and cancellable RETURN drafts were rejected during source review before execution, because they could flicker unrelated beams or bypass other hooks.
- `phase6/beacon-roof-focused/`:57actual units PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compile PASS. Six beacon cases cover symbolic remote roof/removal/reopen, transparent native controls, exact old-frame targeted ingress, failed-write closure, missing-FULL uncertainty and analytic policy; existing IO/index/window/saved-light cases remain passing. `beacon-roof-native/executed.xml`:exactly2actual PASS/sourceDrift{}/runtimeDrift[]/Gradleexit0:boot0.492s,actualcanonicalBeaconSavedRoof16.503s. Real native/logical tickers apply SPEED, the pending far-roof write immediately closes authority, saved stone suppresses effects/beam, and removal restores effects without reload. Case duration includes fixture waiting, not generation latency. No phase completion claim. The narrow saved-roof fix certifies OPEN only in analytically VOID upper exterior (Normal OW/End); canonical Amplified/Nether/below-source rays are UNKNOWN/closed, and below-window pyramid bases still need page-aware work. Unpaged legacy worlds retain native behavior. These are explicit remaining gameplay requirements, not silently declared solved or proven caused by the former cap.

- **P5.8 exact native density hash reuse:** warm profile has241exclusivehashCode samples/5710total(237underHashMap.hash), primarily native sampler router construction and second climate traversal; new parents repeatedly hash shared immutable child records. Keep the original native HashMap and structural equality. A thin three-target hash HEAD/RETURN hook memoizes only original native results while a trusted exact captured router binds; one native sampler owns a bounded12,800byte identity table, collision/full misses compute vanilla, no eviction or changed hash formula/graph. Unknown/foreign-router/thread scopes suspend reuse and try/finally restores nesting. Admission inspects the existing Bound slot without creating/replacing NoiseConfigs; stale-chart checks cannot trigger the reconstruction they are meant to avoid.
- `phase6/native-density-hash-focused/`:16actual units PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compile PASS. Actual native HashMap structural-entry reuse, new equal parents/shared children, nativeSpline hash, overflow fallback, climate-bit parity, unknown mutable callbacks, stale bound-router inspection, foreign worker and exceptional cleanup pass. `native-density-beacon-integration/executed.xml`:exactly6actual PASS/sourceDrift{}/runtimeDrift[]/Gradleexit0:boot0.467s,ownNOISE1.556s,strictFULL17.128s,originalNetherlight24.989s,editedpageoverlap56.878s,realbeacon63.201s. Durations include fixture queues/waits, not generation latency. Noncancelling serializer receipts also coexist with the original FULL/light/page integration. P5.6 gate now requires the actual saved-roof beacon case. No timing or phase-completion claim; matched existing client diagnostic is next.

- **P5.8 density hash timing and retention correction:** actual paired `phase5/visible-focused-aheeh3jv/` atb074da8 completes5requests/2warmups+3measured; both runtimes complete/retired, sourceDrift{}/originalUserDrift{}, no profiler/intervention. Initial logical69.135357691s/native24.420369084s; adjacent logical2.810820834/2.003782576/2.613388307s versus native1.028347681/1.162857564/0.764845769s, medians2.613388307/1.028347681s. Everyendpoint313receivedcolumns/twoGPU-completepresentedframes. No hash speedup is established, parity remains FAIL/INCOMPLETE; diagnosticexit2 intentional. Independent review found the original strong identity keys could retain newly mapped native records rejected by structural HashMap equality;12,800bytes described table storage only. Repair uses weak keys and weak captured router,128slots with conservative64bytes per weak reference, total10,240bytes; repeated same-record writes reuse the reference. `phase6/weak-density-hash-focused/`:17actual units PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compile PASS. Deterministic referent/router clearing checks exact native recomputation and disabled scopes without GC timing. Main interpolation remains native; hidden inner FlatCache restoration is rejected because quart-grid sampling could change accepted arbitrary-point terrain. No new full gate or timing claim from the memory repair.

- **P5.8 cold follow-up and narrow immutable storage reuse:** `phase5/visible-profile-p444ay8d/` at31ce02d completes one cold request/runtimeexit0/sourceDrift{}. JFR starts15seconds after the grant and records30seconds; profiler intervention excludes all comparative timing (profiled request85.937787698s).6461CPU samples:RawSource3014/NOISE1929/recipe3384, privateLIGHT249, vertical414, canonicalwrites202/index137/SectionStore88. Nativehash18exclusive/2constructor; no further hash hook is justified. ThreadLocalMap miss229/cleanup84 needs bounded source diagnosis, not a larger pool. Separate `phase6/section-plane-focused/`:26actual units PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compile PASS. One exact route and one successfully parsed immutable Plane are reused only during existing replaceColumn publication; no heads, misses or values are cached. Actual warm0 backing tests prove one plane fetch while changed values and forged owners remain live, new colliding heads/absence remain visible, concurrency/nesting/exception cleanup works and corrupt cycles still reject. Existing index final-node write/fault/rollback assertions remain; its route-call proxy now expects one hash instead of treating each route lookup as a write. No format/cacheconstant/heap/worker change or timing claim.

- **P5.6 no-cap beacon continuation and native lifecycle correction:** native BeaconBlockEntity already overrides markRemoved to emit its deactivation sound; the earlier mixed-in override bypassed that native method. Replace it with a thin HEAD cleanup injection. All mixin native method definitions were reviewed; no other non-Shadow native replacement was found. Extend the saved-roof query with one exact saved-first section at a time, worker-only16-block generation for genuinely absent BODY, exact End lower-void jump and native four-layer below-window pyramid reads. Saved AIR/edited geometry wins over boundary/generated terrain; present summary without authoritative FULL BODY fails closed, never regenerates over uncertain data. Proven baseline records still retain BODY (only revisions are suppressed), so this guard does not reject certified elision. Client relative base states preserve native updateLevel/tags and are fenced by column leases; nonloading two-argument native chunk lookups avoid synchronous generation. Native/custom opacity outside the prepared row remains unknown. Truly infinite clear procedural rays have no finite OPEN proof and remain pending; Normal/End analytically upper VOID terminates exactly.
- `phase6/beacon-continuation-focused/`:76actual units PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compile PASS. Includes8beacon+2exact spatial cases, saved AIR versus regenerated/boundary geometry, malformed/incomplete body rejection and malformed client state closure; existing IO/window/lighting/feature-scope cases remain passing. `phase6/beacon-continuation-native/executed.xml`:exactly8actual PASS/sourceDrift{}/runtimeDrift[]/Gradleexit0:boot0.523s,FULL21.150s,originalNetherlight29.619s,editedpageoverlap54.018s,savedroof61.231s,below-windowbase70.119s,Netherproceduralroof71.874s,Amplifiedproceduralroof74.777s. Durations include queued fixture waits and are not latency. Actual native control emits a deactivation sound packet and logical cleanup emits the same count. Initial archive used a misspelled skip-marker selector; that unfiltered artifact is retained separately and never counts as evidence. Existing archive_report re-derived executed.xml from the same untouched invocation XML and85actual UNBOUND_GAME_TEST_SKIPPED markers; no test rerun for filtering. Four beacon cases are now required by P5.6; no phase-completion/performance claim.

- **P5.8 generation scope slot churn:** the same `beacon-continuation-focused/` frozen source includes six ordinary-class cleanup changes in GenerationRegion, NativeStructureMetadata, EntityGeneration, GenerationOrdering and GenerationLightRestore. Restore null/false through the existing ThreadLocal slot instead of removing/reinitializing it; nested previous values and exception cleanup remain identical and empty slots retain no scope/world/task payload. Existing scope/metadata/entity/ordering/lighting cases all pass within76actual units, and the combined8native cases above retain FULL/entity/native LIGHT behavior. The cold profile shows229probe-scan and84insertion-cleanup samples, but does not prove removed slots caused all of them: JDK remove expunges its own cluster, and GC-stale keys are not established. No stale-key diagnosis or speedup is claimed; this removes avoidable key churn within the current implementation, with no new cache/budget/pool.

- **P5.8 post-section/scope visible failure retained:** actual paired `phase5/visible-focused-7ed5jkbd/` at8192125 completes5requests/2warmups+3measured, bothclientscomplete/retired/sourceDrift{}/originalUserDrift{}, no profiler/intervention. Initial logical67.315152283s/native22.857041014s. Adjacent logical2.276265014/1.839496032/2.743805867s versus native1.098033769/1.158631181/0.866893769s; medians2.276265014/1.098033769s. Eachendpoint313receivedcolumns/twoGPU-completepresentedframes. Still ~2.07x adjacent/~2.94x initial; small-sample changes do not establish an individual section/scope speedup. Diagnosticexit2 intentional/INCOMPLETE, no P5.8 pass. No repeated full gate on this state. Current source registration audit finds122annotated/122registered classes, no missing/extra class and all five production configs defaultRequire1; active AGENTS/PLAN/GATES/DECISIONS/STATUS/scripts contain no count restriction or mixin-budget checker. Historical count reports remain unchanged.

- **P5.8 fresh-light batch diagnosis, incomplete:** `phase6/fresh-light-batch-focused/`:20actual units PASS/sourceDrift{}, allsourceSets/resources/JAR compile. New production draft scopes only real logical server PRE/update/POST invocations; fresh Proto imports defer repair, FULL/Wrapper/saved-certificate/unload barriers retain immediate repair, scopes unwind on exceptions. Existing obsolete BLOCK and clipped SKY native oracles also exercise the draft. No benchmark run or benefit claimed. `fresh-light-batch-native/executed.xml`:10actual cases,8PASS/2FAIL/sourceDrift{}/runtimeDrift[]. Old loaded-FULL emitter assertion fails without captured levels; mixed fresh SKY differs at(-752,1,496). Targeted diagnostic `fresh-light-batch-values/`:boot and old FULL PASS; mixed SKY expected4/actual0, cutoff81/domain geometryBottom-128/lightBottom-144. `fresh-light-immediate-control/`:same exact mixed SKY failure with the original immediate per-recipient repair substituted only in the new test. All reports exclude actual skip markers and retain immutable source/runtime. The FULL failure is not yet reproducibly attributed to batching; the mixed fixture does not yet establish valid native incoming source authority. Do not rewrite production criteria or claim a batching regression from this failed control. Native runtime bytecode (earlier retained evidence) processes checks/decreases/increases before queued-array installation, despite CFR's misleading output; preserve that ordering in any repair. An isolated sequential-SKY rollback candidate remains unapplied pending diagnosis.

- **P5.8 native aquifer neighborhood:** cold JFR has747exclusive native Aquifer.Impl.apply samples/6461total,542mapped to packed-center unpack/nearest-candidate arithmetic. New ordinary3328-byte lazy tile stores192 per-XZ-slot center IDs, horizontal distances and Y values, only after an original native miss completed and all12centers exist. Exact native CNS/Impl, captured weak-router owner thread, original NoisePos==sampler, active4-block interpolation are mandatory; positive density returns native immediately without cache work, CARVERS/custom/foreign/reentrant calls stay native. Preserve native u/v/w order, >=ties, splitter initialization and original fluid/density methods/early returns/flags. `phase6/aquifer-neighborhood-focused/`:18fail at shared new-test static initialization (NO_BEARD created density types before native bootstrap); production compilation succeeded but subsequent source-set tasks did not run. Add the established bootstrap before those static fixtures, no production change. `aquifer-neighborhood-bootstrap-corrected/`:18actual units PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compile. Actual paired native populateNoise covers Normal/Amplified signed chunks, every block/postprocessing/fluid-tick count and native center arrays; separate untouched native apply compares callbacks/NaN/zero/negative12-cell and4/5boundaries; actual positive-only interpolation allocates no neighborhood/centers, foreign position/CARVERS/worker/weak-router controls stay native. Independent source review finds no changed native arithmetic/callback ordering. `aquifer-light-native/`:exactly6actual cases/sourceDrift{}/runtimeDrift[]; boot,strict FULL/entities,original Nether cached-light sequence and edited page overlap PASS. Old loaded emitter still fails(center7/west0/edge1); mixed SKY preconditions now pass with independent immutable oracle geometry, but its post-import field still fails(expected4/actual0). Native fixture tickets expire after1tick; nonloading owner identity/residency is being checked before any production lighting rewrite. No timing claim or completed phase/gate verdict.

- **P4.1/P5.8 fixture residency and fresh-batch completion:** getChunk's native UNKNOWN ticket expires after1tick (pinned ChunkTicketType.java38); both restore fixtures yielded without retaining the block owners their premise requires. Pin exact12-column neighborhoods with nonexpiring native tickets, FULL33 for loaded owners, INITIALIZE_LIGHT34 for fresh Proto owners and FULL33 only for their donor. Derive ticket radius from native status levels; do not promote unfinished targets. Verify nonloading holder identity/status before/after work, keep actual donor SKY preconditions and immutable independent oracle geometry, release on success/failure/timeout. No relighting, new wait/retry or relaxed light assertion. `phase6/fresh-light-resident-native/`:3actual PASS/sourceDrift{}/runtimeDrift[]/Gradle0; old loaded emitters and mixed whole-field SKY/BLOCK now pass with unchanged production batch code. Remove the temporary immediate-control test branch. Final `fresh-light-final-native/`:exactly10actual PASS/sourceDrift{}/runtimeDrift[]/Gradle0:boot0.476s,FULL19.231s,nativebarrier25.730s,loadedemitter31.048s,mixedfresh32.132s,emptycolumn32.794s,sparseserialization33.895s,restoredSKY34.671s,originalNetherreplay44.058s,editedpageoverlap75.444s. Times include fixture queue waits, not generation latency. All actual skipped markers excluded. Native original1000-task/PRE/solve/POST/future/ticket semantics remain; fresh scans share import drains and deduplicate exact BLOCK columns/undirected SKY faces only within one exception-safe native runTasks invocation. Saved certificates, FULL/Wrapper and unload barriers flush pending fresh work first. Add the real mixed test to P4.1; the sequential-SKY rollback was not applied. Existing obsolete-cage/clipped-window units and18combined aquifer/hash/lighting units pass. No timing benefit or phase completion claimed; use the existing paired client diagnostic next.

- **P5.8 aquifer/fresh-batch timing still fails:** actual paired `phase5/visible-focused-ma_29tf1/` at6f8fb27 completes5requests/2warmups+3measured; bothclientscomplete/retired/sourceDrift{}/originalUserDrift{}, no profiler/intervention. Initial logical61.386276023s/native23.410071366s. Adjacent logical3.046679427/1.935824089/2.613069317s versus native1.181676307/0.894962419/0.757439634s; medians2.613069317/0.894962419s. Everyendpoint313receivedcolumns/twoGPU-completepresentedframes. Required parity still FAILS (~2.62x initial/~2.92x adjacent); the three adjacent samples do not establish an individual optimization regression or gain. Diagnosticexit2 intentional/INCOMPLETE. Independent read of the previous paired archive finds732logical versus625vanilla actual unique NOISE addresses (1.1712x), not enough extra terrain addresses to explain2.95x elapsed time; logical529 public NOISE is projection, not a duplicate solve. FEATURES/INITIALIZE529each, LIGHT441each. Native stage reports have no stage-duration fields; do not infer CPU ratios from their counts. Prior partial JFR category totals overlap and some optimized/inlined stacks contradict source control flow, so no terrain remapping or additional memo patch is justified on those labels alone. Compare complete cold-request CPU profiles using the same existing actual-client launch/control path, entirely excluded from comparative timing. No repeated full gate on this failed state.

- **P5.8 complete profiles and typed aquifer invocation:** `phase5/visible-profile-unbound-hjetg26l/` and `visible-profile-vanilla-bxtn_lda/` both complete/runtimeexit0/sourceDrift{}, JFR starts before the exact cold-request grant and stops after GPU-complete acknowledgment. Captured request spans80.118s/31.992s are profiler-intervened and excluded from comparative timing. Preserve execution/allocation/park exports and findings. Generic aquifer Operation.call provably allocates boxed Double/Object[] on fallback/misses (~818MB/~14MB weighted,256sampled events); these sites are not first-thread carry-in samples. Replace just that callsite with a typed Redirect/direct native apply; guards/RNG/kernel remain. `phase6/aquifer-typed-invocation-focused/`:8actual units PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compile. `aquifer-typed-native/`:exactly2actual PASS/sourceDrift{}/runtimeDrift[]/Gradle0:boot0.482s,strict FULL/entity frame comparison15.776s; fixture times are not latency. No measured speedup claimed.
- **Profile attribution correction:** profiles include all process worlds, while NativeGenerationProbe filters only the target perf_normal. Logical demo startup automatically enters the production legacy4064 logical Overworld; raising view8 before moving the player can start its expensive origin/border halo concurrently with the target. Source confirms the mismatch; early4-chart Context.blend stacks fit it, while target256000 is away from borders. Per-target normalized CPU ratios, including a6.17x feature ratio, are invalid and explicitly withdrawn in `cold-cpu-comparison-hjet-bxtn.{json,md}`; raw process-wide counts retained. First allocation events per thread also contain large pre-recording carry-in weights; do not compare their totals. Stage joins are consumer waits, not a proved global-lock/IO-worker stall; repeated P3 flush has no measurable attribution and remains untouched. Prepare identical native Normal primary staging worlds for both clients using existing native holder.with, keep target dimensions/travel/dependencies/halos/timed endpoints intact, and save player back to staging for honest reload. No new performance verdict until corrected fresh runs.

- **P5.8 native light notification insertion:** complete process-wide capture contains817 notification-set insertion samples, not a valid per-target ratio. A64-byte/storage exact last-cuboid memo skips only duplicate native notifySections additions; all light values, dirty-section copies and propagation remain native. Reset hooks the actual second LongSet.clear in notifyChanges, including callback failure/reentry. Initial `phase6/light-notification-focused/` fails compile because the pinned iterator takes fastutil LongConsumer rather than java.util.function.LongConsumer;0tests executed. Correct descriptor/imports in `light-notification-callback-corrected/`:26actual tests PASS/0failures/errors/skips/sourceDrift{}, all source sets/resources/JAR compile. `light-notification-native/executed.xml`:exactly10actual PASS, Gradle0/sourceDrift{}/runtimeDrift[], including mixed fresh neighbors, restored BLOCK/SKY, sparse/empty-column serialization, strict FULL/entities, original Nether replay and edited page overlap/return. Independent actual-bytecode review confirms iterator descriptor and clear ordinal. No measured speedup or phase completion claim.

- **P5.8 unequal visible-client source worlds:** complete profiles exposed legacy4064 logical origin/spawn generation concurrent with the requested1536 perf_normal target; clean control starts in native384 Normal with prepared spawn. Old timing failures remain retained, but process-wide CPU divided by target-only NativeGenerationProbe counts is invalid and was withdrawn. Review-only client now replaces only the primary generator with exact native Normal through the pinned native holder.with API, preserves all target dimensions, validates source class/settings/biomes/seed/type/height, stages before first controlled grant and saves login position there before final target saves. Timed target request, view change, production travel, halos and rendered endpoint remain unchanged; no production bypass or flag. `phase6/native-staging-compile/`:both review/nativeParity source sets compile, sourceDrift{}. Independent native/API/admission/login-save review finds no blocker; fresh paired runtime diagnosis is next. Existing saved diagnostic worlds are evidence only, never reused as corrected fixtures.

- **P5.8 matched-staging failure retained:** `phase5/visible-focused-itdauuie/` at842cbb7 finishes5paired requests/both runtimes retired, sourceDrift{}/originalUserDrift{}, identical native Normal384 seed0 staging(-32,160,0), no logical bootstrap entry. Everyendpoint313receivedcolumns/twoGPU-completepresentedframes. First logical72.433928231s/native23.909400762s; secondwarm2.377352633/1.388992841s. Measured logical2.203198573/2.091918066/2.390604163s versus native1.132233823/1.238668606/0.802976155s, medians2.203198573/1.132233823s. Cold~3.03x/adjacent~1.95x remains FAIL/INCOMPLETE; diagnosticexit2 intentional. No individual notification/aquifer gain or regression is established by this changed-staging three-sample diagnosis; original61.386/23.410 failure remains. Initial empty target frame commit now logs start/end in the same second. Next capture must use corrected staging; never reassign old process-wide CPU to target-only stage counts.

- **P5.8 corrected cold capture/layout:** `phase5/visible-profile-unbound-tkr_crmv/` captures grant→GPU-visible ack with matched staging, exact compiled input match to itdauuie, runtimeexit0/failureNone/sourceDrift{}/runtimeDrift{}. Profiling elapsed87.868s is not parity evidence. Independent raw CPU analysis retains17,500in-span/36outside samples: terrain3828,published-light2238,surface1738,features-exclusive1631,client1468,BIOMES/references1211,vertical1111,canonicalstorage857. No target-count normalization or old inlined-frame claim. Effective-light extraction22samples does not justify another serializer rewrite; no fresh-light proof skipping. Vertical Field.point147exclusive samples uses a nested finite sample grid; replacing it with one array removes inner arrays/two indexing hops, retaining exact point coordinates/order, lazy sampling, interpolation and terrain writes. `phase6/vertical-flat-grid-focused/`:10actual unit tests PASS/0failures/errors/skips/sourceDrift{}, all source sets/resources/JAR compile; complete accepted scalar blocks/biomes/heightmaps and every reference double pass. No timing gain established.

- **P5.8 corrected target allocation removals:** tkr_crmv sampled allocation sites exclude every thread initial carry-in: CanonicalWindowStorage.split whole-header copy823,659,417.6weighted bytes/267samples and GenerationSeed dense-length ByteBuffer912,893,700.8/407samples (estimates, not exact totals). Header now deep-copies only fields retained by the unchanged removal set into plain NBT; original immutable ingress snapshot/receipt capture remains. Dense-length prefix uses the existing identical big-endian updateInt. `phase6/retained-header-copy-red/`:1actual test FAILS on old code with expected discarded-container-copy AssertionError, sourceDrift{}. `allocation-removals-focused/`:50actual tests PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compile; retained nested data independence, receipt lifetime, old seed goldens, overlap/crash storage and saved/native lighting oracles pass. `allocation-removals-native/{write,verify}/executed.xml`:2+8actual PASS, both Gradle0/sourceDrift{}/runtimeDrift[]; actual first saves/reopen all9 FULL owners with zero generation stages, edited-light reuse, strict fresh translated FULL/entities, deep Overworld, upper Nether, Amplified, End void and symbolic2^(10^100) identity. Vertical array change shares this native evidence. No timing benefit asserted before matched comparison. Corrected StageWork wait attribution finds92.707thread-seconds shared-owner joins/47.655s wall union and no all7-worker wait/idle exhaustion; no pool/heap/count change is justified.

- **P5.8 actual parallel native template failure:** post-allocation paired `phase5/visible-focused-co4xrrgs/` at70a1b08 retires both clients with completeFalse, controller ack timeout180s, sourceDrift{}/originalUserDrift{}. Native first22.249426223s; logical first never publishes an endpoint, so no logical latency/speedup inference. Actual05:13:11 crash is java.util.ConcurrentModificationException at HashMap.computeIfAbsent1221 → StructureTemplate$PalettedBlockInfoList.getAllOf769 → getInfosForBlock → SimpleStructurePiece.generate → OceanRuinGenerator$Piece.generate → independent private FeatureIsolation.buildRecipe on native workers. Shared native templates expose a mutable lazy block-index HashMap to parallel feature readers. All repeated crash dumps and timeout/cleanup are retained. Do not rerun timing unchanged, serialize whole generation, raise timeout/worker/heap/cache constants, or attribute this latent race to the allocation removals without evidence. Next fix is a thin native palette-constructor hook supplying an API-equivalent map that serializes only this per-palette lazy compute; tests must retain original list order/identity/live-list/null behavior and concurrent lookups. This is distinct from the older unexplained IO-worker CME.

- **P5.8 shared native template index repair:** constructor-only thin TemplateBlockIndexMixin supplies a HashMap subtype synchronizing only that palette lazy computeIfAbsent. No feature/world/generator lock; independent palettes remain parallel. Native source-list exposure/edits before first lookup, mutable cached list identity/order/NBT/null/empty behavior and callback/reentry behavior remain native. Nearby StructureTemplateManager template cache already uses newConcurrentMap; no second lazy shared map found there. `phase6/template-index-native-red/`:incorrect method selector executes0tests, not red evidence. `template-index-selector-corrected-red/`:1actual native deterministic race FAILS with ExecutionException:CME/sourceDrift{}. `template-quart-focused/`:24actual tests PASS/0failures/errors/skips/sourceDrift{}, including4native palette concurrency/semantics cases and related sampler/hash tests; allsourceSets/resources/JAR compile. `template-quart-native/executed.xml`:5actual PASS/Gradle0/sourceDrift{}/runtimeDrift[], strictFULL/entities, native authored-template entity pair, original3-entry Nether light replay, edited canonical page overlap/return. These combined checks include the isolated climate optimization; no timing gain inferred. The failed natural ocean-ruin client workload must still be rerun fresh.

- **P5.8 exact whole-leaf climate reuse:** opaque native ShiftedNoise leaves hide inner native wrapper sharing; no claim that all native caches are absent. New thin record accessor/pure native shape admission and existing createMultiNoiseSampler hook use the ordinary per-CNS FlatCache only for proven +0-Y-independent whole final Leaf results at exact physical quart XZ points. Same ordered atlas blend/nonlinear source, unknown/native-control/nonquart/outside-rectangle/projection paths retained; no child blend commutation, cache-budget/worker/heap increase or global memo. `template-quart-focused/`:24actual PASS (3newclimate+4nativepalette+17related)/allsourceSets+JAR/sourceDrift{}. Actual native six-field raw-bit matrix covers Normal/Amplified/Nether/End, signed/corner/symbolicXZ/pages/canonical modes; installed cache executes25temperature fills versus1536old leaf executions. `template-quart-native/`:5actual PASS before final lifetime guard, frozen/source/runtime inputs retained. Source review then found public initializeSampling can expose old CNS under new active same-frame sampling identity. `quart-sampling-lifetime-red/`:1actual FAIL exact raw-bit mismatch/sourceDrift{}. Points now retains only existing generator/opaque identity and falls back under a different active sampling lifetime, in both directions; absent replacement retains valid old cached values. `quart-sampling-lifetime-focused/`:4actual native CNS tests PASS/0failures/errors/skips/sourceDrift{}, allsourceSets+JAR compile. Native5case evidence predates this plain fallback guard; no silent source-hash expansion. Fresh failed client workload is the next integration/performance check; no gain or phase completion claim.

- **P5.8 post-template/climate paired failure retained:** `phase5/visible-focused-zukcqvl6/` atc5b06d4 completes5paired requests/both runtimes retired, completeTrue/sourceDrift{}/originalUserDrift{}. Natural ocean-ruin/template workload no longer crashes; everyendpoint313receivedcolumns/twoGPU-completeframes. First logical62.790953115s/native21.934400985s; secondwarm2.402370031/1.308662445s. Measured logical2.029671223/2.032894556/2.712610296s versus native1.061006483/1.094864387/0.754552462s; medians2.032894556/1.061006483s. Cold2.86267x/adjacent1.91601x remains FAIL/INCOMPLETE; diagnosticexit2 intentional, not200-sample P5.8. Whole change bundle differs from prior matched baseline; no isolated optimization gain claimed. Corrected existing tkr_crmv GC export measures1.756604s total STW pauses over87.951s request (1.997%, max43.2ms), no FullGC; sampled monitor enters total88.1ms/30.8ms excluding GC overlap. Neither heap tuning nor a global lock redesign is supported. Continue reducing measured generation CPU; do not repeat unchanged timing or widen phase completion.

- **P5.8 measured feature-recorder overhead:** corrected tkr_crmv short caller groups include101exclusive samples entering GenerationWrites.record for unregistered terrain/vertical/COW delegate writes. An existing thin ChunkSection hook now checks a non-owning monotonic eligibility bit, enabled only by GenerationWrites.register; actual recorder membership/nesting/intent validation remains unchanged. COW wrappers still explicitly record themselves. `phase6/feature-write-eligibility-focused/`:14existing actual tests PASS/0failures/errors/skips/sourceDrift{}, allsourceSets/resources/JAR compile; native ore restoration/order, nested exceptional scopes, unregistered raw writes and private COW/feature contributions retain their assertions. No new cache, numerical limit, semantic change, test framework or isolated timing gain claimed.

- **P5.8 packed vertical sections:** exact scalar y/z/x block evaluation now builds one native packed palette for wholly extension-owned unpublished native ProtoChunk sections. Native/custom/partial/bedrock-containing/registered-feature sections keep the original mutation path; native palette listeners/counts, biomes/debug/heightmaps remain. One16KiB apply-local scratch buffer, no cache budget change. `phase6/vertical-palette-focused/`:23actual tests22PASS/1FAIL/sourceDrift{}; new marker fixture removed its only BEDROCK voxel but native hasAny still conservatively saw the unused palette entry, so its expected fast-path identity assertion was invalid. Production guard unchanged; corrected fixture constructs nonbedrock states from the start. `vertical-palette-fixture-corrected/`:6actual tests PASS/0failure/error/skip/sourceDrift{}, allsourceSets/resources/JAR compile, independent full scalar blocks/biomes/all6heightmaps across profiles/pages/symbolic frames, native counts/packet counts, resize-listener independence, exact registered intent order and custom callback fallback. Original failure retained; no timing/native integration gain claimed yet.

- **P5.3 post-cap logical recovery-compass omission:** pinned ModelPredicateProviderRegistry155-160 reads physical player.lastDeathPos; ServerPlayerEntity613 records native GlobalPos,1111 copies it on respawn,1406 sends it. Deliberate remote travel parks its player before the unoccupied frame transaction, so prior physical death metadata could alias an unrelated reused slot. Historical cap causation is unproven; missing logical integration is concrete. `phase6/recovery-compass-native-red/`:2actual cases/1FAIL, Gradle1/sourceDrift{}/runtimeDrift[], actual native lethal death and distant respawn reach exact expected missing-direction assertion. That first invocation supplied an absolute Loom runDir which was unexpectedly project-prefixed; only its generated runtime was moved into its own misrouted-run archive (run-path-note.json); existing nested review saves untouched. Optional exact last_death now lives in existing paged gameplay anchors, captured only by native onDeath, retained across UUID replacement/readNbt and cleared by a later native-world death. Plain native recovery Item gets one thin tick hook, client uses existing bounded normalized compass direction behavior; native GlobalPos/packets remain. `recovery-compass-focused/`:3actual direction tests PASS/allsourceSets/resources/JAR compile/sourceDrift{}. `recovery-compass-native-green/executed.xml`:2actual cases PASS/Gradle0/sourceDrift{}/runtimeDrift[], actual genericKill, native replacement respawn to remote home, symbolic +/-2^(10^100) direction, native player-file publication/readNbt, return travel and later native-world death/control.95harness entries are not claimed executed; filtered completions excluded. P5.3 gate now requires this case. Source evidence retained under green/native-source. No rendered recovery-compass claim yet.

- **P5.8 demand-owned population LIGHT:** CanonicalPopulation production no longer solves before the native creature-pool/probability decisions. Its private region requests the same shared completedLight only on an actual getLightingProvider call and memoizes that provider; native animal restrictions do read light and still get the exact provider. Already-completed LIGHT continues through preparePopulation; original public generate(Map) eager refresh behavior remains. New production featureView shells match former Completed.populationTerrain shells (private LIGHT refreshed separate lightingView shells). `phase6/population-demand-native/executed.xml`:2actual cases PASS/Gradle0/sourceDrift{}/runtimeDrift[], native empty THE_VOID pool executes zero supplied LIGHT calls, bounded actual PLAINS animal creation uses one shared request and matches eager native generated entity NBT/order exactly. P5.6 now requires this case. Combined source also contains uncommitted complete-Normal native-light routing, not exercised by this private population fixture; its integration is still pending. No elapsed parity gain claimed; do not remove animal light predicates or infer feature-halo removal.

- **P5.8 complete-band native-light first boundary probe:** revised no-import Normal route retains exact native LIGHT future and configured SKY domain;35actual focused lighting/cache/barrier units pass/allsourceSets+JAR/sourceDrift{}, plus new fixture compile0. `phase6/complete-native-band-neighbor/`:2actual cases/1FAIL, Gradle1/sourceDrift{}/runtimeDrift[]. Fresh generated INIT owner qualifies before/after donor edits, real unsaved underground emitter15 and first-lower-halo shaftSKY15 are established; independent native oracle expects targetBLOCK14/nonzerohaloSKY; actual FULL owner becomes lit. Failure is the new fixture expecting serialized isLightOn=true BEFORE its full voxel comparison. Pinned CanonicalSkyLight.serialize274 correctly declines a durable LIGHT certificate when neighboring unsaved edits invalidate authority, leaving the live FULL owner lit and serialized flagfalse. Correct test must assert FULL/liveLIGHT and explicit certificate rejection; retain every effective BLOCK/SKY/serialized-nibble comparison afterward. This is not a demonstrated terrain/light mismatch or a pass of those later comparisons. No production relaxation or timing gain inferred. Original zero-import proposal was rejected before implementation because native propagation precedes queued installation and could clobber live neighboring rays.

- **P5.8 complete-Normal native LIGHT boundary oracle green:** `phase6/complete-native-band-certificate-corrected/`:allsourceSets/resources/JAR compile0;2actual native cases PASS/Gradle0/sourceDrift{}/runtimeDrift[]. Same test retained all1536 rows of effective BLOCK+SKY and actual serialized nibble comparisons against independent owned native geometry/domain oracle, actual FULL future/owner, dirty FULL neighbor glowstone15 into target14, donor floor opening/directSKY15 and nonzero first lower-halo SKY. Only invalid durable-certificate expectation changed; now asserts FULL/liveLIGHT plus rejected saved-LIGHT certificate/TAG. Production guard accepts only fresh exact unlit Proto Normal384 band with16-row halos and256 actual DEEPSLATE floor voxels, rejects other profiles/shapes/custom/loaded/clipped/retrogen/blending; ordinary native light(false) keeps original futures/tickets, no extension-zero import/edge repair/private source solve. Shared needsSourceLight predicate also suppresses eager CanonicalSkyLight.fresh private solve. Existing domain hooks/serialization retain dark deep SKY and original proof/witness/guard lifecycle. New native check required by P4.1/P5.6; the existing fresh mixed-neighbor case was in GATES.md but missing from gate_defs P4.1 and is now explicitly required too. Related native/frame/Nether/page checks and matched timing remain pending; no parity improvement claimed. Future Amplified extension must initialize even AIR source sections before native INITIALIZE barrier: otherwise upper dark extension arrays can shadow sparse native SKY. Do not broaden this predicate alone or reuse post-LIGHT fresh eligibility as a captured mode.

- **P5.8 complete-Normal/packed-vertical native regression batch:** `phase6/complete-native-light-regressions/executed.xml`:9actual cases PASS/Gradle0/sourceDrift{}/runtimeDrift[] at3e3fa1b. Strict fresh translated FULL/entities, restored neighbor emission, fresh mixed PRE batching, original3-entry Nether cached-light replay, upper Amplified, End vertical void, symbolic2^(10^100) FULL/entities, and edited canonical1536 page shift/return retain assertions. Filtered97harness entries are not counted executed. No complete gate rerun or elapsed-performance claim; next action is fresh matched client timing.

- **P5.8 complete-Normal native-light paired failure retained:** `phase5/visible-focused-jv3azeg8/` at44ec5b4 completes5paired requests/both runtimes retired, completeTrue/sourceDrift{}/originalUserDrift{}, identical native384 source staging. Everyendpoint313columns/twoGPU-completeframes. First logical56.076681782s/native23.234856885s; secondwarm2.004293646/1.137462386s. Measured logical1.486365568/2.476885433/1.606277601s versus native0.999946411/1.066536597/0.780293479s, medians1.606277601/0.999946411s. Cold2.413472x/adjacent1.606364x remains FAIL/INCOMPLETE, diagnosticexit2 intentional; no200-sample parity or isolated gain claim. Logical first732privateNOISE/732unique/0repeats versus native625publicNOISE; current native/public stage callbacks are not normalized into a CPU ratio. Full integration remains green; broader complete-band lighting and targeted remaining-cost diagnosis are next, not an unchanged timing replay.

- **P5.8 complete native source LIGHT with sparse Amplified AIR:** broaden known keyed/shaped source bands to Normal/LargeBiomes/Amplified/Nether/End only for fresh exact Proto recipients with both16-row halos and supported actual native engines. New thin INITIALIZE HEAD captures generator/range/physical ChunkPos before same-key PRE, marks source AIR ready through underlying native providers, preserves original native PRE/solve/POST future; no imports, ticket changes or edge repair. Capture fresh mode before async lightOn mutation; complete Amplified uses floorsMIN/guard0. Unsupported/custom/clipped/loaded paths retain source solve. `phase6/complete-source-native-focused/` stopped compilation at the new test-only counter's unmapped project-owned target, zero tests executed/sourceDrift{}; explicit remap=false fixes it. `complete-source-native-focused-compile-corrected/`:36actual PASS/0failures/errors/skips/allsourceSets+resources+JAR/sourceDrift{}, including independent native sparse high-BODY regression that reproduces old SKY0 versus expected15 and compares source+halos plus serialization. `complete-source-amplified-native/`:3actual PASS/Gradle0/sourceDrift{}/runtimeDrift[], boot plus installed real Amplified INITIALIZE→FULL source/halo oracle+proof/serialization and Normal unsaved-neighbor full1536 LIGHT oracle. `complete-source-native-regressions/`:6actual PASS/Gradle0/sourceDrift{}/runtimeDrift[], fresh translated FULL/entities, original Nether replay, End void, symbolic2^(10^100) FULL and edited canonical page overlap/return. Filtered harness completions excluded. Amplified case now required by P4.1/P5.6. One existing test-only stage counter observes actual canonicalLighting requests on future timing; no runtime gain or parity pass inferred.

- **P5.8 direct native SKY population demand:** new explicit private native-source population path checks actual independent native Proto/ChunkSkyLight geometry, bounds, no blending/retrogen/domain/boundary authority; refreshes each queried shell cutoff once, returns exact15 only when native direct SKY proves max(SKY15,BLOCK[0..15])=15 at ambient0. Every uncertain/shadow/other query retains the same memoized fallback engine. Generic Supplier/eager/Completed APIs retain behavior; no snapshot terrain mutation or new cache budget. `phase6/population-direct-sky-compile/`:allsourceSets/resources/JAR compile0/sourceDrift{}. `population-direct-sky-native/`:4actual PASS/Gradle0/sourceDrift{}/runtimeDrift[], boot, existing demand fixture expanded with actual nonempty sunlit animal NBT/order identical to original eager native oracle and zero fallback solves, real7-layer leaf-canopy shade with exactly one fallback solve and equal native output, plus translated fresh and symbolic FULL/entity comparisons. Filtered harness entries excluded; no elapsed parity gain claimed before new paired timing.
- **Post-cap remaining dimension/height source audit:** `build/source-reads/runtime-height-gameplay-audit/remaining-runtime-p6-audit.md` and pinned native sources retain bounded audit scope. No additional reachable dimension-identity or server natural-spawn/weather height omission was found beyond repaired hooks; file naming/tooling branches were not mistaken for gameplay eligibility. Concrete P6 work remains: client precipitation lacks a client-owned logical temperature chart; Phantom live circlingCenter/targetPosition and Drowned goal's cached minY need generic live bindings in the retained transaction. Phantom AX/AY/AZ saved NBT coverage does not cover those live fields. Historical cap causation remains unproven. These are explicit P6 obligations, not evidence that seamless translation exists.

- **P5.8 post-native-source/direct-SKY paired failure retained:** `phase5/visible-focused-ej5bd9oc/` at6a466f7 completes5paired visible requests/both clients retired, completeTrue/sourceDrift{}/originalUserDrift{}, matched native384 staging/3GiB/settings and313receivedcolumns/twoGPU-completeframes each. Cold logical66.170672781s/native26.480737460s; secondwarm2.234727545/1.367925876s; measured logical2.066672969/1.413232907/1.753432833s versus native1.233105273/1.183949169/0.865415928s. Median1.753432833/1.183949169, cold2.498823x/adjacent1.481003x remainsFAIL/INCOMPLETE; diagnosticexit2 intentional. Actual public canonicalLighting counter0, privateNOISE732unique/no repeats; native guarded-reentry callback counts are not CPU ratios. No isolated elapsed gain from this bundle is established. `visible-profile-unbound-wbmbbe4f/` is one current-runtime matched fresh request, JFR256depth, full grant→GPUack interval, runtimeexit0/source/runtimeDrift{}; instrumented72.338s is profiling only, not comparative latency. Analysis pending. Source audit identifies unnecessary all-profile BLOCK/source-AIR readiness introduced in affc8c2: native nonempty-section halos already cover BLOCK reach, Normal's unbounded upper SKY keeps native sparse fallback; only finite-upper SKY with positive extension requires source AIR readiness. Narrow this without removing Amplified's required rows or imports/authority protections; rerun focused native oracles, not unchanged full gate.

- **P5.8 retain native sparse lighting:** `phase6/sparse-source-readiness-red/`:2actual/1FAIL/sourceDrift{}, Normal upper SKY had explicit data instead of native sparse storage; Amplified oracle still passed. Helper now captures actual installed native finite upper SKY domain plus exact positive-extension policy, marks only SKY source rows, and preserves all Amplified rows because neighboring BODY halos can raise local storage top. Native BLOCK retains its nonempty+26-neighbor halo covering positive reach14; Normal/LargeBiomes retain implicit upper SKY, no-SKY paths add nothing. Admission/futures/authority unchanged. `sparse-source-readiness-focused/`:37actual PASS/0failures/errors/skips/allsourceSets+resources+JAR/sourceDrift{}. `sparse-source-readiness-native/`:4actual PASS/Gradle0/sourceDrift{}/runtimeDrift[], boot, full real Amplified native source/halo/proof/serialization oracle, Normal dirty-neighbor1536 BLOCK/SKY/serialized oracle and own-source NOISE admission. Filtered completions excluded. Existing test-only probe now counts actual private BIOMES per address separately; NOISE map records only private_noise so other stages cannot contaminate replay evidence. Installed mixed-stage native own-NOISE fixture retains its one-address assertion. No speedup inferred; current profile only253native lighting samples/13746, zero private complete, so this is removal of unnecessary work rather than a parity-sized diagnosis.

- **P5.8 primitive native feature-postprocessing suffix:** current allocation capture attributes~1224MiB printed weighted samples to Contribution.between553–554, including~977MiB boxedShort/~208MiB Object[]; these are sampling estimates, not exact bytes/CPUtime. Original boxed ArrayList.remove repeatedly shifts an unchanged native baseline. Exact native ShortArrayList now verifies the owned primitive prefix and emits its duplicate-preserving suffix; mismatched/removal/custom list cases keep the original iterator/multiset behavior. Unknown/subclass lists are rejected before fast-path indexed size/get, preserving valid custom iterator callbacks. `phase6/post-prefix-focused/`:20actual PASS/0failures/errors/skips/allsourceSets+resources+JAR/sourceDrift{}; three new existing-class semantics cases cover2048entry owned baseline, ordered duplicates, reordered/removed data and a custom iterator whose size/getShort throw. `post-prefix-native/`:4actual PASS/Gradle0/sourceDrift{}/runtimeDrift[], boot, actual saved pending postprocessing across frame selection, fresh translated FULL/entities and symbolic FULL/entities. Filtered entries excluded. No terrain/version/cache-budget change; no elapsed speedup claimed before fresh paired timing. Current full-request logical/native CPU captures/comparative limitations retained under wbmbbe4f/comparative-cpu-findings.md and vanilla-sfpazu0k; no CPU/count or instrumented-parity normalization.

- **P5.8 measured completed-BIOMES recomputation:** `phase5/visible-focused-yg1df2lj/` atb649e9a completes5paired visible requests/clients retired, completeTrue/sourceDrift{}/originalUserDrift{},313columns/twoGPU-completeframes each. Cold logical58.771636105s/native22.252273686s; secondwarm1.926327411/1.294860875s; measured logical2.436536535/1.685058085/2.160657134s versus native1.156881030/0.936437848/0.772311004s. Median2.160657134/0.936437848, parityFAIL/INCOMPLETE/diagnosticexit2; no200-sample or isolatedgain claim. New typed actual BIO counter proves3263private native evaluations across846addresses/max10 in coldrequest, then124/114/max2,82/77/max2,77/75/max2,61/61/max1. NOISE counters remain separate/unique. This substantiates prior suspected completed64-entry BIOMES eviction/regeneration; do not increase retained budgets or trust mutable public starts. Next slice is compact disposable canonical BIOMES spill in existing stage store, preserving palettes/reference ownership, exact identity/version/lifetime/singleflight and strictIO failure behavior. Existing counters supply the next timing evidence; no new benchmark framework.

- **P5.8 completed BIOMES eviction reproduced and repaired:** `phase6/biomes-eviction-native-red/` compiles then executes2actual cases/1failure: nine public BIOMES recipients,72distinct BIOMES-only owners evict the unchanged64-entry cache, then real target NOISE rebuilds allnine private BIOMES. Exact typed counter proves9unnecessary BIO/1necessary NOISE; no stage promotion in displacement. Compact immutable biome palettes plus STARTS pieces/refcounts and primitive references now spill in the existing disposable derived store before single-flight/cache publication. Same decoded count/byte budget and native worker admission; newly native-built samplers remain single-owner, cache/disk hits never transfer mutable CNS. Identity/sampling lifetime/exact frame, malformed palettes/packed indices/structure headers and IO failures are checked; no blocks/ticks/public live metadata enter spill. `biomes-spill-focused/`:44actual units/1fixture failure (unbound LogicalChunkGenerator dispatch requires ServerWorld), not a production failure. Fixture-only concrete native NoiseChunkGenerator dispatch corrects it: `biomes-spill-fixture-corrected/`:1actual PASS; `biomes-spill-related/`:17actual PASS/all source sets/resources/JAR, sourceDrift{}. `biomes-eviction-native-green/`:2actual PASS/Gradle0/sourceDrift{}/runtimeDrift[], zero repeated BIO/one NOISE after same eviction; excluded harness completions never count. Symbolic2^(10^100) palette/monument/reference ownership and strict failed publication are unit-covered. Existing gate checks P4.1/P5.6 now require this native regression. Timing and broader FULL comparisons remain pending; no vanilla parity or speedup claim.

- **Cap follow-through, additional native renderer omissions:** source audit finds native WorldRenderer.renderSky cameraY versus ClientWorld sky-darkness plane63, and renderClouds physical plane192 plus X/Z modulo24576. A256vertical shift changes logical sky/cloud appearance; a131072horizontal sector changes cloud phase by8192. Production lacks an authoritative client frame owner; HUD data is presentation and must not become authority. These join precipitation/retained AI bindings in Phase6, with thin hooks and exact logical reductions to bounded native values. No historical cap causation is assumed and these functions are not claimed repaired before live protocol work. Pinned native excerpts/findings are retained in `build/source-reads/runtime-height-gameplay-audit/`.

- **P5.8 BIOMES spill broader native green:** `phase6/biomes-spill-full-native/` atc620fa3 exits0 with4actual passing cases/empty source/runtime drift: native boot, fresh FULL/generated-entity comparison across actual journaled frame selection, native straddling structure completed-piece state and exact symbolic2^(10^100) FULL/entities. Durations18.230/25.500/55.528s are test elapsed, not parity timings. Same accepted strict blocks/biomes/SKY/BLOCK/NBT/entity assertions remain; no terrain version change. One paired diagnostic is next; do not rerun unchanged full gates or treat these focused cases as complete Phase5/6.

- **P5.8 feature replay observation only:** existing test/perf NativeGenerationProbe now records full private FEATURES owner addresses. Thin project-method hook excludes the separate finite structure-metadata prefix through its existing matching scope; no production state, runner, workload, cache or generation behavior changes. Counts distinguish actual repeated recipes from more expensive logical feature semantics; wait for the same paired visible workload before changing recipe ownership or persistence.

- **P5.8 BIOMES replay fixed, paired parity still fails:** `phase5/visible-focused-vn_i9o42/` at056c228 completeTrue/both clients retired/sourceDrift{}/originalUserDrift{}, matched Normal8/5/3GiB/seed0 native384 source staging,313columns/twoGPU-completeframes. Cold logical55.963783404s/native22.924460450s; secondwarm1.759066517/1.244043490s; measured logical1.938686791/1.955519462/1.847270507s versus native0.949121857/1.071468681/0.847250525s, medians1.938686791/0.949121857. Diagnosticexit2 intentional; P5.8 FAIL/INCOMPLETE, no200-sample or isolated timing-gain claim. Actual private BIO cold845/845unique/max1 and adjacent27/27,30/30,29/29,26/26 demonstrate replay removed (previous3263/846/max10). NOISE731/731unique cold. Full private FEATURES count857/624owners/max3, histogram426once/163twice/35thrice; adjacent34/34,25/25,25/25,23/23 allunique. Existing32MiB recipe budget includes optional CARVERS center, although production raw stages already spill before publication; investigate removing redundant center retention before broader recipe format work. `phase6/feature-owner-probe-compile/`:all source sets/resources/JAR compile0/sourceDrift{}, productionJAR clean. Native PortalForcer audit separately finds no128Ycap:128 is Overworld horizontal radius; creation uses actual logicalHeight/window bounds, fixed70 is bounded physical emergency fallback, and POI return lookup scans all sections. No unsupported extreme-Y runtime portal claim.

- **P5.8 reduce projected recipe retention, preserve native fallback:** matched vn_i9o42 cold FEATURES857/624/max3 proves repeated owners. Projected1536/4064 worlds now leave optional CARVERS center out of feature recipes and skip recipe LRU promotion on raw misses; raw CARVERS already spill before publication. Same32MiB recipe/raw budgets, stages, disk strictness and contribution order. Exact native-height worlds keep prior centers because RawSource.remember can admit unspilled native CARVERS; global center removal was rejected before application. Optional center APIs/manual null-store tests stay unchanged. `phase6/recipe-center-interpolated-focused/`:31actual units PASS/0failures/errors/skips/all source sets/resources/JAR/sourceDrift{}, including existing retained-input/recipe budget/eviction/disk IO tests plus separately drafted density memo. Native regressions and matched timing are pending; lower retained recipe charge is not a measured latency gain.

- **P5.8 exact whole native interpolated leaf reuse:** source-proven RangeChoice.fill repeats base3D kernel positions; existing raw-noise memo does not cover the pure native InterpolatedNoiseSampler40-octave path. Only exact trusted nativeChart/unit1 source caches completed atlas blend values, after original checked source-Y/XZ arithmetic. Same32KiB worker arrays/slots, key exact immutable native kernel (no Leaf/context/world retention), checked coordinates/context owner, original blend order and final double bits; no graph/CNS wrapper/aquifer/Beardifier/RNG rewrite. Independent source review caught nested A→B owner poisoning before application; miss publication restores/clears its requested owner and focused test enters B immediately afterward. Two new cases exercise actual native kernel call reuse/rawbits, repeated49-point column order, symbolic frames, Y scopes, invalid physical projection after canonical hit, source identity/collisions/nesting/exceptions/lifetimes/unknown fallback. `recipe-center-interpolated-focused/`:31actual PASS/all source sets/resources/JAR/sourceDrift{}; no timing claim before native FULL regression/paired run. Draft source proof/manifest `/tmp/unbound-interpolated-leaf-memo-draft-bzxbm73d/`.

- **P5.8 recipe-center/density reuse native regression green:** `phase6/recipe-center-interpolated-native/` ate9d708b Gradle0,8actual PASS/sourceDrift{}/runtimeDrift[]: native boot, own-source-only public NOISE admission, fresh translated FULL/entities, native straddling structure piece state, symbolic2^(10^100) FULL/entities, upper Amplified, upper Nether and harmless End vertical FULL. Filtered99-entry harness completions excluded. Together with31focused units this verifies relevant behavior, not actual vanilla latency/throughput parity. Fresh matched diagnostic now follows without further source edits.

- **P5.8 projected recipe replay removed, actual parity still red:** `phase5/visible-focused-rdhqmucr/` at432bbd9 completeTrue/both clients retired/sourceDrift{}/originalUserDrift{}, same matched Normal8/5/3GiB/native384 staging and313columns/twoGPU-completeframes. Cold logical52.641158446s/native23.583915666s; secondwarm1.795611041/1.139070497s; measured logical1.679935251/1.512404066/2.158763882s versus native0.925103460/0.998122320/0.830094754s, medians1.679935251/0.925103460. Diagnosticexit2 intentional; FAIL/INCOMPLETE, no200-sample/isolated-gain claim. Cold privateFEATURES625/625unique/max1 (previous857/624/max3), adjacent24/24,25/25,25/25,23/23 allunique. BIO846/846unique, NOISE732/732unique; all measured adjacent stages unique. Replays are repaired; do not keep broadening immutable spill formats or increasing budgets to chase the remaining cost. Refresh the existing whole-visible CPU profile on current bytes before another large rewrite. Source-reviewed iterator-free native1/2-chain draft remains uninstalled in `/tmp/unbound-native-block-source-draft/`; old allocation estimate2.266GiB is not a CPU or timing-gain verdict.

- **P5.8 current unique-stage CPU and narrow sampler traversal:** existing full-visible profile `phase5/visible-profile-unbound-bq8x8ksu/` atc308e10 matches completedrdhqmucr runtime bytes, runtime0/sourceDrift{}/runtimeDrift{}. Exact grant→GPUack1793543501277..1793543576271,74.994s instrumented NOTparity;13,450CPU samples/61outside/99truncated. NOISE4496,surface1679,features1256,vertical817; BIO371 now small. Actual counters731NOISE/845BIO/624FEATURES allunique. No further stage/store/scheduler rewrite justified. Native chain252exclusive/2178inclusive and prior~2.266GiB weighted iterator allocations justify a tiny exact-chain traversal hook; source/semantics review excludes customLists before size/get, preserves original callbacks/position/order/RNG/null/exception/reentry and receiver subclasses. New thin CNS callsite @Redirect delegates only exact native immutable1/2 chains to plain helper; no state/cache/budget change. `phase6/native-chain-focused/`:20actual PASS/0failures/errors/skips/all source sets/resources/JAR/sourceDrift{},6new semantic cases. Actual installed-hook native run pending, no gain claim. Profile/caller notes retained beside CPU JSON. Fullsolid renderer skip was rejected before implementation: native rebuild also gathers occlusion/BEs/fluids and uncullable model quads; no supporting renderer bottleneck.

- **P5.8 native sampler chain installed green:** `phase6/native-chain-native/` at67b8c7a Gradle0,8actual PASS/sourceDrift{}/runtimeDrift[], native boot plus actual own-NOISE admission, translated FULL/entities, native straddling structure state, symbolic FULL/entities, upper Amplified/Nether and End void. Actual CNS redirect loads/runs; helper semantic tests preserve all callbacks and fallback. No timing gain claimed before the next settled-code paired workload.

- **P5.8 native aquifer nearest-three experiment:** current frozen bq8 profile542exclusive samples at the existing12-candidate selection loop. Compute the same signed int distance first, then encode bounded order key (long(distance)<<4)|(11-localIndex); five min/max operations retain the three smallest keys with native later-tie priority, then only three center IDs load. Signed int overflow, IntMAX sentinel ties, callback IDs/order and original fluid/noise/tick suffix are preserved. No extra cache/array/budget. `phase6/aquifer-packed-nearest-focused/`:13actual PASS/0failures/errors/skips/all source sets/resources/JAR/sourceDrift{}, including independent sorted-index tie/negative/boundary oracle and existing actual native flow/density comparisons. Independent source review clear; C2/elapsed benefit remains an experiment. Installed broader native comparison pending.

- **P5.8 canonical seed-field batching:** current CPU hashing780inclusive samples, with byte-at-a-time length/seed writes visible in exact caller stacks. Worker now owns its existing SHA256 plus one reusable12-byte field buffer; sourceSeed/salt minimal signed lengths and payload use one bulk update, coordinate length prefixes one4-byte bulk update. Header/coordinate bytes/symbolic digest/order/first8hashbytes remain identical; generic hash unchanged, no logical narrowing/per-field buffer allocation/shared scratch. ExactInteger final encoding cannot reenter this private digest. `phase6/seed-field-batch-focused/`:21actual PASS/0failures/errors/skips/all source sets/resources/JAR/sourceDrift{}, independent DataOutputStream/freshSHA oracle, signed boundaries, Python dense goldens, symbolic addresses and4workers plus existing seed/jitter tests. Source review clear. Installed FULL comparison/elapsed performance pending; no gain claim.

- **P5.8 aquifer/seed installed native green:** `phase6/aquifer-seed-native/` at97180ab Gradle0,8actual PASS/sourceDrift{}/runtimeDrift[], same actual native generation/profile/frame/symbolic/structure/entity assertions as prior named batch. No paired timing rerun yet; further source-backed interpolation and population work is being settled first.

- **P5.8 allocation-free admitted native interpolation:** current profile312exclusive ArrayList.forEach samples (222Z/60X/27Y/2corners/1swap) and prior~1.631GiB weighted captured-Z-lambda allocations identify real native hot traversal. Three thin CNS overwrites retain exact cellX/Y/Z assignment order and ZsampleUniqueIndex increment, then delegate plain helper. Only exact trusted CNS/native ArrayList/all exact native DensityInterpolator callbacks use indexed invoker loops; unknown/subclass/null callbacks/lists keep original forEach behavior before size/get inspection. No snapshot/cache/budget/native lerp/RNG/density graph change; guard adds scan work so latency benefit is not assumed. `phase6/native-interpolation-focused/`:23actual PASS/0failures/errors/skips/all source sets/resources/JAR/sourceDrift{}, two new existing-class tests use actual transformed CNS fast vs fallback controls in all4profiles with exact density bits/physicalpositions/samplecounter and unknown-list/failfast semantics. Native FULL integration and paired timing pending.

- **P5.8 lazy native population terrain:** native ChunkRegion/SpawnHelper source audit permits constructor-only EMPTY position headers while every actual in-bounds terrain/biome/entity read resolves a real complete FEATURES owner synchronously through the existing stage DAG. Population now prepares its real center and only demanded neighbors, retaining exact status/band guards, pre-exposure entity snapshots and original Z/X extraction order; headers never publish as terrain. Native biome Voronoi reads can acquire neighbors even when no animals spawn, so zero-neighbor demand is not claimed. Independent source review clear. `phase6/population-lazy-compile/`:allsourceSets/resources/JAR compile0/sourceDrift{}. `population-lazy-native/` atce87adf:2actual PASS/Gradle0/sourceDrift{}/runtimeDrift[], eager/lazy empty and actual sunlit/shaded native animal NBT/order agree, existing authored NBT survives and is excluded from new entities, each requested neighbor acquired once/fewer than all8 in empty case, zero direct-SKY solves or exactly1 shaded fallback. Broader FULL/interpolation integration and paired timing remain pending; no elapsed gain claimed.

- **P5.8 lazy population/interpolation FULL integration green:** `phase6/population-lazy-full-native/` ata766b05 Gradle0/8actual PASS/sourceDrift{}/runtimeDrift[], boot plus translated fresh FULL/entities, native straddling structures, symbolic2^(10^100) FULL/entities, upper Amplified/Nether, harmless End vertical void and own-source NOISE admission. No filtered completions counted. Fresh matched timing is next, no elapsed gain claimed. Finite post-cap source audit confirms no active cap/checker in instructions/decisions/gates/scripts and all132production hooks registered in Fabric configs with required injections; no new P5 omission found. Existing live P6 state/rendering obligations remain open; historical cap causation is not inferred.

- **P5.8 interpolation/lazy-population paired failure retained:** `phase5/visible-focused-ezluo4gf/` at951bba9 completeTrue/both clients retired/sourceDrift{}/originalUserDrift{}, matched Normal8/5/3GiB/native384 staging/313columns/twoGPU-completeframes each. Cold logical58.347483652s/native23.932518067s; secondwarm1.830858276/1.308656975s; measured logical2.022111098/1.508785084/1.906328149s versus native1.792967619/0.953791149/0.802490155s, medians1.906328149/0.953791149. FAIL/INCOMPLETE, diagnosticexit2 intentional, no200-sample or isolated gain verdict. Cold BIO846/846,NOISE732/732,FEATURES625/625 remain unique and unchanged in extent; native publicNOISE625. Lazy actual biome-only reads still promote a neighbor through merged FEATURES. Existing admitted full-native callback graph proof can permit BIOMES-only population reads; custom paths require old fallback. Refresh one current-byte CPU capture before changing further sampler traversal.

- **P5.8 packed-key aquifer experiment rejected:** refreshed exact-runtime full-visible CPU capture `phase5/visible-profile-unbound-022qnefd/` ataf822b9 runtime0/sourceDrift{}/runtimeDrift{}, matched completedezluo4gf runtime;78.975s instrumented is not parity. Nearly identical actual work732NOISE/625FEATURES vs prior731/624. AquiferNeighborhood.apply2416exclusive samples/2315at packed-key loopline81 versus prior640/542; native min/max key selection is a concrete suspected regression, not an elapsed attribution. Restore former native >= three-way selection and retain independent new tie/intMAX/overflow oracle tests. Do not retry packed-key selection without compelling measured evidence; guard/seed/interpolation remain separate decisions. Focused regression and installed native checks pending.

- **P5.8 aquifer selection rollback focused green:** `phase6/aquifer-selection-rollback-focused/`:13actual PASS/0failures/errors/skips/all source sets/resources/JAR compile0/sourceDrift{}. Restored old native signed-int >= branch selection only; retained new independent sorted-index tie/intMAX/negative/boundary oracle plus actual native aquifer flow/density and chain tests. Installed translated/symbolic FULL checks and matched timing pending.

- **P5.8 native aquifer rollback installed green:** `phase6/aquifer-selection-rollback-native/` at7032209 Gradle0/3actual PASS/sourceDrift{}/runtimeDrift[], native boot, fresh translated FULL/entities and symbolic2^(10^100) FULL/entities. Retains previous broader installed evidence; new matched diagnostic isolates only the selection rollback from completedezluo4gf source. No elapsed gain claimed before that run.

- **P5.8 rollback timing admission failure retained:** `phase5/visible-focused-9njaju2b/` at2e1845a completeFalse/sourceDrift{}/originalUserDrift{}, diagnosticexit1. Production client loaded its fresh native staging world/player but never wrote initial control state before180s driver bound; output has no staging_source and zero measured/warmup requests. Runtime retired. This is not aquifer elapsed evidence; admission cause is unestablished. Do not turn this into a parity result or increase timeout. On repeat capture live server/render threads before retirement. Source review separately confirms existing feature writes already cover native Ore direct section writes, no broad voxel diff remains, no missed native palette mutation escape found in231pinned files; no new hook warranted.

- **P5.8 native population BIOMES demand green:** actual ChunkRegion getBiomeForNoiseGen alone may use same captured canonical BIOMES views; loaded FEATURES wins. Views stay worker-local outside loaded/ordered/entity baselines, never provide terrain/light/entities. Existing native feature/structure proof is conjoined with actual native noiseRouter/surface-rule/configured-carver graphs, native CARVER registry and native GenerationSettings provenance; custom/unknown/generic paths retain merged reads. Independent review caught and closed raw-stage and foreign-getter omissions before implementation. `phase6/population-biomes-focused/`:7actual PASS/0failures/errors/skips/all source sets/resources/JAR/sourceDrift{}, native4profile eligibility plus inline custom carver/nested surface-condition rejection. `population-biomes-native/` at2e1845a with exact frozen dirtysource Gradle0/9actual PASS/sourceDrift{}/runtimeDrift[], actual native corner BIOMES owner/zero FEATURES or LIGHT demand, false-proof fallback/loaded FEATURES priority, sunlit+shaded animal NBT/order/existingNBT/light controls plus translated FULL/structures/symbolic/Amplified/Nether/End/ownNOISE. No gate scope change or elapsed gain claimed; new matched timing next.

- **P5.8 admitted-BIOMES/old-aquifer paired failure retained:** `phase5/visible-focused-wtv1r60l/` at872b048 completeTrue/both clients retired/sourceDrift{}/originalUserDrift{}, matched Normal8/5/3GiB/native384 staging/313columns/twoGPU-completeframes. Cold logical51.685850556s/native23.624980995s; secondwarm1.651468161/1.229373040s; measured logical1.927973393/1.714561015/2.207724307s versus native1.113229720/1.030650133/0.830846264s, medians1.927973393/1.030650133. FAIL/INCOMPLETE, diagnosticexit2 intentional; no200sample/isolatedgain verdict. Cold625FEATURES/732NOISE/846BIO remainunique: existing INITIALIZE/terrain dependencies already require the same global halo despite eliminated population-only promotion. Do not keep widening that shortcut or claim a global halo reduction.

- **P5.8 staging admission timeout diagnosed:** `phase5/visible-focused-9njaju2b/startup-diagnosis.md` retains exact player.dat/level.dat Player evidence: native world, correct XZ/rotation, NoGravity1/flying1 but Y159.80948674189204 rather than160. Seven exact native flying-damped steps from one gravity impulse reproduce that Y. Current benchmark sent absolute teleport before flying abilities, allowing a client gravity tick; native exact blockY160 admission then silently waits. Saved result absence of staging_source is not proof server staging did not run because admission does not checkpoint. Review fixture now sends flight/noGravity/zero-velocity abilities before absolute teleport, which clears client velocity. Exact position guard/timing endpoint/timeouts unchanged; no restaging loop. Native generation source unchanged. Compile/next real client admission pending.

- **P5.8 staging flight order compile green:** `phase6/staging-flight-order-compile/`:reviewClasses/nativeParityClasses exit0/sourceDrift{}; compile only, zero tests requested. Sends existing flight/noGravity/zero velocity before existing absolute teleport. No new retry/tolerance or production generation change; next one-pair fresh diagnostic checks both real admissions and original GPU endpoint.

- **P5.8 packet-order-only staging fix insufficient:** `phase5/visible-focused-y24o9krg/` at2ec573e completeFalse/sourceDrift{}/originalUserDrift{}, diagnosticexit1/zero measured requests. Live timeout thread capture shows active buffer presentation and ordinary server event-loop wait; saved player at correct staged XZ/rotation but Y158.9767403629479/NoGravity1/flying0/Motion0. Native initial-ground client movement can cancel flight and send an abilities update after reordered packets. Do not retry packet ordering alone or raise timeout/relax position guard. Existing review fixture now holds only untimed client motion at START_CLIENT_TICK (noGravity/velocity0, no position write), releases permanently before initial control.acquire after exact native staging position arrives. Native teleport/source validation/timed endpoint unchanged; no restage loop. Compile/one-pair real-client proof pending.

- **P5.8 untimed staging motion hold compile green:** `phase6/staging-motion-compile/`:reviewClasses/nativeParityClasses exit0/sourceDrift{}, compile only/zero tests requested. START_CLIENT_TICK holds only noGravity/velocity0 before movement during untimed initial setup, permanently released before first control acquisition after exact native position arrives. No client position write, server teleport retry, timer or endpoint change. Next one-pair native-client admission proof pending.

- **P5.8 staging motion admission/visible proof green, parity still red:** `phase5/visible-focused-ej1mjzev/` atb7002a5 completeTrue/both clients retired/sourceDrift{}/originalUserDrift{}, one actual fresh request per side/zero warmups; exact native source staging and original313columns/twoGPU-completeframe endpoint. Logical56.446693268s/native24.694225713s; diagnosticexit2 intentional, no200sample/adjacent/isolatedgain claim. Untimed setup motion owner enabled actual native admissions; no timed movement hook. Existing022 worker-waits-analysis retains669sourcefuture waits/102.381overlapping worker-seconds, owner computations outside short registry locks; no demonstrated global compute mutex/deadlock. C2 periodic CPU load is significant, not an elapsed decomposition. Next focused existing server Normal8/5 cold16warm/6measured+reload separates steady generation from rendering. Current contiguous-only writer subset uses16000grid while auto reload uses4096coldgrid; avoid that diagnostic subset until repaired (defaultfullgate writer includesboth).

- **P5.8 warmed Normal server subset separates generation/reload:** `phase5/vanilla-parity-nzbk0r9_/` at901e1da both writer/reload invocations exit0/rawcompleteTrue/sourceDrift{}/originalUserDrift{}, actual16warmups/6measured targets per side/lifetime and44alternating grants each; diagnosticexit2 intentional. Matched native seed0/3GiB/8-5/settings, logical1536[-768,768) and actual native384[-64,320). Generation measured logical3154.545/1491.256/2301.412/2415.945/1371.374/1286.144ms vsnative5117.247/3928.317/3992.603/3990.943/4815.047/4947.306ms; medians1896.334/4403.825ms, eachlogicalsample faster. Actualcoldtarget dependencies49privateNOISE/25FEATURES vsnative25NOISE, allonecompletedFULLtarget. Real savedreload logical867.984/753.075/728.941/130.669/628.530/1233.141ms vsnative132.417/211.122/181.992/109.381/134.208/148.436ms, medians741.008/141.322ms, allgeneration_stage_calls0. No200sample/allprofile/visible/paritypass or guarantee16warmupsalone givessteadyJIT. Derivedfocused-summary.json retains exactnumbers. Next focus canonical savedload cost; primitive recorder draft remains uninstalled pendingindependentlargecostdiagnosis.

- **P5.8 warmed saved-reload profile targets public LIGHT:** `phase5/server-reload-profile-unbound-yxsjxuu3/` copies/hash-verifies the completed nzbk0r9_ saved worlds and exact source/runtime inputs, both managed peers exit0/sourceDrift{}/runtimeDrift{vanilla:{},unbound:{}}. Original user fingerprints were separately rechecked unchanged after profiling. Profile only,16warmups/one measured reload, no comparative timing verdict. Selected1793550589130..1793550589827 has21 CPU samples:6public LIGHT (including immediate dispatch reconcileEdges fallback),3canonical storage,2native deserialization; no private CanonicalChunkPreparation/CanonicalWindowLighting/CanonicalLighting.complete. Across17 approximate request spans119/308 samples are public LIGHT/repair (95propagation/initialization+24explicit edge scans); no private preparation/solve anywhere in450CPU samples. No recorded monitor contention/source-stage wait; selected ServergetChunk park11.4ms, other selected waits idle workers. Sparse samples cannot assign elapsed fractions or distinguish missing lease from dispatch Fence miss. Server12samples show native ticket propagation5/class loading3/entity NBT1/required canonical ingress copy1/native chunk-structure deserialization2; no generic position-rule/audit stack. Do not remove durable/live/provider ownership checks or blame earlier cap without evidence. Next repair investigates admission ordering of saved LIGHT reuse, with focused stale/edited-owner regressions before fresh matched timing. Detailed reload-light-analysis.md/execution-samples/cpu-analysis/waits retained.

- **P5.8 contiguous reload provenance and rejection diagnosis:** Earlier build archives were deleted. Fresh Dec 1 Java 17 rebuild succeeded for all source sets and JAR, two saved-light unit tests passed. Filtered contiguous reload had selected the cold coordinate grid. Two focused Python regressions were red before the fix and all 29 tests pass after it. `phase5/vanilla-parity-qwlrlxa8/` retains both isolated writer and restart invocations, exit0/sourceDrift{}, three matched Normal8/5 targets (16000–16002,16000), all six reload measurements reporting zero generation work. The default full-gate reload remains on its existing cold grid. Test-only observations show target leases rejected with 7/6/7 partial neighbors and zero missing owners. Native LIGHT already waits for the neighbors' INITIALIZE_LIGHT futures, which need not own FULL geometry. The deferred-FULL fence draft would not help these requests and was not installed. Keep the original lease and provider authority requirements. Diagnostic reload medians149.006ms logical and3.066ms vanilla after adjacent warm dependencies, generation medians681.140ms and189.404ms. Small un-warmed instrumented run, intentional diagnostic exit2, no parity pass. Temporary observer source is frozen with the report and removed from the checkout.

- **P5.8 published SKY section reads during edge repair:** Kept the original durable/live/provider fence and native fallback. Shared the same published array, sparse inherited bottom row and upper-column override that serialization already uses. Native light queues remain ordered, and custom provider/storage types keep their existing per-voxel query. `phase5/saved-edge-section-focused/`:4 actual units green, including native section and face values after queued imports, sparse changes and domain masking. `phase5/saved-edge-section-native/executed.xml`:6 actual native cases PASS, Gradle exit0, including actual restored SKY/BLOCK fields, mixed fresh/saved neighbors, sparse serialization and far survival ignition. Filtered completions excluded. The first M4 check ran after `jar` (dev JAR only) and failed with no distributable artifact in `build/libs`; use `remapJar` before M4. No elapsed parity improvement claimed.

- **P5.8 warmed contiguous and restart still fail vanilla parity:** `phase5/vanilla-parity-52jp15wz/` at5cb1ab4 finished both actual isolated writer/reload invocations exit0/sourceDrift{}, default 3GiB and Normal8/5. Six measured samples after sixteen warmups per side, identical snake-grid target addresses in both lifetimes, zero generation-stage calls for every reload. Contiguous generation median306.968030ms logical/99.633490ms native (3.081x). Saved reload median64.613390ms/1.404630ms (46.000x). Exact samples are in focused-summary.json. Different warmup counts prevent attributing the difference from the three-sample diagnostic to published SKY reads. Both deltas require production work before the 200-sample gate. `phase5/dec1-production-jar/`:remapJar exit0 and M4 PASS on the actual distributable JAR. Original four user files rechecked byte-identical.

- **P5.8 native saved-light import batching rejected:** one priority-zero PRE task replaced per-section decoded array submissions for canonical admissions. Unit4/remapped-JAR M4 passed, and `phase5/canonical-light-import-restart/` passed both native JVM lifetimes (two actual cases each, filtered completions excluded). Nine FULL owners reload with zero generation, then an edited roof and its exact SKY14 shadow survive unload/reload with zero generation. Actual isolated Normal8/5 contiguous restart on copies of 52jp15wz saves, same16 warmups/6 measured addresses per side, completed exit0/sourceDrift{} and zero reload generation. Median74.494553ms logical/1.316481ms native versus earlier64.613390ms/1.404630ms. No measured improvement; candidate removed, full draft sources and results frozen in `phase5/canonical-light-import-parity/`. Do not retry batching the native input mailbox alone. Separately the restart fixture shutdown thread dump shows the server waiting for an IO lane in FileChannel.force from CanonicalSkyRoofIndex.writeBody. Immutable records already precede a root publication barrier; examine batching those appends without changing durable head publication.

- **P5.8 durable batching for unreachable canonical records:** the previous verifier's shutdown dump caught FileChannel.force from CanonicalSkyRoofIndex.writeBody. Unique bodies, metadata and nodes now defer append force to the existing flush before head publication. Reachable writes, newly created region files, and salvage or compaction replacement retain the configured synchronous behavior. Root remains old after an injected failed sync; retry publishes new body and metadata together. `phase5/unpublished-roof-records-red/`:1 actual expected red with immediate writes. `phase5/unpublished-roof-records-focused/`:65 actual PASS/0 skipped, production remapJar and M4 pass. Both native JVM lifetimes PASS/exit0 in `phase5/unpublished-roof-records-restart/`, two executed cases each. Initial nine FULL chunks and the edited roof retain saved state and exact SKY14, with zero generation work on both reloads. Writer fixture elapsed9.938s vs15.719s; verifier after edited roof43.919s vs72.911s from the prior run. Fixture-level diagnostics include other work and the earlier run had the since-removed input queue candidate; these times are not P5.8 parity evidence. Original user files remain byte-identical.

- **P5.8 single-copy owned projection:** generation was cloning a complete canonical source shell and then copying projected sections again. Projection now borrows the snapshot's immutable sections only inside its private input, copies each projected recipient palette once, and creates void sections only for unfilled rows. Drops unused source-shell heightmap/mask copies and retains native structure, tick, entity and POI projection. `phase5/owned-projection-focused/`:29 actual unit PASS, including independent mutated recipients, remapJar and M4 pass. `phase5/owned-projection-native/executed.xml`:9 actual PASS/Gradle0, translated FULL, straddling structures, native population, all profiles and symbolic FULL. No elapsed parity verdict.

- **P5.8 dense native section palette counts:** pinned ChunkSection.calculateCounts uses three commutative native sums, and local ArrayPalette/BiMapPalette storage uses bounded packed indices. The thin hook keeps the native callback for every used ID, avoids its intermediate frequency hash map, and falls back for uniform, global and custom storage. The 1..257 palette fixture matches vanilla distributions and verifies fallback. `phase5/local-palette-counts-focused/`:16 actual unit PASS and remapJar. `phase5/local-palette-counts-native/executed.xml`:5 actual cases PASS/Gradle0, translated FULL, Amplified, sparse light serialization and edited canonical vertical overlap. Remapped JAR M4 passes. No isolated timing claim.

- **P5.8 warmed Normal comparison after save staging and palette changes:** `phase5/vanilla-parity-mh59o5d_/` at b929423 retains both actual writer/reload pairs and exact `focused-summary.json`. Both invocations exited 0, source drift empty, each peer used the same 16 warmups and 6 measured targets in both lifetimes as 52jp15wz. Every reload had zero generation-stage calls. Contiguous generation median 282.125465ms UNBOUND / 101.473082ms vanilla, p95 348.444765ms / 108.367649ms. Saved reload median 85.633120ms / 1.578491ms, p95 145.417272ms / 2.780681ms. Previous medians were 306.968030ms / 99.633490ms and 64.613390ms / 1.404630ms. These are small paired diagnostics on a bundle of changes. The results cannot isolate the contribution of any individual change, and neither workload meets parity. Intentional diagnostic exit 2. No Phase 5 gate pass.

- **P5.8 spill immutable native palette words:** The pinned vanilla section codec allocates a voxel index array, remaps it and repacks it, even after an immutable stage has captured compact native words. BIOMES, CARVERS and merged stage spills now preserve those words and their runtime-local palette IDs. The repository rejects snapshots from another biome registry and malformed widths, IDs, indices and lengths. New recipients own their arrays and palette resize listeners. Only the disposable stage versions changed. `phase5/packed-stage-spill-red/` retains the failing native-layout regression. `phase5/packed-stage-spill-fixture-update/` retains the old corruption fixture mutating the retired field. The corrected `phase5/packed-stage-spill-focused/` records 30 executed green units, all source sets compiled, remapJar and M4 pass. `phase5/packed-stage-spill-native/executed.xml` records seven actual passing cases, including eviction before native NOISE, translated FULL, straddling structures, native population, Amplified and symbolic FULL, Gradle exit 0. Filtered test completions excluded. No elapsed parity claim until matched measurements.

- **P5.8 packed spill candidate removed after matched timing:** `phase5/vanilla-parity-2kjnnmyr/` at e99712b retains both actual writer/restart lifetimes, exit 0 each, source drift empty, diagnostic exit 2. Same Normal 8/5 target addresses and alternating order as mh59o5d_, 16 warmups and six measured per peer. All reloads had zero generation calls. Contiguous generation median 321.531087ms UNBOUND / 105.716484ms vanilla, p95 384.045403ms / 121.069337ms, versus the prior medians 282.125465ms / 101.473082ms. All measured stage invocation totals matched the previous run on each peer. Reload median 78.523209ms / 2.155584ms, p95 142.934303ms / 5.679352ms. No generation speedup demonstrated, and the reload path executed no stage spills. Roll back the alternative codec and retain the tested source and artifacts. A focused subset cannot establish parity or isolate the cost of packing from IO and scheduler variance. Prioritize native lighting and full saved-window admission costs over another palette codec variant.

- **P5.8 preserve uniform saved light and bypass stable SKY faces:** the pinned native FULL decoder created byte-backed arrays for explicit all-zero and all-15 records. The existing thin serializer hook now queues equivalent uniform native layers for logical worlds, even when a zero layer replaces older light. Existing PRE order and saved authority checks are retained. Native SKY repair bypasses uniform dark pairs, and bypasses uniform bright pairs only if all corresponding face cutoffs prove direct light starting at the lowest Y in the section. Mixed, partly indirect and unsupported provider fields take the original path. `phase5/uniform-light-import-red/executed.xml` records boot pass and the expected dense BLOCK admission failure. An early unit-fixture attempt passed a null world to the native SKY provider, corrected by using its actual bounded BlockView contract. `phase5/uniform-light-import-focused/` has 13 actual green units, all source sets compiled, remapJar and M4 pass. `phase5/uniform-light-import-native/executed.xml` has six actual passes and Gradle exit 0. The sparse/dense round trips still compare exact effective light and geometry, retain current neighbor emission and check uniform layer admission. Filtered completions excluded. No elapsed parity claim before paired restart timing.

- **P5.8 uniform light matched restart timing:** `phase5/uniform-light-import-parity/focused-summary.json` at 8d82bef retains both isolated runtime exits 0, source drift empty, exact retained Normal 8/5 contiguous coordinates and alternating order, 16 warmups plus six measured per peer. The input worlds are copies of the retired mh59o5d_ benchmark worlds. Every warmup and measured reload executed zero generation stages. UNBOUND median moved from 85.633120ms to 65.557003ms and p95 from 145.417272ms to 99.174973ms. Actual vanilla in the new run was 1.351015ms median and 2.758751ms p95. Keep the uniform representation and stable face bypass. This diagnostic supports reduced saved-reload latency for this workload and leaves P5.8 open. The remaining gap requires larger savings in native light and saved-window admission.

- **P5.8 reuse exact column read routing and decoded NBT ownership:** the 96-body cold-pager fixture read 104 independent value records as required but also performed 104 storage route reads. Scoped positive plane reuse brings route reads to 3 while preserving every full per-record identity check and all 104 value reads. A missing route or value is never cached as absence. The bounded window read advances one exact logical Y cursor, reuses an inflater across independent section streams and decodes fallback halos once. Assembly transfers privately owned sections and post-processing into the native result. Storage formats and COW publication are unchanged. `phase5/shared-column-read-red/executed.xml` retains the expected route-count failure. `phase5/shared-column-read-focused/`:61 actual unit PASS, including malformed stream recovery, symbolic owners, incomplete overlap and interrupted publication. All source sets compiled, remapJar and M4 pass. `phase5/shared-column-read-restart/`:both JVMs exit 0, 2 actual writer and 3 actual verifier passes after excluding filtered completions. The actual restarted FULL columns and edited roof have zero generation calls, and vertical overlap retains the same edited owner on return. No elapsed parity claim before timing.

- **P5.8 shared column read matched restart:** `phase5/shared-column-read-parity/focused-summary.json` at 981fbdd retains both isolated runtime exits 0, no source drift, the same Normal 8/5 contiguous coordinates and alternating order, 16 warmups plus six measured per peer. The input worlds are copies of the retired uniform-light benchmark worlds. Every reload, including warmups, ran zero generation stages. UNBOUND median 64.747555ms versus 65.557003ms previously, p95 79.384836ms versus 99.174973ms previously. Actual vanilla measured 1.345660ms median and 1.776457ms p95. Reduced routing and decode work is verified directly. Median time in this small sample was essentially unchanged, and its p95 is the largest of six measurements. The required parity gate is still open.

- **P5.8 encode the vanilla palette format directly from native local indices:** The default serializer allocates one integer per voxel even for a single-value section. The allocation regression records 1,079,808 bytes for 64 uniform block encodings at `phase5/native-palette-encoding-red/executed.xml`. The same native lock now protects a constant-section encoding or a packed local-ID remap. Mixed sections preserve first-occurrence identity order and exact vanilla bit widths and padding; global and custom layouts use vanilla. The output owns its list and packed words. No save, spill or network format changed. `phase5/native-palette-encoding-focused/`:46 actual unit PASS, including comparison with the pinned native encoder for every local width, duplicate palette entries, nonzero input padding, global fallback and shrinking used palettes. All source sets compiled, remapJar and M4 pass. `phase5/native-palette-encoding-native/executed.xml`:8 actual PASS and Gradle exit 0, including strict FULL frame translation, straddling structures, population, Amplified/Nether/End and symbolic FULL. Filtered completions excluded. No elapsed speed claim before matched timing.

- **P5.8 mixed native palette encoding removed after timing:** `phase5/native-palette-encoding-parity/focused-summary.json` at 96a1c8e has both isolated writer runtimes exit 0, source drift empty, and the same Normal 8/5 contiguous coordinates, alternating order, 16 warmups and six measured requests per side as mh59o5d_. Each measured stage total matches the corresponding earlier peer. Current generation median 373.503868ms UNBOUND / 113.708964ms vanilla, p95 430.542613ms / 153.088671ms, versus earlier medians 282.125465ms / 101.473082ms and p95 348.444765ms / 108.367649ms. Both peers ran slower and the median gap widened. The candidate did not demonstrate an elapsed gain. Keep the constant-section shortcut proven by the allocation regression and return mixed sections to stock. The earlier baseline predates other intervening changes, so this comparison cannot isolate which work caused the slowdown. `phase5/uniform-palette-encoding-focused/`:23 actual unit PASS and remapJar/M4. `phase5/uniform-palette-encoding-native/executed.xml`:3 actual PASS, Gradle exit 0, boot, translated FULL and BIOMES eviction/reload before native NOISE. No elapsed claim for the retained uniform-only change. The Phase 5 parity requirement remains open.

- **P5.8 fill proven uniform extension cells:** Only fresh unpublished native sections wholly owned by vertical terrain use cell-order sampling and bulk fills. An outward-rounded hull encloses the original ordered eight-product sum. A cell can bypass scalar work only beyond its join, when density and rock decisions provably agree throughout it. Amplified positive-Y also requires the next cell to prove the surface lookahead solid. Near-threshold values, seams with the native band, feature-registered sections and custom recipients retain scalar writes as applicable. `phase5/vertical-cell-fill-focused/`:22 actual units green, including complete scalar-oracle blocks, native encoded palettes, biomes and heightmaps across four profiles, joins, signed page offsets and huge coordinates. All source sets compiled, remapJar and M4 pass. `phase5/vertical-cell-fill-native/executed.xml`:8 actual cases pass/Gradle exit 0, including translated FULL, deep Overworld, Amplified with native LIGHT, Nether, End and symbolic FULL. Filtered completions excluded. No elapsed parity claim before timing.

- **P5.8 four-profile contiguous runtime results:** `phase5/vertical-cell-fill-parity/focused-summary.json` at 17e8285 retains separate vanilla and UNBOUND JVMs (both exit 0, source drift empty), matched 3GiB Java 17, 8/5, identical requested chunks, 16 warmups plus six measured per profile, and 176 alternating grants with the inactive peer stopped. Median/p95 in ms UNBOUND vs vanilla: Normal 363.105/372.778 vs 121.590/144.170, Amplified 271.078/319.404 vs 96.629/108.684, Nether 310.656/326.376 vs 129.250/287.524, and End 34.613/47.934 vs 16.004/18.959. All throughput results also remain below vanilla. The older Normal diagnostic had both peers faster and used different production code. No isolated elapsed gain is inferred for cell filling. End has no vertical extension and still takes 2.16x vanilla at the median. This supports examining shared generation-stage costs next. The subset covers contiguous 8/5 generation only, and P5.8 remains open.

- **P5.8 deferred spill experiment reverted:** `5d04ac9` retained BIOMES and projected CARVERS in memory until eviction, within the existing bounds. `phase5/stage-deferred-spill-red/` captures the earlier eager admission IO exception. The candidate had 17 unit and 6 actual native passes, all source sets compiled, remapJar and M4 pass, see `phase5/stage-deferred-spill-{focused,native}/`. Matched `phase5/stage-deferred-spill-parity/` retains 176 alternating grants, 16 warmups and six samples per profile at 8/5, exits 0 and zero source drift. Median/p95 in ms UNBOUND vs vanilla: Normal 362.141/466.256 vs 111.114/149.902, Amplified 294.604/317.344 vs 102.143/106.316, Nether 331.394/384.326 vs 125.849/272.271, and End 35.163/37.485 vs 14.230/26.602. Waiting to write did not improve the four-profile contiguous workload, and the additional eviction coordination was removed. This server subset does not measure player perception. D28 records Kyoki's conditional allowance after a player-visible comparison. Next isolate the repeated full 17×17 header construction used by the private BIOMES structure-reference scan.

- **P5.8 use private STARTS bounds directly:** the complete native 17×17 reference scan now reads owned bounds from cached STARTS. Bounds use the same reconstructed native pieces and terrain-adaptation expansion as the old header path. Private regions instantiate full native header or biome views only when the native sampler asks for them. Mutable structure and geometry consumers still get independent native owners. `phase5/native-reference-bounds-focused/`:19 executed units, including comparison to the real reconstructed monument across all 289 possible recipient columns and reference-set mutation isolation. All source sets compile, remapJar and M4 pass. `phase5/native-reference-bounds-native/`:8 actual cases pass, Gradle exit 0, source drift empty, 91 filtered completions excluded. Native cases include structure starts, a real straddling temple with completed chest state, BIOMES eviction before NOISE, private FEATURES handoff, translated FULL, Amplified and symbolic FULL. Matching performance data pending.

- **P5.8 server timing after reference lookup change:** `phase5/native-reference-bounds-parity/` at 787aeb6 retains 176 alternating grants, 16 warmups plus six measured samples per profile at 8/5, both JVMs exit 0 and source drift empty. Median/p95 in ms UNBOUND vs vanilla: Normal 480.572/497.106 vs 153.645/224.357, Amplified 321.282/350.807 vs 112.226/128.288, Nether 292.538/320.214 vs 129.394/299.802, and End 33.180/41.554 vs 15.922/20.360. Throughput remains below vanilla for all profiles. Same chunk coordinates as the earlier diagnostic, with substantial timing movement on both peers. The sample does not isolate an elapsed improvement from eliminating header construction. Amplified client comparison measures the request-to-presented wait separately.

- **P5.8 cold Amplified client pair and interrupted follow-up:** `phase5/native-reference-bounds-amplified-visible-export-red/` records the offline launch failing before either client started. The pinned Minecraft assets were restored by `downloadAssets`. In `native-reference-bounds-amplified-visible/`, both fresh clients at 8/5 acknowledged the first request at chunk 16000,16000, with 313 received columns, two GPU-complete presented frames and matched 854×480 framebuffers. Native 22.753232411s, UNBOUND 66.067569207s. The UNBOUND client exited during the second request before acknowledgment, and the driver retired the waiting peer. This gives one cold pair and zero warmed pairs. The post-run host cgroup has one OOM kill recorded, with no pre-run event counter or process attribution. Kyoki's D28 latency allowance is conditional on asynchronous multicore generation and genuine GPU terrain computation. Report the measured wait and the unfinished client run separately.

- **P5.8 offload extension terrain to Vulkan:** the GPU evaluates the six lattice fields and chart blends on a headless compute queue. Java retains exact logical addresses and the shared density normalization. Independent native workers merge features while the GPU runs, and resume terrain publication and native lighting once its result is ready. Saturated or unsupported devices use the same CPU sampler. The physical GPU test compares all components at 3,834 signed and far grid points bit for bit. The shader builds with `glslangValidator --target-env vulkan1.2 -V vertical_terrain.comp -o vertical_terrain.spv` and passes `spirv-val`. `phase5/gpu-vertical-grid/`:23 executed focused units pass, including the pending-GPU continuation regression. All source sets compile, remapJar, M4 and M8 pass. The hardware test is selected explicitly with `UNBOUND_REQUIRE_GPU=1` and its executed report is retained. The first two dedicated runs in `gpu-vertical-grid-native-{missing,filtered}-lwjgl/` complete eight native cases using CPU fallback because Loom excluded LWJGL core from the headless classpath. The corrected export includes the core, natives and Vulkan binding. `gpu-vertical-grid-native/`:8 actual passing cases, 91 filtered completions excluded, exit 0 and source drift empty, with actual AMD RADV GPU terrain execution.

- **P5.8 actual Amplified client run with GPU terrain:** `phase5/gpu-vertical-grid-client/` records a fresh integrated world at 8/5 and two moves to adjacent columns. All three requests received the complete 313-column watch halo and presented two GPU-complete frames. The live terrain barrier applied GPU grids to 529, 21 and 23 columns respectively. The client exited 0 with no source or runtime drift. JFR records 11,209 world-generation samples across seven native workers, and native worker CPU time peaks at 4.41 logical CPUs' capacity. The profiled times were 84.436s cold and 2.334s/2.565s adjacent. These demonstrate the D28 execution conditions in this live Amplified client. Collect unprofiled timings separately before evaluating the wait against the earlier accepted differential.

- **2026-12-02 · P5.1 · Tick stalls near the BigInteger bit-index ceiling.** Two early
  4 GiB client runs exited 137 before steady tick sampling. The second retained an arrival
  JFR. A matched 3 GiB baseline completed on the third run. A live stack traced repeated
  distant-world-spawn projection to natural mob spawning. The repair keeps exact spawn
  exclusion and rejects remote sectors using bounded differences. The comparable rendered
  client samples and profiles are archived under `build/gates/phase5/symbolic-release/ticks/`.
- **Release verification setup:** the packaged JAR trips Fabric Loader 0.15.11's
  intermediary-to-named development remapper on an existing descriptor-free fluid hook.
  The same JAR boots under the native Minecraft/Fabric loader with Iris and Sodium.
  The initial cold reopen waited at the native experimental-world prompt. The disposable
  probe confirmed the prompt, then verified the stored named address and rendered floor.
  Failed setup logs are under `build/gates/phase5/symbolic-release/native-package/`.

- **2026-12-02 · P5.5 · Mixed-chart grounded tick crashed in Phase 5.1.** Kyoki’s Prism
  report at 07:03:47 runs through `SafetyEvents.remember`, `RecallLocationIndex.add`
  and a square of a named displacement. A separate finite travel-criterion norm had
  the same failure. `phase5/recall-repair/red/` reproduces both. Use finite axis bounds
  before squaring, rank recall distances within the current chart, and fall back to
  the latest safe spot in the same dimension, then the latest safe spot overall.
  Focused P5.5 passes with a live ordinary-to-TREE(3) arrival, a native grounded tick,
  both addresses in the recall file, and exact return after a fall.

### 2026-12-02 Phase 5 Amplified skylands

- The old positive-Y extension used cave biomes and initialized its SKY dark. Kyoki reproduced it
  near logical Y1919, Z300 million. Upper Amplified now owns independent island and surface
  sampling. D30 supplies its logical daylight rule. The original dark-extension fixture had
  been exercising the Normal preset in the helper. The updated fixtures select actual Amplified
  settings and compare all three axes.
- The first combined native check captured actual FULL upper terrain and all three other
  vertical policies. Its Amplified base-light fixture queried a point inside an island cave.
  Its selected surface is now derived from the production island column. Earlier failed
  runs remain in `build/gates/phase5/skylands/`.
- Full prior-timing parity and representative sustained generation TPS are outstanding.
  The layer-specific terrain decorations use vanilla trees; compatibility with authored
  mod features within stock native generation is distinct from support for those features
  inside the new sky-island strata. Retain that distinction until there is live evidence.

- Targeted gate `run-z9lrajdk/` is red. Nether ordinal 4 has exactly three differing
  BLOCK nibbles in its east face at physical Y41. Removing only the BLOCK arrays for
  diagnosis leaves identical snapshots. Do not normalize these differences away. Restore
  the shared complete source solver and live edge handling for Nether. The focused replay
  through the original first 64 execution slots including ordinal 4 passed. The same
  invocation exposed an unload fixture that exhausted four retirement calls. Vanilla
  caps unloaded holders at 200 per exhausted-budget call. Observe actual retirement in
  one bounded server turn without assuming a fixed call count.
- The first Sodium/Iris screenshot had real SKY15 above island grass but a black lower
  sky because vanilla compared physical Y with sea level. Redirecting a renderer call
  failed packaged mixin injection. Project the logical horizon at the client world
  property boundary, preserving the renderer's existing caller.

- The first actual extension ore cohort found all stock families, but its lower Nether
  sample contained 5,848 ancient debris for 42,100 gold. A narrow second geology band
  now controls debris, and common Nether ores require netherrack host material.
  The identical cohort retained all families in version 6. Evidence in Phase 5 ores
  baseline and focused logs. Frequency checks do not establish vanilla distribution parity.

- Phase 5.3 dimension recheck `run-30i82x1j/` matched 1,000 Nether FULL frames and
  two full 32×32 checksum snapshots. The Gradle daemon exited during the final
  occupied checksum with no completed verify XML. It is failed gate evidence.
- A GPU test overlapped assembly's recompilation and lost class files during native
  bootstrap. The serial `gpu-sync/verified-build.log` run passed all 22 focused tests
  and assembly. Packaged client evidence confirms actual double-buffered submissions.

- The first shore fixture read biome storage before advancing its protochunk to BIOMES.
  The first native pass also tried to change time on a child dimension and selected a
  beacon ray near the edge of every island cell. Child dimensions read time from the primary
  world. The corrected fixture sets and restores that clock. The Amplified roof fixture now
  picks an actual generated interior and checks it against direct geometry. See
  `build/gates/phase5/island-shores/` for the earlier logs and filtered executed XML.

- Kyoki rejected the Phase 5.6 shoreline build after seeing the consistent small
  island outlines. A sand and stone rim changed the material without fixing the
  landmass shape. The follow-up replaces the common ellipse footprint with
  independently varied coastlines, larger traversable terrain and smaller islets.
  Biomes own the surface composition. See D31 and the Phase 5.6 review bundle.

- Phase 5.7 increased median sampled substantial island width to 368 blocks. Kyoki
  found the area too large and neighboring islands too uncommon. The earlier
  Phase 5.6 sample was 144 blocks. The balanced sample is 288 blocks with 12.1%
  land coverage and 299 substantial components in the same sampled region,
  compared with 109 in Phase 5.7. The Phase 5.7 full gate was stopped during M1
  after the requested generator change. Its partial logs stay in `run-qihq5a5m/`.

- The full Phase 5.7.1 attempt `run-1hpgmiho/` passed M1 (797 tests) and M2,
  M4–M8. Native verification reported two failing slots. An expedited native
  server consumed the 1,200-tick drain deadline in about four seconds while
  hundreds of source chunks were still retiring during the named-chart leg of
  `bigTeleportExact`. A focused two-lifetime replay reproduced that exact
  assertion and passed the void and anchor cases. Its XML is in
  `build/gates/phase5/travel-drain/focused-red/`. A monotonic deadline preserves
  the nominal 60-second drain window. The interrupted full invocation never ran
  the timing matrix and its partial output supplies no full gate verdict.

- The follow-up in `build/gates/phase5/travel-drain/gameplay-recheck/` executed
  three writer cases and 39 verifier cases. `bigTeleportExact` passed. The only
  remaining failure was `legacyPlayerReturnedVehicleUsesCurrentFrame`, whose
  2,000 ticks elapsed waiting for the shared fixture. Run it in its own native
  batch so the original deadline and data-fix assertions apply to the case.

- Phase 5.7.2 full gate `run-tci19x8y/` ended `GATE 5: FAIL (7 pass, 8 fail,
  0 todo) | human gate: ACCEPTED`. The unit worker exited 137, the writer
  produced no GameTest XML, and parity preparation returned -9. The checks
  that depended on those prerequisites have no executed evidence for this run.
- Live saved portal records showed a symbolic Nether frame with the right
  coefficient but a portal displaced from its mapped column and height. A
  native symbolic regression reproduced the mismatch: wanted
  X=`8*TREE(3)+297.5`, Y=600.25, old exit X=`8*TREE(3)+302.1875`,
  Y=34.25. Exact scaled axes and preferred portal placement now use the same
  target. An existing off-height portal is retained and can serve as a fallback.
  See `build/gates/phase5/portal-scale/red-executed.xml`.

- The resumed full run `run-ecrl1jna/` executed 799 unit cases. The one failure
  was `LogicalPositionAuthorityTest.negativeSubnormalProjectionPreservesItsNativeBlockIdentity`.
  Phase 5.7.3 changed the generic nearest projection contract even though the
  voxel requirement belonged to gameplay arrival. The next revision restores
  the generic contract, computes voxel-safe gameplay arrival once, and reuses
  it for portal search. The interrupted gate's red XML and targeted repair
  evidence are retained under `build/gates/phase5/portal-scale/`.

- `run-y878fzr2/` was stopped during M1 after Kyoki requested initial spawn and
  Nether-arrival safety. Its inputs were about to change and it has no full verdict.
- The first nonblocking spawn fixture let vanilla's one-tick UNKNOWN ticket
  expire while FULL was still generating. Native XML recorded `Travel chunk
  unloaded: [19, -17]`. The fixture now owns a lease until the actual spawn
  search finishes, like the production path. Evidence is under
  `build/gates/phase5/spawn-portal-safety/`.

### 2026-12-10 Phase 5.7.6 generation and resource work

- **P5.8 second rendered obstruction:** `phase5-render-probe/build/gates/phase5/sample59/`
  repeated Normal 8/5 sample 59. Both clients finished 43 preceding measured pairs. The
  UNBOUND sample timed out at 180 s although its target arrived in 34.45 ms. The native watch
  halo really requires the missing `(-356,-386)` column. Do not drop it from the check.
  Two thread captures show the canonical storage actor inflating saved protochunk NBT a
  primitive at a time, but do not identify which column each read served. Retired both test JVMs.
- **P5.8 targeted codecs and sky math:** buffered zlib keeps the original payload format.
  `default-sky-registered-ores.ExVTtiUC/nbt-codec-diagnostic/timing.log` records 707–709 ms
  before and 95–96 ms after for 32 decodes of a 96-section diagnostic payload. The sky column
  candidate survey has identical 1,327,104-column fingerprints and 962/783 ms local CPU
  medians (`sky-column-candidate-reuse/quiet/results.log`). Neither is an end-to-end pass.
- **P5.6 registry bridge:** `default-sky-registered-ores.ExVTtiUC/` preserves the offline dependency
  failure and the four retired mineral-palette oracle failures before 54 unit and 11 executed native
  passes. The real datapack test placed 89 registered ores in independent, previously absent FULL
  chunks with matching translated locations. Opaque Java features and native carving-mask-only
  placements are not synthesized into extension terrain.
- **P5.8 exact chart routing:** repeated symbolic splits in the cold store and ore geometry showed
  up in actual native worker stacks. The cold store now derives the region and slot once with the same
  persistent routes. Disposable spills use their already isolated frame scope, and extension geometry
  reuses the exact split atlas. The two native diagnostics spent about 90 s and 40 s from selecting
  the `2^(10^100)` comparison to matching FULL chunks and entities. The fixture batches differ, so
  that is not a strict timing comparison. See `ore-conditions-cold-routing.mPAC4oHp/` and
  `captured-atlas-fresh-full.K7t4Xlrh/` for exact executed cases and stacks.
- **P5.8 short matched Normal probe at `faa4c38`:** `vanilla-parity-bni623ci/` records four measured
  pairs after two warmups at 8/5 per workload. Every cold target executed NOISE on both sides.
  Median/p95 in ms: cold 3346.431/4219.584 vs 886.763/986.913, contiguous
  465.675/482.830 vs 125.345/133.688, and saved reload 277.608/341.511 vs 246.264/282.893.
  Scoped cold CPU totals are 77.390/15.780 s, p95 RSS 2034/1310 MiB, disk I/O 8.453/0.652 MiB.
  The extra private LIGHT/FEATURE ownership neighborhoods include 196 private NOISE calls versus
  vanilla's 100 cold NOISE calls. That proves additional work, not which call stacks dominate runtime.
  Exit 2 denotes an intentional incomplete diagnostic, not the required complete D34 matrix.
- **P5.8 actual rendered Normal at the same source:** `rendered-normal-checkpoint.tpJ69Nbk/` records
  two matched requests at 8/5 with both clients receiving 313 FULL columns and presenting two
  GPU-complete frames per request. Cold 77.736 s vs 26.544 s, adjacent 2.672 s vs 1.702 s.
  UNBOUND used seven private native workers and GPU terrain for 527 and 22 columns. Both runtimes
  exited 0. These measurements do not resolve the long-corridor sample 59 failure or establish parity.
  Next performance target is the extra private source work. Audit proven cached height or biome
  witnesses before skipping any native reads. Do not reduce the required geometry or lighting halo.

- **P5.8 scoped Normal profiling:** frozen baseline `normal-cpu-profile-c77j1iml/` replayed four
  measured cold and four contiguous pairs, plus two warmups of each, on isolated actual JVMs.
  Of 2,038 UNBOUND cold Java execution samples, 436 captured upstream terrain work during the
  stock ore height precheck, 66 during the actual vein, and 373 during stock dungeon validation.
  These are attributions, not elapsed savings. Preserve the verified terrain and LIGHT halo.
- **P5.8 native dependency and GPU work reduction:** commits `ffa1198` and `277e568`.
  Skip unused native-band extension grid rows and a dead mineral field. Exact cached positive
  ore witnesses and metadata-only carver neighbor reads preserve native random draws and terrain.
  Initial `lean-native-lookups.N3DJ9nvD/` failed one ore test because its mock confused the
  zero-arg height getter with the stock three-arg call. Corrected `lean-native-lookups-green.genBpE87/`
  passes 28 focused units, five executed native tests on fresh worlds, actual AMD Vulkan component
  equality, all source-set compilation and M4. The controlled real carver opens zero rather than
  eight biome donors with identical masks and blocks. No save format or terrain version change.
- **P5.8 follow-up Normal probe at `277e568`:** `vanilla-parity-kwfgvljg/` records 36 alternating
  grants across writer/reload lifetimes, four measured pairs and two warmups per workload, 8/5 on
  isolated actual JVMs. All four runtimes exit 0, source drift empty. Diagnostic exit 2 is intentional.
  Median/p95 in ms: cold 3433.802/3936.755 vs 867.436/984.363, contiguous 447.232/474.331
  vs 129.274/144.772, and saved reload 250.114/296.279 vs 278.606/314.296. Every cold target
  executed NOISE. Reload executed no generation. Scoped cold CPU totals 73.630/15.320 s,
  p95 RSS 1780/1176 MiB, disk I/O 8.848/0.543 MiB. Normal's distinct private cold footprint remains
  196 NOISE, 100 FEATURES and 324 BIOMES admissions across four requests. The local work reductions
  are verified, but this does not establish a cold median gain or D34 parity. Do not propose fewer
  required columns from these counts without tracing all consumers.

- **P5.8 stage representation at `6171b12`:** LEXFS's immutable sharing design informed the CARVERS
  to FEATURES handoff. Exact untouched sections share backing, and changed sections and all mutable
  recipients own their writes. Sparse native carving masks have a compact encoding with exact dense
  fallback in the disposable stage store. `stage-sharing-red.qdG7p5D6/` has the two expected red
  regressions. `stage-sharing-green.u4E23fId/` passes 41 focused units and five executed native tests,
  including translated terrain, actual registered ores, eviction and upper Nether. JAR exclusion passes.
- **P5.8 measured Normal follow-up:** `vanilla-parity-_mlxfssb/` records four measured pairs and two
  warmups per workload at 8/5. All writer and restart JVMs exited 0 with no source drift. Diagnostic
  exit 2 denotes incomplete gate coverage. Median/p95 in ms: cold 3166.348/3802.512 vs 878.611/1001.458,
  contiguous 415.204/440.744 vs 123.631/149.855, and reload 230.489/410.607 vs 252.166/277.353.
  Every cold target executed NOISE. Reload generated zero stages. Scoped cold totals were
  CPU 70.490/15.570 s, p95 RSS 1563/1286 MiB and disk I/O 8.375/0.332 MiB. The private stage
  footprint stayed at 196 NOISE, 100 FEATURES and 324 BIOMES. D34 still exceeds its thresholds.
- **P5.8 first private NOISE callers:** `first-noise-admissions.ZbM2O998/` ran the same four previously
  absent Normal cold targets and archived the temporary trace patch and both actual native cases.
  Each has exactly 49 distinct private NOISE admissions. At request radius three, first callers were
  43 ore height scans, 39 stock dungeon validations, seven ore veins, five other features and two
  structure pieces. This records the first call at each address. A later caller may still need that
  terrain. The probe was removed after the diagnostic and its times do not enter matched measurements.

- **P5.8 cached dungeon and boundary noise timing rejected:** `native-boundary-donors.M63AcbMg/`
  passes 18 units, five executed native cases including symbolic FULL, and JAR exclusion.
  Cold-only `vanilla-parity-d40i_nlr/` at `8c09fba` has four matched Normal 8/5 pairs,
  no source drift and two clean runtime lifetimes. Cold median/p95 3254.071/3619.176 ms
  vs 885.084/979.308, cold CPU 73.060/15.240 s and disk I/O 10.926/0.848 MiB.
  The private footprint is unchanged at 196 NOISE. The combined candidate did not show
  whole-request improvement and was reverted at `b4737f1`. The run cannot isolate each of
  the two changes. Focus on reducing whole donor demand and exact native cell work.
- **P5.8 active native stage residency at `36c2765`:** the native upgrade future pins its captured
  repository's bounded dependency range. Resident immutable BIOMES and CARVERS publish under the
  existing entries and byte caps. An incoming result that needs backing is written before its
  single-flight finishes. Backpressure cannot displace another attempt's only valid copy, and a
  failed spill retains those existing entries. Opaque callback graphs and unscoped work still
  use the original backing. `demand-resident-stages.5oTTxr83/` passes 29 focused units, five
  executed native cases (including eviction, translated FULL, native LIGHT and population), and M4.
- **P5.8 active residency measured:** `vanilla-parity-efm1_c94/` has 36 alternating quiescent
  grants, four measured pairs and two warmups per Normal 8/5 workload, four runtimes exit 0
  and source drift empty. Scoped cold disk I/O 2.758/0.547 MiB UNBOUND/vanilla versus prior
  UNBOUND 8.375 MiB. Cold CPU 74.910/15.820 s and p95 RSS 1871/1391 MiB. Median/p95 ms
  cold 3240.312/3855.136 vs 843.832/974.193, contiguous 426.618/459.764 vs 110.458/120.008,
  reload 263.637/296.226 vs 254.433/291.994. Cold and contiguous private NOISE stay 196 and
  28. Reload generated no stages. This supports reducing cold writes and leaves timing and
  other resource thresholds open. The expected diagnostic exit 2 is retained.
- **P5.8 shared merged residency, exact solid cells and sparse feature samples:** `bda5810`
  keeps active merged terrain in the existing stage budget. `801010a` reuses final native density
  for certified solid cells. The `326be4e` prototype used the native noise cursor, surface top
  and carving coverage to decide an ore floor or reject a dungeon before opening a donor.
  `native-top-biome-witness.fUED7xqu/` records nine ore floor proofs and two dungeon rejections
  against independently completed CARVERS results, zero full NOISE jobs during the proofs,
  and three executed passing native cases. An early fixture in `dungeon-witness-native.hIrQz9f9/`
  found no negative dungeon examples. The corrected fixture resolves the actual top biome before
  deciding whether the surface rule can change the sample.
- **P5.8 matched follow-up at `326be4e`:** `vanilla-parity-p9l7rzpj/` records four measured
  pairs and two warmups per Normal 8/5 workload, four exited runtimes and no source drift.
  Cold median/p95 3088.511/3545.702 vs 891.187/947.786 ms. Contiguous 458.987/679.094
  vs 138.295/147.410 ms. Reload 235.511/265.688 vs 240.966/335.294 ms with zero generation.
  Cold CPU 69.220/15.460 s and peak sampled RSS 1771/1295 MiB.
  Cold disk I/O fell from 2.758 to 1.020 MiB across four UNBOUND requests, compared with
  0.531 MiB for vanilla. Private NOISE remains 196 cold and 28 contiguous. An individual
  proof can avoid opening a full column, but later feature work still needed the same full
  footprint in this run. The combined changes do not isolate each optimization's timing.
  Diagnostic exit 2 is retained. Cold and contiguous latency and resource use remain open.
- **P5.8 completed terrain replaces speculative feature sampling:** the sparse sampler proved
  individual predicates but left all measured private NOISE jobs in place, so its provisional
  hooks and duplicate native sampling were removed. Stock ore now reads captured, primed
  OCEAN_FLOOR_WG directly. Stock dungeon validation reads immutable CARVERS blocks
  directly. Scope misses, absent maps, and a recipe with its own chunk use the native read.
  No extra terrain jobs or resident snapshots are admitted by these reads.
  `finished-terrain-checks.SF9A44IK/` records 23 executed unit passes, production JAR build
  and M4, then three executed generation cases and boot on a fresh server, exit 0.
  The checks include translated FULL output and 89 matching datapack ore positions.
  The signed packed-map fixture covers all 256 columns, missing maps, air and void air,
  and verifies that editing a private copy leaves its immutable input intact.
  Full generation timing after replacing the sparse sampler is unmeasured.
- **P5.8 completed terrain replay and matched timing:** `finished-terrain-checks.SF9A44IK/native-stage-replay.log`
  compares all 58 captures for the translated feature probe before and after replacing the sparse sampler.
  The CARVERS, before/after FEATURES and canonical snapshots are byte-identical.
  `vanilla-parity-crsxgwq1/` at `70633ac` has 24 alternating quiescent grants across cold
  and reload, four measured pairs and two warmups per workload, and no source drift.
  Cold median/p95 3304.505/3697.430 vs 897.057/965.991 ms. Cold CPU 74.520/16.050 s,
  peak sampled RSS 1875/1191 MiB, disk I/O 0.934/0.305 MiB. Each UNBOUND cold request
  still opened 49 private NOISE columns. The previous UNBOUND median was 3088.511 ms.
  This replacement did not demonstrate a cold timing gain. Reload median/p95
  224.336/283.639 vs 177.408/237.241 ms with zero generation. Exit 2 retained for
  the diagnostic subset. D34 and the seamless movement gate stay open.
- **P5.8 native Vulkan density:** `e79c135` adds the Normal native sampler alongside the
  extension pipeline. Both use the same staging slots, fences and budget. The shader compiled to
  identical checked-in SPIR-V and passed Vulkan 1.2 validation. `native-base-vulkan.QkTy0Hbn/`
  has 3,675 bit-exact native samples on the AMD device, including the translated symbolic seam,
  14 focused units, four executed fresh generation checks plus boot and 58 byte-identical
  captures. The integration at `ff86e68` applies a complete grid only during NOISE
  for its captured canonical CARVERS source. The native worker runs independently of the device fence.
- **P5.8 real device admission regression:** `vanilla-parity-3japoxlh/` at `ff86e68` records
  zero consumed native grids across two warmups and four cold requests. Normal 8/5 cold median/p95
  3205.767/3532.531 vs 929.139/1030.010 ms, 196 UNBOUND private NOISE, with diagnostic exit 2.
  `native-gpu-admission.Jw2BTbyO/` traces accepted requests and exported tables without any
  submissions. The device reports UINT32_MAX for X dispatch, which the binding's Java int
  exposed as -1. The regression using the reported limit fails before `4c7a3ec`. After the
  unsigned conversion, both real GPU tests pass and one actual Normal server request uses
  four native GPU grids and seven CPU workers. Its warmup uses zero native grids.
- **P5.8 actual client and alternate admission:** `native-base-visible.23adJkgp/` at `4c7a3ec`
  retains both actual exit-0 clients, all 313 required FULL columns and two GPU-complete
  rendered frames each at 8/5. Cold visible 79.577/23.753 s. The live receipt records
  512 extension GPU fills, seven CPU workers and zero consumed native GPU grids despite
  one native delivery log. The explicit native consumption assertion failed even though
  the compositor command exited 0. An alternate single-flight source overlap in
  `native-noise-overlap.MbWZsOIq/` starts native hardware at the beginning of actual CARVERS
  work and immediately falls back if it is late. It recorded one GPU fill in a warmup and
  zero in both measured fresh requests. The tested patch is archived and was removed.
  Do not infer a live native fill from shader parity or delivery. D34 remains unmet.
- **P5.8 early solid density fills:** `a2fffb3` certified a positive native aquifer input
  from the exact cheese and noodle interpolator corners and by checking structure weights and
  ore viability. `early-solid-density.tOP4jsPD/` retains the initial mistyped fastutil fixture,
  its correction, 14 passing focused tests and the production JAR check. The Normal 8/5
  cold comparison ran four measured pairs and two warmups with source drift absent. The
  two runtime exits were 0. The diagnostic wrapper initially compared the request list to
  an integer. `cold-summary.log` rechecks the 12 quiescent grants and reads the original reports.
  UNBOUND skipped 9,670 fills, about 6.4% of the cells in 196 private NOISE columns, and
  used 34 native GPU grids. Cold median/p95 were 3155.607/3786.087 vs 962.222/1178.709 ms,
  total CPU 70.290/16.750 s, p95 RSS 1428/1370 MiB and disk I/O 0.988/0.508 MiB.
  The previous candidate lacked production native GPU consumption. This comparison does
  not isolate a timing benefit from the solid-cell proof. `194d71d` removed the candidate.

- **P5.8 biome-only material sampling:** public BIOMES and localized extension biome
  queries now evaluate only the material component. `material-biomes.WlIrd6xh/` retains
  15 passing focused units, which include exact double bits and full biome palette
  equality, three executed native cases plus boot on a fresh server, and the JAR check.
  In `vanilla-parity-rspw8_p_/`, four fresh Normal 8/5 cold pairs after two warmups
  give median/p95/mean 3169.513/3759.961/3210.552 vs 889.556/1186.509/945.136 ms.
  Measured CPU 69.420/14.310 s, p95 RSS 1397/1819 MiB, disk I/O 5.730/2.703 MiB.
  UNBOUND consumed 31 native and 36 extension GPU grids. Public BIOMES ran 36 times
  and private NOISE 196 times. The comparison does not isolate any elapsed-time
  benefit from the biome change, and D34 timing, CPU and I/O still miss their limits.

- **P5.8 fringe terrain access:** `fringe-access.kdYhnEt7/` traces four actual cold Normal
  FULL requests using the existing benchmark workload. Each needed 49 private NOISE
  columns. Of 96 radius-three donors, 91 were written to and exposed as chunks during
  recipes. Five had only positional terrain reads, including two with height reads
  alone. A read-only sparse donor could omit at most five whole builds in this sample.
  SURFACE and CARVE also depend on ordered neighbor height changes. Another shortcut
  limited to early ore or dungeon reads cannot remove most of this footprint. Timings
  from the traced JVM are diagnostic only. The observer and report schema are archived;
  the observer was removed from the build.

- **P5.8 private CARVERS palette ownership:** the admitted native builder transfers both
  palettes after NOISE, SURFACE and CARVE and releases its section references after
  successful capture. Fresh wrappers preserve normalized fluid counters. Non-native
  sections and unproven callback graphs use the existing copy path. The four traced
  targets transferred 4,704 sections total. `owned-carvers.Z4CW2vZh/` retains 23
  passing units, two executed native cases plus boot, 58 byte-identical stage captures
  and the production JAR check. No timing gain is inferred from the tracing run.
  The uninstrumented `owned-carvers-cold.98aoYTfY/` at `6b04f64` has four measured
  Normal 8/5 cold pairs after two warmups, 12 alternating grants, no source drift
  and both JVMs exit 0. Median/p95/mean were 3073.521/3671.621/3138.620 vs
  850.937/924.018/831.681 ms. CPU 69.760/14.850 s, p95 RSS 1466.508/1137.555 MiB
  and disk I/O 0.863/0.336 MiB. UNBOUND consumed 36 native and 36 extension GPU
  grids. This confirms narrower ownership work with unchanged native NOISE demand;
  the subset does not establish a timing gain or meet D34.

- **P5.8 early native GPU submission during BIOMES:** `early-native-gpu.a6u0GwbB/`
  retains the attempted patch, 14 passing focused units and the two actual rendered
  JVMs with unchanged source hashes. Moving optional submission ahead of NOISE
  preserved the existing queue bounds and canceled leases on holder completion.
  In the single cold Normal 8/5 pair, both clients received 313 FULL columns and
  presented two GPU-complete frames. Arrival was 84.529/22.963 seconds. UNBOUND used
  seven native workers and consumed 519 extension grids. The native device delivered
  a native density grid, and the actual fill receipt counted zero native uses.
  The recorded diagnostic failed and the patch was removed. Moving submissions
  earlier for public owners alone has not improved native consumption in this workload.

- **P5.8 native cache interpolation:** the private Normal sampler reuses X and Y
  interpolation terms across each native 128-block cache cell. Each admitted fill
  uses 208 lerps instead of 896 and retains native X/Y/Z arithmetic, output order
  and cursor values. `native-cell-interpolation.eUlq3p45/` retains nine passing
  units including raw binary64 comparison and independent native cache replays.
  An actual native Normal mineshaft exercised the fast fill and retained exact
  piece NBT. Two native cases plus boot passed, 58 existing stage snapshots stayed
  byte-identical, and the JAR check passed. The transient receipt was removed.
  The uninstrumented `native-cell-cold.a88aNHUF/` at `01c10e2` has four measured
  Normal 8/5 cold pairs after two warmups, 12 alternating grants, no source drift
  and both JVMs exit 0. Median/p95/mean were 3375.781/3724.995/3284.261 vs
  884.482/949.703/873.172 ms. CPU was 68.410/15.700 s, p95 RSS 1778.992/1966.941 MiB
  and disk I/O 5.152/4.258 MiB. Private NOISE remains 196. This run consumed 29
  native GPU grids against 36 in the previous run. It establishes neither a
  whole-request timing gain nor D34 parity.

- **P5.8 Amplified native GPU consumption:** the existing surface shader and
  captured sampler checks also accept the exact Amplified base-noise settings.
  `empty-weights-amplified-gpu.N8dqf9DS/` records real AMD Vulkan binary64 equality
  for Normal and Amplified at interior and translated logical seam samples.
  `amplified-native-render.BQaiAWQ2/` compares one cold Amplified 8/5 pair in matched
  fresh clients. Both presented two GPU-complete frames with 313 FULL columns.
  UNBOUND consumed three native density grids and 510 extension grids and used
  seven CPU workers. Arrival was 84.291/25.222 seconds. Both JVMs exited cleanly
  and the source hashes matched. The scoped consumption verdict passed. D34
  remains open.

- **P5.8 certified empty structure weights:** the exact native ADD cache can
  omit its second temporary array and per-block weight callbacks when the native
  factory traversed a known immutable list and created two empty private
  iterators. The fill retains native addition by positive zero, cache order and
  cursor state. A custom traversal that can retain the callback, and a real
  nonempty terrain-adapting structure, both retain the original calculation.
  `guarded-empty-weights.f5gtEep2/` records ten passing units, two executed
  native cases plus boot, 58 byte-identical stage snapshots and the clean JAR
  check. The Native Normal case exercised the fast fill and preserved mineshaft
  piece NBT. The transient observer was removed.
  The uninstrumented `empty-weights-cold.loGA9q46/` at `c805fcc` has four
  measured Normal 8/5 cold pairs after two warmups, 12 alternating grants, no
  source drift and both JVMs exit 0. Median/p95/mean were
  3075.820/3615.104/3132.164 vs 883.714/949.189/857.188 ms. CPU was
  70.960/15.030 s, p95 RSS 1611.879/1453.816 MiB and disk I/O 0.898/0.383 MiB.
  UNBOUND consumed 34 native GPU grids and retained 196 private NOISE jobs.
  The result does not isolate a timing gain from the empty-weight elimination.

- **P5.8 private native GPU ownership:** the cold private source claims its
  ready grid immediately before NOISE. Each elected MERGED task can reserve
  grids for its already required recipe centers within the existing device
  budget. A canceled key remains reserved until its device credit is released.
  `private-native-leases.QsmMQ2sS/` records an initial standalone test failure
  caused by loading native settings before registry bootstrap. With explicit
  bootstrap, five focused tests passed, including two on the physical AMD GPU.
  Two native cases plus boot passed, 58 stage snapshots matched byte for byte
  and the JAR was clean.
  `private-leases-cold.xgXRn99d/` records two clean server exits, four Normal
  8/5 cold pairs after two warmups, 12 alternating grants and no source drift.
  Per-coordinate receipts prove 75 native grid uses, including 41 keys absent
  from public NOISE. Median/p95/mean were 3069.083/3637.697/3166.856 vs
  868.767/1017.659/897.384 ms. CPU was 68.290/15.830 s, p95 RSS
  1628.492/2043.062 MiB and disk I/O 7.699/1.723 MiB. The private NOISE footprint
  stayed at 196. Higher GPU usage did not establish a timing gain or D34 parity.

- **P5.8 first-hit NOISE heightmaps:** a fresh private source writes each
  native world-generation heightmap at its first matching block in a
  descending column. Subsequent lower block visits leave the original packed
  height unchanged. The write goes directly to the original map, with regular
  block and fluid post-processing kept in native order. Opaque, prefilled and
  otherwise unproven sources retain the original height path.
  `native-first-heights.jI2cZzaF/` verifies eleven focused units, two native
  cases plus boot, exact block, height and fluid output in the source test,
  58 byte-identical downstream captures and a clean JAR. The transient native
  observer confirmed live admission and was removed.

- **P5.8 rendered private-grid diagnostic:** `private-leases-render.ba0NGnA0/`
  exercises fresh Normal 8/5 generation on `8fbd698`. Both acknowledged requests
  reached 313 FULL columns and two GPU-complete presented frames. The recovered
  endpoints were 83.994 s for UNBOUND and 24.400 s for vanilla. UNBOUND used
  seven CPU workers, 14 native GPU fills and 511 GPU extension fills. All 14
  native keys also appeared in public NOISE. The outside-public assertion
  remains red on this workload. The controller exited 143 during retirement,
  after recording both isolated grants and acknowledgments. The UNBOUND
  report's retirement flag is false. `recovered-endpoints.json` binds the
  raw endpoint reports to their requests and unchanged source. The run lacks
  clean-exit receipts and a controller verdict. The earlier Amplified run
  `amplified-native-render.BQaiAWQ2/` remains separately scoped at 84.29/25.22 s.

- **P5.8 pristine FEATURES heightmaps and dimension GPU grids.** `5da36b3`
  captures the four native post-carver maps once per immutable raw snapshot
  for recipe-center, metadata-prefix and merge priming. Each owner retains its
  own mutable arrays. The existing cache budget includes a reservation before
  memo publication. Donor views and opaque callbacks retain their native paths.
  `5fd970c` shares the same Vulkan pipeline and backpressure with stock Nether
  and End. The 128-block noise layouts preserve their full 256-block raw bands.
  `post-carver-gpu.gWlTqKCV/` records 29 focused tests, including actual AMD
  RADV exact grid checks for all four profiles. Four executed native cases
  include strict Nether and End FULL, light and entity smoke comparisons.
  All 58 retained snapshots and per-column stage order matched the prior
  replay. Independent workers completed columns in a different interleaving.
  Both builds exited 0 and M4 found 12 clean jars.

- **P5.8 four-profile cold follow-up.** `post-carver-cold.3BQgsYEI/` ran on
  `5fd970c` with matching seeds, 3 GiB Java 17, 8/5, four measured pairs and
  two warmups per profile. Both dedicated JVMs exited 0, source was unchanged
  and all 48 alternating grants kept the idle peer stopped. Cold median and
  p95 in ms (UNBOUND/vanilla): Normal 2875.750/784.150 and 3430.327/843.695,
  Amplified 3699.902/808.605 and 4045.001/1327.621, Nether 805.230/414.394
  and 1074.116/469.102, End 124.547/151.303 and 144.423/183.497. The live
  Nether and End FULL requests each consumed 76 native grids, including 41
  and 43 outside public NOISE respectively. End's elapsed result was below
  vanilla in this sample, with CPU at 3.020/2.040 s. Normal and Amplified
  still each admitted 196 private NOISE columns across four requests. The
  elapsed effect of heightmap reuse remains unisolated, and D34 stays open.

- **Deferred v2 surface-rule experiment.** `indexed-native-surface.howkbIAC/`
  passed 27 focused units, four executed native cases and 58 exact terrain
  and feature captures. `surface-B.bVBK63Wk/` retained a complete isolated JFR
  run with 31 replacement callback allocation samples weighted at 70.41 MiB
  across four cold Normal requests. A matched adjacent baseline was pending.
  Kyoki then accepted measured v1 performance under D36. The experiment
  remains archived as a patch and the selected v1 source omits it.

- **P5.4 v1 baseline on `937e228`.** `run-moyyxp44/` archived nine executed
  cases across two server lifetimes, including both boot cases. Both native
  lifetimes passed. The targeted gate returned `FAIL (0 pass, 0 fail, 1 todo)`
  because the recent unit selection had omitted `PortalScalingTest`. A fresh
  selection and production remap passed. `v1-portal-baseline.E815zWun/` retains
  the missing-report verdict, the unit report, and the exact P5.4 component
  checks re-evaluated against the original executed-only archive. All passed.
  The existing portal fixtures accelerate entry with direct collision calls.
  D35 ordinary movement and subpixel retention still need their own cases.

- **D35 signed ordinary portal walks.** In `d35-portal-walk.SioBB0sP/`, the
  test room was sealed before the frame helper cleared it. The first Nether
  arrival rerouted from Y600 to Y624 for safety. `d35-portal-walk-sealed.eGj3XE1b/`
  seals the room after frame construction. The native test passed four signed
  near/far round trips, with ordinary collision, dwell and cooldown, exact
  fractional X/Z and Y, and reuse of both apertures. The executed XML contains
  the walking case and the boot case.

- **D35 exact player portal authority.** `d35-portal-residual-red.xQIhI7M6/`
  reached the intended Nether position with a native double of `16384.5` and
  exposed the missing `2^-53` remainder. Player placement now keeps that
  remainder through native walking, portal capture, the HUD stream and saved
  logical coordinates. Native absolute teleports start a new binding. The
  geometry origin stays integral for targeted blocks and sky calculations.
  `d35-portal-authority.Bk5r68bR/` retains the first HUD unit failure from
  attempting to put the origin in the inline compatibility envelope. The
  corrected unit exercises the production paged transport. Twenty focused
  units, M4 and both native lifetimes passed. The verifier joined in a fresh
  JVM at the exact saved Nether position and walked back through the saved
  portal.
  `d35-portal-compatibility.TZLQNFO8/` passed the existing symbolic Nether,
  injected travel recovery and player-only save cases on `10e9d65`, plus boot.

- **D35 exact occupied returns.** `d35-rebase-residual-red.ljXWoJeE/` reproduced
  the loss of a sub-ULP position after a real occupied rollback. The first
  combined run used a shared fixture dimension whose earlier test still had a
  recovery journal. The failing report remains in
  `d35-exact-rebase-fix.WvG6TUsP/`. The isolated fixture now lives in its own
  native batch and dimension. `d35-exact-rebase-recovery.VdhQZMY4/` has four
  executed native passes, 12 focused units and a clean production remap.
  Native motion crosses X98304 before rollback and before automatic rebase.
  The player logs out while parked, stays offline through another frame
  selection, then reconnects and moves at the exact address. Replay uses the
  original live recovery stage and acknowledges the queued return after the
  current native player snapshot is verified. A fresh-process occupied
  return, unrelated joins during a drain, and durability of recovered forced
  tickets still need their own checks.

- **D35 live island light and AI.** `d35-live-sky-behavior.0Xk62uOp/` passed
  fresh FULL and light assertions but failed the survival-observer precondition
  in both presets. The test server creates creative players by default.
  `d35-live-sky-survival.1LAOatoa/` sets survival explicitly and has three
  executed native passes including boot. Both presets reproduce generated
  underside shade, constructed roof and glowstone light, and restoration
  after removal. Vanilla's spawn helper inserts a real zombie on untouched
  island grass. The zombie acquires, paths toward and approaches the survival
  player over native ticks. The chase lane is prepared separately.

- **D35 native island reopen and frame reuse.** `d35-island-portal-reopen.yEiHlmPQ/`
  passed both island writers. Its reader passed the exact portal and spawn
  cases, while direct chunk NBT reads failed before opening either island.
  The saved canonical window still needed native preparation.
  `d35-island-reopen-canonical.bFrL4PQ0/` uses the canonical inspection
  API before ordinary join. Both fixtures restored the exact position,
  roof, emitter and shadows. The join unnecessarily selected a new frame
  because Y −551 fell outside the deliberate arrival threshold. The
  measured login-to-FULL/light checks took roughly 86 s (Amplified)
  and 80 s (Normal). `d35-login-reuse.eWEVid06/` restores exact authority
  when the saved address projects to the valid native login pose, with no
  new trip or frame transaction. The same checks took roughly 35 s
  and 19 s. Both presets, the legacy vehicle case and boot passed. These
  are scoped native fixture times, separate from the P5.8 timing matrix.

- **D35 bounded coordinate progression.** `run-obsgpifq/` records
  `GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: ACCEPTED` for
  `--only P5.1`. Six executed verify cases and one executed writer boot
  are in the invocation archive. The same survival player walks across a
  block carry and the actual horizontal rebase threshold in the finite
  2^31 control and the TREE(3) chart. Both entries use explicit setup
  travel. Only these small windows are generated. Compact numeric
  googolplex support and a finite-coordinate approach to TREE(3) remain open.

- **D35 compact googolplex arithmetic.** The scratch sources and oracle in
  `d35-googolplex-arithmetic.GzhpDfC7/` use a decimal power with finite
  coefficients and denominator. The oracle passes under 64 MiB, including
  120 materializable controls and signed googolplex remainders, a carry,
  inverse scaling and the exact square root. `d35-googolplex-binary.oywqDUZQ/`
  certifies the bit length and leading bits without expansion. A matching
  prefix leaves equality unresolved. The game still needs the numeric form
  integrated with durable key identity, codecs, and native terrain sampling.
  Legacy cold region paths use the existing coordinate digest without an
  alias index. Section storage resolves collisions inside a digest bucket.
  It cannot locate a value already stored under a different digest. Preserve
  the existing routing when opening legacy saves.
  Do not run general exponentiation on this address in a live fixture.

- **P5.4 ordinary scheduled fire.** No retained trace identifies the earlier
  fire-spread crash. The native ignition case disables fire ticking, so it
  did not cover this path. In `d35-fire-spread.hf3F1Xfp/`, a previously
  absent chunk reaches native FULL. Its fire tick spreads to adjacent wool
  on the observed deadline and queues the new fire's next tick. Three
  executed cases passed, including ignition and boot. Production remap and
  M4 passed. This checks the spread path exercised by the fixture.

- **Phase 5 checkpoint M1.** `run-ghbotnee/M1.log` built `b6bee9a`.
  `python3 scripts/gate.py 5 --only M1` printed
  `GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: ACCEPTED`.
  The invocation produced 835 passing unit tests in 174 classes.
  `d35-checkpoint-build.Is7BtpBS/unit-reports/` retains its exact XML.
  P4.3 exercised 10,000 source-field comparisons, including 628 corners,
  with zero maximum field or reconstructed-surface disagreement.
  The full Phase 5 machine gate and the D35 coordinate range work remain open.

- **D35 compact numeric integration.** `compact-runtime-build.6vQ6dUSL/` passed
  67 focused units and compiled GameTests. It covers signed grid arithmetic,
  compact codecs, seed equivalence across encodings, exact recall distances
  and pager collision ownership. The first native writer in
  `compact-googolplex-native.S4dDCxVm/` selected the intended frame and
  reached GPU terrain work, then lost the chunk before FULL because the
  fixture did not hold a residency ticket. `compact-googolplex-live.jwIEkeWH/`
  holds the two working columns and passes both JVM lifetimes. The native
  command places a survival player one block west of googolplex, a native
  move reaches the exact value, and the fresh process recovers the player
  and a saved edit. The disposable dimension occupies 19 MiB. The fixture
  explicitly opts into compact numeric identity and canonical sections.
  Legacy file paths and seeds remain on their original identity policy.
  `compact-hud-package.7pkvFAsj/` passes ten HUD transport cases, including
  exact googolplex player remainders and the integral geometry origin.
  The production JAR remap and test-class exclusion check also passed.

- **D35 compact portal round trip.** `googolplex-portal.NsEk0NmJ/` passes
  `logicalPortalWalkingAtGoogolplex` and boot. Only this dedicated run
  substitutes compact generation for the real Overworld and Nether keys.
  A survival player lights an actual frame using flint and steel, enters
  through ordinary motion, and returns after native dwell and cooldown.
  The test verifies both independently computed signed fractional
  addresses, unchanged logical Y, aperture reuse, HUD, and the native
  compressed player save on each leg.

- **D35 exact compact slab storage.** The Y sector lives in the authenticated
  region owner with dimension and X/Z, including slab zero. The format-4
  enrollment preserves the tall native window and leaves legacy data routes
  intact. A missing marker, mismatched layout or missing physical write stamp
  fails closed at the storage boundary. The first integration fixture
  (`compact-slab-pager.*`) used the vertical sector width for a horizontal
  shift and looked up an unrelated column. Using `FrameConstants.SECTOR_CHUNKS`
  restored the intended same-owner lookup. `compact-slab-owner.FVysB0KY/`
  ran 64 tests with zero failures or skips. Coverage includes signed
  googolplex slabs, forced digest collisions, overwrite/delete isolation,
  layout validation, reopen and physical stamp translation. D19 still
  applies to overlapping edits while a world uses slabs.

- **D35 production Normal preset.** `compact-tall-preset.E81miXor/` uses
  the actual preset registry entry with the tall build window and compact
  slab storage. The writer requests fresh FULL with signed googolplex X/Z
  and positive googolplex Y, walks across the X carry, saves a diamond block,
  and saves the survival player. The second JVM confirms the exact frame,
  player and edit. Its preset check decodes all six selectable presets and
  all three logical dimensions. The runner archives two executed writer
  cases and three executed reader cases, zero failures or skips.
  The earlier scoped `run-3aw3v1ts/` at `f0fb5be` ran two executed writer
  and seven executed reader cases, including the compact paged fixture.
  Its summary was `GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: ACCEPTED`
  for `--only P5.1`.

- **D35 portal through the shipped tall preset.** The cold fixture in
  `googolplex-tall-portal.BEOgEkqv/` timed out at native dwell completion
  waiting for the existing Nether exit's safety area. The unload warning
  followed shutdown. The prior fixture had prepared the aperture's center
  but the production readiness check requests nine FULL columns. The
  bounded existing-exit fixture in `googolplex-tall-resident.vNNIVRR3/`
  holds all nine FULL columns and records their separate preparation
  time (20,401 ms). The survival player lights the entrance normally,
  walks both directions and preserves signed fractional X/Z, logical Y,
  a safe exit and the durable player save. Boot and the selected case
  passed, JVM exit 0. Some native terrain and POI work continued through
  shutdown; the retained thread snapshot and cold failure remain evidence.
  This verifies exact travel with a prepared exit and leaves cold latency open.

- **P5.8 shipping profile binding.** The previous performance fixture projected
  UNBOUND into its opt-in 1,536-block sections. The candidate prerelease uses
  the compact 4,064-block slab layout. The existing paired benchmark now
  builds its four UNBOUND dimensions from the shipping preset resources and
  verifies the loaded native window and format-4 owner before measurement.
  The narrow compile attempts caught a missed client save-time selector and
  the vanilla seed staging imports. The combined build, native portal fixture
  and production remap exit 0 in `googolplex-tall-resident.vNNIVRR3/`. All 31
  Python benchmark tests pass. The new binding does not supply matrix evidence.

- **P5.8 shipping Normal rendered diagnostic.** `tall-visible.O5g7nM18/`
  runs the shipped compact tall Normal in separate hardware-rendered
  client JVMs. Both exit 0. Each request reaches 313 FULL watched columns
  and two actual presented frames. Normal 8/5 cold warmup: 119.309 s
  UNBOUND / 23.530 s vanilla. Two adjacent requests: 6.451/1.570 s and
  7.131/0.946 s. The cold UNBOUND request consumes 13 native GPU fills on
  the AMD device. Seven CPU workers are observed on all three. The
  previously accepted 1,536-window diagnostic and this launch-profile
  diagnostic measure different workload geometry. This new result covers
  one rendered cohort and leaves the wider matrix and the old long-corridor
  obstruction open.

- **P5.8 interruption and disk-full cleanup.** `parity-abort-cleanup.6WomdUHJ/` reproduces
  a second-runtime boot failure followed by an unwritable failure receipt
  and abort grant. Previously the receipt error escaped the cleanup loop
  and masked the original failure while the first JVM stayed paused.
  Diagnostic writes now fail without interrupting recovery, so the
  controller resumes and terminates its owned paused JVM and terminates
  the second launch session. The regression and all 32 runner tests pass.
  Measurement writes, request order, and verdict requirements are unchanged.

- **D39 Phase 5 prerelease scope.** Kyoki deferred the multi-hour P5.8 matrix
  for the GitHub checkpoint. `gate.py 5 --prerelease` runs the build, P5.1
  through P5.7 and accepted human check. Its distinct report records P5.8
  as deferred. The regression at `prerelease-mode.OvQdR6r0/` preserves the prior
  full-gate result and verifies that the scoped invocation runs every
  other check. All 11 gate-report tests passed.

- **P5.6 candidate dimension gate.** `run-851v9bh_/` ran at
  `46fa3de` with 2 executed writer cases and 24 executed verifier cases
  with zero failures or skips. Nether and End each matched all 1,000
  fresh FULL pairs and the three occupied 32×32 photographs, including
  the return translation. Both JVM lifetimes passed. Scoped summary:
  `GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: ACCEPTED`.

- **D40 exact native predecessor walk.** In `prerelease-d35-native.RWXVK2O4/logicalNamedChartWalkingProgression/`,
  the bounded fixture traveled to each predecessor, walked four native
  quarter-block steps on separate ticks and reached exact whole X.
  It covered 2^31, the dense-to-radix carry at 2^4096 and the agreed
  named-chart walk at TREE(3). Each then crossed the automatic rebase
  threshold and retained the exact position. The selected case and
  required boot passed with JVM exit 0. Concrete numeric entry into the
  named chart is deferred under D40.

- **D35 cold linked portal.** `prerelease-d35-native.RWXVK2O4/`
  reached the Nether but the fixture mistook an observation after landing
  for a requirement to keep all nine safety columns resident. The
  rerun `prerelease-cold-arrival.n02lt4uQ/` reports residency separately and verifies ignition,
  exact fractional arrival in both directions, safe standing space and
  durable player records. All nine observed safety columns were cold
  before the native request. Outbound arrival took 49,228 ms after dwell
  in this bounded fixture. Boot and the selected case passed, JVM exit 0.

- **Prerelease M1 route-probe repair.** `run-q1kz9n8u/M1.log` found a stale
  reflection call in the batch rollback test. The identity-aware route
  helper accepts a third coordinate identity argument. The test now
  calls the production helper directly with the legacy identity and retains
  its publication, routing and rollback assertions. All 19 SKY roof index
  tests passed in `prerelease-storage-fix.aq2qME2f/` under Java 17.

- **D41 publication checkpoint.** Kyoki approved publishing the 5.7.8
  prerelease from the existing test evidence. The earlier combined gate
  recorded a stale test reflection failure in `run-q1kz9n8u/M1.log`.
  The focused correction passed all 19 SKY roof index tests. The original
  run and its queued rerun were stopped at Kyoki's direction. The combined
  prerelease gate remains incomplete, and P5.8 is deferred under D39.

### 2026-12-20 Phase 5 restart

- D42 and D43 regressions reproduced at 87b02d2. The full gate selected the v1 timing
  exception and the old playtest counted as acceptance for a new build. See
  `build/gates/phase5/restart/{policy-red,review-red}.log`. The runner now selects
  the release target and requires both Phase 5 reviews. The 46 Python tests pass.

- P5.1 `teleportCommandDispatch` reproduced a successful Brigadier result for a
  rejected `/unbound tp 0 60000 0` in a short fixture where physical Y608 is unavailable.
  The dispatcher returned 1 regardless of immediate failure. It now returns 0 for
  completed refusals and retains asynchronous acceptance for remote travel. Native
  dispatch, exact travel, nearby save, recovery and boot passed, 113 filtered cases
  excluded. Evidence in `build/gates/phase5/restart/dispatch-{red,green}/executed.xml`.
  This checks refusal semantics. The real tall preset can represent this destination.

- P5.1 vanilla `/tp 0 60000 0` placed the native player at physical Y60000.
  Vanilla validates the wider world limits before creating a ticket, while UNBOUND
  needs a bounded pose before capture or save. Keep native argument resolution,
  then select the remote frame through the existing player travel transaction.
  In `build/gates/phase5/restart/vanilla-{red,green}/executed.xml` the new test
  went from failure to exact (0.5, 60000, 0.5) arrival. Dispatch and boot also
  passed. A same-tick login tried to recover an in-progress journey and logged
  a busy refusal. The original journey finished successfully.

- P5.1 creative flight. In `build/gates/phase5/travel-replay-ek57ttab/` the
  first run reported Y60000, lost flight in limbo and fell below physical Y−1400.
  The run was stopped before the native relative command. The initial fixture
  started on a floor, so this alone cannot isolate the exact tick that lost flight.
  A native packet test at `build/gates/phase5/restart/flight-red/executed.xml`
  recorded both respawns with neither flight update. In 1.20.1 teleport creates a
  replacement client player, and creative mode alone does not set flying. Park
  airborne players above the barrier and resend the existing flight flag before
  positioning. The packet, destination, dispatch and boot checks then passed in
  `flight-green/executed.xml`. The integrated replay now stages in the air.
  Do not set flight in the test after dispatch, which would conceal the defect.
- P5.1 same-tick JOIN. The login callback used to replay a pending journey that
  already had an active owner. Leave that owner in control until its completion
  handler runs. `restart/login-recovery/executed.xml` records six real cases
  including injected recovery and no duplicate login replay for the vertical job.

- P5.1 integrated flight replay. In `build/gates/phase5/travel-replay-ho7c1j_q/`
  both commands passed and 400 ticks of exploration took 20 seconds. The 8/8
  world took 44.18 seconds to reach the airborne pre-command stage. Spawn tick
  intervals included an overload warning of 273 ticks. Travel took 4.68 seconds
  with up to 2.149 seconds of work in one tick. Do not infer smooth transitions
  from steady gameplay. `restart/login-recovery/dump-1.txt` also samples the
  server thread serializing old chunks in RebaseEngine.drain on a separate fixture.
- P5.9 gate coverage. Combined reports could mask an omitted restart lifetime,
  and six D35 native selectors had no combined gate check. Require executed
  reports from both compact lifetimes and use isolated portal and sky saves.
  Python checks include filtered skips, missing stages and broken tick sequences.

- P5.4 scheduled fire. `build/gates/phase5/run-v7td4pax/` began at 18a4bbe.
  All six writer cases passed and one of 51 verifier cases failed, the east
  wool's scheduled ignition assertion. That invalidates the whole shared native
  prerequisite. The unmodified isolated case passed in `restart/fire-single/`.
  The original failure did not log entity readiness, so the precise cause is
  unproven. ServerWorld.isTickingFutureReady requires both a loaded entity
  manager and a ticking chunk future. Require both before placing the source
  and at the deadline. Keep the original timing, age and next-tick assertions.
  `restart/fire-reopen/` and `run-yvuz77d7/` passed across two JVMs. The
  subsequent P5.8 baseline uses this test-only correction. Rerun the combined
  gate on a single revision for acceptance.

- P5.8 first D34 baseline on 49feac1. The combined gate in
  `build/gates/phase5/run-v7td4pax/` failed 9/7/0. The server pair in
  `vanilla-parity-z2fzp180/` acknowledged 6,912 grants including warmups.
  Vanilla exited on signal 9 after the finish grant. Both writers still
  report complete=false. Cause unknown. Keep the saves and raw observations
  for diagnosis only. Never merge these partial files into a passing matrix.
  All 16 generation groups had excess p95 RSS. Normal 8/5 contiguous median
  was 531.27 vs 49.70 ms, CPU 123.60 vs 15.82 seconds over 200 pairs.
  Neither reload nor rendered work ran. Start again with fresh lifetimes.

- P5.8 second full gate at 2014049. `build/gates/phase5/run-jrxfhuv_/`
  passed all machine checks except P5.8. See `observations.jsonl` and
  `memory.events-after`. The session cgroup OOM kill count went from zero
  to one as the logical writer disappeared during Normal 8/5 cold in
  `vanilla-parity-6ahwlr4w/`. The last observation had 795020 KiB available,
  no swap and about 5.5 GiB RSS across both servers. Keep the whole 3 GiB
  maximum for each peer. Repeating the default heap growth on this host
  risks another kill. Do not stitch runs together or grade a diagnostic.

- P5.8 memory diagnostics after fccccca. In `vanilla-parity-wkgg_ofm/`
  both short server lifetimes passed using 3 GiB maxima and a 1536 MiB
  Shenandoah soft target. The first rendered UNBOUND request ended with
  another cgroup OOM kill. An 896 MiB target with faster heap uncommit
  still hit the new reserve in `client-memory-arpz59nu/`. A diagnostic
  logging option was incorrectly included in the expected memory policy
  in `client-memory-go1t31h5/`. The launcher rejected it before measuring.
  The matched G1 trial in `client-memory-smzl7xih/` lasted longer but
  exhausted the reserve during the first rendered Normal 8/5 warmup too.
  Both guarded runs retired their peers with no further OOM kills. Never
  treat a guarded exit as a successful run. Keep full workloads, real
  watched columns and both independent JVMs. No host settings changed.

- P5.8 G1 run at 292ed3c, `build/gates/phase5/vanilla-parity-bvj2blon/`.
  Both server writers saved and exited 0. No source drift. The generation
  validator accepted 3,200 measured pairs across 16 groups. Every group
  exceeded the RSS limit. Normal 8/5 contiguous median 594.35 / 56.78 ms,
  CPU 288.21 / 32.32 s and p95 resident memory 1250 / 904 MiB. The guard
  aborted reload after 72 complete pairs. Available memory less reclaimable
  slab fell to 312752 KiB. Neither rendered lifetime ran. Do not use the
  generation-only result as complete D34 evidence.

- P5.1 integrated server pauses. The original command replay in
  `travel-replay-ho7c1j_q/` failed the new automatic-pause check twice
  between command dispatch and arrival. MinecraftClient.joinWorld forces
  one render with a pausing progress screen before DownloadingTerrainScreen.
  IntegratedServer.tick saves all dimensions on that transition. The
  diagnostic recording in `tps-wo95g3yt/` also caught 784 and 194 ms waits
  in RebaseEngine.drain. This separate wait must not be fixed by deleting
  save barriers. The guard stopped this recording during exploration.
  With the join-screen change `tps-o9rsipbp/` and `tps-amu5jvb8/` reached
  flight completion but were stopped during shutdown. The two 1536 MiB
  diagnostic replays `tps-dwasfw7o/` and `tps-ud2fgb2b/` including one JFR
  capture both saved and exited 0 with both commands, no automatic pause,
  and 212 blocks of flight at 20 TPS. Transfers still took 10.18 and 12.35 s.
  The latter sampled PlayerEntity.updatePose waiting on collision chunks
  while parked and another 766 ms chunk save wait. These smaller diagnostic
  heaps cannot establish D34 or a comparative speedup.

- P5.1 temporary window. In `restart/parking-red/` the native vertical
  command subscribed the parked player to a chunk five chunks away on
  the empty barrier plane. A view refresh to 12 reproduced this. Apply
  the minimum native radius only to limbo before admission. The adjacent
  origin is still watched. `restart/parking-green/` ran four actual cases
  and boot, including flight packets and injected rollback. The integrated
  `tps-qmksnvli/` replay exited 0. At 1536 MiB its 6.75 s transfer averaged
  20 TPS but two ticks took 2218 and 1738 ms. Never infer a smooth crossing
  from catch-up ticks or reduce the view in the measured game worlds.

- P5.1 old-frame save wait. The in-Gradle native suite `restart/writes-native/`
  exited 137 during the round trip. The cgroup OOM counter increased again.
  With the build process retired, a fresh 2 GiB diagnostic server in
  `native-drain-4ojf4clk/` completed all seven requested methods and boot.
  This includes fault injection at each journal boundary, occupied checksum,
  vertical falling, connected commands and travel rollback. No hard-crash
  check is implied. The queued writes now finish between ticks before the
  two original synchronous durability barriers. In `tps-05qsqe1_/`, travel
  took 6.45 seconds at 19.99 TPS, with 1491 and 640 ms ticks. Startup still
  had an 11 s tick. Do not remove durability barriers to improve that number.

- P5.1 crash regression after the new drain. In `native-recovery-rx8tpjk4/`
  the writer halted at the requested drained boundary and startup chose
  the old frame. The verifier immediately tested the parked player's world
  inside the connection tick. FrameEvents defers JOIN until the end of
  that tick to avoid a second registration in the old world. Check after
  exactly one tick, require the durable return and in-memory claim to be
  gone, and retain the exact player, inventory, snapshot and subsequent
  rebase assertions. Never call recovery manually in the test.
  In `native-recovery-rb3f5rd2/`, all ten named halts logged the requested
  boundary and exited 137. Ten independent 2 GiB verifiers executed
  killRecover and exited 0. This checks crash recovery separately from P5.8.

- P5.1 and P5.9 standalone server runner. Gradle and Minecraft together
  exhausted host memory in `restart/writes-native/`. The first split-launch
  prototype put the runtime inside the filtered report directory. The
  recursive reader falsely accepted an excluded method from raw XML in
  `restart/standalone-raw-red.log`. Keep the runtime and raw reports in a
  sibling directory and the filtered reports alone in the checker's input.
  The regression checks the real reader, including its missing-test result.
  A failed export or memory abort must fail the run even if XML exists.

- P5.8 at 487c369. The full guarded run `run-y231sw0e/` passed all
  15 other machine checks, including both combined servers and all nine
  D35 lifetimes. In `vanilla-parity-67x85jep/` both sides returned 200
  measured Normal 8/5 cold pairs and 200 contiguous pairs. Contiguous
  median was 594.8 vs 56.5 ms, p95 742.5 vs 112.0 and mean 592.0 vs
  64.0. The reserve reached 313204 KiB during the first Amplified warmup.
  Both JVMs retired with complete=false and no additional cgroup OOM
  kill. Retain the incomplete results. Do not splice these samples or
  count either writer as complete. Prioritize contiguous generation timing.

- 2026-12-21 · P5.3 D45. The original surface scan drew the island at Y 201
  over a ground chart capped at 200 (`run-ftsw5ut3/`, logicalAnchorsWrite).
  Filtering icons alone cannot fix pixel sampling. Check the actual filled
  map at both edges and check the restored colors in a fresh process.
  The two server runs in `run-uprb1jkl/` passed after clipping the scan.
- 2026-12-21 · P5.3 D45. `travel-replay-ttypkxti/` passed flight but
  timed out at map step 1. Three integrated save-and-pause events followed
  the flight. Do not restore automatic pause before the end of the replay
  or use the default pausing Screen for a held map. Require separate map
  evidence and reject pauses even if both reports exist. See
  `restart/map-stage/{receipt-red,pause-red,pause-green}.log`.
- 2026-12-21 · P5.1/P5.3. The 1536 MiB Sodium/Iris diagnostic
  `package-_0moufv9/` reported 400 exploration ticks but a lighting
  worker ran out of Java heap before flight finished. The server then
  waited for a chunk in filled map inventoryTick at step 1. Stopped that
  failed disposable client. See `restart/map-stage/package-first-stack.log`.
  Reject worker failures even with a flight report. The 1536 MiB path
  remains unverified. Keep the matched 3 GiB policy for the full benchmark.

- 2026-12-21 · P5.8 at 842dfc9. In `vanilla-parity-z5j2lxof/` the
  inactive JVM was no longer verifiably stopped during grant 6637,
  End contiguous 12/12 sample 78. See `server-write/requests.json`
  through grant 6636, `validation-failure.json` and both incomplete raw
  reports. There were 3,062 matched observations before the failure,
  with 15 other machine checks passing in `run-sbf6p7rx/`. Do not
  splice the last group or waive isolation. Rerun all four lifetimes.

- 2026-12-22 · P5.8 at 03153ca. The 3 GiB vanilla control exhausted its
  heap at Normal 8/5 reload after 164 measured pairs in
  `vanilla-parity-8f7uc293/`. Both render phases remain unmeasured.
  The 3,200 generation pairs validated. See `docs/phase5-resume.md`.
  `reload-probe-w6_8gixf/` reproduced the heap failure with 67,981
  queued storage results at request 160. Do not rely on automatic
  background writes during peer suspension. Wait for both peers' writes
  on matching reload boundaries. Retain the elapsed time in the batch.
  `reload-probe-i3_25te8/` passed the full Normal 8/5 vanilla group.
  `reload-pair-7jcbsmpy/` passed 16 warmup and 16 measured paired
  reloads with both waits recorded and no generation. Neither diagnostic
  substitutes for a fresh full gate.

- **P5.8 rendered memory and adjacent timing remain open.** Normal 12/12
  client warmup in `client-memory-32suw2o8/` stopped with 314,676 KiB
  available after subtracting reclaimable slab. Keep the memory guard.
  In `vanilla-parity-w66dtwyq/`, indexing island groups alone left the
  contiguous median at 561.85 ms. Ore owners were still being rebuilt
  repeatedly. Packing the writes in the same cache budget brought the
  median to 243.92 ms in `vanilla-parity-oxdb5zfe/`, still 192.60 ms
  above vanilla. See `docs/phase5-resume.md` for the controls and
  `restart/time-focus/{cache-red,ore-red}.log` for the initial test builds.
  Do not count the short server runs as release evidence.

- **P5.8 / P5.6 worker isolation.** Reject the parallel variants in
  `vanilla-parity-odfzy4de/` and `vanilla-parity-n3mepdue/`. The latter
  matched 56 Normal chunks but `run-k8kxy5xn/` failed Nether pair 40 in
  sections, heightmaps and fluid ticks. The verifier also logged missing
  SKY boundary errors and stalled during shutdown. After collecting the
  failure XML and two thread dumps, we terminated that disposable server.
  ForkJoinTask.invokeAll let a waiting worker run unrelated generation
  with its current frame and recursion guard. The two-worker regression
  reproduced that leak in `restart/time-focus/band-isolation-red-junit/`.
  Do not join arbitrary worker tasks inside a generation scope. Claim
  private work once, finish every claimed build and only then replay writes.
  All 61 focused tests and P5.6 (`run-cwpe4sa5/`) passed with that change.
- **Ore test order.** Running OreContributionTest first exposed missing
  registry bootstrap in `restart/time-focus/compact-red.log`. The fixture
  now initializes Minecraft independently. The former format then failed
  only the tighter size check in `compact-only-red.log`.

- **P5.8 adjacent retest at 580a070.** `vanilla-parity-ckqiqbva/`
  completed 1,600 pairs and 1,600 saved reload pairs. Normal 8/5 median
  was 72.75 ms over vanilla. The single-profile result did not repeat.
  Both End settings passed timing. CPU and RSS missed in all groups.
  Treat the server subset as diagnostic. See `docs/phase5-resume.md`.
  Nether profiling in `timing-profile-869d0b1j/` placed all 425 sampled
  reload worker stacks in the native lighting batch.

- **P5.8 Nether light map cache rejected.** An extra 2,048-entry direct
  lookup on native worker maps passed all 94 focused tests. On the
  40-pair Nether 8/5 route the generation median went from 255.87 ms
  (`vanilla-parity-481c_f3v/`) to 273.79 ms (`vanilla-parity-u8h1ae4p/`).
  Reload median went from 126.10 ms to 131.06 ms and generation CPU
  rose from 21.76 s to 29.37 s. Removed the experimental hooks.
  A hot hash lookup alone does not establish a cache benefit.

- **P5.1 travel latency remains open at d0c53d2.** The packaged
  `package-ism6k4_3/` run passed commands, maps and 20 TPS flight while
  taking 6.60 s for travel, up from 3.93 s. In the separate instrumented
  `package-hytsts_s/` run, playerTick reached a blocking getChunk through
  updateSubmergedInWaterState during parking. The observed waits alone do
  not explain the 5.62 s worst profiled tick. Do not conflate arrival
  correctness or post-arrival TPS with transition latency.

- **P5.1 cold parking at 350ffa5.** The server sampler in
  `package-mp65x3ef/server.sample` captured 241 samples on the player
  eye-fluid path waiting for terrain during travel. Exercising a real
  player tick immediately after /tp in `native-drain-082g7i8p/` forced
  a previously missing parking chunk. Reducing view distance alone
  leaves this synchronous load in place. Test a cold world explicitly.

- **P5.1 movement also loads parking terrain.** At 23f759a
  `package-ziot3qtv/` the longest travel tick work fell to 600 ms but
  the longest tick interval reached 3,648 ms. In `package-l1z6vjdp/`
  movement after confirmation entered Entity.move and blocked loading
  chunks. The native reproduction `native-drain-vlkh8ltx/` observed
  forced=false for tick and forced=true for move. Always compare actual
  inter-tick intervals and elapsed time alongside tick work.

- **P5.1 parking biome wait and lighting OOM at 259a9d1.**
  `package-hu4fa2ch/` passed the replay in 8.15 s travel with a 2.17 s
  maximum tick interval. In `package-waqxjieh/` location advancement
  evaluation blocked on BIOMES. The sampled run failed with a 3 GiB
  Java heap exhaustion cloning a light storage map at shutdown.
  Do not count this replay as passed. A check for FULL alone missed
  the biome wait in `native-drain-nru95shb/`. A native advancement
  listener caught it in `native-drain-0ehfz4tx/`.

- **P5.1 transfer time remains open at c0aa94b.** Two fresh production
  clients (`package-5lvt_rfc/` and `package-s8w48fj1/`) averaged almost
  20 TPS during travel but needed 7.27 and 7.70 seconds to arrive.
  Worst intervals still reached 595 and 736 ms. Preserve the old-frame
  save barrier while investigating the remaining latency. Keep reporting
  wall time alongside TPS and maximum intervals.

- **P5.8 Nether BLOCK reconciliation.** The first fixture needed
  registry bootstrap. After correction `restart/time-focus/block/lava-native-red-junit/`
  counted 31,232 updates for unchanged lava. The first optimization
  improved reloads but increased generation CPU to 31.88 s in
  `vanilla-parity-pf0es4w4/`. The separate profile `timing-profile-yy1ns2_b/`
  counted 2,370,691 magma visits against 673,909 lava visits. New
  dark recovery tests counted 8,192 operations, then 8,191 for lava
  until the source directions accounted for adjacent emitters.
  `vanilla-parity-5_pemwfy/` reduced typical times but p95 was still
  427.92 ms versus vanilla 128.52 ms. Do not infer D34 from a local
  work bound or a generation median.

- **P5.6 saved beacon stalled at 9c31c93.** After both dimensions
  completed the three checksum sweeps in `run-o56gmigi/`, admission
  waited at CanonicalBeaconGameTest:53. Stopped the stuck test server
  and retained its failure, thread dumps, `beacon.jfr` and copied
  `beacon-stalled/` under `restart/time-focus/block/`. Three SPAWN
  records claimed light with no current authority. Scratch inspection
  returned them unchanged and lease rejection retried indefinitely.
  The worker restart test failed in `scratch-red-junit/`. Never retry
  an unchanged partial record in place of restoring its lighting.

- **P5.8 contiguous timings still miss D34 at b2d99d8.** In
  `vanilla-parity-cchgau22/`, six of eight groups missed timing and
  all eight used more CPU and memory. In Nether profile
  `timing-profile-3_d55m9a/`, 58 of 148 reload worker samples went
  through the second light-source search. The settled magma section
  in `restart/time-focus/block/source-scan-red-junit/` took 8,192 reads
  for 4,096 blocks. Do not assume checking fewer emitters eliminates
  the expense of looking them up.

- **P5.8 one scan alone was slower on the matched Nether route.**
  `vanilla-parity-eb_od1f4/` had a 209 ms generation median and 58 ms
  reload versus the earlier 194 and 54 ms. Palette reads still dominated
  the scan. Row filtering in `vanilla-parity-n9x3_e2o/` improved the
  sample to 188 and 38 ms but still missed all generation timing limits.
  Keep the paired comparison alongside the local read-count regression.

- **P5.8 unanimous ore biome checks discarded after 50043ed.** The
  registry shortcut passed 51 tests including join handling, but the
  Nether diagnostic `vanilla-parity-i01w6nkw/` took 203 ms median,
  494 ms p95 and 28.2 CPU seconds for 40 samples. In separate 200-request
  JFR runs, median and CPU increased in both Normal (116 to 122 ms,
  66.87 to 83.54 s) and Nether (202 to 207 ms, 108.69 to 115.89 s).
  Normal ore-biome samples fell from 299 to 90 while Nether stayed at
  472 to 474. See `timing-profile-{3bb186qc,ejypmf1_,irdvsa3g,q4xw_6vl}/`
  and `restart/time-focus/ore-filter/discarded.patch`. Do not ship this
  shortcut on the strength of fewer biome calls.

- **P5.8 timing varied despite less allocation.** In
  `restart/time-focus/addresses/red-junit/` both allocation tests failed
  before reuse. Afterward the 200-request Nether JFR estimate dropped
  from 25,025 to 12,052 MiB allocated, but the separate 40-pair
  `vanilla-parity-mlmns81u/` generation time rose to 196 ms median
  and 402 ms p95. The weights-only trial `vanilla-parity-s98oepux/`
  had 183 and 397 ms respectively. Do not treat sampled allocation as
  resident memory or the isolated sampler speed as generation parity.
- **P5.8 light publication copied the full window.** One edit allocated
  789,224 bytes in `restart/time-focus/block/shards-red-junit/`.
  In `timing-profile-s7wbrhsi/`, 998 large light-table allocations
  accounted for about 640 MiB. Sharing columns removed these large
  copies in `timing-profile-s8y_fs3v/`. Nether reload still took 42 ms
  median versus 1.21 ms vanilla in `vanilla-parity-lnzrvmcw/`. Do not
  extrapolate from the Normal trace to restart speed or a matrix pass.
- **Discarded voxel comparison `voxel-comparison-zv4oqd8a/`.** The
  throwaway launcher retained a Nether argument while issuing Normal
  requests. Stopped before the first sample. Match the profile in the
  actual Java argument list to the request key before comparing output.
- **P5.8 contiguous diagnostic 0729c6c.** Shared light columns reduced
  the p95 RSS gap in all eight groups, but all still exceeded CPU and
  RSS ceilings. `vanilla-parity-ywixuu7q/` shows Normal 8/5 median
  +59.09 ms alongside p95 +179.65 ms. Do not drop multi-column requests
  or use median alone. See the complete group table in the restart log.
- **P5.8 overlapping owners.** The first pending recipe stalled eight
  independent owners in `restart/time-focus/neighborhood/red-junit/`.
  Deferring the wait cut recorded recipe parks in the Normal trace from
  1,667 to 239 ms, but 1,503 ms remained in CARVERS waits
  (`timing-profile-j7im5epz/`). The biome control used 32,768 exact
  seed derivations in `jitter/red-junit/`. Pruning reduced work but
  Normal median rose in the isolated trial. Do not treat fewer calls
  or summed overlapping waits as end-to-end latency reductions.
- **P5.8 at f431d48.** All six three-column medians fell, but only
  two of eight groups met all timing limits in `vanilla-parity-u6nyosev/`.
  Every p95 RSS gap increased compared with `vanilla-parity-ywixuu7q/`.
  Keep both matched reports and do not claim memory parity or assume
  a cause from the between-run difference.
- **P5.10–P5.13 scope and stale evidence.** Before D46–D49 the gate
  runner had no corresponding checks and accepted a previous summary
  with no individual check results in a test fixture with both review
  records. See `restart/requirements/tests-red.log`. The new checks
  are TODO and block completion. Never infer numerical continuity from
  TreeAddress's offset-only residues, general enrollment from preset
  bootstrap, or exact paste from an export that copies a file path.
- **P5.8 packaged stalls at 28cac51.** Compared with `package-i1y2ip4e/`,
  `package-5djxizd4/` showed a longer single spawn interval (6.20 to
  7.12 s) and travel interval (558 to 890 ms). Flight work p95 improved.
  Average travel TPS still rounds to 20. Retain intervals, profile the
  server thread during both transitions and repeat before attributing
  the difference to a particular change.
- **P5.1/P5.8 first player tick.** In `package-mg9b_bk1/` at 9d5533e,
  spawn blocked on a pose scan and travel blocked on a fluid read.
  `native-drain-wz1ub34z/test.xml` observed zero of four FULL chunks
  at the return packet. At fc4ac5b all four were ready, but the sampled
  `package-98_eq4gu/` still stalled for a 3,988 ms interval at spawn and
  regressed to 2,996 ms during travel (15.003 TPS). The former waited in
  getPosWithYOffset reading the previous floor, the latter in fluid and
  suffocation reads. `native-drain-4a74d2pv/` confirmed stale support
  at the destination. Check both the saved physical contact and the
  handoff to player tickets. Packet readiness alone cannot prove either.
- **P5.8 private ore host sampling.** The extracted native read, section
  write and freeze path in `restart/time-focus/ore-writes/initial.java`
  failed `red-junit/` with 12,288 samples for 4,096 writes. Reuse brought
  that to 4,096 but the 40-pair Nether run `vanilla-parity-qgh_i4uv/`
  still missed all D34 generation limits. Median reload also increased
  from 38.03 to 40.06 ms compared with `vanilla-parity-v86cgpyz/`.
  Do not extrapolate from the synthetic read count to end-to-end parity.
- **P5.8 height scan at f8f7e6a.** The scalar fixture performed 89,977
  predicate checks in `restart/time-focus/ore-writes/floor-red-junit/`.
  Skipping proven air cut checks to 18,297, but `vanilla-parity-lpg1jz9y/`
  regressed from 167 to 196 ms median and from 19.53 to 28.65 CPU seconds
  against `vanilla-parity-qgh_i4uv/`. The longer UNBOUND-only JFR
  comparison went the other way. Keep both and repeat the matched
  200-pair workload before claiming a speedup.
- **P5.8 / P5.6 at f8f7e6a.** The standalone 200-pair Nether run
  `vanilla-parity-s3ftngyl/` missed all three timings, CPU and RSS.
  Do not compare its first group to a later group of a multigroup JVM
  as evidence of an optimization. The dimension suite `run-o8riigyd/`
  failed genAmplifiedUpperNativeMobSpawns with no admitted monsters
  despite passing the Nether and End comparisons. Retain the failure
  and investigate the native selection inputs before rerunning.
- **P5.6 random admissions.** The 32-seed diagnostic failed on six
  sequences on both the earlier and current production code, with
  identical recorded inputs and outputs in `restart/time-focus/sky-spawn/`.
  A single unrecorded stream cannot distinguish a natural miss from a
  regression. Compare all fixed sequences with their original results
  and preserve native lighting, group, altitude and world checks.
- **P5.8 selection at 970f2a8.** Standalone 200-pair controls
  `3c77k34b` and `t94q6vc5` both beat `s3ftngyl` in generation median,
  p95, mean and CPU. Retired the height skip despite lower local
  probe counts. The ore-write control still missed every generation
  timing, CPU and RSS. Four native stage entry counts doubled. Resolve
  reentrant hook order versus actual dispatches before relying on
  those counts. See `restart/time-focus/ore-writes/isolated-analysis.txt`.
  The first selected Java suite exited 137 in `selected.log`. Discard
  old XML and rerun all tests, as in `selected-small.log`.
- **P5.8 packaged replay at 11cbcc8.** In `package-mq1yhct7/` memory
  reserve fell to 326,132 KiB and the guard stopped the 3 GiB client
  at map step 0. Travel completed with a 964 ms spawn interval.
  `package-tdmx30_2/` passed on a 1,280 MiB heap but had a 414 ms
  post-transfer and 371 ms flight interval. Preserve both. Never use
  the smaller heap to claim matched parity.
- **P5.8 biome jitter and light writer diagnostics.** The first jitter
  shutdown logger in `jitter-probe-v21j_540/` lost the counters. Use the
  per-thread files in `jitter-probe-esdcz1rc/`. Both 200-pair Nether
  comparisons (`vanilla-parity-7_isqylq/` and `vanilla-parity-kdr5nhkj/`)
  missed generation median, p95, mean, CPU and RSS. Reducing adjacent
  light table reads to 27 did not close the gap. The second p95 gap
  grew to 143.38 ms and UNBOUND p95 RSS rose 122.05 MiB. Keep peer
  measurements together. Do not infer parity from cache hits, lower
  standalone timings or zero regeneration calls during reload.
- **P5.8 resource diagnostics at 2c36368.** The 320 MiB reserve stopped
  `vanilla-parity-jn78utqm/` after the Normal group at 216,736 KiB and
  `vanilla-parity-u5cu6lk4/` before usable End pairs at 296,728 KiB.
  Keep both failed archives. Amplified `vanilla-parity-yqq5fl9p/`
  completed but missed p95, mean, CPU and RSS. The standalone light
  callback probe in `restart/time-focus/resources/red-junit/` measured
  zero bytes on warmed writes despite the real reload JFR samples.
  Do not infer a callback fix or force one from the isolated test.
- **P5.8 queue memory at 699d5a5.** Amplified `vanilla-parity-xnr6oecx/`
  stopped at 325,684 KiB after 200 generation pairs. The paired median
  and mean gaps grew, and UNBOUND p95 RSS rose from 1056.79 to 1174.86
  MiB. Separate `timing-profile-km3mgo4s/` also recorded higher generation
  RSS despite lower sampled churn and shorter total GC pauses. Retest
  memory and throughput together. Keep the reserve and every peer result.
- **P5.8 D53 strict memory boundary.** The previous release evaluator
  accepted a p95 RSS tie in all 16 groups. See the red and green results
  in `restart/time-focus/resources/rss-{red,green}.log`. Preserve a
  zero-byte delta as an explicit failure. Compare the raw bytes before
  display rounding. CPU and I/O equality still satisfy their limits.
- **P5.8 dark layers and restart.** Live heap fell 83.43 MiB but
  isolated p95 RSS rose 21.39 MiB. In `vanilla-parity-jy58diny/` the
  reserve stopped both peers during startup. Keep the reserve. The old
  and new builds agree per lifetime, yet the pinned reload changed SKY
  in 178 columns and BLOCK in 45. See `pinned-layers-fq3blap6/`. Include
  island floors and the full neighbor halo in follow-up checks.
- **P5.8 batch diagnostics.** The first classpath overlay in
  `array-probe-9hghe8_j/` produced no heap records. Replace the full
  gametest classpath group in the temporary diagnostic copy and check
  sample counts. The initial Java selector expanded to 910 tests and
  failed its local 272-count assertion. Verify identities against XML
  before interpreting a count discrepancy. Keep forced GC, heap walks,
  palette extraction and JNI diagnostics outside acceptance workloads.
- **P5.8 D55 reserve.** The previous 320 MiB limit was disabled
  outside low-memory mode. Both modes accepted simulated pressure in
  `restart/time-focus/resources/zig/reserve-red.log`. Never use the GC
  option as the switch for host protection. The Linux supervisor also
  covers builds and worker shutdown. Preserve failed runs and allow
  extra room for sampling and unrelated applications.
- **P5.8 palette guards.** The initial class comparison did not compile.
  The first constructor selector matched one of three constructors,
  caught by the required injection count. Keep the wildcard and require
  all three. See `restart/time-focus/resources/zig/guard-injection-junit/`.
  The interrupted full job left old XML in the output directory. Check
  successful completion and identities in the dedicated replay archive.
  Even after the heap reduction, `vanilla-parity-113btreq/` missed p95
  RSS by 342.812 MiB. Keep timing and resource gates open.
- **P5.6 D30 independent island lighting.** The initial source sweep
  respected group floors, but a later native SKY check lit the shaded
  floor to 14. See `floor-red-junit/` and `pinned-layers-25csij1i/`.
  Test both queue directions and sparse propagation. Equalize the
  neighboring FULL column set before comparing settled light. Preserve
  the separate first-arrival differences. The D55 preflight refused
  the paired post-fix launch. The previous performance result cannot
  certify this build.
- **P5.8 metadata retention.** The initial test tried to call the
  package-private PaletteResizeListener interface directly. Use the
  real PalettedContainer listener. A raw four-bit-only capture differed
  by one section in two fresh runs. Compare decoded complete streams
  before drawing conclusions about changes to world content. See
  `metadata-voxel-ttj1pfih/`. Isolated p95 rose by 9.34 ms despite
  lower heap use. Keep the matched timing and RAM gates open.
- **P5.8 feature change recording.** The 4,096-entry repeated-state
  test reported 65,648 estimated bytes with the old representation.
  The primitive ordered buffer and the separate map-backed encoder
  each passed 53 focused tests. Only the first received FULL stream
  comparison and a forced-GC walk. Its 12.95 MiB live heap saving did
  not translate into a repeatable p95 RSS gain. Both experiments are
  reverted. Keep the test reports and patches in
  `restart/time-focus/resources/zig/`. See the
  [eight isolated runs](docs/phase5-performance-priorities.md#rejected-feature-change-formats).
- **P5.8 diagnostics.** An early reload summary expected write-drain
  timing on every row. Only the 13 barriers have that field. They
  are outside the FULL timer. The first local two-sided heap-walk
  launcher had an indentation error before startup. The initial Zig
  dictionary build used unsupported array repetition. The corrected
  version initializes the fixed buffers with `@splat`. Use the
  collision fixture as well as real captures before judging the format.
- **P5.8 section dictionaries.** The decoder retained 256 words for
  two distinct values in `restart/time-focus/resources/zig/words-red-junit/`.
  The first implementation failed compilation because Yarn exposes the
  Data class but its constructor was still package-private. The access
  widener now exposes that one constructor. The 39 focused cases and
  two 216-column comparisons passed. The old 195 first-arrival light
  differences persist in `words-voxel-v8j8hi_e/`. Keep actual p95 RSS
  separate from the [live heap comparison](docs/phase5-performance-priorities.md#in-game-section-dictionary).
- **P5.8 extra test dimensions.** A diagnostic resource copy without
  the 69 extra definitions failed at GameTest datapack bootstrap in
  `isolated-worlds-339yt3v3/`. The loader explicitly requires
  `data/unbound/dimension/overworld.json`. Retain that file and check
  the actual world count, including worlds supplied by the preset.
  A reduced resource copy is diagnostic only. Keep the standard gate.
- **P5.8 paired RSS remains high at a183f95.** The 30.39 MiB live
  heap decrease did not establish a lower process p95. The standard
  `vanilla-parity-jzfyo8e8/` server subset missed p95 RSS by 378.08 MiB
  and still missed CPU, mean and p95 generation. The full validator
  expects the entire matrix and rejects the filtered grant order.
  All 864 individual grants matched the diagnostic plan. Keep both
  observations. See the [paired replay](docs/phase5-performance-priorities.md#standard-paired-amplified-replay-at-a183f95).
- **P5.8 raw and biome cache ceilings.** The disposable 128-entry
  variant in `entry-probe-462mtpfe/` kept 1.80 MiB more live heap
  than `words-heap-cdiutz2c/` with no reduction in repeated noise
  calls. None of the ten slowest paired requests revisited private
  noise addresses. Keep both production ceilings at 64. See the
  [breakdown](docs/phase5-performance-priorities.md#repeated-private-work-and-transient-allocations).
- **P5.8 packaged palette startup.** The Java suite passed but the
  production JAR in `package-tapbyo_s/` crashed at level creation.
  Loom resolved the constructor wildcard to just one overload, and
  the required redirect reported 1/3. Use all three pinned constructor
  descriptors and retain the required count. The archived JAR fails
  `python3 scripts/checks.py palette-refmap` with its path supplied.
  The rebuilt JAR passed both reference map checks and the 14 focused
  copy, storage and guard tests in `restart/playtest/fix-junit/`.
  Always replay the packaged client before handing it over.
- **P5.8 interactive setup at 8/8.** In `package-jy36u7_1/` the
  player traveled, but the server stopped advancing during the first
  platform writes. Two thread snapshots 15 seconds apart showed
  `ReviewClient.prepare` waiting in a synchronous chunk request on the
  teleport completion stack. The client never issued its readiness
  receipt. Stopped only that disposable process after termination did
  not finish. Retain `restart/playtest/human-startup.txt` and
  `human-stalled.txt`. Let the completion return, then on a later tick
  check the actual destination and poll the 3 by 3 neighborhood for
  FULL chunks without blocking. Never infer readiness from FPS.
- **D55 interactive restart.** `restart/playtest/human2.log` records
  a refusal before Java started. For a single interactive client the
  observed replay peak was 2,259.83 MiB RSS and the change in host
  availability was 2,150 MiB. Budget 5,120 MiB for this diagnostic
  (3 GiB heap plus 2 GiB other costs). Preserve the existing additional
  3 GiB admission margin and stop threshold. Do not use this estimate
  for paired jobs. See `human3.log`.
- **P5.8 private ore buffer reuse, December 22.** Four idle buffers
  per generator with a 4,096-entry retention cutoff passed all 13 focused
  tests. In `scratch-voxel-0ta6tjso` all 216 FULL chunks matched each
  reference lifetime separately. The earlier 195 first-arrival versus
  reload lighting differences remained. Amplified 8/5, 200 contiguous
  requests in `words-solo-3gaj2mbr` then `words-solo-m3knr6np` went
  from 113.79/288.73/136.67 ms median/p95/mean to 115.46/324.13/142.65.
  CPU went from 67.65 to 73.33 seconds, p95 RSS from 999.63 to 975.27
  MiB. Reload p95 rose from 215.20 to 220.56 ms. The diagnostic read
  generation resources from reload once and failed. The corrected
  `restart/time-focus/resources/flight60/timings-fixed.log` reports
  reload timing only. Single runs cannot establish cause. Removed the
  candidate and kept `scratch.patch` and `OreScratchTest.java` there.
  Do not promote a pool on cumulative allocation weight alone.
- **D54 native vein generation.** Ordered geometry and random state
  matched Minecraft on 8,320 synthetic placements. Amplified 8/5
  `words-solo-bs8c8_gy` missed every generation timing improvement
  against `words-solo-3gaj2mbr`. See the [diagnostic](docs/phase5-performance-priorities.md#d54-private-ore-vein-trial)
  and `restart/time-focus/resources/flight60/vein-timings.log`.
  Keep this opt-in and out of the production JAR. Do not treat the
  dense grid benchmark or the reduction in sampled RSS as a chunk
  speedup. Measure the Java/native boundary and the remaining work.
- **D57 client memory and pacing.** The first admission for
  `package-4qo_8gjx` was short by 8 MiB, before Java started. Once the
  unchanged 5,120 MiB estimate fit, the client peaked at 2,182.55 MiB.
  The next monitored automated replay budgeted 4,096 MiB for the
  client and 512 MiB of additional headroom based on that evidence.
  See `restart/time-focus/resources/flight60/replay-budget.txt`.
  Both retained D55 separately and stayed above 5,680 MiB available
  after slab. The second G1 policy improved some averages but missed
  stable 60 FPS. Do not treat a peak FPS reading or a successful map
  and teleport replay as a frame pacing pass.
- **P5.8 private sky ore heights, December 22.** A dense local array
  preserved 216 fresh and 216 reload reference streams but missed
  median, p95 and mean generation targets. CPU and p95 RSS also rose
  in this single comparison. Removed the trial. See the [results](docs/phase5-performance-priorities.md#private-sky-ore-heights)
  and `restart/time-focus/resources/ore-geometry/sky-floor.patch`.
  Do not infer time spent from the number of height requests alone.
- **P5.8 tile blending, December 22.** The first span implementation
  slowed Y seam sampling. Direct blending and skipping zero-weight
  faces improved that isolated test but both [server comparisons](docs/phase5-performance-priorities.md#terrain-tile-blending-at-70c04e1)
  lost on median, mean, p95 and CPU. Removed the runtime change. Do
  not equate sampled allocation savings with resident memory savings.
  The first 4,608 MiB restore job was refused before launch. Reduced
  the test worker heap by 320 MiB to 960 MiB and used a 4,288 MiB
  estimate. No server settings, acceptance limits or reserve changed.
  The guarded restore reached a minimum of 6,208 MiB after slab.
- **P5.8 dungeon read hook, December 22.** Removing the hook in a
  disposable resource overlay left substantial compilation work.
  Instrumented p95 RSS rose 188.93 MiB against the unchanged hook.
  See the [JFR comparison](docs/phase5-performance-priorities.md#dungeon-compilation-during-generation).
  Keep the production snapshot read. Do not treat overlapping JVM
  compiler time as time saved on the critical path.

- **2026-12-22 · P5.8 · Aquifer allocation and generation speed.**
  Reusing a private noise holder removed the targeted allocation from
  the guarded path, but Amplified generation p95 rose from 286.55 to
  292.31 ms in the reversed comparison. Control RSS varied by 90.46 MiB.
  Keep the allocation fix. Do not infer a D57 speedup or D53 parity
  from these [standalone runs](docs/phase5-performance-priorities.md#aquifer-barrier-noise-allocation).
  The 195 first-arrival lighting differences also remain reproducible.

- **2026-12-22 · P5.8 · Accumulating notification coverage around the last section.**
  Two new tests exposed repeat visits on alternating faces and a second
  full sweep. A 27-bit union removed the repeats but slowed all three
  Amplified generation timings in both runs. Reverted the union and
  retained the per-storage consumer. See the
  [callback trial](docs/phase5-performance-priorities.md#light-notification-callbacks)
  and `restart/time-focus/resources/light-reload/union.patch`.
  A warmed allocation probe also missed 1,029 sampled reload allocations
  from the old callback. Require server traces before inferring savings.

- **2026-12-22 · P5.13 · Clipboard text and integer-only travel.**
  The inspector used to return a path for large values and the native
  F3+C command rounded physical coordinates. `clipboard-dispatch-et7ujkn3/`
  rejected even a signed terminating fraction. The [dispatch replay](docs/phase5-resume.md#p513-coordinate-copy-and-command-dispatch)
  passes with exact arguments. Vanilla ChatScreen and CommandExecutionC2SPacket
  still limit input to 256 characters. Do not count a longer server-side
  argument, a simulated clipboard or loaded mixin as a client paste pass.

- **2026-12-22 · P5.13 · Paste harness isolation.** The initial test
  connection resolved the wrong disconnect method in `paste-travel-1jc8jyzn/`.
  Qualify the harness call. The X11 diagnostic stopped before writing in
  `restart/requirements/paste/x11.log` because Xvfb with `-displayfd` can
  omit the X lockfile. Verify the new socket's peer PID and UID instead.
  [Separate replays](docs/phase5-resume.md#p513-inspector-paste) passed.
  F3+I still copies physical block positions and rounded entity positions.
  Preserve block state, entity data and debug restrictions when resolving it.
  D55 blocked the complete P5.1 rerun before launch. Keep the 4,096 MiB
  job estimate and 3,072 MiB reserve with burst headroom. See
  `restart/requirements/paste/p51.log`.

- **2026-12-22 · P5.13 · Native inspection and grounded recall.**
  The initial parser refused the new inspection form in
  `restart/requirements/debug-copy/red-junit/`. In `inspect-dispatch-cxy0q424/`
  vanilla reported a successful summon but the test could not find the
  entity. Wait for the chunk's entity manager to load and tick, then
  verify the marker itself. `inspect-dispatch-7vvmpzoi/` passed.
  `package-1voo_0bp/rendered.log` copied back 70,162 characters correctly
  but took about 44 seconds between steps 10 and 11. The server stack
  showed the recall proximity test multiplying a long fractional delta.
  One isolated sample took 19.785 s in `debug-copy/recall-red-junit/`.
  Do not relax timeouts, skip recall, or round fractions to pass this case.

- **2026-12-22 · P5.1 · Test process lifetime.** In `run-ghqpmo56/`
  the 1,920 MiB gameplay JVM never started. The Gradle wrapper had
  returned but the exporter's heap was still resident at the next
  admission check. The Linux compact runner now waits for the exporting
  process to exit using its PID descriptor before testing the 3,200 MiB
  job budget. Never poll for a more favorable memory sample after refusal.

- **2026-12-22 · P5.1 · Remote starting frame.** In `run-gx1wk42_/`
  the recovery case left the flat world at sectors −22,888,184 and
  +22,888,184. The isolated command and paste tests both assumed
  immediate arrival. The command inspected a parked player and the
  paste checked the final credit before travel had finished. Exercise
  an actual absolute setup command and wait for the original world,
  idle frame and cleared journal before asserting exact placement.
  Do not force a new origin or reset the shared world between cases.

- **2026-12-22 · P5.5 · Verifier admission.** In `run-mk_urc6_/`
  the three recall and range JUnit suites passed. The writer exited
  but available memory after slab was 6,380,204 KiB before the verifier,
  below 6,422,528 KiB. Neither gameplay assertion ran in that verifier.
  Preserve this failed gate. Do not resample on refusal or treat the
  successful writer as a recall pass.

- **2026-12-22 · P5.10 · Named grid and equality.** The independent
  zero-remainder control failed at width 1,536 as expected. Lean
  checked 1,023 and 513 for the signed anchors. It also checked that
  TREE(3) and TREE(4) share every tested phase despite strict inequality.
  See [the audit](docs/phase5-coordinate-alignment.md) and
  `restart/requirements/grid/link1.log`. Never identify worlds by
  these residues or change existing grid offsets in place. A chart
  half currently accepted by the integer layer would need a fraction.
  The first standalone replay used a memory flag and cast lemma from
  newer Lean. Use the external memory guard and the compatible proof.

- **2026-12-22 · P5.10 · Numerical remainders.** In
  `restart/requirements/residues/red-junit/` all three initial tests
  failed. The parser refused a known remainder, rejected exact division
  using the chart offset alone and could not produce the ordinary
  region-boundary destination. The old rejection assertion for
  `TREE(3)%16` is superseded by D46 and D50 and the verified phase 15.
  Keep refusal for `TREE(3)/2%16`. The initial linked height proof
  hit Lean's recursion limit by implicit reduction of a huge tower.
  Use the one-step recurrence explicitly. See `residues/link2.log`.
  A successful modular evaluation never authorizes a storage migration.

- **2026-12-23 · P5.12 · Extension biome ownership.** The Phase 4
  `verticalStrataDefaultVoid` control fails on the unchanged Phase 5
  Overworld at negative Y because D2 now generates rock there
  (`restart/requirements/features/baseline-puMmMawP/`). Keep that
  historical mismatch visible. Use the Phase 5 deep Overworld and
  vertical End controls for the two current contracts.
  At `b6de9ee` with the new fixtures, the first FULL cavern chunk lost
  its assigned biome (`red-iOUpihXH/`). The codec dropped the version
  and accepted an unknown one (`red-codec-junit/`). Validating the
  outer codec then broke all six presets at dispatch
  (`first-xDO0g0Q3/`). Keep validation inside the map codec and
  exercise actual preset loading in addition to direct parsing.
  The first map-level revision called a method absent in DFU 6
  (`dispatch-C5hwTRcC/`). Use `flatXmap` before `codec()`.
  `map-PkvcntoE/` was denied admission after Gradle exited. No server
  result. The 1280 MiB isolated option keeps another 1280 MiB for
  native overhead and the unchanged D55 system reserve. Use separate
  launch directories for each heap test (`heap-red.log`,
  `heap-green.log`, `heap-green2.log`). Never use this heap override
  for the vanilla benchmark.

- **2026-12-23 · P5.6 / P5.12 · unconditional replay of native ores.**
  Evidence in `build/gates/phase5/restart/requirements/mineshaft/`.
  `continuity-d8Eeyy1I/` lost a chest cart's rail on initial FULL load.
  `cart-debug-ytcESTE7/` found andesite in the rail and head space.
  `origins-lN00EsqH/reports-launch/probe.log` showed owner (4480,4224)
  writing the rail and cave air before (4481,4224) replayed a vein
  authorized against a private copy of deepslate and stone. Both
  vein and scattered placement failed the replay control in
  `ore-host-red-junit/`. Keep the affected cart and real host checks.
  Changing owner order or picking another cart would hide the defect.
  D55 denied launches during tracing and in `ore-host-replay-dM73Canm/`.
  The trace used an isolated 896 MiB heap. Keep 1,280 MiB of non-heap
  allowance, full system headroom and unchanged benchmark launches.
- **2026-12-23 · P5.6 · 896 MiB combined verifier heap exhaustion.**
  `build/gates/phase5/run-fq18dwap/` at `ef7437b` passed the writer
  and logged the restarted cart, both 1,000-pair comparisons and both
  occupied checksums. Verification then failed. The first reported
  allocation failure was in a lighting worker. Several chunk saves
  failed. The crash report for `testverticalarena` showed 1,681 holders.
  D55 minimum after slab was 4,160 MiB. This was Java heap exhaustion.
  Do not credit partial output or reuse this world. Native
  `EnderDragonFight.findEndPortal` can visit 17×17 chunks synchronously.
  Require idle native callbacks to finish around that burst and after
  the large occupied comparisons before attempting another full run.
  With the new unload steps, `mineshaft/arena-vZisOQBs/` passed
  writing but D55 refused the second 896 MiB process. A separate 768
  MiB diagnostic using its unstarted verify plan finished the checks
  and saved all dimensions. See `reports-launch/verify-probe-768.log`.
  This is diagnostic evidence only. Require two new lifetimes.
  D55 refused the new writer in `run-q3blgxqf/` after Gradle exported
  the launch. No Minecraft process ran. The dedicated 768 MiB heap
  option retains 1,280 MiB for non-heap use and every gate assertion.
  See `mineshaft/768-red.log` and `mineshaft/768-checks.log`.
- **2026-12-23 · P5.6 · quiescent holders alone did not bound queued writes.**
  At `31cf76c`, `run-484tw05g/` completed the two dimension
  comparisons, pre-fountain retirement, native fountain search and
  crystal respawn. The post-fountain step exhausted the 768 MiB Java
  heap. The verifier logged NBT serialization in an I/O worker and
  1,681 holders in the arena crash report. D55 minimum was 4,123 MiB.
  Native `shouldDelayShutdown()` does not check the chunk storage
  worker's write futures. Do not infer disk completion from the holder
  count. Use bounded unload windows, await worker completion and
  read the complete saved 17×17 arena back without regeneration.
  `mineshaft/drain-EYLM4kCA/` passed writing before D55 refused
  verification. A guarded 640 MiB diagnostic on the unstarted verify
  plan passed including all 289 FULL storage reads, with 4,274 MiB
  minimum after slab. Do not combine this with the earlier writer
  for a gate verdict.
  D55 refused the 768 MiB writer after export in `run-uumdwlpn/`.
  The isolated 640 MiB option keeps 1,280 MiB non-heap and 3,072 MiB
  host headroom. See `mineshaft/640-red.log` and `640-checks.log`.
  `run-0h90n32b/` also stopped after export, before the 640 MiB
  writer started. No server result. Retired 168 orphaned derived
  generation stores under the pager lock, reclaiming 4,160 MiB of
  temporary files (`mineshaft/derived-clean.tsv`). Keep the full
  D55 RAM threshold independently of disk headroom.
  `run-zlxbza40/` reduced the Gradle exporter heap to 384 MiB.
  D55 still denied the 640 MiB writer (5,050,404 KiB after slab,
  5,111,808 KiB required). Retain
  1,280 MiB of non-heap allowance and 3,072 MiB of host headroom.
- **2026-12-23 · P5.2 / P5.13 · long HUD writers stranded the readers.**
  See `build/gates/phase5/restart/requirements/connections/`. The first
  fixture in `first-junit/` fit in one page despite its huge symbolic
  axes. A long fractional residual forced multiple real pages.
  `long-junit/` timed out awaiting the first page on reconnect. In
  `dump.log` both common pool threads are inside
  `PipedInputStream.awaitSpace` from the two HUD senders. Neither
  can run the queued readers. Keep the slow peer and 10 second limit.
  Do not size the pipe to the descriptor or depend on spare CPU cores.

- **2026-12-23 · P5.6 · post-HUD combined verification refused.**
  `run-2swzifwt/` at `320d1fc` completed the 640 MiB writer and
  archived four executed cases. D55 stopped the verifier before launch
  after the exporter exited. Keep the 1,280 MiB non-heap allowance,
  3,072 MiB reserve with burst and fresh two-lifetime requirement.
  The 968 regular tests in `connections/all-gpu-junit/` are independent
  evidence. They cannot supply the missing verification lifetime.

- **2026-12-23 · P5.13 · failed copy could still supply a different axis.**
  Under `build/gates/phase5/restart/requirements/connections/`,
  `axis-red-junit/` simulated the OS keeping the first two characters of
  Y 80.5. The writer raised an error but Paste accepted 80. Report the
  error and use a closing quote on the wire to the clipboard. Never
  depend on the warning alone or overwrite other clipboard contents on
  failure. Earlier unquoted decimals remain ambiguous if clipped.
  D55 refused the first private run in `axis-private.log`. The next
  failed compilation due to a duplicate local in the isolated test
  (`axis-private-ready.log`). The pre-existing XML was stale. Only
  `axis-private-cut-junit/` contains the new independent X11 readback.

- **2026-12-23 · P5.1 / P5.12 · reopened ownership and recovery.**
  In `build/gates/phase5/restart/requirements/connections/owner-red-junit/`
  all six tests failed. Recovery deleted a different writer's temporary
  file and accepted a journal with one foreign endpoint. A cached frame
  could be reused or overwritten by another dimension. A changed layout
  could be ignored, and a missing one let legacy slabs hide an existing
  section store. Verify the owner, journal and marker before publication.
  Never clean by suffix or infer an empty world from missing metadata.
- **2026-12-23 · P5.12 · matching a directory substring routed native worlds
  into the pager.** In the same archive `route-red-junit/` failed all five
  checks. A save under `dimensions/unbound/my_save` claimed the vanilla
  Overworld and assigned the wrong logical address to a nested dimension.
  The old player lookup accepted an alias and skipped an open foreign
  frame. Do not derive live identity from a folder or generator salt.
  D55 declined `route-reopen-red.log` before Gradle. With sufficient
  headroom `route-reopen-check-junit/` exposed two more gaps. A detached
  reader ignored the new ownership file and a legacy layout could obscure
  native region files. Preserve these files, refuse ambiguous owners
  before opening data, and test again after clearing memory. No migration
  or general enrollment may be inferred from those refusals.
- **2026-12-23 · P5.12 · registry namespace misidentified an explicit logical
  generator.** `connections/foreign-red-junit/` under the Phase 5 restart
  requirements failed one of eight cases before entity storage. A namespace
  alone also misses gameplay and map markers. Never cache enrollment by
  identifier across saves or treat a generation salt as a portal mapping.
  Retain the native control and require a fresh server replay before
  claiming foreign gameplay or generation compatibility.
- **2026-12-23 · P5.8 · counting cache entries missed retained coordinate
  trees.** At `d24aa7c` the 320 MiB regular worker stopped in
  `ExactInteger.extendOffset` during fractional biome jitter
  (`connections/foreign-gpu-junit/TEST-Gradle#20Test#20Executor#201.xml`).
  The same cases passed with 448 MiB. The isolated two-context legacy
  test retained about 246 MiB extra despite a 512-offset cap per axis.
  Keep the exact base and bounded seed fields. Do not use a digest as a
  coordinate or lower test coverage. D55 refused `seeds-gpu.log`.
  `seeds-compact.log` then failed in Gradle compilation with a 192 MiB
  heap. Compile separately before running the smaller test worker.
- **2026-12-23 · P5.12 · original noise generators stayed bounded and
  did not protect the source on reopen.** In the Phase 5 restart archive
  `connections/automatic/unadapted.log` failed two of three cases.
  After the initial fix `late-check.log` still failed two of ten. Late
  entity and POI stores trusted a changed record and an incomplete
  owner write allowed native startup. Keep the intent, identity and
  layout in order. Recheck before opening each store. A temporary record
  alone needs explicit recovery. Never infer enrollment from the terrain
  salt or regenerate a missing policy over data. The GameTest loader
  also filtered out non-bundled namespaces. A compiled fixture does not
  establish that it ran. D55 declined `red.log` and `first-gradle.log`
  before launch. Only later admitted runs supply test evidence.
- **2026-12-23 · P5.12 · generator-only expansion left short worlds bounded.**
  Under `connections/automatic/windows/`, three of four cases failed in
  `red.log`. The first registry implementation then accepted an authored
  entry with identical fields after reporting its name collision
  (`collision.log`, one failure in seven). Never infer a derived type
  from its ID or value. Bind it to the actual source object before freeze
  and validate the persisted source on reopen. D55 declined `first-test.log`
  and `full-gpu.log` immediately after compilation. Let the compiler
  release its memory before admitting a separate run.
- **2026-12-23 · P5.2/P5.13 · native placement can reuse the play handler.**
  In `restart/requirements/connections/placement/`, the first test fixture
  lacked registry bootstrap. After correction, four tests still failed
  against the old behavior in `baseline-2/result.log`. An outstanding
  credit or a published view could survive a new placement. Connection
  identity alone cannot invalidate queued work. The first repair resent
  seven pages on every long correction (`volume-before.log`). Only reuse
  fully acknowledged data under a new ID and recheck frame and binding.
  The 224 MiB combined Gradle remap and the 160 MiB combined diagnostic
  JVM exhausted their heaps (`placement.log`, `placement-all.log`). D55
  declined `remap-only.log`, `resume-compile.log` and `probes.log`. Separate compilation,
  remapping, registry tests and clipboard diagnostics under the same guard.
- **2026-12-23 · P5.2/P5.8 · HUD disposal followed unreceived page IDs.**
  In `connections/transient/red/result.log`, four failures reproduced
  deletion of a separate fixture record on cancellation, two receivers
  colliding on a shared ID, two files left by failed integrity checks
  and disk use even for one malformed packet. Keep each temporary chain
  private. Never follow unreceived links to clean up files or reuse the
  scratch write policy for persistent world records. See the
  [receiver timing and syscall traces](docs/phase5-resume.md#p52-temporary-hud-storage-and-receive-timing).

- **2026-12-23 · P5.12 / P5.1 · Direct checkerboards remained bounded.**
  In `connections/automatic/checkerboard/red/result.log`, one of 11 tests
  failed because a compatible new world retained its native noise generator.
  Preserve the source list, repeats and scale before storage opens. A set
  of biome keys cannot reconstruct the pattern. Test unequal signed frame
  offsets so matching physical cells cannot hide a lost logical phase.
  D55 refused the initial Gradle and two registry launches in `fresh.log`,
  `reload-write.log` and `bounded-write.log`. Smaller JVM limits let
  those checks run. Preserve the server budget and both lifetimes.
- **2026-12-23 · P5.12 / P5.1 · Single Biome edited only the startup world.**
  Under `connections/automatic/primary/`, the first test fixture in
  `red/result.log` accessed registries before bootstrap. Initialize
  Minecraft before constructing registry keys. Two of three checks then
  failed in `before/result.log`. The chooser displayed the startup biome
  and the logical source stayed plains after selecting taiga.
  `recreate-before/result.log` reproduced a separate missing editor
  after NBT reload. Do not infer the played biome from the startup
  generator or rewrite old saves to recover an ambiguous menu choice.
  [Single Biome creation screen](docs/phase5-worldgen.md#single-biome-creation-screen)
  tracks the fix. Custom Superflat forwarding remains open.
- **2026-12-23 · P5.12 / P5.1 · Superflat configuration and Void ownership.**
  In `connections/automatic/superflat/red/result.log` all three checks
  failed. The screen exposed startup settings and both creation paths
  replaced the wrong generator. Keep private copies for editing and
  native layer preparation. In `void-before/result.log` the all-air
  preset produced terrain at Y -128. In `platform-before/result.log`
  the starter platform also repeated at a displaced physical zero.
  Preserve empty terrain and use the logical center for the platform.
  See [Superflat evidence](docs/phase5-worldgen.md#superflat-evidence).
  D55 refused the first focused JVM in `terrain/result.log`. Reduce
  its actual heap and buffer limits. For compilation, a 208 MiB heap
  caused 255 full collections in `first-gc.log`. Rebalance heap and
  native caps within the same job allowance.
  The combined test worker ran out of heap while binding noise in
  the Single Biome suite, before Superflat ran. See
  `integrated-failure/TEST-Gradle*.xml` and `test-gc.log` with 243
  full collections sampled. Avoid static retention of test registries
  and isolate suites in sequential workers. D55 rejected the first
  792 MiB retry in `balanced.log`. Reduce the launcher heap by 8 MiB
  and keep the worker heap at 176 MiB.
  Isolating suites exposed a separate order dependency in
  `isolated-failure/`. Reading static biome keys before Minecraft
  bootstrap broke all four checkerboard cases and five fixed-source
  cases in that worker. Read the ordered keys only after registry
  setup. D55 declined two recompilation profiles (`corrected.log`,
  `bootstrap.log`). Reduce real Java heap and native limits before
  retrying and retain every case.
  The 176 MiB compiler in `limited.log` ran out of heap during
  `compileTestJava`. Allow 208 MiB for this compilation and bound
  direct memory, code cache and metaspace separately.
  All 109 focused tests passed in `corrected-tests-junit/` after
  the bootstrap fix. The live server preflight in `server-admission.log`
  found 3,828 MiB after slab against 4,992 MiB required. Retain the
  server checks and the RAM reserve.
- **2026-12-23 · P5.12 / P5.1 · Native flat dimension routing.**
  `connections/automatic/flat-dimensions/before/result.log` returned
  the bounded flat generator for a fresh data pack. Anchoring a private
  flat stack to the expanded physical window would also move the entire
  stack. Preserve the original type and the authored band in the
  [flat adapter](docs/phase5-worldgen.md#automatic-flat-dimensions).
  Keep native primary controllers and custom subclasses diagnosed.
  In `production.log` remapping exhausted the 8 MiB direct limit.
  In `repack.log` it exhausted the 160 MiB heap. Use 16 MiB direct
  and a 224 MiB heap for the combined build in `combined.log`.
  D55 refused `ownership/result.log`, `stores/result.log`, the three
  Gradle test profiles in `integration.log`, `compact.log` and
  `sequential.log`, and the second standalone group in `p51noise.log`.
  Avoid overlapping Gradle and Minecraft when headroom is this low.
  Keep all cases when splitting the JVMs.
  After 58 tests the guard declined the editor launch in `presets.log`.
  The remaining suites ran under separate monitored JVMs. See
  `summary.log` for all 189 passes and the server preflight refusal
  at 3,752 MiB after slab. Preserve the live checks and D55.

- **2026-12-23 · P5.13 · F3+I lost selection ownership after the NBT reply.**
  In `build/gates/phase5/restart/requirements/connections/inspection/before.log`
  the delayed first write put `old` on the clipboard after a newer inspection.
  The second write had already lost the busy check. Checking the ticket only
  in the NBT callback also missed changes to the selected target during
  formatting. Keep the ticket and target check through the client write,
  serialize formatting and replace a superseded waiting inspection. Retain
  the original sampled pose, even if the same entity moves. An independent
  X11 reader must see the intervening text until the new inspection writes.
  In the same directory, `green.log` records a refused job. The smaller
  clipboard suite passed in `green-small.log`. For isolated X11 use the
  staged Xvfb and xclip binaries on PATH. The initial 72 MiB profile
  also failed during Matrix4f transformation in `independent.log`.
  The 80 MiB client-side test with a 1 MiB stack and 16 MiB direct
  limit passed twice. These settings apply to a hidden clipboard window
  only. Do not use them for a rendered Minecraft client.

- **2026-12-23 · P5.13 · Native text filters changed inspection data.**
  In `build/gates/phase5/restart/requirements/connections/inspection-text/before.log`,
  Minecraft removed the embedded NUL from an entity label. A NUL also
  terminates a GLFW clipboard string. Repeated spaces can collapse in
  chat, and the previous inspection grammar rejected embedded line breaks.
  Ordinary Brigadier quoting alone does not protect quoted SNBT values.
  The first escape implementation expanded valid emoji and accepted an
  escape outside a block argument string (`unsafe.log`). Keep literal
  backslashes paired, preserve valid supplementary characters and limit
  decoding to filtered data inside quoted strings. Check both native
  parsers and read the selection from a separate process. The new
  gate assertion initially failed in `red-gate.log` because P5.2 omitted
  both inspection parser suites.
  A 136 MiB Gradle test worker spent 38 of 39 sampled seconds in
  the VM thread with the old generation full (`focused.log`). Stopped
  that diagnostic. D55 refused the larger worker and the first
  classpath export. The lighter export succeeded. An isolated 48 MiB
  Gradle launcher forked a daemon that stopped under GC pressure
  (`standalone.log`). D55 refused its larger replacement. Avoid pairing
  two constrained JVMs on this host. Run the compiled suites in one
  guarded JVM at a time with the original runtime and JUnit's XML
  reporter. Preserve each failed attempt and verify the suite inventory.

- **2026-12-23 · P5.13 · A delayed paste could outlive its confirmed view.**
  In `build/gates/phase5/restart/requirements/connections/paste-lifetime/before.log`,
  the isolated v1 replay held delivery of a decoded multi-page target
  through a correction with the same player pose, handler, world and
  frame. The old delivery still succeeded. Rechecking connection and
  permission alone cannot distinguish this case. Include the acknowledged
  HUD view in START. Revalidate after worker completion before granting
  credit or starting travel. Do not compare the moving player's native
  coordinates or reuse an old view ID on a retained correction.
  `red-gate.log` also showed the HUD gate omitted the session suite.
  Gradle's isolated 184 MiB remapper exhausted the Java heap and left a
  partial JAR (`remap.log`). Never ship that file. A 224 MiB remap after
  separate compilation completed under D55 (`remap224.log`), replaced
  the file and passed compressed-data verification. Check the new digest.
- **2026-12-23 · P5.12 / P5.1 · Tagged checkerboards.**
  In `connections/automatic/tagged/before.log`, a resolved biome
  tag still selected bounded noise. In `stale.log` a deleted tag
  retained its list after its biomes lost membership. Check the
  reverse membership too. Keep generator sampling on the same
  snapshot as the storage owner. See [tagged sources](docs/phase5-worldgen.md#checkerboards-from-biome-tags).
  In `registry-write.log` the standalone launcher omitted the
  server-only test mod, so its native control enrolled automatically.
  Include the GameTest classes and resources and use the server side.
  Keep all four controls asserted. D55 refused the first two build
  profiles in `compile.log` and `classes.log`, then the `deletion`,
  `server-read` and `routes` launches. Split the work and reduce
  JVM limits. The real server and client still lack room in
  `admission.log`. The registry replay cannot replace either one.
- **2026-12-23 · P5.6 / P5.12 · Production density node dispatch.**
  Under `connections/automatic/density/`, `before.log` compared the
  previous JAR and Minecraft's intermediary names. Zero of eleven
  expected names matched. In `collision.log` the development runtime
  replaced an unrelated mod's identically named temperature field with
  an End island. Check actual class identity and run the new packaging
  check. Preserve failures on both mappings. See [density dispatch](docs/phase5-worldgen.md#density-dispatch-in-packaged-worlds).
  The original JAR failed in `oldguard.log`. In the first diagnostic
  remap, omitting the game classpath left method names unmapped in
  `mapped.aw`. Use the complete classpath. Compare every pre-existing
  access rule with the baseline before using `bound.aw`.
  D55 declined `classes.log`, `sampling.log`, `climate.log`,
  `single.log`, `sources.log` and `interpreted.log`. The 154 MiB
  heap in `repair.log` spent most of its time collecting a nearly
  full old generation. Stopped that JVM after two heap snapshots.
  Do not count this run. Use separate processes and keep the reserve.
  No real server or rendered run was admitted in `admission.log`.
  The first isolated launcher compile omitted JUnit's reporting JAR.
  Include it for compilation as well as execution. The corrected
  server-side Knot test ran both remapped suites in `release.log`.
  Never rely on a named lookup to collect test samples either. It
  could leave a green test with an empty comparison loop.

- **2026-12-23, P5.1/P5.6/P5.12, terrain version 11 is ambiguous.**
  In `automatic/density-ownership/`, `red.log` admitted old unmarked
  storage without knowing the original router. `comparison.log` found
  411 changed inputs out of 900 in the corrected build. Never infer a
  save's original density dispatch from the content number or current
  loader. [Pin and verify provenance](docs/phase5-worldgen.md#density-provenance-on-reopen).
  `partial-red.log` showed the first copy helper accepted a missing
  dimension and mixed layouts. Inventory all owners before writing.
  `copy-final.log` and `replay-final.log` passed on disposable fixtures.
  D55 declined several combined launches and the first fixture compile.
  The following `replay.log` could not load the absent fixture class.
  Check compilation before launch. Separate storage and sampling runs
  fit. `stores.log`, `registration.log`, `automatic.log` and `admission.log`
  still leave registry bootstrap, real server and client runs open.
  No old world with uncertain or mixed provenance is cleared for migration.

- **2026-12-23, P5.12, published 5.7.8 storage.** In
  `automatic/prerelease-ownership/` the copy tool rejected the actual
  published artifact (`copy-red.log`) but accepted an incomplete compact
  layout (`tests-red.log`) and mixed native payloads (`native-red.log`).
  Never match a creator by file name or terrain version. Check exact
  digests, original ownership, storage layout and pending recovery before
  writing a separate copy. A substring check also rejected a valid
  registry ID (`name-red.log`). Check the policy line. All eleven copy
  tests passed in `name-green.log`. The [cross-JAR storage test](docs/phase5-worldgen.md#published-578-storage-replay)
  detected the intentionally missing End region in its control.
  D55 declined router, gameplay server and rendered client runs in
  `released.log` and `admission.log`. Keep real terrain migration open.

- **2026-12-23, P5.1/P5.12, nested paths.** In
  `automatic/nested/red.log` both first enrollment and interrupted
  identity setup treated owned descendant directories as native data.
  `overlap-red.log` admitted a child in a parent's store and allowed
  native fallback over an active child. Recognize complete descendant
  branches and check both opening orders before publishing routes.
  `overlap-green.log` passed all seven cases before the additional
  ancestor link check. `gates-red.log` missed a skipped parent test.
  Require both lifetime reports. See [nested dimension paths](docs/phase5-worldgen.md#nested-dimension-paths).
  D55 declined the first combined run in `green.log`, server and client
  admission in `admission.log`, later compiler jobs and M6 in `m6.log`.
  Keep the final source recompile and lifetime replays open.
- P5.12, 2026-12-23. The diagnostic copier accepted 8 nested storage
  collisions in both orders and a pending player return. See
  `connections/automatic/nested/copy-nested-red.log`. Checking each
  layout alone cannot prove ownership. Check all confirmed ancestors
  before copying. The 14 tests in `copy-nested-green.log` passed.
  D55 refused the first test admission and the separate manifest
  comparison. Preserve the original until the packaged replay passes.
- P5.1 and P5.12, 2026-12-23. A same-key linked directory could pass
  the late owner text comparison before recovery. Static finding.
  Require path checks at store open and a non-following temporary file
  on frame commits. D55 declined javac at 3,054 MiB after slab, below
  3,158 MiB required. See `automatic/nested/links-main.log` and
  [pending cases](docs/phase5-worldgen.md#storage-paths-on-later-opens).
  Do not count the earlier seven-test run for these changes.
- P5.9, 2026-12-23. Restricting compact launches to write and verify
  excluded the three single-session D35 portal tests. The two googolplex
  fixtures would skip under a combined selector. Preserve each phase and
  exact method in its own save. The archived commands at `d35-fokjol34/`
  were compared in `connections/d35-compact/archive-phases.json`. D55
  declined the runner test jobs in `red.log` and `runner.log`. Verify the
  launch changes and rerun all nine lifetimes before counting P5.9.
- P5.6 and P5.12, 2026-12-23. A registered replacement patch does
  not verify the 40 vanilla random patches. They use simple blocks
  or block columns. Direct biome lists also miss 25 named selector
  dependencies. See the [registration baseline](docs/phase5-worldgen.md#vanilla-registration-baseline).
  D55 declined the Java compile in `connections/vanilla-features/compile-inventory.log`.
  Keep registry and gameplay verification open.
- **2026-12-23 · P5.1 · checkerboard walk clipped at the chunk boundary.**
  At `51d50fd`, `run-d9lxxyk6/` failed `logicalCheckerboardFull` after
  the command reached the exact west position. The isolated collision
  probe in `restart/requirements/connections/resume-54450aa/board-path-red-launch/runtime/junit.xml`
  recorded a native stop at X −0.30000001192092896. The original setup
  cleared only X −1 and 0 in Z 8. The player also occupied Z 7 and
  started partly in X −2. Prepare the full swept standing box only
  after checking the fresh terrain. Require native collision clearance
  and retain the exact movement, ownership and restart assertions.
  Do not shift the destination, bypass collisions or round the result.
- **2026-12-23 · P5.1 · 768 MiB writer exhausted during save.**
  `run-a0oxtp20/` completed the corrected checkerboard walk and
  seven compact writes, then ran out of Java heap while saving the
  tagged checkerboard. The I/O worker was encoding NBT and the server
  thread was serializing a palette in `world.save`. See the crash
  report and `gametest-vtra2bnz-launch/write-console.log`. These stacks
  identify failed allocations, not the source of all retained memory.
  D55 recorded a 4,218 MiB minimum after slab. No completed report or
  restarted reader. Keep the full world set and native save checks.
- **2026-12-23 · P5.13 · stale inspection writes.** Returning on a
  miss before obtaining a ticket left the preceding query live.
  A replacement chest can have the same block state and position.
  Both previous checks admitted stale data in the extracted regression
  harness. See `resume-54450aa/inspection-binding/red-test.log` and
  [the repair](docs/phase5-resume.md#missed-inspections-and-replaced-block-entities).
  Check the original block entity through publication and retire old
  inspections even on an empty selection. Bootstrap the registry
  before running the chest test by itself.
- **2026-12-23 · P5.5 · undersized gameplay heap.** A 384 MiB
  trial exhausted heap during spawn preparation in `run-k2j08cqo/`
  before the writer could finish. D55 still had 4,263 MiB after slab.
  The runner now rejects 384 MiB. The 512 MiB replay passed both
  lifetimes without changing test selection or reducing the reserve.
- **2026-12-23 · P5.3 · native respawn blocked the chunk executor.**
  The writer finished in `run-mqly9gum/`. Two thread dumps in
  `gametest-n0611xr0-launch/verify-console.log` show the server waiting
  in `getChunk` from the replacement player's spawn search, nested inside
  a landing completion. Stopped the disposable verifier, no verifier XML.
  A same-thread `server.execute` call can run inline. Return control to
  the tick loop before validation and native construction. Keep the
  original deadline and the real restart.
- **2026-12-23 · P5.3 · invalid historical player fixture.**
  In `run-71n_5sra/` both respawns completed. Only
  `legacyPlayerReturnedVehicleUsesCurrentFrame` failed. The recovery
  case left a symbolic frame, and string concatenation of its sectors
  put a shortened `integer[bits=…]` display into a historical comma
  stamp. The parser rejected it before translating the copied player
  and returned vehicle. Do not teach a loader to guess missing digits.
  Test the inherited frame with a paged stamp and the old format with a
  literal triple in a known live frame.
- **2026-12-23 · P5.4 · portal verifier exhausted 512 MiB.**
  In `run-jzdy_ex5/` the writer finished. After passenger fault
  injection, gateways, End lifecycle and portal travel, the verifier
  ran out of Java heap during the Overworld change for portal ignition.
  A server dump shows sky-light serialization while unloading. This
  identifies an allocation site only. No passing verifier XML. See
  `gametest-aon6b0c4-launch/runtime/crash-reports/` and
  `compact/p54-limited-gc-29553.log`. Minimum after slab 3,822 MiB.
  Preserve every selector and the memory reserve.
- **2026-12-31 · P5.3 · stale login tickets before frame selection.**
  In `run-ksfdhkpj/` the saved login at chunk (−3838, 3838) had
  25 LIGHT tickets centered on that chunk and 841 holders at tick 100
  in a different logical frame. The fresh two-server reproduction
  `connections/login-cb9982c/red-xml/GAMETEST_JUNIT.xml` failed on
  actual player ticket ownership before deferred restoration. Keep
  the old frame active until a real rebase completes. Withhold only
  the mismatched login watch, preserve the saved address on early
  disconnect and check native tickets again on arrival. The earlier
  interrupted `resume-54450aa/compact/login-red.log` has no XML.
- **2026-12-31 · P5.1 and P5.8 · long delays survived the login repair.**
  The writer in `run-p5fas_9j/` warned of 87,388 ms of lag. Both
  checkerboard saves repeatedly computed decimal powers in worker
  samples. The compact numeric restart sampled section and sky index
  reads instead. Do not attribute the entire delay to login tickets
  or evaluate both paths with a single arithmetic microbenchmark.
- **2026-12-31 · P5.1 and P5.8 · writer heap failure after green XML.**
  In `run-izu8f_hy/` at `77e7e13`, the writer printed all eight markers
  and reported success. Four I/O workers then logged uncaught heap
  errors during shutdown, including region creation and NBT writing.
  GC 1586 exhausted to-space at 1,278 MiB out of 1,280 MiB, followed
  by a full collection to 675 MiB in
  `connections/login-cb9982c/p51-cache-gc-9171.log`. The process
  exited zero and the old runner launched verification. Reject this
  entire run regardless of XML or the reader result. Check worker
  failures through process exit on standalone and Gradle launches.
- **2026-12-31 · P5.8 · clean cache copies and eviction order.**
  The larger baseline in `connections/login-cb9982c/flush/base/`
  was stopped during logical key comparisons in Map.copyOf. It
  supplies no completed timing. Reinserting cleaned entries evicted
  the newer of two keys in `flush/red-only-xml/`. Keep cache order
  stable during flush and never skip sync on a clean cache.
- **2026-12-31 · P2.7 and P5.3 · POI storage hook outside the pager.**
  `build/gates/phase2/run-kuq58id_/P2_7.log` flags five references
  in the frame package. The hook accesses the region worker to make
  POI sections durable before the cache purge. Keep the frame interface
  and move the hook and its registration together into the pager.
  Do not bypass the source check.
- **P5.8 mixed palette saves.** At 7598af5 the two-state fixture allocated
  2,460,672 bytes in 128 saves (`connections/shutdown-7598af5/red.log`).
  Reusing scratch cut isolated allocation but the three-world server
  still needed full GC at 766 MiB. These format-4 worlds use the slab
  queue. Optimizing the separate canonical section queue would miss them.
- **P5.8 queued light.** The copy fixture in
  `connections/shutdown-7598af5/light-red.log` allocated 1,069,056
  bytes for 512 dark tags. Sharing constant content reduced duplication,
  but `light-gc-16805.log` still recorded evacuation failures and a full
  collection at 766 MiB. Do not equate post-GC retention with peak RSS.
- **P5.1 after 9894e74.** D55 declined the 896 MiB whole server
  matrix with 5,367,212 of 5,373,952 KiB available after slab.
  `shutdown-7598af5/combined.log` is an admission refusal. The separate
  three-world restart pass covers only those selected cases.
- **P5.8 live light during native saves.** At 3ad440a both selected
  lighting cases expanded restored uniform SKY while saving. See
  `connections/retention-3ad440a/red/selected.xml`. Copying first
  fixed live ownership but allocated 39,997,056 bytes per repeated
  18,938-tag batch in `tag-probe.log`. Build the raw uniform tag
  directly. Check the raw unlit path before effective-sky correction
  can mask missing tags. The first extracted helper moved the decoded
  geometry assertion out of scope (`raw.log`). Keep the assertion
  in the restoration fixture. `raw-fixed/` passed both methods.
- **P5.8 diagnostic limits.** In the same directory `counts/` failed
  because the development loader could not load the counter. The
  separate bootstrap counter in `baseline/` completed. D55 declined
  the copy trial at server admission in `after.log` and the combined
  build in `tag-build.log`. Split compilation and remapping with a
  288 MiB build heap, two processors and explicit native caps.
  `tag-production/launch.log` counted generated bridge methods too.
  Check both actual handler names and the NBT parameter in
  `tag-production/handlers.log`. No three-world paired RSS result.
- **P5.8 private ore writes, December 31.** On `299c2f3`, a single
  4,096-write table allocated 229,768 bytes in the regression test.
  Keeping a single ordered key array and full-width indices still
  allocated 164,016 bytes against the compact index target. See
  `restart/requirements/connections/section-299c2f3/{red,width-red}.log`.
  An index can exceed 65,535 on a valid modded chart. Widen the lookup
  before the zero sentinel can alias a real slot. Keep the original
  coordinates and state identities through growth. Do not infer a
  whole-game memory or latency improvement from the table replay.
- **P5.8 ore contribution staging, December 31.** The 8,192-write
  regression allocated 126,256 bytes for a small palette at `d556356`
  (`restart/requirements/connections/freeze-d556356/red.log`).
  Building full state and height arrays before encoding made that cost
  proportional to write count even with two tuples. Populate the
  palette directly and reserve full arrays for overflow.
- **P5.8 invalid paired scan harness and rejected compression.** In
  the same folder `direct-bench.log` showed a sixfold scan slowdown.
  `identical-bench.log` reproduced it on identical source with different
  class names. Discard both timing runs. The two scan loops had shared
  a method. With separate methods the identical-code control differed
  by less than 0.5% in median scan CPU. The separate 32-position mask
  trial in `runs/` reduced charged cache bytes but increased scan CPU
  by 45.5% (`runindex-summary.log`). Leave it out of the mod.
- **P5.8 compact registration and vertical replay.** All six selected
  P5.6 fixtures passed, but the servers logged 4,638 and 9,342 ms
  behind in `freeze-d556356/native-xml-launch/{write,verify}-console.log`.
  Treat this as a correctness run. The diagnostic heap, overlapping
  fixtures and fresh generation preclude a steady TPS verdict.
- **P5.8 mapped terrain, December 31.** `e449ea3` allocated 13,672
  bytes per fresh sample in the corner test. See
  `restart/requirements/connections/lag-e449ea3/red.log`. Sharing
  tile seeds at frame scope improved both timing pairs in the isolated
  deep Overworld replay. The candidate end RSS samples were both
  higher than the two controls. Mean increase 25.21 MiB. Do not
  claim a whole-game RAM or parity improvement from allocation savings.
  The candidate JFR server warned of 9,901 ms accumulated lag.
- **P5.8 saved skylight variation.** In the same folder, the first
  candidate recorded 18 fewer SkyLight arrays in an INITIALIZE_LIGHT
  neighbor at (15,15). All missing arrays had been all-zero in the
  control. The raw records differ. `promote-{0,1}/` used copies of both
  inputs and the same candidate reader. It confirmed 256 versus 238
  arrays before requesting FULL, with four identical translated lit
  snapshots after promotion. No general first-arrival lighting verdict.
  The first reader diagnostic had a duplicate variable name. Piping
  full details to head cut off the report. Use `readback-verified.log`.
  `marker-missing/` expected a frame change on an already restored
  frame. Both later diagnostics used the actual saved proto read.
- **P5.8 local remap pressure.** The 192 MiB packaging daemon warned
  of heap exhaustion and spent 89% CPU in the VM thread while the
  output stayed at 261 bytes. Stopped that disposable daemon and
  isolated `interrupted-remap.incomplete`. See `ship.log` and
  `failed-remap-memory`. The daemon and launcher had respective
  high water marks of 396,916 and 88,976 KiB. A standalone remap
  with a 288 MiB worker heap, one processor, explicit native caps and
  the same 1,536 MiB whole-job allowance passed in `package-build.log`.
- **P5.8 dense position seeds at eebddac.** Evidence in
  `build/gates/phase5/restart/requirements/connections/dense-eebddac/`.
  The original path failed the allocation regression at 1,335 bytes
  per position. The revised path passed and reduced seed-loop times,
  but the four fresh server runs in `summary.log` measured 3.0% longer
  mean generation and 8.7% more CPU despite 18.86 MiB lower mean end
  RSS. Both builds logged tick backlogs. No server speed or vanilla
  parity claim. Repeat on a larger matched sample before attributing
  changes to the encoder. `readback.log` also shows 18 zero SkyLight
  arrays omitted only in the first control's INITIALIZE_LIGHT neighbor.
  Do not infer a candidate-specific lighting change or identical saves.
  The small wrapper failed to start with Xmx48m alone (`classes.log`).
  Pair it with Xms16m as in `build.log`.
- **P5.8 archaeology test runtime names.** The first production loader
  replay in `dense-eebddac/production/launch.log` passed 53 of 54.
  Reflection could not find the Yarn name placeSuspiciousSand on
  class_3006. The proxy also matched named world methods by string.
  Resolve intermediary method_51181 using the pinned descriptor and
  check the exact arguments of both world accesses in either runtime.
- **P5.12 placement inventory at 2dc51d1.** Under
  `build/gates/phase5/restart/requirements/connections/features-2dc51d1/`,
  `red.log` shows the missing snapshot API. The first standalone GameTest
  compile inferred Object from the empty control list (`verify-build.log`).
  A typed list fixed it. The checkerboard uses Crimson Forest, not Basalt
  Deltas. The static reference has 53 slots in each trio but different
  assignments. Compare the actual eight checkerboard ore keys. The real
  writer found 31 unsupported checkerboard slots (12 outer placements
  and 19 implementations). Do not count reporting a rejection as support.
- **P5.12 Nether glowstone at 0c097cd.** In
  `build/gates/phase5/restart/requirements/connections/glow-0c097cd/`,
  `red.log` failed the missing owner revision and `red-patch.log`
  found neither glowstone stream in the new mode. Do not carry the
  ore-only empty-recipient shortcut into air writes. Keep the existing
  dark probes as controls. The initial compiler saw a misplaced file
  delimiter (`compile.log`). The provider negative test then inferred
  the wrong generic registry entry (`checks-build.log`). Both source
  issues were fixed before `checks-fixed.log`. The 1,280 MiB verifier
  was refused admission before launch after the successful writer.
  Preserve `board-verify.log`. The compact restart uses smaller JVM
  pools with the same 448 MiB heap and unchanged D55 reserve.
  The height-only check rejected fixed −1 through 127 in a 192-block
  source beginning at −64 (`before.log`, after the missing signature
  in `red-shape.log`). Compare fixed and relative offsets in the same
  source frame and widen the subtraction. All 110 checks passed after
  correction (`focus-shape.log`). Do not shrink the legacy comparison
  to a 416 MiB heap. Its server exhausted the heap during spawn setup
  and kept collecting at 414 MiB live until terminated
  (`prior/single.log`, `prior/gc-single.log`). Discard that measurement.
  The separate 1,224 MiB positive replay fell 2,416 KiB short at
  admission (`upperShape-single.log`). Keep the 448 MiB heap and reduce
  direct memory to 24 MiB and code cache to 32 MiB. The 1,200 MiB
  replay completed all three lifetimes with the D55 guard intact.
  In the two 448 MiB owner comparison runs, the new policy had a
  longer server lifetime and higher input and output counts. Do not
  claim an overall performance improvement from one selected case.
- **P5.12 spring ownership and update checks at 503fd7b.** See
  `build/gates/phase5/restart/requirements/connections/springs-503fd7b/`.
  The ownership regression in `red.log` found only D59 glowstone on a
  fresh enrollment. Require a separate version before enabling springs.
  The first diagnostic reader incorrectly required zero relative delay
  at shutdown for already activated queues (`zero-delay-red.log`).
  Activation at 8 and LastUpdate 19 gave −11. Retain exact deadlines.
  The second reader keyed across two distinct dimension storage roots
  (`order-red.log`). `CheckSprings.java` compares the two translated
  neighborhoods by their corresponding X/Z without sorting tick lists.
  It checks the observed center deadline and zero still-pending neighbor
  delays. Do not treat a queued update as proof of flowing lava.
  The 1,088 MiB control was refused before launch (`prior-single.log`).
  The next profile used one compiler and one parallel GC thread,
  smaller metaspace and 512 KiB stacks. The same D55 guard admitted
  1,056 MiB. See `priorN-single.log` and `currentN-single.log`.
  The spring case took 17.491 s against 15.146 s with D59 in this
  single pair. CPU, peak RSS and I/O increased as well. Keep the
  complete source/tick checks while profiling repeated placement
  queries and light work. Do not treat the isolated server pair as
  vanilla evidence or remove spring work to recover the earlier time.

- P5.8 / P5.12 at 3ca49c0. The second fixed-order Nether comparison
  with JFR again took longer with springs enabled, 17.450 s vs 14.963 s.
  G1 also exhausted evacuation space repeatedly. During the save GC(957)
  ended at 446 of 448 MiB. Both processes finished, but this configuration
  has little headroom. See `connections/flow-3ca49c0/currentProfile/gc-single.log`
  and [profile](docs/phase5-performance-priorities.md#nether-spring-generation-profile).
  Do not infer live memory savings from sampled allocation or blame only
  the fluid feature. Preserve natural flow and the saved tick checks.

- P5.8 at 5b2cf00. Aligned terrain axis reuse reduced generation
  time in both pairs but mean JVM lifetime rose 1.10%. Full collections
  remain. The separate private biome query experiment passed the scalar
  and GPU checks but used 0.36 s more process CPU and 33,840 additional
  input blocks in one comparison. D55 stopped the first JFR trial and
  the later unrecorded reverse trial at admission. Neither is a completed
  measurement. See `connections/flow-3ca49c0/currentBiome-single.log`,
  `currentBiomeTiming2-single.log` and the [experiment](docs/phase5-performance-priorities.md#private-ore-biome-experiment).
  Do not ship the second grid on these results. Investigate actual
  corner reuse and the allocation cost of maintaining a second array.

- P5.12 / P5.8 after c683a78. The live checkerboard bound both soul
  fire assignments but generated no soul fire at the probe. Keep
  the separate [generated soul soil case](docs/phase5-worldgen.md#foreign-soul-fire-placement).
  Do not infer stock substrate coverage from a registered placement.
  The upper Nether selection took 20.843 s vs 17.483 s in the earlier
  aligned-axis run. The comparison includes new fire assertions and
  different test bytecode. Reprofile with identical observers before
  attributing the difference. See `connections/placement-c683a78/currentUpper-single.log`
  and `connections/flow-3ca49c0/currentWeightTiming-single.log`.
- In `connections/placement-c683a78/` D55 refused a combined build
  (`game-compile.log`) and the expanded writer (`embers-write.log`).
  Separate compilation and packaging jobs fit. The first selected
  resource copy in `soul/` omitted the required UNBOUND Overworld.
  After restoring it, `soulRoot/` exhausted 352 MiB during preparation
  of the vanilla primary spawn region. D55 refused the 416 MiB G1
  job at the nested check (`soul416-write.log`). Keep the bootstrap
  fixture, preserve the primary spawn workload and never reuse those
  partial worlds. The fresh Serial GC run in `serial/` completed.

- P5.8 private placement comparison at 2165271, under
  `build/gates/phase5/restart/requirements/connections/patch-2165271/`.
  The 388 MiB control in `currentBaseline` exhausted Java heap preparing
  the vanilla primary spawn. Exclude it from all timing and storage
  comparisons. The fresh 408 MiB control in `currentFire` completed with
  the original spawn workload. The unmodified child placement allocated
  545 bytes per rejected attempt in the proxy regression (`red.log`).
  Avoid constructing a stream per attempt for the certified private
  single-filter case. Keep unknown modifiers on the native path.

- P5.12 D62 evidence in `connections/mushrooms-4d35497/`. The marker
  regression in `red.log` found only D61. D55 declined the initial
  registered-patch writer in `serial-write.log` and the fresh-primary
  translated probe in `currentCaps-single.log`. Neither entered Java.
  The registered-patch replay in `direct/` used an exec launcher with
  smaller native limits and separate post-exit validation. The translated
  diagnostic in `currentTerrain/` reduced the heap to 376 MiB and used
  a copy of just the earlier disposable primary spawn regions, POI and
  entities. All tested Nether columns started absent. Do not count the
  diagnostic as a cold Overworld or a release benchmark.
  `inventory.md` still exits 2. Do not route vines, pillars, crimson
  fungi, crimson forest vegetation or roots through the mushroom proof.
- The wider D62 run in `connections/mushrooms-4d35497/final.log`
  exhausted a 164 MiB Java heap after extended collection pressure.
  Its thread dump shows 111,999 of 112,000 KiB tenured occupied
  during interpolation. Do not count partial results or reuse the
  isolated package suite's heap for the combined discovery/GPU run.
  Keep the 2 GiB system reserve and size the Java heap separately.
- D55 declined the separate 376 MiB D61 control in `priorTerrain-single.log`
  before launch. The translated D62 output is still comparable to archived
  D61 sections, but the runs used different observers and primary spawn
  inputs. Do not use that archive as the timing control.

- P5.12 D63 diagnostics live under
  `build/gates/phase5/restart/requirements/connections/roots-993da57/`.
  D55 refused the two-process Gradle launch (`compile.log`).
  Running the same Gradle 8.8 launcher and instrumentation in one
  JVM completed compilation, test compilation and remapping without
  retaining a separate wrapper JVM. The owner test initially saw D62
  (`red.log`).
- D55 declined the standard spawn replay (`full-write.log`). A local
  diagnostic mixin under build output alone used nine primary
  spawn chunks instead of the usual 441. It must never count
  as gate, compatibility or performance evidence. The 264 MiB writer
  (`probe/`) exhausted heap after server startup. D55 declined the
  narrower launches in `selectedBoard-write.log` and
  `currentIsolated-single.log`. The 256 MiB run in `leanBoard/`
  limited test registration to the harness and the selected test class
  and still exhausted heap before the Nether checks. D55 stopped the
  separate heap capture in `heapCapture-write.log` during startup.
  A simultaneous directory walk of old build outputs increased the
  reclaimable slab and was stopped. Avoid broad archive walks with
  limited RAM. Keep all incomplete worlds isolated. Preserve the
  standard spawn workload for acceptance.
- The separate controlled-floor replay first forwarded the default
  WorldView height query to a missing dimension on its proxy
  (`trace.log`). The named-only diagnostic in `trace2.log` exposes
  the source bounds directly. It verifies placement only. Do not infer
  real world publication, survival across owner collisions, restart,
  performance or release readiness from its results.

- **P5.2 / P5.13 · Copy retry and page worker retirement at 1a06042.**
  Evidence under `build/gates/phase5/restart/requirements/connections/clipboard-1a06042/`.
  In `red.log` four tests failed. Cancelling a formatted copy still allowed
  a native write callback. Active or waiting requests could deny the first
  request after a correction, cancellation or reconnect. Checking the old
  view only at publication was too late for queue admission.
  After the copy fix `fabric.log` still failed one of 59 cases. A placement
  with pending credit triggered `Read end dead` in the writer. A Java pipe
  ties liveness to the last thread that read it. The next credited worker
  can be a different thread. The worker-exit fixture alone passed before
  repair in `pipe-red.log`, so keep the actual single-processor Fabric case.
  The diagnostic `pipe-worker.log` lacked Fabric mixins and access widening
  and failed two unrelated handler checks. The initial private display
  attempt `native.log` lacked Xvfb on PATH. Use the isolated tools under
  `restart/requirements/paste/usr/bin/`. The gate coverage assertion in
  `gate-red.log` caught the missing retry suite in P5.2.
  The expanded Fabric suite exhausted a 144 MiB heap in `focused.log`.
  The thread dump showed full young and tenured generations during
  block entity bootstrap. Keep sufficient heap for the vanilla registry.

- **P5.12 D64 · Nether pillar ownership and evidence.** In
  `connections/nether-9cb347c/red.log` the old generator assigned
  the vegetation-only marker to a fresh owner. Keep it on existing
  worlds. A new marker selects pillars. Counting basalt alone would
  include natural host rock. Require shafts in former air and identical
  saved locations in the live replay. D55 headroom remained below the
  standard writer requirement of 3,704 MiB after slab. Do not replace
  it with the reduced spawn workload. The first remap of the ordered
  inventory test pointed to an existing scratch archive and exclusive
  creation refused it. The separate `mapped-final/` run passed.

- **P5.12 D65 · Weeping vine reach.** The initial owner and inventory
  tests in `connections/vines-eda05cb/red.log` still selected D64 and
  omitted vines. The usual 16-row margin cannot cover a native tip
  22 rows below the origin. Preserve that margin for other recipes.
  Checking only visible blocks can leave a partial strand when a
  hidden cell conflicts. Test support, body and tip collisions on
  split views. D55 refused the job in `policy.log`. Keep that refusal
  separate from the later diagnostic run and the pending server replay.

- **P5.12 D66 · A stem through a vine.** In
  `connections/fungi-dd9aefb/red/mapped.log`, replacing a tip left
  all 16 bodies pending. Native huge fungus stems can replace vines.
  Retire the interrupted strand when freezing without changing earlier
  native reads. Preserve other strands and newer writes. The first
  named check was refused by D55 (`red.log`). Running the named game
  without Fabric failed registry access in `collision.log`. Use the
  intermediary game for plain storage tests and the Fabric loader for
  adapter access. `gate-red.log` caught the missing P5.6 test selector.
  The 53/53 registry result is specific to three biomes. Do not infer
  complete Nether coverage or restart safety from it.

- **P5.12 D67 · Basalt Deltas.** Under `connections/deltas-dc55000/`
  the initial game proxy delegated its bottom-height method to a
  missing dimension. The bare intermediary game also lacks Fabric's
  layer accessor (`initial/mapped.log`). Delegate height queries to
  the source view and run graph checks with the actual accessors.
  The first split loader omitted transformed accessor interfaces
  (`fabric/bounded.log`). Include the interfaces alongside targets.
  D55 refused two remaps (`bounds/map.log`, `pool/map.log`) and
  `fabric/owners.log`. The 84 MiB registry heap failed in
  `compact/mapped.log`. The interpreted native run used 106 MiB.
  `gate-red.log` caught the missing P5.6 selector. Do not infer
  a lava source's origin from the absence of a fluid tick. Require
  a recorded delta write on replay. Live server checks remain open.
  D55 admitted M2, M5, M6 and M8, then declined the separate
  P5.12 invocation in `p512.log`. No fresh gate result was generated.

- P5.12 D68, `connections/twisting-0629731/`. D67 missed the upward
  strand tag in the isolated block model (`geometry/baseline.log`).
  The first model compile omitted OreContribution and the first prior
  classpath omitted NetherVines. Include the matching contribution
  and publisher. The P5.6 selector check failed before registration
  (`gate-red.log`). D55 declined `pre.log` and `fabric/{vine,direct,lean}.log`.
  The admitted 60 MiB JVM exhausted heap during Minecraft bootstrap
  (`fabric/rising.log`). Do not shrink that bootstrap heap again or
  count the model as native generation. Replay the full registry,
  translated server and performance checks with sufficient headroom.

- P5.12 D69 in `connections/forests-28df462/`. A 32 MiB compiler
  heap exhausted while indexing the full classpath in `logic-build.log`.
  D55 declined the grouped and reduced builds in `main-build.log`,
  `selector-build.log`, `climate-build.log`, `stage-build.log`,
  `generator-build.log` and `binding-build.log`. It also declined
  Python ZIP expansion. Unzip with a class-only filter enabled an
  isolated storage compile and test. Do not count that as climate
  binding evidence. The new gate selectors failed first in `gate-red.log`.
  D55 also declined the combined metadata run and the isolated
  P5.12 invocation (`meta.log`, `p512.log`). No verdict was produced.

- P5.12 / P5.6 at 8976515. A count and locally consistent seed
  could miss a placement moved to another biome or step. Check the
  independent ledger. In `connections/verification-8976515/` the
  initial slot and gate tests failed before implementation in
  `slots-red.log` and `gate-red.log`. The earlier D62 control fails
  strict selection as expected. D55 declined the combined Python
  run (`inventory-tests.log`) and the grouped compiler in
  `connections/forests-28df462/integrated-build.log`. Do not treat
  archived D62 data as proof of the current five-biome plan.

- P5.12 / P5.6 at 6dcf9ed. D55 exhausted admission headroom after
  repeated compiler and server stops. In `connections/replay-6dcf9ed/`
  the combined extraction and control was declined in `reference.log`.
  Streaming extraction matched all 489 resource hashes in `resources.log`.
  The independent 12 MiB slot job was declined in `positions.log`.
  With 4,047,424 KiB available and 939,432 KiB reclaimable slab,
  effective memory was about 3,035 MiB, below the 3,072 MiB runtime
  threshold even before starting a job. No game JVM was running.
  Resume with the extracted registry control, inventory and gate-report
  tests, then compile and replay the cumulative D68 and D69 candidate.
  Do not count matching vanilla resources as UNBOUND placement evidence.

- **2026-12-31 · P5.6 / P5.12 · Unsupported checkerboard plant.**
  `build/gates/phase5/run-_ibqnbs_/` failed the write lifetime in
  `genRegisteredExtensionPatchFull`. At (228, 569, 302) the plant failed
  native placement on basalt after combining owners. Native private
  placement and successful registry checks do not prove survival on
  the final floor. Preserve this fixture, its nine-column search, and
  the original save rules. Do not force the ground back to nylium or
  delete unsupported plants from old saves. The v12 owner test failed
  against v11 in `restart/requirements/connections/ground-1276d3b/red.log`.

- **2026-12-31 · P5.6 · Fire above a lava source.** In
  `restart/requirements/connections/ground-1276d3b/paired-launch/`
  the first support fix passed the checkerboard restart but failed
  on translated standard Nether terrain. The isolated `fire/archived.xml`
  shows an age-zero fire at (218, 619, 285) on level-zero lava.
  `fire-red.log` reproduced the missing Netherrack check. Checking
  only the original nylium and soul soil misses competing lava writes
  and new soil from a vein. Keep the native fire state, placement,
  light and translation checks, and verify both final substrates.

- **2026-12-31 · P5.6 · Bootstrap-only block tags.**
  `ground-1276d3b/units.log` failed the positive nylium floor test.
  Bootstrap alone does not bind datapack tags. Do not depend on
  structure tests having run first or hardcode an exception for
  nylium in production. With explicit fixture tag setup and restoration
  `units2.log` passed the focused suite.

- **2026-12-31 · P5.13 · Reopen prompt.** The pre-restart receipt
  parser failed two replay tests in `connections/restart-clipboard-1276d3b/red.log`.
  The first integrated restart in `package-ukpdhihp/rendered.log` reached
  step 26 and timed out on `class_405`, the vanilla backup prompt.
  A normal exit code did not mean a second join. Require both launches,
  joins, saves and shutdowns in order. Handle only the expected
  experimental-world prompt in this opt-in private replay. Never
  apply the handler to the human review client or an existing save.

- **2026-12-31 · P5.12 · Packaged integrated enrollment still incomplete.**
  `package-gtw1fye4/rendered.log` reported existing data on the new
  primary Overworld and no matching runtime height for the vanilla
  Nether and End. The review helper uses separate UNBOUND dimensions.
  A clipboard pass there cannot certify default enrollment. Trace fresh
  creation and native controller ownership before changing the guard
  that protects existing saves.

- **2026-12-31 · P5.6 · Lower Nether light halo.** At 9771ac2 the
  complete dimension rerun failed on pair 12 after the selected Nether
  placement checks had passed. See [the exact difference](docs/phase5-worldgen.md#nether-pair-12)
  and `run-4pyfty91/`. Do not omit Y −129, round off a level of light,
  or substitute a fresh standalone pair for the original batch history.

- **2026-12-31 · P5.6 · Extension light outside the build range.**
  Four tests in `connections/halo-bb6349a/red.xml` failed at 0 instead
  of 1 after a dark import. Scanning only real sections misses a path
  through light-only storage. Rechecking every outside section as air
  would erase hidden sources on clipped or paged windows. See
  [extension boundary light](docs/phase5-worldgen.md#extension-boundary-light).

- **2026-12-31 · P5.13 · Insufficient old receipt and M1 admission.**
  The old clipboard verifier failed two new tests for three lifetimes
  (`connections/clipboard-2287b29/red.log`). Require ordered shutdowns,
  joins and explicit correction and dimension receipts. A 6,500 MiB
  M1 estimate also failed D55 admission before launch (`M1.log` in
  that directory). Use the [lower-memory build configuration](docs/phase5-resume.md#p513-corrections-and-end-restart)
  and keep the full system reserve.

- **2026-12-31 · P5.13 · Delayed messages.** The original three-lifetime
  verifier accepted the old receipt without delaying an actual paste.
  Two assertions failed in `connections/delay-e4feee7/red.log`. Require
  [all three delay observations](docs/phase5-resume.md#p513-delayed-play-messages)
  in order before the End retry, even when the final position matches.

- **2026-12-31 · P5.13 · Concurrent pastes.** The prior server selection
  passed without an active second upload. The selector assertion failed
  in `connections/isolation-5e4d560/red.log`. Require the
  [two-connection replay](docs/phase5-resume.md#p513-concurrent-pastes)
  alongside the permission and stale-credit case.

- **2026-12-31 · P5.12 · Primary noise spawn.** The tall fixture missed
  the native-height rejection in `connections/primary-c375539/red.xml`.
  Capturing a BlockPos local at the end of start-region preparation
  failed mixin validation (`injection.xml`). Capture the actual ticket
  arguments at insertion and [release that ticket](docs/phase5-worldgen.md#primary-noise-spawn)
  after the full preparation returns. Do not infer its position from a
  subsequent spawn read.

- **2026-12-31 · P5.12 · Native Nether pairing.** The first registered
  primary replay left the native Nether on bounded noise. The paired
  test failed in `connections/primary-c375539/nether-red.xml`. A bundled
  portal test cannot establish which native world acquired the edit or
  the entry anchor. Require both [live native keys](docs/phase5-worldgen.md#native-nether-pair)
  and both travel directions. The first mock receipt reused the runtime
  Overworld type on its Nether line (`pair-fixture-red.log`). Require the
  exact rendered Nether registration separately from the settings key.

- **2026-12-31 · P5.12 · Native End ownership.** The native End remained
  bounded after the primary enrolled in `connections/end-ebd07e2/red.xml`.
  Vanilla checks the original type key at construction and sends every
  attached fight to the same level.dat field during save. Expanding the
  type alone would lose the controller and leave its save slot exposed
  to the bundled arena. Require a [distinct gateway order](docs/phase5-worldgen.md#native-end-arena)
  after a dormant restart. The older receipt parser failed the expanded
  two-lifetime fixture (`receipt-red.log`).

- **2026-12-31 · P5.8 / P5.6 · First End entry.** The new native arena
  passed the portal replay while leaving the server 20,906 ms behind.
  The matched profiled baseline reached 22,584 ms. A successful frame
  switch did not bound the subsequent native pattern scan. See the
  [profile and search invariant](docs/phase5-performance-priorities.md#end-fountain-search-at-first-entry).
  `connections/fountain-d99c91e/red.xml` rejects searching empty sections
  at every height. Never skip an entire arena or assume every fountain
  has portal block entities. D55 declined the first full-heap test
  admission and two profiled client admissions before launch. Keep
  admission logs separate from complete replays. The focused JUnit
  run used one worker and a 512 MiB test heap.

- **2026-12-31 · P5.8 / P5.4 · Dragon readiness.** A replay without
  a live dragon passed the old parser. At 4e94aa7 first entry took
  5,186 ms through the live tick, with a 4,427 ms gap. Even a
  non-creating request can wait on the server thread. Do not treat
  a rendered platform as evidence of fight recovery or assume that
  checking one edge covers the portal discovery square. See the
  [paired replay](docs/phase5-performance-priorities.md#end-arena-readiness)
  and `connections/dragon-4e94aa7/{parser-red.log,red.xml}`.

- **2026-12-31 · P5.8 / P5.6 · Singular section NBT.** The native
  pass-through failed three tests in `connections/palette-ae8e255/red.xml`.
  A first template implementation saved allocations but changed byte 33
  in an encoded state with properties. See `green-xml/` in the same
  directory, which contains one failure despite its name. NbtCompound.copy
  can reorder keys when rebuilding small maps. Require byte equality,
  independent nested results and the native order check in the
  [palette replay](docs/phase5-performance-priorities.md#repeated-section-palettes).

- **2026-12-31 · P5.6 · Dry native regeneration.** In
  `connections/palette-ae8e255/restart/GAMETEST_JUNIT_WRITE.xml` the
  ordinary terrain case failed all eight fixed coordinates before
  serialization. The End-only guard introduced at 76ec55a also
  excluded unextended dry native terrain. Never bypass the classifier
  or change coordinates to get a passing fixture. Require the same
  regeneration and neighboring edit assertions on both sides of
  restart. The separate void writer passed in this failed batch.

- **2026-12-31 · P5.6 · Test admission.** D55 declined the expanded
  suite before launch (`connections/palette-ae8e255/expanded-admission.log`).
  One worker with 896 MiB Gradle and 320 MiB test heaps ran the same
  20 suites. Keep the 2 GiB reserve and 1 GiB burst headroom intact.

- **2026-12-31 · P5.8 / P5.6 · Pristine snapshot ownership.** Under
  `connections/baseline-b0360ce/`, `red.xml` caught premature eviction
  when a consumed serialization object was used again. The old queue
  still held that object. `unknown-red.xml` caught a mutable byte-array
  subclass comparing equal before capture even though its copy returned
  itself. Keep identity lookup and eviction together. Require known
  ownership on both sides of the comparison or write the complete record.

- **2026-12-31 · P5.8 · D79 packaged replay.** In `package-1xtmaccc/`
  both spawn preparations and both maximum End tick gaps regressed
  against `package-12m3l5g7/`. Restart backlog reached 7,096 ms despite
  lower peak RSS. Neither restart recording sampled Baselines.capture
  or matches. Avoid attributing the delay to snapshot comparison from
  the isolation test. See `connections/baseline-b0360ce/*-restart.log`.

- **2026-12-31 · P5.13 · Inspection replay evidence.** In
  `connections/inspections-e0b32b0/`, `red.log` and `replacement-red.log`
  show that the previous verifier could accept a missing race. The
  first seven-case check rejected valid output because a substring
  count included the block-entity line in the block count
  (`replacement-python.log`). Match complete log suffixes, require
  each exactly once and verify ordering before the first shutdown.

- **2026-12-31 · P5.2 · JUnit class collision.** A report containing
  only DebugCoordinateTextTest satisfied a request for CoordinateTextTest.
  The two missing-selector regressions are in
  `connections/inspections-e0b32b0/gates-red.log`. Compare complete
  simple or qualified names. Keep display, text and paste suites explicit.

- **2026-12-31 · P5.8 · Private ore allocation and CPU.** In
  `connections/palette-90d11cb/red.xml`, 4,096 writes cost 131,328
  bytes against the 98,320-byte test budget. Paging with a doubling
  index saved 47.09% of allocation on the 256-owner trace but raised
  median thread CPU 6.74% (`paged-summary.log`). Separate page growth
  from index growth and measure both costs before selecting a policy.
- **2026-12-31 · P5.6 · Missing overlay coverage.** The selector test
  in `connections/palette-90d11cb/selector-red.log` exposed that the
  generation check could pass without OreWritesTest or OreBandWorkTest.
  Require both alongside the publication and native generation checks.
- **2026-12-31 · P5.8 · Interrupted packaged route.** In
  `package-bvnlqlj5/rendered.log`, the 1,600 MiB client restored the
  remote edit, then a worker exhausted heap growing a fastutil set
  in LightStorage.updateLight. The Nether trip logged both directions,
  but the next rebase rolled back after 60 seconds with 906 chunks
  loaded. The helper recorded FAIL at step 8. Terminated this isolated
  client during shutdown (exit 143). Preserve `pages-pressure.log`
  under `connections/palette-90d11cb/`. Compare retained save and
  lighting work before attributing the failure to the allocation site.
  Do not count the partial timings or the rollback as a passing route.
- **2026-12-31 · D55 · Publication replay.** D55 declined the 3,392 MiB
  Gradle/test estimate before startup (`palette-90d11cb/published.log`).
  Separate the smaller 384/320 MiB JVM profile from that attempt.

- **2026-12-31 · P5.8 · Uniform light output.** The first compression
  control compared a copy to its original (`sink-red.xml`). Compound
  iteration order can change on copy. Use equivalent copies on both
  sides of the exact-byte check. With that control the prior writer
  allocated 553,968 bytes for one column (`sink-red2.xml` under
  `connections/palette-90d11cb/`). Avoid exposing constant arrays to
  arbitrary output wrappers, including subclasses of DataOutputStream.
- **2026-12-31 · P5.6 · Output coverage and replay launch.** The
  selector lacked CanonicalWindowStorageTest and GenerationLightSerializationTest
  (`palette-90d11cb/sink-selector-red.log`). The first D81 private
  client attempt was declined before launch (`sinkclient.log`), then
  `compressed.log` failed before opening a display. Include the isolated
  `restart/requirements/paste/usr/bin` on PATH. The 2,416 MiB diagnostic
  process-tree cutoff polls at 10 ms. Keep the 1,600 MiB client heap,
  D55 reserve and stop headroom intact.

- **2026-12-31 · P5.1 / P5.8 · Stalled return with no holders.**
  In `package-u7yjacze/` the D81 output writer passed remote restart
  and both Nether directions. At step 8 the Overworld rebase reported
  zero holders for the final 45 seconds, rolled back to the exact
  source and shut down cleanly. The helper failed despite exit 0.
  This run had no worker heap failure. The old drain required both
  holders and visible entities to disappear before driving queued
  unloads. `palette-90d11cb/park-red.xml` shows two missed tracking
  transitions using a real ServerEntityManager with a no-op retirement
  step. The simulated callback order is a possible cause, not a trace
  of the live event order. Preserve both save fences and the deadline.
- **2026-12-31 · P5.1 / P5.8 · Parked travel replay.** The selector
  omitted the write fence and tracking cases (`park-selector-red.log`).
  D55 declined the 3,136 MiB combined task (`combined.log`). Retain
  the separate 320/256 MiB run. Despite a successful packaged trip,
  `package-wewnhye7/` gained 127,856 KiB peak client RSS over D79
  and the warning near Nether return rose from 2,776 to 8,441 ms.
  Do not equate a smaller isolated allocation with lower game RSS.
- **2026-12-31 · P5.4 / P5.8 · Cold portal preload.** In
  `restart/requirements/connections/return-9ad62cf/red-launch/verify-console.log`
  the native 289-column preload returned inline on the portal tick.
  `selector-red.log` also reproduced the missing P5.4 requirement.
  Retain the cold search, changed owner and fringe checks. Do not
  infer the entire 8,441 ms backlog from one sampled stack.
- **2026-12-31 · P5.4 · Shared-world timeout.** Standalone portal
  preload took 29 ticks. In `run-5yl2tq6f/gametest-r2txojcl-launch/runtime/junit.xml`
  its 6,000-tick timeout expired while earlier tests held the fixture.
  Use the harness queue timeout and enforce the original shared
  6,000 active ticks from lock acquisition across both requests.
- **2026-12-31 · P5.8 · Packaged client admission.** D55 declined
  `return-9ad62cf/primary.log` before launch. The staged directory
  `package-mncijyal/` provides no timing data. Keep the reserve and
  use a separate, smaller monitored process tree for the replay.
- **2026-12-31 · P5.8 · D83 replay.** In `package-quk2jamy/` the
  Nether return warning did not recur, but the interval still took
  about nine seconds. The JFR window showed 1.30 GB server allocation
  weight and 712 ms of GC pauses, up from 791 MB and 541 ms.
  Do not use the missing warning or one lower RSS peak as parity.
- **2026-12-31 · P5.1 / P5.11 · Signed numerical crossing.** Under
  `build/gates/phase5/restart/requirements/connections/boundaries-d8f2e1b/`,
  `red.log` shows the missing selector and both missing lifetime
  reports accepted. D55 refused the 896 MiB setup in `first.log`.
  The smaller 768 MiB writer in `small-launch/runtime/junit.xml`
  failed at the first upper biome. The test expected plains on both
  sides of a nonempty flat source. Check actual void above and plains
  below against the chunk, runtime query and generator separately.
- **2026-12-31 · P5.10 / P5.11 · Decimal comparison cost.** In
  `boundaries-d8f2e1b/layers-launch/verify-console.log` the signed
  compact checks took 124 and 119 seconds from join. Two thread
  samples show the native integer adapter rebuilding a radix power.
  `conversion-red.log` failed with 402,567,712 bytes allocated on a
  single conversion. `unit-selector-red.log` shows the missing test
  requirement. Keep the independent comparison in the replay.
- **2026-12-31 · P5.1 / P5.10 · Broad test heap.** The 256 MiB
  worker in `boundaries-d8f2e1b/broader-red-xml/` exhausted Java heap
  in `ExactInteger.range` during the huge diagonal stronghold case.
  The same selection passed with a 512 MiB heap and capped native
  pools. The larger heap leaves the small-heap failure unresolved.
  The stack alone does not attribute the failure to D84.
- **2026-12-31 · P5.8 · D84 combined server backlog.** The 896 MiB
  P5.1 writer in `run-s2qvfkfc/gametest-jr2ml8k5-launch/write-console.log`
  logged 27,605 ms behind at 22:25:35. The accelerated GameTest run
  cannot attribute this to a single check or prove stable gameplay.
- **2026-12-31 · P5.1 / P5.8 / P5.10 · Periodic face bases.** At
  937bb43 the 256 MiB worker passed the seven stronghold tests alone.
  Three of nine thread samples caught the one-bit shift in chart creation.
  The new isolated regression measured 375,756,384 bytes allocated for
  that shift. See `restart/requirements/connections/rings-937bb43/`
  (`strong-red-xml/` passed, `sample-*.txt`, `shift-red-xml/` and
  `selector-red.log`). Do not realign every page for a small carry.
  Cumulative allocation does not measure peak live heap or establish
  which individual call exhausted the earlier combined worker.
- **2026-12-31 · P5.8 · D85 backlog.** The combined P5.1 writer
  in `run-r53ywv61/gametest-872a2wr7-launch/write-console.log`
  logged 23,931 ms behind at 22:41:40. The verifier logged 2,903 ms.
  The small shift allocation win does not establish a TPS improvement.
  Measure the separate matched gameplay route before drawing conclusions.
- **2026-12-31 · P5.1 / P5.11 · Lost cross-chunk tie order.** See
  `build/gates/phase5/restart/requirements/connections/deadlines-14a34f6/`.
  D55 refused the initial 768 MiB server (`identity-red.log`). With
  640 MiB the earlier writer's four Crossing0 corner edits were all
  due at 10,000,015 with orders 0, 1, 2, 3. The verifier restored the
  deadline but every order became −1 (`identity-small/GAMETEST_JUNIT.xml`).
  Checking only queue membership or polling one chunk cannot detect this.
- **2026-12-31 · P5.12 · Underground sample.** The extended writer
  in `effects/GAMETEST_JUNIT_WRITE.xml` found only air in four adjacent
  sections at physical Y48–63 in the −2^63 frame. The volume alone cannot distinguish a cave
  from missing extension terrain. Keep the sections and check the
  independent column sample across the remaining vertical range.
- **2026-12-31 · P5.8 · Tick metadata.** `cost-red-xml/` recorded
  1,925,416 allocated bytes per repeated annotation of 4,096 active
  updates. Avoid three formatted coordinate strings and repeated lookup
  passes for each assigned tick. This probe excludes NBT creation,
  compression and disk writes.
- **2026-12-31 · P5.11 · First order restoration failed.** In
  `deadlines-14a34f6/columns/`, new work reused restored order at
  Crossing0. The writer recorded 4–7 for the lamps. The compressed
  records in `columns-nbt.log` included 30 lamp saves with simulation
  clocks and 19 without. None had order stamps. Do not assume a
  simulation tag is available at a separate return injection. Follow
  actual first-wins queue admission and preserve stamps on resave.
- **2026-12-31 · P5.8 / P5.10 · Rebuilt stationary axes.** A 512-step
  X-only loop with rational Y and sparse Z allocated 6,662,144 to
  6,944,408 bytes and replaced unchanged axis objects. See
  `deadlines-14a34f6/motion-red-xml/` and `selector-red.log`.
- **2026-12-31 · P5.8 · Restart budget and backlog.** D55 refused
  the 2,336 MiB launch in `deadlines-14a34f6/uncapped.log`.
  `native-red.log` shows the larger explicit profile still budgeted
  2,176 MiB for the child before the 896 MiB caps were implemented.
  With caps the P5.1 writer in `run-qgoww42b/` still reached 24,998 ms
  behind. P5.7 peaked at 3,071 ms in `run-o3zjg93f/`. Do not attribute
  an accumulated backlog to the last route in the log or treat these
  isolated runs as a matched TPS measurement.
- **2026-12-31 · P5.7 / P5.12 · Mixed scheduler metadata.**
  `deadlines-14a34f6/generation/GAMETEST_JUNIT.xml` failed the original
  P4.1 neighbor test. Scheduling an ordinary block update caused both
  generated water records to acquire a deadline of 63 and orders −2, −1
  in one recipient only. Both copies still had the correct five-tick
  delay. Keep the full NBT comparison. For slabs, inspect each scheduler
  separately even though vanilla serializes the pair together.
  `pending-selector-red.log` also demonstrated that the earlier P5.7
  selector missed these checks. Keep both generation controls in P5.7.
  The repaired verifier in `split-launch/` logged 13,357 ms behind.
- **2026-12-31 · P5.8 · Combined test worker pressure.**
  Stopped the isolated serial-GC run in `deadlines-14a34f6/split-broad.log`
  while the horizontal magnitude fuzz test was running. The 256 MiB
  worker reached 546 full collections taking 171.531 seconds and
  98.58% old-generation occupancy (`serial-gc.txt`, `serial-threads.txt`).
  No pass from partial output. This is a test JVM, not a gameplay profile.
- **2026-12-31 · P5.1 / P5.8 · 512 MiB combined travel.** The
  writer in `run-iclkentf/gametest-hiwsvc74-launch/write-console.log`
  exhausted the Java heap around Crossing0. The first trace includes
  NbtCompound.write, NbtPayload.encode and UnboundStorage.writeCaptured.
  This identifies the failed allocation, not the largest live owner.
  The focused signed replay and P5.7 fit this heap separately.
  No complete writer report. See `deadlines-14a34f6/tight-red.log`
  for the missing 768 MiB native-pool option before the retry.
- **2026-12-31 · P5.1 / P5.8 · 768 MiB combined travel.**
  In `run-zeepkped/` the writer completed the signed routes, then
  exhausted the Java heap on IO-Worker-9 in RegionFile.writeChunk.
  The runner caught the console exception despite writer XML. Backlog
  reached 27,523 ms. Keep the runtime failure check. Metaspace used
  99,101 KiB during shutdown and the code cache peaked at 50,161 KiB
  (`768-gc.txt`, `768-code.txt`). The narrower metadata option initially
  failed its budget test in `metadata-red.log`. No conclusion on live
  ownership can be drawn from a failed path string allocation.
  The 896 MiB retry in `run-rr893dbx/` passed P5.1 but logged
  25,695 ms of writer backlog. Keep TPS and whole-game RAM open.
- **2027-01-01 · P5.1 / P5.8 / P5.10–12 · Terrain windows.**
  In `connections/owners-b495dc7/red.log` the warmed 1,024-pair batch
  allocated 19,883,928 bytes rebuilding exact bases. Do not recreate
  frame arithmetic for each neighboring feature. The selector control
  in `selector-red.log` caught the missing regression suite. D55
  declined the first 1,760 MiB halo test (`halo-red.log`). A smaller
  256 MiB test heap exposed a direct projection of −2,147,483,585
  instead of 2,147,483,567 at the upper physical edge
  (`edges-red-xml/`). Bound the physical margin before adding 64.
  In the two writer diagnostics, compact tall total allocation sample
  weight increased and shutdown waited 27,412 ms after the change.
  Do not extrapolate the focused allocation win to TPS or parity.
- **2027-01-01 · P5.1 / P5.13 · Isolated replay setup.**
  The first X11 launcher lacked Xvfb on PATH (`owners-b495dc7/x11.log`).
  Use the existing private tools in `requirements/paste/usr/bin/`.
  The full P5.1 preflight declined admission while the standalone
  clipboard JVM still had idle IO workers (`metadata-travel.log`).
  No combined server ran. Wait for process exit, including worker
  timeout, and check available memory after slab before further jobs.
- **2027-01-01 · P5.6 / P5.8 / P5.10 · D88 position seeds.**
  In `connections/writes-c22fc23/` the direct 1,024-seed sweep
  allocated 20,055,888 bytes (`red.log`). Retaining only base
  residues and width still allocated 4,983,080 bytes
  (`budget-red.log`). Avoid repeated general reduction and digest
  construction on every cache miss. Keep the position digest separate
  from the field digest and keep full addition at marker boundaries.
  `selector-red.log` exposed missing P5.6 seed coverage. The initial
  trace reader split the timestamp into the filename (`before:23:54.io`).
  Use the corrected `before.io` and `after.io` for source attribution.
  The signed replay retained 2,096 and 2,428 ms of startup backlog.
  Do not infer TPS, RAM parity or complete P5.1 from it.
  A second regression through the installed biome hook confirmed
  18,422,720 bytes for 1,024 selected cells at c22fc23
  (`biome-red.log`). Keep the independent eight-corner oracle and
  both allocation limits. The new test passed in `biome-green.log`.
- **2027-01-01 · P5.8 / P5.13 · D89 clipboard verification.**
  In `connections/copied-eb3b261/` the 1,219,082-character command
  allocated 67,606,384 bytes at eb3b261 (`red.log`). Avoid cloning
  the payload for CRC and encoding the entire value twice during
  paste. The first change still allocated 51,517,016 bytes
  (`first.log`). Verify the Base64 tail independently of the
  canonical binary comparison. A valid checksum alone admits aliases.
- **2027-01-01 · P5.11 / P5.12 · Shadow under the walking fixture.**
  The new column test expected full sky below the opaque 5×5 platform
  at (0,0) in the positive void. Crossing0 failed at Y = −2032
  (`copied-eb3b261/void-light-red/write.log`). This was an error
  in my expected light model. Check lateral attenuation from the nearest
  unblocked column and keep the full sky check outside the shadow.
- **2027-01-01 · P5.6 / P5.8 · D90 native ore capture.**
  In `connections/ore-c3711f1/`, `export.log` and `before/write.log`
  record D55 refusal before start. The export used a smaller JVM.
  Both actual JFR jobs cap direct buffers at 32 MiB and retain the
  usual extra 544 MiB for other native costs plus 64 MiB for JFR.
  The first standalone fixture depended on implicit Minecraft startup
  (`red.log`). Bootstrap registries before constructing the world proxy.
  `budget-red.log` recorded 37,495,680 bytes for 312,464 height calls.
  Swapping MixinExtras 0.3.5 for 0.5.5 in a disposable worker kept all
  five generated local holders per query. Avoid a version change as a
  fix. The P5.6 selector missed GenerationWritesNativeFeatureTest
  (`gate-red.log`). Keep actual native host checks in the gate.
- **2027-01-01 · P5.8 · D90 whole-writer comparison.**
  Removing height-capture holders saved 120 bytes per query in the
  controlled scan with escape analysis disabled. In the single pair of
  checkerboard writers (`ore-c3711f1/profile.log`) total JFR allocation
  weight grew from 13.78 to 14.56 GB and GC pauses grew by 162 ms.
  Login through receipt took 14 and 15 seconds with one-second
  resolution. Do not extrapolate a speedup or RAM parity from the
  allocation control. The chained operation arrays and vein work
  remain substantial. Preserve the host predicate and write order.
- **2027-01-01 · P5.1 / P5.12 · D90 checkerboard evidence.**
  Both malformed captures and writer-supplied observations could
  accompany a passing XML result (`ore-c3711f1/observer-red.log`).
  Do not infer biome coverage from the method name. Require the
  archived reader data and check both lifetime reports and every
  expected cell. Negative cases passed in `python-final.log`.
- **2027-01-01 · P5.8 / P5.12 · D91 mixed terrain seams.**
  In `connections/veins-1c9e0b7/red.log` the original sampler used
  631 bytes per mixed point. Removing axis objects reached 64 bytes.
  The first short timing control disabled escape analysis and one
  candidate JVM was slow throughout (`seams.log`). Median grid and
  block times rose from 16.67/17.55 ms to 24.38/24.40 ms. A longer
  repeat accidentally used 116,768 points and stopped before the fourth
  JVM at D55 admission (`steady.log`). A disk usage walk over historical
  test files increased slab usage and was stopped. Avoid recursive
  scans and keep interrupted runs separate. A complete 32,768-point
  run with normal optimization and longer warmup (`warm.log`) still
  lost 3.1% on grid time. Preserve the allocation improvement while
  profiling grid traversal separately. No vanilla parity result.
- **2027-01-01 · P5.1 / P5.13 · D91 selection archives.**
  The prior report path ignored stale selections and discarded the
  reader's command and axis files (`veins-1c9e0b7/receipt-red.log`).
  Keep the files with the correct dimension and lifetime. Require
  complete commands, matching axes and five distinct poses in the
  eight-step return. Check actual positions separately on X11.
  Archive shape alone cannot prove exact numerical values.
- **2027-01-01 · P5.8 · D91 server diagnostics.**
  D55 refused the JFR process and first reader before either launched
  (`veins-1c9e0b7/record-refused/`, `reader-refused/`). The direct
  writer retained 64 MiB direct buffers where the JFR configuration
  used 32. Its 1,232 MiB estimate allowed 512 MiB additional overhead,
  32 MiB less than the standard isolated profile. It peaked at
  870,088 KiB and maintained at least 3,469 MiB available after slab.
  Derive future estimates from the emitted flags with all 544 MiB of
  overhead. Do not credit this as a matched parity run.
- **2027-01-01 · P5.8 / P5.12 · D92 repeated private samples.**
  The old per-column constructor allocated 764,680 bytes on the nine
  overlapping owners (`columns-e008067/red.log`). Reusing just
  descriptors leaves duplicate density work at the same positions.
  Keep the grid inside the worker's band. Mutable cursors cannot be
  shared by tasks and sky island shapes require their original bounds.
- **2027-01-01 · P5.1 / P5.6 / P5.13 · D92 missing writer observations.**
  In `columns-e008067/archive-red.log`, the old runner discarded
  the pre-save capture and P5.6 omitted the new geometry suite.
  Two identical reopen results cannot detect a change common to
  both readers. Freeze the writer output separately and require
  the actual before/after comparison and selected suite.
- **2027-01-01 · P5.8 / P5.12 · D92 spawn budget.**
  D55 declined the first writer at admission (`columns-e008067/refused448/`).
  The separate two-processor run in `heap416/` exhausted 416 MiB
  preparing normal spawn, before the test. The JVM reported that
  SIGTERM also exhausted heap. Only that disposable process was killed
  after verifying its PID, working directory and selector. D55 kept
  3,590 MiB available after slab. Do not reuse the partial world.
  The D90 JFR recorded 100,335,616 bytes maximum committed metadata
  and 2,391,046 bytes maximum sampled direct capacity. Use separate
  caps when fitting a larger heap, retaining the 544 MiB allowance
  and normal spawn workload. Record code cache pressure separately.
- **2027-01-01 · P5.8 / P5.12 · D93 native search and fixture.**
  In `connections/climate-f18e9b6/`, `red.log` failed both eager
  controls. The first standalone registry comparison (`fixture.log`)
  found no pending ring. The bootstrap registry lacks the datapack
  tags used to admit the placement. Require an explicit biome list
  and check index membership before measuring work. Do not credit
  equality of empty placement lists. Retain the installed-tag test.
  The full server with 384 MiB heap failed preparing spawn before
  any GameTest (`native/write.log`). D55 declined `serial/`,
  `serial368/` and `focus/`. Keep any smaller fixture separate.
- **2027-01-01 · P5.8 · D93 packaging.** A 224 MiB daemon ran out of
  heap remapping the JAR in `climate-f18e9b6/build.log`. D55 declined
  `remap.log`. The first compact Gradle launcher had a maximum below
  its initial heap (`compile.log`). Split compilation and remapping,
  specify both launcher bounds when reducing the client heap and
  account for the separate daemon even with --no-daemon. Only
  `compile2.log` and `single.log` reached successful Gradle builds.
- **2027-01-01 · P5.12 · D93 focused server.** Even a diagnostic
  with only the Overworld and testgena fixtures plus automatic
  dimensions exhausted 308 MiB during normal spawn
  (`climate-f18e9b6/pair/runtime/gc.log`, 305 MiB live after full
  collection). Its XML cannot count toward the gate. Do not repeat
  with smaller heaps or skip spawn in the acceptance run.
- **2027-01-01 · P5.8 / P5.10 · D94 repeated radix padding.**
  The D93 affected suite passed with high GC pressure. The thread
  sample at 130 seconds reached general range extraction while
  adding two periodic spans. `padding-4a7b4c6/red.log` failed the
  new face-sum budget at 20,108,296 allocated bytes. Do not rebuild
  low pages when only the high end needs padding. Preserve independent
  carry, root split and wire checks. D55 declined the original build
  before launch (`build.log`). Keep the system reserve unchanged.
  The smaller launcher compiled the production sources but remapJar
  needed a 4,795,663-byte direct buffer with 5,530,929 bytes already in
  use under an 8 MiB cap (`lite.log`). Allow 16 MiB for remapping and
  budget the additional memory. Never deliver the partial archive.
- **2027-01-01 · P5.10 / P5.13 · D94 mixed worker heap.**
  In `padding-4a7b4c6/affected.log` the combined 208 MiB G1 worker
  exhausted heap copying run metadata in ExactDecimal.canonical on
  the megabyte paste test. The main thread died. After confirming
  the launcher, classpath and failed selector, only that leftover
  Java process received SIGTERM. Two fresh Serial GC workers at the
  same heap passed 78 coordinate and 71 registry/storage cases.
  This changes both the collector and lifetime. It cannot establish
  which caused the difference or resolve the combined heap failure.
  Keep the megabyte case and its allocation ceiling.
- **2027-01-01 · P5.8 / P5.13 · D95 repeated decimal boundaries.**
  `decimal-fc4fd67/red.log` failed the shared endpoint and tighter
  allocation controls. Rebuilding two indices for every adjacent
  digit, sorting a validated stream and rematerializing fractions
  on integer translation wasted memory. Only reuse an input endpoint
  when its canonical bytes match. Keep malformed and sparse controls.
  D55 declined `pack.log`, `remap.log` and `single.log` before launch.
  The pinned Gradle launcher can avoid its extra daemon with an empty
  command-line org.gradle.jvmargs and explicit client JVM bounds.
- **2027-01-01 · P5.8 / P5.12 · D96 Amplified sources.**
  In `connections/islands-bf1ae3f/red.log` the adapter gave a generic
  rejection and the checkerboard codec refused compatible islands.
  Enabling the palette alone would still leave soil, trees and mushrooms
  on the stock biome. Require a versioned choice for the whole column.
  Unsupported entries such as desert remain bounded with a warning on
  fresh automatic selection. Existing owner mismatches must fail.
  In `before.log` open sky allocated 1,114,112 bytes for 1,024 tables.
  Never infer empty land from corners or a candidate list for just one
  point. Check the entire square. D55 declined `admission.log` before
  launch. The subsequent single-processor jobs kept the reserve intact.
- **2027-01-01 · P5.8 / P5.10 · D96 mixed heap.**
  `islands-bf1ae3f/affected.log` failed on a 208 MiB G1 heap with 24
  classes. The exact failing allocation was not captured. In
  `serial.log` the 256 MiB Serial GC diagnostic reached the last class
  but was manually stopped amid repeated full collections. Samples
  show radix trimming during subtraction and projection, and general
  subtraction in the signed corner oracle. Keep all 24 classes in the
  replay. Smaller groups and D95's 22 classes do not cover this load.
- **2027-01-01 · P5.8 / P5.10 / P5.11 · D97 corner projections.**
  In `connections/trim-bf1ae3f/`, `red.log` through `pages.log`
  missed the 8 MiB allocation bound. Trimming, sharing projected bases
  and avoiding repeated splits each helped. `hash.log` passed the
  focused tests but `affected.log` still exhausted 208 MiB after a
  full GC retained 205 MiB. `larger.log` passed with a 256 MiB heap.
  Do not infer live heap improvement from allocation totals. Compare
  `live.log` and `shared.log` with the 224 candidates still reachable.
  `width-red.log` caught duplicate widths. Retain weak ownership of
  both widths and child lookups. The new `weak.log` passed all 170
  cases at 208 MiB. D55 declined `admission.log` and
  `build-declined.log` before either job started.
  D55 also declined `land-declined.log`. The one-processor rerun with
  88 MiB metadata and 24 MiB code cache passed in `land.log`.

- D98, 2027-01-01, P5.8 and P5.10–13. In
  `build/gates/phase5/restart/requirements/connections/end-e5bbe07/`,
  `red.log` rejected the fixed End source, silently accepted an unknown
  generator field and allocated 4,653,056 bytes per warmed 8,192-query
  scan. Repeated exact band checks allocated 16,513,536 bytes in
  `band-red.log`. Do not enable an extension policy on native End
  terrain, assume pristine regeneration, discard the upper Nether
  feature band or rebuild noise state for an old column query.
  `compile.log` caught a duplicate local name, corrected before the
  passing 44-case `native.log`. D55 refused `admission.log` and
  `final-admission.log` before launch. Separate runs with one worker
  and bounded JVM settings passed. The signed X11 replay provides no
  live player traversal or proof for arbitrary symbols. Unsupported
  sources, FULL world generation, restart and vanilla parity remain open.

- D99, 2027-01-01, P5.8 and P5.10–13. Under
  `build/gates/phase5/restart/requirements/connections/end-sampling-9cf0003/`,
  `red.log` recorded the original End field fingerprint against a
  placeholder and measured 159,916,032 allocated bytes in a warmed
  8,192-quart lookup. Repeating island scans used another 58,671,104.
  Do not memoize a whole biome or arbitrary erosion by X/Z. Keep the
  capture in the island key, retain height-sensitive callbacks and test
  the signed reach of the center. `edge.log` and the byte-identical
  BIOMES and NOISE dumps cover the correction. Neither proves FULL
  compatibility or whole-game speed. D55 refused the first standalone
  remap in `remap-declined.log`. The same 504 MiB job passed after
  memory recovered. No paired run or visible client was launched.
  The combined 20-suite worker ran out of Java heap on 180 MiB
  Serial GC (`compiled.log`, `compiled-gc.log`, 173 MiB live at
  exhaustion). All 99 cases passed together on a 224 MiB G1 heap
  (`mixed224.log`). No test was removed. Heap and collector both
  changed, so this does not isolate the cause or prove game RSS.

- D100, 2027-01-01, P5.8 and P5.10–13. Under
  `build/gates/phase5/restart/requirements/connections/spread-feded8c/`,
  `red.log` failed the first-use and scan allocation tests at 9,838,336
  and 3,868,672 bytes. `weight-red.log` still spent 7,921,736 bytes on
  seven sparse offsets. Avoid building unused periodic quotients, deriving
  offsets by truncation or trusting a table index as proof of a cell hit.
  `verified.log` passed all 48 checks. Matching start candidates do
  not prove templates, completed terrain, live traversal or D34.
  D55 refused `production-declined.log` and `production-declined2.log`
  before compilation. Preserve the reserve for every stage.
  The direct remap of the prior named JAR differed from the production
  archive on 63 classes outside the five changed source families.
  Do not substitute the whole direct remap for a Loom build. The
  [isolated reader](docs/phase5-worldgen.md#d100-isolated-package-and-storage-replay)
  retained those Gradle entries and passed both storage reopens.

- D101, 2027-01-01, P5.8 and P5.10–13. In
  `build/gates/phase5/restart/requirements/connections/leaves-663a686/`,
  `red.log` spent 39,543,568 bytes on a 70,000-digit paste round trip.
  Avoid per-leaf arrays where the signed width is proven small. Never
  bypass minimal-width checks on a repeated endpoint. `green.log` passed
  the tighter allocation check but the reduced launcher omitted Gson
  and failed TreeAddressTest. Restore the runtime dependencies even for
  saved-address tests. `final.log` passed all 146 cases. Available memory
  was 3,482 MiB after slab against 3,552 MiB required by the single
  Gradle compiler run in `production.log`. Keep the
  [diagnostic package](docs/phase5-coordinate-alignment.md#d101-cross-version-storage)
  separate from release and review evidence.

- D102, 2027-01-01, P5.8 and P5.10–13. In
  `build/gates/phase5/restart/requirements/connections/routes-dc2fcc8/`,
  `red-contract.log` expected the wrong exception on invalid grid widths.
  Preserve GridMath's IllegalArgumentException. `red.log` failed both
  allocation tests. Dense shifts fixed the arithmetic alone (`split.log`).
  A single path still allocated 19,036,160 bytes on misses. Both early
  directory checks (`probe.log`, `open.log`) exceeded 10 MB. One short
  absence hint passed adjacent lookups but regressed shuffled ordinary
  lookups from 36.81 to 69.97 ms. Do not tune only for row scans, skip
  existing bucket checks or use the hash as authority. See the
  [four-region replay](docs/phase5-performance-priorities.md#d102-measurements).
  D55 declined the first packaged crash check in `check-declined.log`.
  The same 222 MiB job passed four cases after memory recovered.
  D55 interrupted the [compact recovery run](docs/phase5-performance-priorities.md#d102-compact-crash-replay)
  before seed 20261667 completed. No final crash report was produced.
  Do not count the unfinished case or add the overlapping scout cases
  to the completed count. A 32 MiB scout was also refused at admission
  in `scout-declined.log` and `scout-32.log`.
- D103, 2027-01-01, P5.8 and P5.11–12. The D102 driver counted two
  requests after DONE and recorded no writer exit codes. See the
  [recovery audit](docs/phase5-performance-priorities.md#d103-crash-outcomes).
  The original driver failed 13 assertions in five controls (`red.log`).
  The first repair accepted extra verifier output (`control.log`).
  Never count a kill request alone, accept just the first output line
  or combine D102 cases with the corrected run.
- D104, 2027-01-01, P5.8 and P5.10–13. The previous command writer
  allocated 9,111,496 bytes, above the new 8 MiB writer target. D55
  refused both focused builds, private X11 and the D103 control rerun
  in `connections/recovery-f588c16/`. See [pending evidence](docs/phase5-coordinate-alignment.md#d104-clipboard-to-storage).
  Never infer storage edits from a matching in-memory key alone or
  report candidate savings from the old build.
- D105, 2027-01-01, P5.10–11 and P5.13. A scaled anchor query alone
  omits the player's separate residual. At the positive half-anchor
  plus ½ this changes the chunk. See the [carry derivation](docs/phase5-coordinate-alignment.md#d105-player-fractions-at-scaled-anchors).
  D55 refused Python, Java and standalone Lean before launch. The
  previous linked proof log contains no residual theorem. Do not use
  either result for persisted ownership or numerical entry.
- D106, 2027-01-01, P5.1, P5.11 and P5.13. The GameTest gate could
  lose the original signed clipboard files after passing both XML
  records. See [frozen selections](docs/phase5-coordinate-alignment.md#d106-frozen-server-selections).
  The controlled run accepted a missing, replaced and stale file and
  failed to preserve an original before verification. Do not source
  the signed X11 comparison from an unrelated or mutable world.
- D106 packaged replay. In `package-rndt19x7/` the client exited zero
  while step zero reported a missing xdotool. Require the report and
  ordered lifecycle evidence even for a clean exit. The [fresh package](docs/phase5-coordinate-alignment.md#d106-frozen-server-selections)
  passed with the existing helper and library on the child paths.
  The 10,037 ms integrated startup backlog and the P5.1 writer's
  18,218 ms backlog remain performance concerns.
- **P5.8 January 1 at 0b6a863.** D55 declined the 7,168 MiB Amplified
  pair before launch. Preserve `research/0b6a863/generation/pair.log`
  under `build/gates/phase5/`. The serial profiles diagnose cost and
  cannot replace peer isolation or the matrix. Retry the paired run
  when admission permits. Keep the original heaps and system margin.
- **P5.10 binary threshold.** Lean 4.19 left two modulus-one
  simplifications open in `research/0b6a863/tree/first-proof.log`.
  The printed axiom list then included sorryAx. The explicit
  Nat.mod_one rewrites passed both standalone checks. Always require
  the compiler exit code and exact axiom list.
- **P5.8 P5.10 D108.** The initial factorial-based budget test stopped
  spending at zero. The replacement nested width detected an actual
  difference at 261,894 bits. Skipping the TREE period chain admitted
  a command that 0b6a863 refused. See `research/0b6a863/tree/naive.log`
  and `JUnit-uncharged.log`. Reject the direct return. Preserve exact
  charges and the period cache across different terms. The charged
  variant passed the test. Cold parser latency remains inconclusive.
- **P5.8 A2 heap log at 842fa04.** The native array profiler's last
  partial output buffer overlapped timestamped Java output once per
  lifetime. The strict line reader refused a truncated class name.
  See `research/d368ab0/first-owners/referrers.log` and `counts.log`.
  Removing the complete interleaved server lines restored every tag.
  Use a dedicated output file or flush while holding the probe barrier
  for future runs. Do not drop broken records or treat first reference
  as exclusive ownership.
- **P5.8 C1 at 842fa04.** D55 refused the 3 GiB heap capture before
  launch with 7,922 MiB usable and 8,192 required. Preserve
  `research/842fa04/snapshot/capture.log`. The independent 2 GiB
  inventory cannot replace a matched run. Even choosing the smaller
  sparse or existing encoding on each four-bit private body would save
  only 1.50 MiB before metadata. See `compare.log`. Revisit if a new
  route shows materially greater retention. Keep mutable storage intact.
- **P5.8 / P5.12 C2 at 0888b27.** See
  `research/0888b27/strips/{trace,fabric,replay,broken}.log`.
  Without Fabric JUnit the registry hit IllegalAccessError. Use the
  complete worker classpath. The two-row cache replay required 16,767
  samples for nine sequential owners against 2,783 shared today.
  Full tile materialization added 1,777 samples for one owner. Reject
  both for the current read order. Keep the caller drain and cancellation
  propagation. Removing either deliberately failed the worker tests.
- **P5.10–11 portal fixture at 8f016a6.** The −1/2 phase control
  using T/2 failed at 1,536. Its true local phase is 511.5. See
  `research/8f016a6/portal/direct.log`. A proof of dyadic alignment
  cannot omit the factor of three. Retain this control and use
  3T/2 + 1 for the common phase, with no change to saved addresses.
- **P5.13 / P5.8 admission at 8f016a6.** The clipboard wrapper lacked
  Xvfb on PATH and D55 refused the full Gradle retry. See
  `research/8f016a6/portal/{clipboard,private,isolated}.log`. Use the
  existing private tool directory and standalone Java runner for this
  diagnostic. D55 also refused P5.8 before launch (`matched.log`).
  Even the paired headless minimum needs 10,240 MiB after slab.
  Preserve the comparison settings and await sufficient headroom.
- **P5.6 / P5.9 / P5.12 D109 island SKY.** Equal imports can be
  equally stale. Reusing the ground cutoff left 15 below a closed
  shaft. Fixing the cutoff alone left 5 in an open shaft. Edge
  activation alone left an interior at 0. See
  `research/fbdc0ff/light/{red,two-red,first,dark}.log`. Require
  both faces, both directions of roof edits, the excluded upper
  guard and full section assertions before extending any skip.
  A separate 32-int face cache cost another 144 B and lost both
  striped p95 comparisons (metrics.log). Revisit only after a
  repeated real consumer improvement without the extra allocation.
- **P5.8 D109 settled SKY cost.** The first final/control pair
  slowed all three 3×3 scenes. Open median went from 0.252 to
  0.907 ms and allocated 3,096 B more. See
  `research/fbdc0ff/light/more.log`. Keep the correction. A faster
  implementation must beat the corrected control, retain all source
  checks and pass native consumers again.
- **P5.8 D109a.** Per-scan ChunkPos reuse saved 2,944 B for
  open and solid SKY but lost both open CPU and p95 comparisons.
  See `research/fbdc0ff/light/hoist-metrics.log`. Keep D109 without
  this change. Require reproducibly lower CPU on the same open and
  striped scenes before retrying. P5.9 separately logged up to
  20,947 ms behind in the cold googolplex walk at
  `d35-_x_0o4ob/logicalPortalWalkingAtColdGoogolplex/single-console.log`.
  A passing gameplay replay cannot certify sustained tick performance.
- **P5.6 / P5.12 D109.** Both boots in `run-1ja0p530/` reported an
  inline fill layer without a stable placement key in the flat reef.
  Preserve native delayed layers. Require source and off-band
  controls before claiming general support for inline placements.
  Gameplay checks passed with a worst backlog warning of 31,254 ms.
  Do not use this compact replay as the matched performance result.
- **P5.8 and M1 admission on 42d174c.** D55 declined both after
  gameplay. See `research/fbdc0ff/light/{matched,M1}.log`. Keep the
  completed offline build, earlier performance failures and these
  nonstarts separate. Retry with the same budgets when available.
- **P5.13 finite products.** Changing the source X constant by
  one in the isolated fixture gave 131057 instead of 131056 on
  the very first coordinate. See `research/fbdc0ff/products/x11/mutated.log`.
  Keep the expanded oracle independent of the parser. A round trip
  relative only to its own source would not detect this mutation.
- **P5.4 and P5.5 on 68b50a9.** The D55 compact gameplay job needs
  6,656 MiB after slab. Both invocations were refused before launch
  (see `research/68b50a9/gameplay/P5.4.log` and `P5.5.log`).
  Keep the same estimate for a later run with sufficient RAM. The
  signed portal subset in P5.9 cannot replace either check.
- **P5.8, 2151601, per-vein LocalRef slots.** Moving both captures
  to Share cut forced allocation from 88 to 40 B per write but
  increased normal mixed allocation by 420,152 B per 1,000 veins.
  See `research/2151601/hosts/score.log`. Do not promote this
  variant on forced-allocation results. Include both private and
  host-recording paths in subsequent trials.
- **P5.8, 2151601, single ore forwarding call site.** A single
  conditional try/finally saved only 2% of median mixed allocation
  while mixed CPU and elapsed p95 rose. See
  `research/2151601/hosts/both/summary.log`. Do not combine this
  change with the failed per-vein capture slots.
- **P5.6, 2151601, nested native ore controls.** Omitting leaveOre
  or forwarding the replacement instead of the observed state each
  broke the new test alone. See `research/2151601/hosts/lifetime/`
  broken.log and wrong.log. Keep restoration in finally and use the
  original match input even when a modded predicate throws on replay.
- **P5.1 and P5.12, D110.** An unkeyed snow fill and an identical
  authored layer had the same missing-key diagnostic in `twin/red.log`.
  Identify the private layer sequence before explaining the authored
  entry. The old in-band probes also tolerated extra torches at −317
  and 67. Both mutations fail the full-column assertion in
  `research/2151601/hosts/reef/{lowRun,highRun}/write.xml`. Their
  messages are in the XML, outside the console failure summary.
- **P5.8, 2151601, extracted ore forwarding helper.** Four mixed
  fixture pairs improved, but the reversed native writer used
  15,917,056 extra p95 RSS bytes, 3.321 more CPU seconds and more
  sampled allocation. See `research/2151601/hosts/server/order-result.log`.
  Keep the existing wrapper. Do not promote this helper based on
  the synthetic result or the first server pair.
- **P5.10 and P5.13, D111.** Before the change, domain, unsupported
  and budget failures all had the same Java type. See
  `research/b6fd3e2/refusals/red.log`. Preserve typed causes across
  the coordinate boundary. Do not parse exception text or replace
  an unresolved phase with zero, even for modulus one.
- **P5.8, 57d066b, placement streams.** The initial harness lacked
  registry bootstrap. After bootstrap, mapMulti preserved streams and
  draws yet saved zero bytes across both workloads and JVMs. Both
  custom p95s increased. Keep flatMap. See `research/57d066b/stats.log`.
- **D55, 57d066b.** M1, P5.4–5, P5.8 and full Phase 5 were refused
  before launch. See `research/57d066b/`. Resume with the original
  estimates when capacity is available. No stale JAR can qualify.
- **P5.6 / P5.12, D112.** Returning from a nested raw noise callback
  restored the active frame while the slot table still belonged to
  the inner frame. The outer 1.0 replaced the inner negative zero.
  See `research/a03a3a3/noise/{red,green}.log` and gate-red.log.
  Guard publication after the callback. A sequential A/B/A replay
  never exercised this transition. Keep RawOffsetSamplesTest in P5.6.
- **P5.8, a03a3a3.** Treating the first raw sampler frame as a
  logical memo miss misattributes all 2,846 matching checkerboard
  samples. See roots.log, strata.log and control/write.log under
  `research/a03a3a3/noise/`. Separate startup, native control worlds
  and actual terrain requests before changing memo capacity.
- **Standalone compilation, D112.** The first unit launcher omitted
  the test-only source root src/perf/java, losing ParityRuntimeControl.
  See `research/a03a3a3/noise/package/all-direct.log`. Mirror both
  test source roots from build.gradle and keep both out of the mod.
- **P5.8, D112 vertical corner reuse.** A short ABBA crossed a
  latency transition. A longer BAAB eliminated the apparent gain,
  with slower CPU in both directions and identical median allocation.
  Keep the old lookup. See `research/a03a3a3/noise/field/steady/`.
  Inspect per-round samples before relying on pooled medians.
- **P5.1 / P5.10, D113.** The first sparse reference accepted only
  int shift counts and the gate omitted the new suite. See
  `research/4cfd12c/dyadic/{compressed-red,gate-red}.log`. Bound
  only the carry after checking its sign bits. The first truncation
  mutant accidentally preserved −1 by using its signed bit length.
  Use magnitude bit length for the mutant (truncate-all.log).
- **D55 at 42c064f.** M1, P5.6, P5.1, P5.8 and full Phase 5 were
  declined before launch (`research/42c064f/admission/`). Retry
  with headroom at the same budgets. The focused JUnit runs cannot
  establish official server, package or paired results.
- **P5.2 / P5.13, D114.** Materializing two full text ranges failed
  the new 15 MiB paste limit at 16,988,656 bytes. A direct cast
  without the ASCII check accepted U+0100 above an original symbol
  and passed CRC. See `research/c86192c/ranges/{red,alias}.log`.
  Reject before conversion. Check actual retained text after failure.
- **D114 private display staging.** An in-place classpath edit
  redirected into an empty new file. The run stopped before Xvfb.
  Restored the earlier path, staged separate old and new classpaths,
  and checked the substitution before retry. See
  `research/c86192c/ranges/package/x11-prior{,-repaired}.log`.
- **D114 D55 admission.** The three-case writer saved correctly.
  Two verifier admissions failed before JVM launch. See
  `research/c86192c/ranges/verify{,2}.log`. Preserve restart/runtime
  and the frozen receipts. Retry the same verifier at 2,816 MiB
  when 5,888 MiB after slab is available. Do not borrow the prior
  52 selections to certify this run.
- **P5.8 / P5.12, b8a7d1b.** Smaller section cache rejected.
  The first compile lacked JetBrains annotations. The first
  loose-class trial loaded the original table (32 rather than 8).
  In isolated archives, the smaller table changed every corner
  release trace and missed both CPU thresholds. Never infer the
  loaded class from javac success. See A1.log, B1.log and score.log
  under `research/b8a7d1b/cache/`. No archive shipped.
- **D55 at b8a7d1b.** Admission refused M1, P5.1–2, P5.4–5,
  P5.8 and full Phase 5. See cache/admission under the same root.
  Retry unchanged budgets with capacity. Keep the new signed
  writer separate until its own reader runs.

- **D115 missing dirty logs, 419f410.** See
  `build/gates/phase5/research/419f410/barrier/{red,redAppend,shortRed}.log`.
  Skipping a missing path allowed eviction and exposed the staged value
  after a failed flush. Forcing a shorter prefix passed too. Never infer
  an intentional deletion from file absence or assume one write consumed
  a complete record. Preserve the live index and retry after restoration.
- **P5.8 DSYNC after D115.** The first fixture lacked a parent directory.
  The corrected 16-fork append replay under `barrier/dsync/absolute/`
  matched bytes but missed the latency and ordering thresholds. Median
  batch time rose from 1035.46 to 1038.82 ms and p95 append time rose.
  Keep force(false). Never substitute asynchronous acknowledgement.
- **D55 at 7b06460.** M1, P5.1, P5.8, full Phase 5 and the direct
  regular suite lacked capacity. See D115 admission and regular.log.
  Keep budgets unchanged. The [early save inventory](docs/phase5-performance-priorities.md#early-generation-records-at-7b06460)
  also ruled out exact-duplicate removal for repeated STRUCTURE_STARTS
  slots. All changed heightmaps on this fixture.

- **P5.8 worker groups at 86af5bf.** The compact fixture must enroll
  its slab layout. The first cost wrapper assumed /usr/bin/time.
  See [the corrected trials](docs/phase5-performance-priorities.md#synchronous-worker-groups-at-86af5bf).
  Grouping cut durable queue time and write bytes but increased allocation
  in ABBA, then CPU and median process p95 RSS in BAAB. Keep it isolated.
  Do not assume the test's contiguous runs reproduce live save order.
- **P5.8 column compression at 89878b6.** See
  [body-only and whole-column trials](docs/phase5-performance-priorities.md#column-encoder-at-89878b6).
  Isolated encoding cut scratch, but the live caller used more CPU in
  both body-only schedules. Sharing through metadata and halos missed
  both live medians. Keep the original writer. Separate sync stalls
  from encoding before attributing wall time to compression.
- **D116 checkerboard Y at 7aada37.** A return walk with all Nether
  selections shifted together passed both structural audits. See
  `build/gates/phase5/research/89878b6/writer/red-archive.log`.
  Compare source and scaled heights and keep a separate packaged
  scaling check. Two internally consistent walks can still disagree.
- **D55 at 2bdd2f0.** M1, P5.1, P5.2, P5.8 and the aggregate were
  refused before launch. See D116 admission. Do not combine the
  previous archive with current code as proof of a fresh game run.

- **P5.2 / P5.13 D117.** A 14 MiB check still passed the old
  14,550,336-byte paste. At 14,000,000 bytes it failed with
  14,550,256 allocated on the third paste. See
  `build/gates/phase5/research/2d95fd2/paste/{red,control,green}.log`.
  Do not confuse the units or reuse the decoded bytes as scratch.
  Comparing against overwritten input would lose the independent
  check on noncanonical encodings with valid checksums.
- **D117 admission on f5e1d6d.** See the [five D55 refusals](docs/phase5-performance-priorities.md#d117-admission-on-f5e1d6d).
  The direct HUD launcher does not replace P5.2. Retry with enough headroom.
- **P5.4 / P5.10 D118.** At 7240d8e the quotient had distinct
  objects at a shared digit boundary. Two-axis division used
  31,980,880 bytes. The ordered pass fixed that fixture. Mixed
  sparse p95 rose 37.27% and a separate larger-batch packaged
  repetition did not reproduce it. Keep both
  [measurements](docs/phase5-coordinate-alignment.md#d118-ordered-nether-division).
  Recheck under live gameplay before drawing latency conclusions.
- **D118 admission on 199d2fd.** [Seven D55 refusals](docs/phase5-performance-priorities.md#d118-admission-on-199d2fd)
  before launch. Preserve the old restart writer. Require additional
  headroom before running its verifier and the normal full gate.

- **D119 / P5.12.** Short-window resolution did not protect
  already-tall or explicitly logical worlds. The D118 diagnostic
  JAR accepted four invalid registry cases. Moving validation
  after taking first-write evidence also left the valid retry
  bounded. See [the two controls](docs/phase5-worldgen.md#replay)
  and `build/gates/phase5/research/47cc283/registry/latecheck.log`.
  Do not trust a matching type key or consume creation before validation.
- **D119 admission on d3da559.** [Five D55 refusals](docs/phase5-performance-priorities.md#d119-admission-on-d3da559).
  Keep the production-mapped test launch separate from a real world
  boot, packaged gameplay and the full performance comparison.
- **D120 / P5.6, P5.8 and P5.12.** On D119, saving 1,024
  untouched initialized dark sections allocated 2,252,800 bytes.
  The raw NBT array aliased the live layer. A tag edit changed
  the live value to 12, and a live edit wrote 13 to the reopened
  column. See [the packaged controls](docs/phase5-performance-priorities.md#packaged-and-lighting-controls).
  A name-only hook search also matched a generated bridge.
  Require the actual signature. Never treat a cleared layer or
  previously exposed bytes as known dark from the class alone.
- **D120 admission on 0ea8371.** [Six D55 refusals](docs/phase5-performance-priorities.md#d120-admission-on-0ea8371).
  The serializer hook and in-process store reopen cannot establish
  full server shutdown or the matched RSS and generation requirements.
- **D121 / P5.6, P5.8 and P5.12.** The [deep extension fixture](docs/phase5-performance-priorities.md#d121-generating-dark-sky)
  at e45e3db retained 528,384 avoidable bytes per full column.
  The old diagnostic JAR failed the compact SKY assertion too.
  Do not replace explicit darkness with a missing native layer.
  A real split column-enable batch can turn it bright. The new
  fixture cannot establish the frequency or RSS gain on D34.
- **D121 admission on 4e37064.** [Eight D55 refusals](docs/phase5-performance-priorities.md#d121-admission-on-4e37064).
  Keep the compact diagnostic archive separate from the ordinary
  Gradle build and rerun the refused jobs with sufficient memory.
- **D121 / effective SKY follow-up at 7e5c4aa.** A bare provider
  expanded all 256 saved SKY tags. [Installing the real domain](docs/phase5-performance-priorities.md#d121-configured-deep-sky)
  reduced that count to zero with unchanged code. Reject changing
  PublishedSky.uniform for this case. Require evidence from a
  configured in-domain workload before revisiting that shortcut.
- **P5.6 / D121 remap.** The test remap using a symlink for the
  production class directory left LogicalChunkGenerator.getBiomeSource
  named. The Nether boundary case failed with NoSuchMethodError.
  Resolve the directory before remapping. See intermediary/ and
  realpath/ in the [configured run](docs/phase5-performance-priorities.md#d121-configured-deep-sky).
- **P5.8 / D121 process memory.** In the configured comparison,
  three of four candidate JVMs showed higher p95 RSS than their
  paired controls despite lower live heap. Do not claim a client
  win or promote any VM setting from this fixture.
- **P5.2 / P5.8 / P5.13 D122 at f711985.** Static inspection found
  a retry could expose a page after a failed lookahead. Do not reset
  the offset and leave the reader live when verification fails.
  [The candidate and regression cases](docs/phase5-performance-priorities.md#d122-continuation-reads)
  passed on the [admitted retry](docs/phase5-performance-priorities.md#d122-measured-continuation-reads). D55 first refused the Java and Python
  runs. Retain those refusals separately.
- **D122 / P5.2 method coverage.** The archived Gradle XML has
  only the three pre-D122 storage tests. Requiring the class alone
  would miss both retry regressions. Preserve this [negative
  control](docs/phase5-performance-priorities.md#d122-continuation-reads)
  which the method check rejected. Fresh P5.2 passed.
- **D106 / P5.13 private X11.** Without the three receipt directories
  the ordinary diagnostic can pass using generated positions alone.
  An older XML with 52 true markers also lacks a current run identifier.
  Keep both out of restart acceptance. D55 declined the [frozen replay
  and controls](docs/phase5-clipboard.md#frozen-private-replay) before
  the [admitted D122 run](docs/phase5-clipboard.md#d122-replay-results)
  rejected the old XML and verified the new selections.
- **P5.6 / P5.12 evidence at f711985.** The old passing lighting
  reports omit five required tests. Mixed seam allocation could also
  return early if counters were unavailable. Preserve the [old XML
  and admission logs](docs/phase5-coverage.md#stale-lighting-reports-and-counters).
  D55 initially refused the local checks. See the [fresh controls](docs/phase5-coverage.md#d122-coverage-replay) for the seven omissions and new samples.
- **P5.8 / 6df44f5.** D55 refused paired admission. In the
  [sequential Amplified control](docs/phase5-performance-priorities.md#d122-amplified-control)
  p95 and mean generation gaps exceeded 60 ms and CPU was 3.01×
  vanilla. All ten slowest generations had seven private and three
  public noise calls. Reload also stalled with zero generation.
  Do not count lower solo RSS as parity or blame all delays on noise.
- **P5.12 / P5.13 rendered package selection.** A package and its own
  manifest could agree after substitution of the wrong build. Seven
  [negative cases](docs/phase5-clipboard.md#replay-provenance) escaped
  the original launcher. Keep the independent production digest check,
  commit and dependency controls. Do not infer a complete clean rebuild.
- **D54 / P5.8 Zig SKY exchange.** The initial five-flag handoff
  matched 6,684,061 events but saved only 5.66% mixed CPU versus
  the required 10%. Blocked sections were slower and median sampled
  process p95 RSS was higher. See [the first trial](docs/phase5-performance-priorities.md#d54-zig-sky-source-trial).
  Do not ship this exchange or extrapolate mostly open sections to FPS.
- **D122 attribution at 6df44f5.** The summary compared JFR output
  paths as JVM policy and the strict retry found four differences in
  per-request noise counts. See [the profile](docs/phase5-performance-priorities.md#d122-attribution-on-the-same-coordinates).
  Validate each path and keep both controls. An intermediate inspector
  also had a syntax error. No rerun of the game or matching credit.
- **D54 packed SKY.** The revised exchange still cost 36.6% more
  CPU on blocked sections. [Keep the experiment isolated](docs/phase5-performance-priorities.md#d54-packed-sky-events).
  The source routine did not appear in reload execution samples.
- **P5.8 extra SKY admission scan.** Avoiding JNI on blocked sections
  by scanning all 256 floors again took more CPU than the transfer
  in this workload. See [the rejected bypass](docs/phase5-performance-priorities.md#d54-rejected-admission-scan).
  Preserve the first east/west control failure on the new last-cell
  fixture. The isolated direction control then failed at mask 8.
- **P5.10 index and linkage.** The former standalone success lacked
  a negative index control. Both current compilers rejected the
  [wrong index at height zero](docs/phase5-coordinate-alignment.md#d107-fresh-index-control-and-rebuild).
  D55 refused the initial 3,072 MiB linked check after rebuilding
  all 169 modules. Keep the original refusal separate from retries.
- **P5.8 / b679602.** The [same-section SKY lookup](docs/phase5-performance-priorities.md#rejected-same-section-sky-lookup)
  skipped many presence tests but missed the CPU target and worsened
  mixed p95 by 18.38%. The first wrapper missed Fabric's prefix.
  Keep A1, the shadow assertions and raw fields. No production change.
- **P5.8 and full Phase 5, 31b4114.** After all [five focused
  gameplay retries](docs/phase5-coverage.md#d122-remaining-focused-gameplay-at-31b4114)
  D55 declined full and paired launches before execution. The D35
  stress backlog reached 23,808 ms. Do not infer TPS or parity from
  a passing portal check or lower either admission estimate.
- **P5.6 and P5.8, c7a4904.** [D123 controls](docs/phase5-performance-priorities.md#d123-light-queue-growth)
  showed that fixing queue drain still left 5,243,056 bytes of
  allocation on growth for 2 MiB of work. Do not infer both costs
  from a drain test. The old XML omitted three queue methods.
  In `build/gates/phase5/research/c7a4904/sky/gate-tests.log` two
  3 GiB launcher fixtures inherited the compact profile and failed
  before exercising their intended launch and abort paths. Isolate
  the fixture environment and exercise both host settings.
- **D54, c7a4904.** The previous SKY checker accepted a deliberately
  corrupted unused event slot despite checking 6,684,061 returned
  events. [The guarded slice](scripts/lighting/README.md#reproduction)
  caught the changed byte at offset 7,168. Do not rely on returned
  values alone. The blocked scene still rules out adoption.
- **P5.8, 210cfee.** [D55 refused both comparison sizes](docs/phase5-coverage.md#p56-restart-on-d123).
  The focused restart pass cannot replace the timing and process
  measurements. Keep the same admission budgets for the next build.
- **P5.6 / P5.8, D124.** [Longer roof trials](docs/phase5-performance-priorities.md#d124-warm-roof-comparison)
  reversed the apparent win from the smaller array on its own.
  Reject the minimum-only and rim-only variants. The floor-only
  fill missed uneven p95 and the general fill hurt sparse holes.
  Keep six warm scenes, the original three and signed correctness
  controls. In light-Vsx29K45 the direction mutant stopped on the
  last-cell test before mask 8. Run both controls in the corrected
  order as in light-M7iq0IjL.
- **P5.8, sparse shafts.** The split lighting loop and row minima
  missed p95 by the trial rules. Separating cutoff collection still
  missed CPU. See [the measured regressions](docs/phase5-performance-priorities.md#d124-warm-roof-comparison).
  The instrumented split run reproduced a spike every seventh
  pass. The post-run reader had a stray space in its filename.
  Preserve compiler.log and jit.xml. Do not assign a cause from
  periodicity or treat the later mask win as a JVM diagnosis.
- **P5.8, 9dfd13e.** [D124 restart and memory receipts](docs/phase5-coverage.md#p56-restart-on-d124).
  Neither 7,168 nor 5,120 MiB fit above the reserve. Wait for real
  headroom. Never infer process RSS or vanilla parity from the
  reduced caller allocations or the six-scene CPU result.
- **P5.13, D125.** Independent packaged and X11 successes could refer
  to an old server archive. Require both server lifetimes, the effective
  classpath, selected build and unchanged reports. Keep the initial
  missing-module, malformed test and missing-reader logs separate from
  the 172 passing controls under `research/026f65e/chain/`. In native.log
  D55 found 6,975,932 KiB after slab against 7,340,032 required. No
  native record. Keep the reserve and rerun the full chain on any
  changed revision. See [D125](docs/phase5-clipboard.md#d125-restart-records).
- **P5.8, 9dc4bd4.** [Packed direct sky writes](docs/phase5-performance-priorities.md#d124-packed-writes-rejected)
  reduced combined CPU but regressed striped roof p95 by 11.97%. Keep
  D124. Do not substitute an average saving for each scene's limit.
- **P5.8, c94fbf7, private placement.** [Two growth trials](docs/phase5-performance-priorities.md#first-page-of-private-ore-writes)
  saved allocations in the dense replay. The denser lookup cost 7.41%
  more CPU. Faster early growth cost extra bytes on 2,299 of 12,644
  checkerboard owners and whole-process CPU rose in all three comparisons.
  Keep D80. The size meter first omitted the control classes from its
  compile path. Use sizes-compile.log. Discard the truncated shutdown
  log and its zero estimate. Check all growth counts against the completed
  size file as in [the census](docs/phase5-performance-priorities.md#placement-size-census).
- **P5.6 and P5.8, c94fbf7, sky ore geometry.** [D126 controls](docs/phase5-performance-priorities.md#diagnostic-controls)
  found different raw biome IDs even across controls. Sort the test
  registry and require identical ID maps before comparing samples.
  The first lazy variant still allocated 788,096 excess bytes on air
  reads, raised host CPU 11.91% and mixed p95 23.49%. Skipping empty
  groups and air still raised mixed p95 10.47%. Reject both variants.
  Require the three new tests by name alongside the two earlier ones.
  A class-level check alone allowed the pre-change XML through.
- **P5.8, D126.** [Both server pairs](docs/phase5-performance-priorities.md#d126-build-and-server-checks)
  used more CPU and reads, despite lower RSS. Time savings included
  shutdown. Do not infer faster generation from process lifetime.
  D55 declined M1, the first assembly and both P5.6 and P5.8. The
  later compile and isolated Gradle tests leave those gates open.
- **P5.8 at ffd67d8.** [Normal and Amplified](docs/phase5-performance-priorities.md#d126-generation-and-reload-results)
  exceeded the timing reference at p95 and mean, CPU and p95 RAM
  in both serial comparisons. Avoid combining percentages from private
  samplers or treating slow reloads as noise generation. D55 declined
  the full gate, P5.8 and paired Normal. The private client used
  software rendering and logged offline asset errors. Keep its tick
  data separate from hardware FPS and general dimension enrollment.
- **P5.6 / P5.8 [D128](docs/phase5-performance-priorities.md#d128-pending-light-sections).**
  The first profile validator compared different JFR output paths.
  Verify the precise path for each process before comparing policy.
  Putting just a mixin JSON ahead of Fabric's resources left the
  original allocation failure intact. Use the full descriptor tree.
  Single BLOCK caller CPU rose 7.64% initially and 1.18% on repeat.
  Its p95 still rose by 100 ns. D55 declined the follow-up JFR,
  M1, P5.6, P5.8 and full gate. Do not extrapolate the parked
  queue result to steady FPS, reload speed or retained RAM.
- **P5.1 / P5.11 [D129](docs/phase5-coverage.md#d129-signed-scheduler-records).**
  Four NORMAL edits alone could not expose a reset to the default
  priority. Original archive checks ignored premature and replaced tick
  data. The first negative fixture also omitted its temporary runtime
  directory. See red.log and red-ticks.log. Do not accept a passing
  XML or matching text alone. Check actual non-default priorities and
  physical owners in both lifetimes. The synthetic writer backlog reached
  22,438 ms. Keep the independent gameplay timing gate open.
  D55 declined M1, the combined clipboard server stage, P5.8 and
  the full gate. The private X11 diagnostic logged listener conflicts
  and a failed AMD probe. No combined or hardware credit.

- 2027-01-01 P5.8 [D130](docs/phase5-performance-priorities.md#d130-rejected-queue-packing).
  Queue packing missed the striped allocation threshold. Primitive
  cutoffs reduced striped allocation but solid p95 rose 97.68% on
  repeat. Adding exact dense row checks raised open CPU 13.51%.
  All three remain rejected. Preserve the unconfigured-writer controls,
  longer runs and failed comparisons under research/ea8ea7d/lighting.
  Do not select the best fork or add isolated percentages to vanilla
  results. D55 declined assembly, P5.8 and the full gate. The archived
  generation comparison still exceeds CPU, RAM and timing limits.

- 2027-01-01 P5.6 / P5.8 [D131 private ore targets](docs/phase5-performance-priorities.md#d131-private-ore-targets).
  Both allocation screens passed, but public CPU rose 3.04% and 1.48%,
  with p95 up 9.08% on repeat. Mutable list p95 also rose in both.
  Do not generalize to more worlds without independent compatibility
  and whole-process comparisons. The private shortcut replaces the
  iterator call, so mods intercepting that exact operation need a
  composition test. D55 refused assembly and the FULL server trial.
  D55 also declined M1, P5.6, P5.8 and the full gate before launch.
  See research/ed97946/shared/assembly.log and recheck/live.log.
- 2027-01-01 P5.6 / P5.8 [D132 capped gameplay](docs/phase5-performance-priorities.md#d132-capped-gameplay-on-d131).
  The 320 MiB daemon exhausted heap on sources after remapping the
  binary. Retained remap.log. The separate 512 MiB run passed with
  2,240 MiB reserved. Comparing raw Yarn to intermediary sources
  failed. Verify referenced names with the matching mappings before
  comparing files. The 896 MiB server passed P5.6 with up to 40,034
  ms of batch backlog. Do not treat this as smooth active play.
- 2027-01-01 P5.6 / P5.8 [D133 Zig batch](docs/phase5-performance-priorities.md#d133-zig-vein-batches).
  A shadowed Zig identifier blocked compilation. Renamed the helper.
  The first direct-buffer pass allowed a shifted range and called the
  wrong world-level methods. Use full native-order buffers, preserve
  custom iteration and retain the section cache. The corrected tests
  passed. Versus reusable Java geometry, size 8 p95 regressed in two
  JVMs. Do not assign combined allocation savings to native code.
  D55 refused the Gradle and fresh server trials. Keep this disabled.
- 2027-01-01 P5.8 [D134 Zig bindings](docs/phase5-performance-priorities.md#d134-shared-zig-bindings).
  The guard refused the combined grid job. In the split run the
  non-LLD linker emitted undefined JNI symbols despite exiting zero.
  Java reported UnsatisfiedLinkError. Use -flld and check defined
  symbols before invoking all three libraries. Checked runs passed
  but the native packing JVMs had higher p95 RSS in all six cases.
- 2027-01-01 P5.6 / P5.8 / P5.12 [D135](docs/phase5-performance-priorities.md#d135-private-ore-callback-compatibility).
  D131 skipped all 3,944 immutable private callbacks with a priority
  900 wrapper or a redirect in either order. A veto probe saw no
  callback on 20 reads. The loader's applied-mixin lookup returned
  an empty set. Two guarded cursor fixes restored callbacks but
  missed performance limits against original iteration, including
  +25.71% public p95 and +10.04% public CPU respectively. Keep the
  original operation in production. Test both priorities and vetoes
  before revisiting. D55 denied the aggregate, remap, server and
  full comparison jobs. See research/039556a/compat/ and scope/.
- 2027-01-01 P5.6 / P5.8 / P5.12 [D136](docs/phase5-performance-priorities.md#d136-matched-ore-evidence).
  A log-only check accepted mismatched library flags and native work
  after the terrain result. Require a matching path across restart
  and early execution in the verifier. See beforeflags.log, regression.log
  and matchfinal.log in research/e544013/registered/. D55 declined
  M1, P5.6, P5.8 and the full gate. The smaller servers show output
  equivalence on the selected cases only. Their catch-up warnings
  cannot establish native performance or tick stability.
- 2027-01-01 P5.8 [D137](docs/phase5-performance-priorities.md#d137-vein-process-costs).
  The first sampler missed a Fabric log prefix. Preserve failed-parse/
  separately. All 18 corrected JVMs completed. Zig reduced elapsed
  time 21.96% versus the stock ore method but p95 RSS rose 13.56%.
  Reusing Java arrays also raised RSS. Keep the native trial opt-in.
  Do not infer live memory savings from caller allocation or compare
  this placement loop to a vanilla server. See research/5073fb1/vein/.
- 2027-01-01 P5.8 [D138](docs/phase5-performance-priorities.md#d138-heap-residency).
  The first memory map analysis equated writable pages and JVM
  commitment. LZAJ-Z after GC differed by 1 MiB. The initial retry
  also loaded a stale local analyzer. Keep both logs in
  research/d12eb46/heap/. Cross-check all post-GC commitments with
  the VM logs. Use Rss for resident pages. Low-memory G1 held down
  the heap but sharply increased collection frequency. No D34 credit.
- 2027-01-01 P5.2 / P5.13 [D139](docs/phase5-clipboard.md#d139-queued-copy-cancellation).
  Cancellation protected native writes but still serialized discarded
  positions. Check before formatting and again on the client. The first
  gate lacked XML and a combined compile with 192 MiB exhausted heap.
  Separate compilation from Gradle test. Raw byte comparison also failed
  on remapped class pool indices. Verify instructions and execute the
  packaged classes. See research/d12eb46/clipboard/ for these failures.
- 2027-01-02 P5.1 / P5.6 / P5.8 [D140](docs/phase5-performance-priorities.md#d140-palette-guard-state).
  Both 512-tight travel writers exhausted heap. The first reached
  Crossing0 terrain. The revised run completed the eight signed writer
  markers before terrain, I/O and worker failures. Stopped the failed
  process. Neither verified restart. The 896 MiB P5.6 estimate missed
  the automatic server prerequisite. D55 stopped run-gywey2qk and
  declined the corrected launch. Budget the entire server run. Inspect
  array owners before repeating this heap profile. Keep contention test
  bootstrap independent. See research/653b51a/travel/.
- 2027-01-02 P5.8 [D141](docs/phase5-performance-priorities.md#d141-descending-zig-skylight-groups).
  A record per skylight event lost time. After compression the Java
  control slowed down too, so separate the methods. The final compressed
  run still lost on sparse columns and the extra grid pass made it
  worse. Keep the exactness controls and measure source counts in the
  existing height pass. See research/e0618e0/sky/.
- 2027-01-02 P5.1 / P5.11 [D142](docs/phase5-coverage.md#d142-terrain-delivery-in-the-travel-fixtures).
  A channel-less travel actor can retain every terrain packet. The
  512 MiB dump showed 1,045 queued chunk packets with 84.25 MiB of
  section and light payloads. The short-world delivery assertion
  failed on the old actor. Delivery alone still left unfinished world
  retirement and the new idle-world assertion failed. Even with both
  fixes, the combined 448 MiB writer ran out of heap on the last
  tagged board. See research/6f5ea88/ownership/ for pathfull.log,
  redrun/, retireRedRun/ and bounded448.log. Inspect the surviving
  owners or use an admitted larger heap before retrying the same batch.
  Never count these packet bytes as gameplay savings.
- 2027-01-02 P5.8 [D143](docs/phase5-performance-priorities.md#d143-counting-skylight-sources-during-discovery).
  Counting during height discovery and seeding active masks both left
  sparse input slower. Direct single-column work helped after warmup,
  but short sparse and both blocked trials regressed. Longer process
  p95 RSS rose 2,017,280 bytes. Neither schedule can replace the
  other. Keep both, and measure actual group frequency before adoption.
  Evidence under research/6f5ea88/discovery/final/.
- 2027-01-02 P5.1 / P5.6 / P5.8 [D144](docs/phase5-performance-priorities.md#d144-freezing-feature-writes).
  The first 16-state layout missed 757,404 writes on 187 diverse
  owners. The combined 440 MiB server still exhausted heap saving
  the tagged checkerboard. Zero queued terrain payloads in this dump.
  See research/19bb265/memory/compact440.log, parsed.log and tables.log.
  The growing layout passed the new 17-state budget but building the
  lists took longer in both replays. Keep summaryReplay.log alongside
  the allocation results. Do not infer RSS or gameplay speed from
  retained size, or rerun the same combined profile unchanged.
- 2027-01-02 P5.6 / P5.8 [D145](docs/phase5-performance-priorities.md#d145-private-light-snapshots).
  Expanding effective light for private snapshots retained 104 KiB of
  arrays even in a completely empty column. See research/904674f/light/
  initial.log and summary.log. Do not transfer the compact representation
  into live queues without preserving initialized flags and independent
  writable copies. D55 refused the full comparison and remap.
- 2027-01-02 P5.8 [D146](docs/phase5-performance-priorities.md#d146-zig-through-the-lighting-queue).
  D55 declined the timed comparison in research/904674f/engine/one.log.
  The shorter Serial GC fixture exhausted 136 MiB during class
  transformation in exact.log. The 160 MiB G1 correctness profile
  passed within the same whole-job budget. Ignore its timings.
  A loaded library can still be unused, as initial.log demonstrated.
  Always check dispatch and keep wrong.log as a separate control.
- 2027-01-02 P5.2 / P5.8 / P5.13 [D147](docs/phase5-clipboard.md#d147-assembling-exact-selections).
  The first prefix change raised ordinary XYZ allocation and missed
  the 8 KiB test. The bounded exact decimal writer corrected it.
  The final provisional comparison still has slower p95 for ordinary
  axis and sparse inspection. D55 declined the repeat in repeat/red1.log.
  A bare JUnit classpath missed the Keyboard mixin and a combined
  Fabric process exhausted 160 MiB. Keep keyboardOnly.log separate
  from the 66 pure tests. The old XML reader accepted 21 missing,
  duplicated or changed results. See research/0e417f9/selection/
  nativeRed.log and allScripts.log. Do not use the split X11 relay
  or the old Gradle report as a combined verdict.
- 2027-01-02 P5.4 / P5.8 / P5.10–11 [D148](docs/phase5-coordinate-alignment.md#d148-ordered-portal-products).
  In research/ebbeaf3/scaling/ the old scans failed both 8 MB checks.
  The initial change raised ordinary Nether CPU by 30.68% and sparse
  CPU by 68.37%. Reusing division tail boundaries and avoiding the
  redundant exact step improved the ordinary result. Mixed sparse
  CPU still rose 17.75% outbound and 23.18% returning. Outbound
  sparse p95 rose 41.19%. Do not accept this candidate on large
  inputs alone. D55 declined forks in sparse/ and isolated/ and
  the steady and steady2 batches. Keep interrupted evidence separate.
  The Zig hash check needs the original source manifest and the
  separate library path. See verifiedFinal.log. D55 refused the D146
  timed probe and P5.4 before launch. Keep both gates open.
- 2027-01-02 P5.8 [D149](docs/phase5-performance-priorities.md#d149-separating-the-queue-costs).
  The first log reader accepted zero CPU and zero allocation deltas
  in the D146 fixtures. See research/2e51fac/queues/countersRed.log.
  Disabled counters can produce the same difference. Require positive
  measurements on these fixtures. Never subtract separate medians
  or use short correctness samples to justify another native stage.
  D55 declined full script discovery. Keep the 60 focused tests separate.
- 2027-01-02 P5.8 [D150](docs/phase5-performance-priorities.md#d150-borrowed-skylight-sections).
  At research/4474a2a/skylight/ the original 384 MiB address cap
  failed JVM startup and Zig compilation. Freestanding objects still
  needed runtime symbols. Keep ReleaseSafe with the test trap handler,
  one compiler CPU and explicit LLD symbol checks. D55 declined
  separate stages after compilation. Keep the four partial transfer
  directories separate from transfer-N6prMoX7. transfer-o93RMF5l
  failed the positive CPU check. Final run had seven 256-byte
  allocations. Retain the original target. Do not promote the borrow
  from reduced transfer time or a critical-array copy flag. D55
  also declined the D146 engine run before launch.
- 2027-01-02 P5.4 / P5.8 / P5.10 [D151](docs/phase5-coordinate-alignment.md#d151-compact-binary-grid-steps).
  In research/1db2d57/powers/ the first oracle confused representation
  with equality after ordinary folding. The old grid and block paths
  failed the two allocation tests in oracle.log and blockRed2.log.
  The 432 MiB address limit produced two JVM compiler failures in
  combined.log and blockRed.log. Do not reuse those samples. Keep
  the 464 MiB limit and 512 MiB estimate for the matched profile.
  Isolated grid-only sparse p95 rose 102.43% outbound. A separate
  C1-only diagnostic lacks the same spike and cannot clear that miss.
  D55 refused the joined timing in joins.log, split.log and
  matchedSparse.log. Keep all measured batches, including slow starts.
- 2027-01-02 P5.8 [D152](docs/phase5-performance-priorities.md#d152-resource-margins).
  The old diagnostic accepted zero RSS and omitted five margins in
  research/50c4f4c/budget/red.log. Keep raw integer validation and
  one-byte tie tests. Even zero CPU on every 7/3 request would leave
  both D126 profiles above vanilla. Do not limit work to rare batches.
  D55 refused P5.8 and Phase 5 before launch.
- 2027-01-02 P5.6 / P5.8 [D153](docs/phase5-performance-priorities.md#d153-island-skylight-cutoffs).
  In research/26cfcdf/skylight/ the original dense layout failed
  the storage target and lacked a checked local offset. The compact
  helper passed independently. In mapped.log the 24 MiB interpreted
  compiler exhausted heap while indexing the full runtime classpath.
  Avoid that combination. D55 refused the direct classpath compilation
  in lightingCompile.log and mappedDirect.log and the full build,
  P5.6, P5.8 and Phase 5. Never infer engine or RSS success from
  the bridge. Avoid recursive scans of build/ on this low-memory
  system. One interrupted file search increased reclaimable slab,
  reducing available job headroom.
  The next compile needed 4 MiB direct and the Fabric interfaces.
  See api.log and retained.log for successful compilation. With
  ordinary tiered compilation even the lowest edit CPU regression
  was +33.38%. All four variants also failed in C1. Keep the original
  table and signed gameplay regression. Retain the experimental
  layout and tests under rejected.patch for investigation only.
- **P5.13 D154.** The rendered diagnostic previously had no link to
  the other three stages. See build/gates/phase5/research/29067de/clipboard/.
  In compile.log the 24 MiB compiler ran out of heap. In medium.log
  the review fixture reused inspection step 61 and lacked Netty transport.
  Use step 79 and the mapped classpath in mapped.log. D55 declined
  clipboardClasspath, M1, full discovery and game gates. Do not combine
  the archived in-memory reads or synthetic file checks with a separate
  rendered client to claim a fresh end-to-end result.
- **D155 Zig SKY queue.** In build/gates/phase5/research/040643f/queues/
  red.log used a relative library path. Pass an absolute path. Reject
  the entire standard series because B1 reported two zero CPU samples.
  Keep the longer sparse and blocked batches. Do not promote the faster
  pair-at-once consumer. The two-read blocked CPU increase returned
  on repeat even after the ordinary-entry shortcut. See confirmStats.log.
  spanStage.log was refused. spanSecond.log staged the overlay but
  fullEngineCompile.log and exactEngine.log were refused under D55.
  overlay.log exhausted compiler heap indexing dependencies. Compile
  against the needed interfaces only. A classpath and layer check
  cannot establish actual FIFO reads in a transformed game.
- **P5.8 D156 detaching the compact queue.** The decoder restored
  the original writer but failed the blocked p95 screen twice.
  See build/gates/phase5/research/3118667/queue/wave{Trial,Confirm}Stats.log.
  Avoid using raw-only counters to claim the whole blocked path passed.
  The retained standalone controls needed a missing ByteOrder import
  in retainedCompile.log. See retainedTypes.log and retained.log.
- **P5.6 / P5.8 D157 island grid.** Single-accumulator extrema cost
  26.68% extra CPU on uneven inputs and 48.48% on the last opening.
  See build/gates/phase5/research/3118667/grid/firstStats.log. Keep
  the four independent reductions. The mapped compilation and direct
  grid checks cannot establish restored SKY after edits. D55 refused
  the initial overlay staging, full script run, M1, P5.6, P5.8 and
  full Phase 5. Recheck the transformed game before promotion.
- **P5.6 / P5.12 D158 registered patch evidence.** Executed XML
  passed without the six real placement plans or any writes. Two
  translated Nether plans with the same permuted recipe numbers also
  passed. See build/gates/phase5/research/69961c9/inventory/red.log
  and redOrder.log. Never certify restart from XML alone or use
  agreement between two frames as an independent order oracle.
  D55 declined overlay staging, M1, P5.6, P5.8 and full Phase 5.
  Keep historical replay separate from a new two-server run.
- **P5.8 D159 reduced span capacity.** The old kernel rejected an
  800-word buffer before writing. D55 declined the new compiler
  jobs, the later meta run and the initial negative controls. See red.log, narrow.log
  and compileMax.log in build/gates/phase5/research/aed8618/spans/.
  The two old negative libraries failed as intended in badDirection.log
  and badWrite.log. Rebuild matching endpoints before any queue or
  performance claim. The standalone memory callbacks cannot prove
  correct critical-region behavior inside a JVM.
- **P5.1 / P5.13 D160 consistent coordinate corruption.** The
  gate accepted altered fractions, exchanged signed pairs, clipped
  and padded tokens, and swaps on both legs of a Nether walk. The
  unfiltered runner also omitted signed captures. See red.log,
  boardRed.log and unfilteredRed.log in
  build/gates/phase5/research/5ff8082/signed/. Compare actual bytes
  to the logical destination independently of the pasted command.
  The first 32 MiB address-space cap could not map Python math.
  The isolated 64 MiB jobs used a 44 MiB address and 24 MiB data cap.
  A mutation that changed Y too failed at the earlier scale check.
  Use the actual compact X and Z to isolate the horizontal check.
  D55 declined the combined scripts, meta, P5.1, P5.8 and full gate.
- **P5.8 D161 pause attribution.** In
  build/gates/phase5/research/f0ed3b8/heap/ the first trace ran
  out of address space (initial.log). The next assumed GC event
  IDs were monotonic (trace.log). GC(9) Pause Remark followed
  GC(10). Check ID coverage separately from timestamp overlap.
  mixed.log completed all eight archived lifetimes. Do not remove
  GC pauses from release timings. Route positions and aggregate
  stack samples cannot identify a failed 3×3 fence. Instrument the
  live restore decision before changing the repair. The /tmp
  inventory also exhausted its address limit in cacheList.log.
  Streamed enumeration under the original cap worked. Removing
  81 stale scratch directories freed 72.4 MiB on disk (cleared.log).
  D55 still lacked RAM for the
  compiler, P5.8 or the complete phase (currentNarrow.log in
  aed8618/spans/, zigTransfer.log, p58.log and phase.log).
- **P5.8 D162 compact FIFO.** The D159 library and Java layout
  must change together. See red.log in
  build/gates/phase5/research/2f463e1/lighting/. The absence of
  dispatch failed noDispatch.log. Swapped directions corrupted SKY
  in wrong.log. A local script named numbers.py shadowed the standard
  library (numbers.log). Renaming it allowed the existing raw logs
  to be read. comparison.log shows higher CPU in all three scenes
  without Zig calls. fifo1.log and fifo2.log also show worse blocked
  p95. Keep both full drain and bypass costs in the decision. Do not
  install the experimental wrapper in the mod on mixed results alone.

- **P5.8 D163 reload diagnosis.** All 200 Amplified reloads followed
  the compact slab path without canonical saved-light leases in each
  of three replays. Do not weaken fence checks or assume that lighting
  outside a route is disposable. Changing request order changed some
  counts. D55 refused the headless pair, P5.8 and the complete gate
  before launch. See [D163](docs/phase5-performance-priorities.md#d163-island-repairs-on-reload).

- **P5.8 D164 saved-light prototype.** Local archive in
  `build/gates/phase5/research/2f463e1/lighting/`. mirrorDry.log
  detected a new nested class. mirrorDry2.log explicitly permits
  the observer and its queue on the private classpath. The
  swapped-nibble control failed the oracle as intended. In
  repairActual.log Files.readAllBytes attempted a 25,749,344-byte
  temporary direct allocation under a 16 MiB cap before timing.
  Read records through a buffered stream and reuse one 4,112-byte
  packet. Keep that failed run separate. Do not equate cumulative
  queue allocations with peak process savings.

- **P5.13 D166 swapped walk.** In coordinate-chain-w9wur3i8 the
  independent Python checker rejected the negative fixture before
  the packaged Java negative test could run. See
  [D166](docs/phase5-clipboard.md#d166-independent-route-swap).
  Require the exact failure from each checker separately. Never
  reuse that server receipt after changing the driver.

- **P5.8 D165 live provider.** In
  `build/gates/phase5/research/2e09b2f/live/`, red.log caught missing
  dispatch. compilereal.log required the mixin access cast through
  Object on the final native provider. corruptA.log caught swapped
  nibbles. The always-installed decoder lost most of the isolated
  savings during propagation. In provider-WxYGe8RL/ the disabled
  probe failed at the new earlier kernel assertion. The runner now
  checks that exact error. The [on-demand comparison](docs/phase5-performance-priorities.md#d165-repair-through-native-publication)
  still regressed uneven allocation and mixed p95. Do not ship it.
- **P5.8 D167 tall imports.** [Whole-column comparison](docs/phase5-performance-priorities.md#d167-tall-neighbor-propagation).
  The 68.22% preparation saving lost to slower propagation. CPU rose
  1.01% and median total time rose 1.30%. Do not ship the classifier
  on the basis of isolated queue or process RAM measurements.
- **P5.1 D168 restart.** [Direct checkerboard](docs/phase5-clipboard.md#d168-checkerboard-block-light-across-restart)
  in coordinate-chain-n2yl321p changed 2,398 BLOCK values despite
  both server runs passing. Never use Java exits alone to validate
  the lifetime pair. Preserve both captures. A later matching pair
  cannot close this failure without establishing the cause.
- **P5.1 D169 partial imports.** The [paired replay](docs/phase5-clipboard.md#d169-fresh-light-import-ordering)
  reproduced the failure on 12 schedules. Never submit a fresh dark
  array separately from its repair. The first standalone replay
  needed registry bootstrap. The small fixture then needed a live
  provider on the initialized donor before exercising edits. Retain
  the full field observations and the level-13 regression.
- **P5.1 / P5.13 D169 incomplete prerequisites.** Both lifetimes of
  coordinate-chain-l_a2ccio passed on fa2f095. The focused Gradle
  run had replaced general XML with two classes. ExactIntegerTest
  was absent, so P5.1 stopped before a server receipt. Keep this
  archive unsealed. Restore the full M1 report before a fresh chain.
- **P5.8 D170 freestanding link.** Copying the 512-byte input
  generated an unresolved memcpy in research/cbb4820/east/onebuild.log.
  Consume the disposable scratch in place and refill every layer.
  twobuild.log verifies the freestanding link without a C dependency.
- **P5.8 D170 and D171.** The closed trial saved time but process
  p95 rose 16.3 MiB. Do not count caller allocation as RSS. The
  [mixed trial](docs/phase5-performance-priorities.md#d171-packed-secondary-light-updates)
  recovered a small median RSS margin with overlapping ranges. Its
  intentional flag swap failed despite unchanged immediate masks.
  Preserve ordered checks and downstream appends. D55 refused the
  8,704 MiB P5.8 and full Phase 5 jobs before launch. Do not lower
  the reserve or substitute this fixture for matched vanilla results.
- **P5.8 D172 publication drift.** See [D172](docs/phase5-performance-priorities.md#d172-real-sky-repairs-at-the-loaded-perimeter)
  and research/217aec9/real/realTrial.log. All six lifetimes completed.
  Queue operations, writes and final windows matched. Notification-inclusive
  digests differed on 16 Java repeat requests and 15 forward and 35 reverse
  substitution requests. Do not suppress these differences, pick a favorable
  repeat or use instrumented timings. Capture actual PRE batch membership
  before attributing a difference to the substitution.
- **P5.13 D173.** The shared test directory lost ExactIntegerTest
  after a focused run. An initial isolated check also accepted a
  complete receipt swap between servers. See [D173](docs/phase5-clipboard.md#d173-isolated-clipboard-prerequisites)
  and redReceiptSwap.log. Pin the same fresh receipt through both
  lifetimes and all readers. Never combine historical server results
  with a newer prerequisite run.
- **P5.8 and P5.13 D55 admission.** D55 refused the new linked server
  run at 348dbf7 and both 8,704 MiB gate jobs. See [D173](docs/phase5-clipboard.md#d173-isolated-clipboard-prerequisites).
  Preserve the estimates and reserve. No new linked or paired evidence.
- **P5.13 delayed CREDIT at 44e0cbb.** [D173](docs/phase5-clipboard.md#d173-fresh-linked-replay-at-44e0cbb)
  reached the second delayed upload on the new connection. The
  integrated replay timed out at step 45. Preserve package-9c1qk70o.
  Do not lengthen the timeout, drop the one-terminal-reply requirement
  or substitute the earlier rendered run.
- **P5.1 / P5.13 D175.** The real CANCEL packet after correction
  consumed a stale upload before the tick could reject it. See
  [D175](docs/phase5-clipboard.md#d175-correction-racing-a-paste-cancellation).
  Keep both orderings and the matching-ID check. Never remove a
  corrected upload silently or double-send a result after the tick.
