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
