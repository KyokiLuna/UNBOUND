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
- **2026-10-24..26 · architecture · 376 mixin files.** Maintenance and compatibility cost. Budget is 60 (`M3`).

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
