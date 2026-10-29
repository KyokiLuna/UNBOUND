# Phase 1 — setup and work breakdown

Prepared during Phase 0. **Do not start until Phase 0 is reviewed** (`DECISIONS.md` D5). Facts below come from reading attempt 1's
`spatial/` package and its tests (dependency graph computed by script; nothing compiled or run yet).

## Entry conditions

- `python3 scripts/gate.py 0` exits 0.
- Kyoki has reviewed Phase 0 and said go.
- The attempt-1 archive is unpacked somewhere readable (path passed to the import step; it is reference, not a dependency).

## What to import (23 main files, 11 test classes / 87 tests)

Correction to `SALVAGE.md`: the dependency closure of Tier A also needs **`NativePositionProjection`** (pulled in by
`LogicalPositionAuthority`). No Tier-A file depends on any banned (Tier D) file, and none imports anything outside `java.*`.

**Main (package `dev.kyoki.unbound.spatial`):** LogicalAxis, GridMath, LogicalPosition, LogicalBlockKey, LogicalChunkKey,
LogicalRegionKey, SpaceId, PhysicalPosition, PhysicalBlockPosition, PhysicalChunkPosition, SimulationOrigin, RebasePlan,
RebasePolicy, ChunkFrameShift, ChunkDestinationCoordinates, SavedStructureProjection, SavedTickProjection, LogicalAnvilAddress,
LogicalPositionAuthority, SnapshotWindow, WorldSpawnAddress, NativePositionProjection.

**Tests (`src/test/.../spatial`):**

| Test class | Cases | 8192 literals |
|---|---|---|
| LogicalPositionAuthorityTest | 19 | 26 |
| SpatialModelTest | 12 | 8 (+4× 6144) |
| NativePositionProjectionTest | 9 | 14 |
| ChunkCoordinatesTest | 7 | 3 |
| NativeCollisionAuthorityTest | 7 | 9 |
| ChunkDestinationCoordinatesTest | 6 | 7 |
| ChunkFrameShiftTest | 6 | 8 |
| LogicalAnvilAddressTest | 6 | 0 |
| SavedChunkFrameTest | 6 | 0 (1× `SECTOR_BLOCKS`) |
| StationaryWorldCohortPlanTest | 5 | 4 |
| SnapshotWindowTest | 4 | 0 |
| **Total** | **87** | ~80 |

**Deferred to Phase 4 (worldgen), not Phase 1:** LogicalBiomeSampling, VanillaGenerationPatch, VanillaGenerationPosition,
LogicalEntityReference and their tests (LogicalBiomeSamplingTest, LogicalBiomePhysicalSamplingTest, VanillaGenerationPatchTest — 28 cases).

**Dropped (Tier D):** everything listed in `scripts/checks.py` `BANNED`, plus the tests that use them (DragonFight, EndCrystal×3,
MeleeTarget, ClientCloud, NativeLightAddresses, NativeChunkSkyLightLayout, NativeDestinationHashLayout, NativeExactWorldWorkLayout,
PoiDestinationCoordinates).

## Edits required at import (review each; do not weaken tests)

1. **Frame size.** Old code hard-wires `SECTOR_BLOCKS = 8192` (and a 6144 threshold) in 8 main files. Create `FrameConstants` first
   (`SECTOR_BLOCKS = 131_072`, threshold 0.75 sector, provisional `Y_SECTOR_BLOCKS = 2_048`, per `DECISIONS.md` D6), then point
   `LogicalAxis`, `RebasePolicy`, `SimulationOrigin`, `PhysicalBlockPosition`, `SavedTickProjection`, `LogicalAnvilAddress`,
   `LogicalPositionAuthority` and `NativePositionProjection` at it.
2. **Tests: generalize, don't edit expectations.** Replace the ~80 literal `8192`/`6144` with `FrameConstants` values wherever the literal
   means "one sector" / "the threshold". Where a literal is incidental (e.g. a coordinate that happens to be 8192), keep it. Each such
   diff must be justified in the commit message. `P1.2` fails if the count drops below 87.
3. **`M5` narrowing hits.** Two sites in the closure convert to `double`:
   `NativePositionProjection:35` (`exact.doubleValue()`) and `SimulationOrigin:87` (`...doubleValue()` of a bounded physical delta).
   Both are legitimate logical→physical boundaries, but each must carry `// UNBOUND-ALLOW: <why the value is bounded>` or be rewritten.
4. **Naming.** `NativePositionProjection` has a legacy "Native" prefix (attempt 1's engine vocabulary). Rename to `PositionProjection`
   in the same commit that imports it, if the rename touches only the two dependants.
5. **Pure Java only.** `P1.1` must stay true; `LogicalAnvilAddress` should not gain Minecraft types.

## New work (not in attempt 1)

| Check | Work |
|---|---|
| P1.4 | `FrameConstants` + `FrameConstantsTest` (power of two; threshold in (½,1] sector; max physical coordinate < 2^22) |
| P1.5 | `LogicalMagnitudeFuzzTest`: seeded, 100,000 values per magnitude {10^0, 10^6, 10^12, 10^30, 10^100} × both signs × X/Y/Z |
| P1.6 | Vertical axis: logical Y with its own sector/window; `VerticalAxisTest` (old code is horizontal-only) |
| P1.7 | Canonical codec (`LogicalCodec`): variable-length, canonical, rejects non-canonical; golden files in `src/test/resources/golden/`; ≤ 24 bytes for magnitudes ≤ 2^63 |
| P1.8 | `RebasePlanAlgebraTest`: composition associative, plan∘inverse = identity over 100,000 seeded plans |

## Suggested order

1. Import main files unchanged + `FrameConstants` (still 8192) → compile → run the 87 carried tests **as-is** to prove the import is faithful.
2. Switch `FrameConstants` to 131,072 and generalize test literals (step 2 above). Re-run: still 87/87.
3. Resolve the two `M5` sites and the rename.
4. P1.4 → P1.8 in that order (each is independent of the next).
5. `python3 scripts/gate.py 1`; update `STATUS.md`; stop for review.

Step 1 matters: it separates "did we copy it correctly?" from "did widening break something?".

## Risks

- Tests that encode 8192-specific numerology (for example hash or layout expectations) may not generalize cleanly; treat each such failure
  as information about hidden coupling, not as a test to relax.
- `BigDecimal` fractions in `LogicalAxis` are exact but can be slow at 10^100; P1.5 doubles as a performance smoke test (budget: fuzz suite under 60 s).
- JDK: tests must pass on JDK 17 as well as the JDK 21 used in the cloud container.
