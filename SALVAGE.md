# SALVAGE.md — what to take from UNBOUND attempt 1

Source: `Archive(20261026-131037).zip`, git `main` @ `3f7214a` (2026-10-26), 196 commits, 41 branches.
Reviewed by reading and grep only. **Nothing was built or run.** Every pass/fail count quoted
from the old ledger is the old project's claim, not verified here.

## Headline

- Architecture matches the attempt-2 plan: unbounded logical position, bounded physical window, rebase between them.
- **No live rebase ever ran.** Old acceptance doc: live origin "stays zero"; no live rebase, rebased-player reopen, or seamless transition established.
- Size: ~98k lines main, ~15k unit test, ~55k gameTest, 376 mixin files (11.8k lines), 807 KB `STATUS.md`.
- Keep roughly 10–15%: the pure-Java spatial core, the logical Anvil routing, and the knowledge of where vanilla hides position state.

## Tier A — keep (copy in, get tests green)

Pure Java, no `net.minecraft` / Fabric / Mixin imports. Package `dev.kyoki.unbound.spatial`.

| File | Lines | Role |
|---|---|---|
| LogicalAxis | 44 | sector + block + exact fraction on BigInteger; never converts to double |
| GridMath | 21 | floor-split of BigInteger into cell + offset |
| LogicalPosition, LogicalBlockKey, LogicalChunkKey, LogicalRegionKey, SpaceId | 11–34 | logical identities |
| PhysicalPosition, PhysicalBlockPosition, PhysicalChunkPosition | 12–29 | physical-window positions |
| SimulationOrigin | 93 | the frame (logical origin of the physical window) |
| RebasePlan, RebasePolicy | 42, 22 | rebase planning with hysteresis |
| ChunkFrameShift, ChunkDestinationCoordinates | 74, 25 | chunk translation between frames |
| SavedStructureProjection, SavedTickProjection | 52, 17 | start of position-independent persistence |
| LogicalAnvilAddress | 108 | logical to region-file addressing |
| LogicalPositionAuthority | 232 | logical authority for a position; read before keeping |
| SnapshotWindow, WorldSpawnAddress | 48, 22 | misc, review |
| NativePositionProjection | 50 | **added after dependency analysis**: required by LogicalPositionAuthority; has a `doubleValue()` boundary needing `UNBOUND-ALLOW` (see `docs/PHASE1.md`) |

Final Tier-A import list (23 main files incl. the leaf `VanillaGenerationPosition` that `ChunkCoordinatesTest` needs, 11 test classes / 87 tests; Phase 1 added `FrameConstants`, `LogicalVerticalAxis`, `VerticalOrigin`, `LogicalCodec`, `RebasePlan.then/inverse` and 5 new test classes), edits and ordering: see **`docs/PHASE1.md`**.

Tests to bring: `ChunkCoordinatesTest`, `ChunkDestinationCoordinatesTest`, `ChunkFrameShiftTest`,
`LogicalAnvilAddressTest`, `LogicalPositionAuthorityTest`, `SavedChunkFrameTest`, `SnapshotWindowTest`,
`SpatialModelTest`, `NativePositionProjectionTest` (if its subject is kept).

Needed change: widen the frame. Old constants are `SECTOR_BLOCKS = 8192`, rebase threshold 6144
(forces a rebase about every 6k blocks). Make the frame size a named constant and target
~100k+ blocks so a visible rebase can ship first.

Known coupling: the only spatial file importing another project package is
`NativeExactWorldWorkLayout` (imports `chunk.LiveTickSnapshot`), which is Tier D anyway.

Still horizontal-only. Y is bounded in the old code; the Y axis is new work.

## Tier B — port and review (adapt, do not paste)

| Area | Files | Why |
|---|---|---|
| Logical Anvil | `persistence/LogicalAnvilStore`, `NativeAnvilRegionNamespace`, `NativeAnvilRoute`, `NativeAnvilRouteFiles`, `NativeAnvilFraming` | cold tier of the pager (logical region files); the first three have no MC imports |
| Frame persistence | `SpatialNbt`, `SavedColumnFrame`, `WorldFrameRecord`, `WorldFrameHandoff`, `WorldSpatialState` | per-world frame record and NBT form |
| Integrity | `chunk/ChunkIntegrityGuard`, `ChunkStorageIntegrity`, `LogicalChunkIdentity`, `SpatialIntegrityException` | small, MC-free |
| Terrain | `terrain/` (8 files, 1,218 lines) | detached terrain generation through carvers; Phase 4 starting point |
| Docs | `LOGICAL_ANVIL.md`, `DETACHED_*.md`, `CHUNK_IDENTITY.md`, `ENGINE_NOTES.md` | design rationale; read before touching the matching code |

## Tier C — mine for knowledge, do not carry

The 376 mixins and docs such as `INSTALLED_*`, `NATIVE_*`, `CHUNK_ADMISSION.md`, `ALL_WORLD_DRAIN.md`
are a map of where vanilla stores position state (light, POI, holders and tickets, saving, End crystals,
dragon fight, client chunk and sound state). Use them to build the position-bearing-state registry
and as a checklist. Do not port the mixins wholesale; add thin native hooks where working behavior needs them.
Kyoki removed the numerical mixin limit on 2026-10-31; no count target applies.

## Tier D — drop

- Per-entity continuation and NBT graphs: Arrow*, Cow, Chicken, FallingBlockStart, `NativeEntityGraphNbt`.
  Replace with one generic registry of NBT paths that hold absolute positions.
- `NativeTickCollector*`, `NativeCheckpointStore` (1,154 lines), `NativeContinuationImage*`, `NativeDragonFightImage`.
- Engine-boundary lease machinery (`EngineBoundary`, `HolderDrain`, sorter probes).
- `src/checkpointProcess`, `src/gameTest` (about 55k lines) and `scripts/*verify*`.
- Dragon / crystal / melee address files in `spatial/`: DragonFightAddresses, EndCrystalAddresses, MeleeTargetPosition, NativeArrowBaseReadProjection.
- `docs/STATUS*.md` (807 KB plus 29 archived), `docs/validation-*.json`, the 41 branches.

## Why attempt 1 stalled (so attempt 2 avoids it)

1. Safety proofs before function: exact-migration machinery for individual entity types before one live rebase existed.
2. Per-type bespoke code does not scale to hundreds of vanilla and modded entity types.
3. Frame too small (8192-block sectors, 6144 threshold), forcing perfect invisible rebasing.
4. Status ledger grew to 807 KB, unusable as agent context. Cap the new one.
5. 142 of 196 commits landed on one day (2026-10-25); churn without a gate.

## Carry-over decisions

- Toolchain: Minecraft 1.20.1, Fabric loader 0.15.11, Fabric API 0.92.2+1.20.1, Yarn 1.20.1+build.10, Java 17.
  Local `java` on the dev box is 11; a JDK 17 is required.
- Keep from old AGENTS.md: arithmetic projection is not a working rebase; never change a live origin
  without migrating chunks, entities and persistent state together; test-only mods must not ship in the production JAR.
- Replace the ledger with a short gate table (one row per gate, pass/fail, link to log).

## First steps

1. New repo; scaffold Loom with the toolchain above.
2. Copy Tier A and its tests; green `./gradlew test` on JDK 17.
3. Make the frame size a named, widened constant.
4. Then Phase 0 harness and the limits ledger from PLAN.md.
