# GATES — what "done" means

Run: `python3 scripts/gate.py <phase>` (all checks) · `--only P1.5` (one) · `--list` (show definitions).
Results: `gates/results/phaseN.json` (git SHA, per-check status, log path). Not hand-edited.
Status values: **PASS**, **FAIL**, **TODO** (check not implemented yet — counts as FAIL).
A phase is *machine-complete* when every check below it plus all meta-checks pass, and *accepted* when, additionally,
its human gate (if any) holds `STATUS: ACCEPTED` in `acceptance/phaseN.md` (Kyoki's approval, directly written or explicitly authorized for transcription).

Check IDs in the tables below must match `scripts/gate_defs.py`; `M6` fails on any drift.

## v2 architecture verification (D51, planned)

Inventory every gameplay value that can grow. For each, exercise its actual
producer and consumers across representation changes, persistence, restart
and migration. Compare against an independent exact oracle. Include a local
operation on an enormous value and an operation whose full output must be
streamed. Measure simulation, rendering, networking and storage independently
and together. Record limits and peak usage for each budget in PLAN.md.
Saturate each subsystem separately, interrupt work and verify bounded queues,
recovery, correct ordering and exact results without lost or duplicate updates.
Keep these future checks separate from current Phase 5 acceptance.

## Meta-checks (run with every phase)

M3 is retired: Kyoki removed the mixin count restriction on 2026-10-31. Other IDs remain stable.

| ID | Check | How |
|---|---|---|
| M1 | Build green, all unit tests pass | `./gradlew build` |
| M2 | `STATUS.md` ≤ 150 lines | `checks.py status-cap` |
| M4 | Production JAR contains no test-mod classes/resources | `checks.py jar-clean` |
| M5 | No BigInteger→`long`/`int`/`double` narrowing in `spatial/` without `// UNBOUND-ALLOW: <reason>` | `checks.py bigint-narrowing` |
| M6 | `GATES.md` ↔ `gate_defs.py` check IDs identical | `checks.py docs-sync` |
| M7 | Previous phase's result file exists, is PASS, and (if it has a human gate) is accepted | `checks.py prior-gates` |
| M8 | No `@Disabled`/`assumeTrue`-skipped tests | `checks.py no-disabled` |

---

## Phase 0 — Ground truth & harness

**Done means:** a clean checkout builds, tests, and boots a headless server under test with one command each; every claim about
vanilla coordinate limits is cited to decompiled source; a trapped player can always escape.

| ID | Check | How / threshold |
|---|---|---|
| P0.1 | Toolchain pinned as in `gradle.properties`/wrapper (MC 1.20.1, Yarn 1.20.1+build.10, loader 0.15.11, API 0.92.2, Gradle 8.8, Loom 1.6.12, release 17) | `checks.py toolchain` |
| P0.2 | JUnit harness executes ≥ 1 test, 0 failures | `checks.py junit-count --min 1` |
| P0.3 | Headless GameTest run boots a dedicated server and passes ≥ 1 test, 0 failures | `gate.py` runs `./gradlew runGametest` once, then `checks.py gametest-count --min 1` |
| P0.4 | `/unbound unstick`: GameTests `unstickKillsCaller`, `unstickWorksWithoutCheats`, `unstickCooldown` pass | `checks.py gametest-passed unstickKillsCaller unstickWorksWithoutCheats unstickCooldown` |
| P0.5 | `LIMITS.md` ledger complete: every required topic has ≥ 1 `file:line` citation into the decompiled 1.20.1 sources; every cited line re-verifies by sha256; `LIMITS.md` equals what `LIMITS.json` renders | `python3 scripts/limits_scan.py --verify` |
| P0.6 | Gate runner self-test: every check in this file is either runnable or reports TODO (never crashes), and a deliberately failing check makes the runner exit non-zero | `python3 scripts/gate.py --self-test` |

Required ledger topics (P0.5): BlockPos packing widths · ChunkPos/SectionPos packing · world-bounds and spawnable-height checks ·
world border limit · max dimension height · noise wrap period · entity position clamps · movement/teleport packet limits ·
region file naming · NBT position storage conventions · client chunk cache indexing · void/out-of-world death rule.

**Not done until:** no ledger entry is "from memory". **Out of scope:** any rebase, storage or worldgen behaviour.

---

## Phase 1 — Logical core

**Done means:** one tested, Minecraft-free model of logical position, chunk, region and frame, exact from 0 to 10^100 on X, Y and Z,
canonical on disk, un-narrowable by accident.

| ID | Check | How / threshold |
|---|---|---|
| P1.1 | `spatial` imports only `java.*` | `checks.py spatial-pure` |
| P1.2 | All carried Tier-A test classes present and green: ≥ 11 classes and ≥ 87 test cases from the old `spatial` tests (see `docs/PHASE1.md`); tests may be generalized (literal 8192 → `FrameConstants`), never weakened or deleted | `checks.py junit-classes --pkg spatial --min 11 --min-cases 87` |
| P1.3 | Tier-D files absent from `spatial/` (entity/dragon/crystal/arrow/native-* layouts) | `checks.py banned-files` |
| P1.4 | `FrameConstants` is the single source of frame size; `FrameConstantsTest` passes (sector is a power of two, threshold in (½, 1] sector, max physical coordinate < 2^22) | `checks.py junit-passed FrameConstantsTest` |
| P1.5 | Magnitude round-trip: logical ↔ absolute ↔ (sector, local) is exact for 100,000 seeded random values per magnitude at 10^0, 10^6, 10^12, 10^30, 10^100, both signs, all three axes | `checks.py junit-passed LogicalMagnitudeFuzzTest` |
| P1.6 | Vertical axis exists: logical Y with its own sector/window, same exactness (`VerticalAxisTest`) | `checks.py junit-passed VerticalAxisTest` |
| P1.7 | Canonical serialization: round-trips; rejects non-canonical input; golden files checked in; byte size of a coordinate triple with every value in [-2^63, 2^63) is ≤ 26 bytes (was 24; impossible, see `D12`) | `checks.py junit-passed LogicalCodecGoldenTest` |
| P1.8 | Rebase planning is pure and exact: `RebasePlan` composition is associative; plan∘inverse = identity over 100,000 seeded random plans | `checks.py junit-passed RebasePlanAlgebraTest` |

**Not done until:** unit tests run on JDK 17 (not just newer). **Out of scope:** any Minecraft class.

---

## Phase 2 — Pager

**Done means:** edits at arbitrary logical chunk keys survive crashes and restarts, disk use scales with edited chunks only, and nothing
else touches UNBOUND region files.

| ID | Check | How / threshold |
|---|---|---|
| P2.1 | Tier transitions: hot → warm → cold → hot returns byte-identical chunk data; invalid transitions rejected | `junit-passed PagerTierTest` |
| P2.2 | Warm-tier byte budget enforced (LRU); eviction never loses unflushed data | `junit-passed WarmCacheBudgetTest` |
| P2.3 | Crash fuzz: 1,000 randomized writer kills/truncations at random byte offsets → every read returns either the complete old or complete new value; zero corrupt chunks; recovery completes | `python3 scripts/crash_fuzz.py --cases 1000` |
| P2.4 | Pristine elision: an unmodified regenerable chunk writes 0 bytes; a modified one persists; worldgen-version mismatch follows the documented policy | `junit-passed PristineElisionTest` |
| P2.5 | Scale: 1,000,000 chunk keys spread across ±10^30, written and read back exactly; no directory > 4,096 entries; on-disk overhead ≤ 64 bytes/chunk beyond payload | `./gradlew slowTest --tests PagerScaleTest` |
| P2.6 | Integration: GameTests `edgeAtFarKeyPersists` and `restartKeepsEdits` (two server lifetimes) pass in an UNBOUND dimension at ZERO frame | `gametest-passed edgeAtFarKeyPersists restartKeepsEdits` |
| P2.7 | Isolation: no code outside `pager/` opens UNBOUND region files (static check) | `checks.py pager-isolation` |

**Not done until:** P2.3 ran on Linux with real process kills, not simulated exceptions. **Out of scope:** nonzero frames, rebase.

---

## Phase 3 — Frame & rebase engine

**Done means:** a live world moves to a nonzero frame and back with everything preserved exactly (modulo translation); a crash at any
step recovers to old or new, never between; reopening at a nonzero frame restores the exact logical position. The rebase may be visible.

| ID | Check | How / threshold |
|---|---|---|
| P3.1 | Position-bearing-state registry classifies 100% of vanilla `EntityType` and `BlockEntityType` ids (either "no absolute positions" with cited evidence, or the NBT paths to rewrite) | `junit-passed PositionRegistryCoverageTest` |
| P3.2 | Rebase round trip: +1 sector X, then −1: checksum of a 32×32-chunk area (blocks, block entities, entities by UUID, ticks, structure starts, POIs) equals the original; and equals the original shifted when viewed mid-way | `gametest-passed rebaseRoundTripChecksum` |
| P3.3 | Chaos: 100 consecutive random rebases (all axes, diagonal, signed boundaries) leave the checksum invariant | `gametest-passed rebaseChaos100` |
| P3.4 | Reopen at nonzero frame (two JVM lifetimes): player's exact logical position, inventory and nearby blocks restored | `python3 scripts/reopen_nonzero.py` |
| P3.5 | Fault injection at every step boundary of a rebase (process killed): recovery lands on the old or the new frame, checksum valid, never mixed | `gametest-passed rebaseFaultInjection` + `python3 scripts/rebase_kill.py` |
| P3.6 | Physical bound holds: during a simulated 10^7-block walk, max \|physical coordinate\| ≤ 2^22 at every tick | `gametest-passed physicalBoundHolds` |
| P3.7 | Vertical rebase: a player free-falls across ≥ 3 vertical rebases; logical Y exact at every sample; inventory intact | `gametest-passed verticalRebaseFall` |
| P3.8 | Frame-edge jitter measured and recorded in `DECISIONS.md` (float error at the threshold; sector size confirmed or changed) | `checks.py decision-recorded D6` |
| P3.H | **Human gate:** Kyoki rebases in a real singleplayer world (walk across a threshold, die and respawn, save/quit/reopen); `acceptance/phase3.md` says `STATUS: ACCEPTED` | `checks.py human-gate 3` |

**Not done until:** P3.2–P3.5 run against the real server (not a mock). **Out of scope:** hiding the rebase, multiplayer.

---

## Phase 4 — Worldgen over logical coordinates

**Done means:** same chunk in any frame and at any magnitude; vanilla-like statistics near and far; independent charts agree at the same
logical positions across borders, preserving natural cliffs (`D21`); vertical beyond the vanilla band is defined and safe.

| ID | Check | How / threshold |
|---|---|---|
| P4.1 | Frame independence: 1,000 random logical chunks generated in two different frames are byte-identical after translation; a native straddling structure retains completed piece state; saving before first post-processing preserves future tick execution order; snapshots await native light completion; cached FULL light retains neighboring emission; sparse/dense native light allocation has identical persisted encoding and effective-light round trips; restored SKY retains neighboring light and serialization follows effective light after an empty-column transition; generation callbacks into unactivated FULL neighbors retain relative delays across residence/reload | `gametest-passed genFrameIndependent genStraddlingStructure genSavedPendingPostProcessing genSnapshotAwaitsNativeLight genRestoredLightRetainsNeighborEmission genFreshLightBatchRetainsMixedNativeNeighbors genNativeCompleteBandRetainsUnsavedLowerHalo genAmplifiedCompleteBandUsesNativeInitialization genProjectedBiomesSurviveCacheEvictionBeforeNoise genSparseLightSerialization genRestoredSkyRetainsNeighborLight genSkySerializationAfterColumnBecomesEmpty genPendingNeighborTicksRetainDelay` |
| P4.2 | Magnitudes: generation succeeds and is deterministic at logical X/Z of 0, 10^6, 10^9, 10^12, 10^30 (3 runs each, same bytes) | `gametest-passed genMagnitudes` |
| P4.3 | Seam continuity (D21): across 10,000 sampled superregion boundaries, independent charts at the same logical positions agree in density/climate within 1e-9 and reconstructed surface height within 4 blocks (target zero); natural cliffs are allowed; real-server generated overlaps also agree | `junit-passed SeamContinuityTest` + `gametest-passed genBorderOverlap` |
| P4.4 | Biome distribution near vs far: chi-square p > 0.01 against vanilla over 50,000 samples at 0 and 10^12 | `junit-passed BiomeDistributionTest` |
| P4.5 | Structure density at 10^12 within ±15% of density at origin (villages, temples, mineshafts, strongholds excluded) | `junit-passed StructureDensityTest` |
| P4.6 | Preserve vanilla's inner 128 candidates; lazy outer rings match D22 without overflow, with preferred-biome adjustment bounded to 112 blocks in finite candidate charts; native structure lookup sees fresh STARTS in tall and partial windows | `junit-passed StrongholdRingTest StrongholdAdapterTest` + `gametest-passed genStructureStarts` |
| P4.7 | `Stratum` interface; default void stratum; partial slabs preserve generated block/biome/light overlap; generating above/below the vanilla band at logical Y = ±10^6 yields no exceptions and no lighting artefacts; proven pristine void and safe nonvoid data elide while edits persist across JVMs | `gametest-passed genVerticalOverlap verticalStrataDefaultVoid pristineVoidElisionKeepsEdits pristineTerrainRegeneratesBesideEdits` |
| P4.8 | Far generation cost ≤ 1.10× near generation cost (median of 200 chunks each) | `python3 scripts/gen_perf.py` |

**Out of scope:** new biomes, new structures, content. The historical default-void policy in P4.7 is superseded by Kyoki’s Phase 5 D2 terrain requirements; its accepted report remains historical evidence.

---

## Phase 5 — Gameplay systems

**Done means:** normal survival works at every logical coordinate, all new worlds and dimensions enroll automatically, D46–D50 and D56 pass and no player can be permanently stuck.

| ID | Check | How / threshold |
|---|---|---|
| P5.1 | `/unbound tp <x> <y> <z>` accepts exact scalable integers (finite magnitudes through 10^100 plus symbolic bit indices beyond Java limits); player arrives at exactly that logical position and moves exactly within named charts; interrupted travel and occupied rebases retain durable exact recovery; the compact paged fixture and the fresh Normal tall preset preserve native movement and edits at googolplex across restart. Explicit remainder queries preserve verified numerical phases and reject fractional quotients. Reopening storage must validate frame and dimension ownership and preserve unrelated files. Check delayed entity reads, late tracking after demotion, native removal and exactly-once save through parked travel | `junit-passed ExactIntegerTest GridResidueTest RegionColdStoreTest CompactConversionTest StrongholdRingTest GenerationFrameProjectionTest GameplayPositionTest CanonicalTickMetadataTest CatchUpTimingTest CanonicalPageSimulationTest OldFrameWritesTest ParkedEntityTrackingTest FrameOwnershipTest FramePersistenceTest DimensionRoutingTest DensityOwnershipTest NestedDimensionTest StorageReopenTest AutomaticDimensionTest RuntimeWindowTest CheckerboardGenerationTest SingleBiomeEditorTest SuperflatPresetTest AutomaticFlatTest` + `gametest-passed bigTeleportExact teleportCommandDispatch coordinatePasteTravel coordinatePasteIsolation exactInspectionDispatch vanillaVerticalTeleport logicalTravelRecoveryAtomic nearbyTravelSavesOnlyPlayerSnapshot logicalPlayerResidualSurvivesOccupiedRebase logicalNamedChartWalkingProgression logicalSignedBoundaryTravel logicalCompactCoordinateFull logicalCompactTallPresetFull logicalAutomaticNoiseFull logicalAutomaticParentFull logicalAutomaticShortFull logicalCheckerboardFull logicalTaggedCheckerboardFull logicalAutomaticFlatFull` |
| P5.2 | Logical position reaches the client HUD/F3 exactly (packet round trip, no `double`). Require independent connection streams, world-scoped dimension mode, stale completion rejection across connections, corrections and respawns, isolated temporary page cleanup, fail-closed continuation reads, exact clipboard recovery, retries after view retirement and one credit per page across worker changes | `junit-passed LogicalHudPacketTest PagedValueStoreTest HudPageTransportTest HudPageReceiverWorkerTest HudStreamsTest ClientHudTest DimensionModeTest CoordinateClipboardTest ClipboardLifetimeTest InspectionClipboardTest InspectionArgumentTest InspectionCoordinateTest PasteSessionTest CoordinateUploadTest CoordinateTextTest CoordinatePasteTest ExactDecimalTest DebugCoordinateTextTest` and `junit-methods` on [all five page reader cases](docs/phase5-performance-priorities.md#d122-continuation-reads) |
| P5.3 | New Overworld spawn prefers dry, exposed ground near logical Y60; respawn, beds, lodestones, ordinary/recovery compasses and maps store/resolve logical positions at 10^12. D45 maps isolate ground, island and holder views across restart. Copied-datafix login vehicles and derived POI caches follow their frame | `gametest-passed logicalInitialSpawnPrefersOpenSurface logicalAnchorsWrite logicalAnchorsFarAway logicalRecoveryCompassAfterRemoteDeathAndRespawn legacyPlayerReturnedVehicleUsesCurrentFrame poiRemoteFramePurgeClearsDerivedCaches` |
| P5.4 | Portal scaling exact: Nether ↔ Overworld ×8/÷8 on exact scalable integers round-trips for 100,000 random positions; native survival ignition (both items/orientations, unsupported side clicks, invalid frames, far positions), scheduled fire spread, exact safe symbolic arrival, rerouting around a local Nether lava spill and falling blocks, dragon arena, gateways and generic entity transit work | `junit-passed PortalScalingTest EndArenaReadinessTest` + `gametest-passed portalSearchPreload logicalPortalIgnition logicalScheduledFireSpread logicalPortalTravel logicalNetherScaleAtSymbolicDistance logicalEndFightLifecycle logicalEndGateways entityTransitWrite entityTransitVerify` |
| P5.5 | Vanilla void kill is disabled in UNBOUND dimensions, unstick works mid-fall, and recall activates after the configured fall time. A native grounded tick records both ordinary and named safe spots, and recall returns to an exact safe spot in the current chart. Travel criteria evaluate finite distance bounds across charts. | `junit-passed RecallLocationIndexTest LogicalProximityTest ExactPredicateRangesTest` + `gametest-passed voidPolicy namedChartSafeGroundAndRecall` |
| P5.6 | Nether and End each pass the equivalents of P3.2, P4.1 and P2.6; native authored template entity geometry and generated self references remain frame-independent; D2 terrain extensions, bedrock removal and harmless End void work through FULL; Default and Amplified islands keep their lighting and biomes through fresh FULL generation; islands admit native spawns, including mooshrooms; registered ores retain biome and placement rules in extension terrain. A fixed datapack biome carries both ore and a cross-edge replacement patch through eviction and restart. A native mineshaft across four regions preserves its corridors, rails, carts and partially consumed loot through a frame shift, return and process restart | `density-remap` + `junit-passed NativeRingSearchTest NativeChartSamplingTest GenerationSeedPolicyTest GenerationStructureGridTest GenerationHaloTest GenerationAtlasTest PositionSeedKernelTest BiomeJitterSeedsTest PackagedDensityTest GenerationQuartCacheTest SectionPaletteNbtTest DryTerrainRegenerationTest PristineTerrainChunkTest FountainSearchTest DimensionGenerationProfileTest VanillaFeatureInventoryTest BoundedPatchTest PrivatePatchTest HugeFungusTest GenerationWritesNativeFeatureTest OreWritesTest OreBandWorkTest OreContributionTest NetherDeltasTest TwistingVinesTest VerticalTerrainTest VerticalTerrainInterpolationTest VerticalTerrainGenerationTest SkyIslandsTest LogicalBiomeQueriesTest CanonicalWindowStorageTest GenerationLightSerializationTest CanonicalLightingTest CanonicalWindowLightingTest CanonicalSavedLightTest` + `gametest-passed genNativeRingDemand presetDefaultsDecode genSymbolicMagnitudeFull genEntityLogicalDimension genTemplateEntityFrameIndependent genDeepOverworldFull genUpperNetherFull genDefaultUpperFull genAmplifiedUpperFull genAmplifiedUpperNativeMobSpawns genRegisteredExtensionOreFull genRegisteredExtensionPatchFull genMineshaftLootContinuity pristineTerrainRegeneratesBesideEdits pristineVoidElisionKeepsEdits genEndVerticalVoidFull endBreakableFountainLifecycle canonicalBeaconSavedRoof canonicalBeaconBelowWindowBase canonicalBeaconNetherProceduralRoof canonicalBeaconAmplifiedProceduralRoof activeFixtureLeaseDoesNotExpire idleDimensionUnloadsRetire allDimensionsBaseline genNativePopulationRequestsLightOnlyOnDemand genNativeCompleteBandRetainsUnsavedLowerHalo genAmplifiedCompleteBandUsesNativeInitialization genProjectedBiomesSurviveCacheEvictionBeforeNoise` + `nether-inventory` |
| P5.7 | Simulation catch-up on load: crops/furnaces/timers advance by elapsed time within tolerance after far-region unload and reload; native furnace and crop oracles agree; pending native piston events retain logical ownership across remote frame selection. Pending generation callbacks retain their relative delays independently of assigned gameplay ticks | `gametest-passed furnaceCatchUpMatchesNative cropCatchUpMatchesNativeDistribution catchUpAfterReload pendingPistonEventFollowsLogicalWindow genPendingNeighborTicksRetainDelay genSavedPendingPostProcessing` |
| P5.9 | Run the additional D35 native portal and sky island cases in six isolated saves. Require nine executed reports including both halves of each restart and the three exact single-session portal selectors. Keep the [isolated gameplay budget](docs/phase5-resume.md#isolated-gameplay-heap-and-d55) separate from parity. | `python3 scripts/run_d35.py` |
| P5.8 | Record actual vanilla and UNBOUND cold and contiguous FULL generation, reload and request-to-visible terrain for Normal, Amplified, Nether and End. Use the shipped compact tall presets on UNBOUND, and matched seeds/heaps/settings and 200 alternating samples at 8/5 and 12/12. Keep independent reload/render timings, strict comparison results, process resource measurements, and native CPU worker and GPU terrain evidence. D42 requires D34 in every generation group, with a gap of at most 60 ms above vanilla for cold and contiguous median, p95 and mean, with total JVM CPU time and total disk I/O at or below vanilla. D53 requires sampled process p95 RSS strictly below vanilla in every group. Compare bytes before rounding. Equality fails. | `python3 scripts/gen_perf.py --vanilla-parity --release-target`. |
| P5.10 | Universal coordinate continuity, exact alignment and independent equality proofs (D46, D50) | TODO. Arithmetic oracle and independent proof replay below. |
| P5.11 | Continuous numerical entry and gameplay across representations on all six signed directions (D47) | TODO. Native boundary, persistence and multiplayer matrix below. |
| P5.12 | Automatic enrollment, world-generation compatibility, terrain and safe migration in every dimension (D48, D56) | TODO. Creation, generation, gameplay and migration matrices below. |
| P5.13 | Every copied coordinate parses to the original exact position including fractions (D49) | TODO. Parser and real clipboard matrix below. |
| P5.H | **Human gate:** Kyoki reviews a fresh paused Sodium/Iris client after tuning, including survival at large coordinates across dimensions. Preserve the prerelease record and require acceptance/phase5-d34.md too | `checks.py human-gate 5` |

[D142](docs/phase5-coverage.md#d142-terrain-delivery-in-the-travel-fixtures)
adds native terrain packet delivery to P5.1. In the compact FULL
writer and verifier, require decoded section bytes, heightmaps and
all lighting masks and rows for a chunk and a light update. Retain
the independent packet captures, player and world restart checks.

[D130](docs/phase5-performance-priorities.md#d130-generation-headroom)
reports generation p95 margin and runs of individual overruns for diagnosis.
Keep the original group statistics and paired release criteria above.
For [D152](docs/phase5-performance-priorities.md#d152-resource-margins)
retain signed margins for median, mean, p95, CPU time, p95 resident
bytes and disk I/O. A tie in p95 resident bytes must show a one-byte
deficit. Reject incomplete resource counters. Leave margins empty for
solo runs. Noise call subgroups cannot replace a matched group.

For [D140](docs/phase5-performance-priorities.md#d140-palette-guard-state)
require PaletteGuardTest and GenerationPaletteCopyTest in P5.6. Check
slot independence, native contention, subclass handling and emitter rows
on transformed palettes. A capped gameplay replay cannot supply D34 data.

For [D141](scripts/lighting/README.md#descending-skylight-groups) require
exact light and ordered propagation across group resets, rejection with
unchanged input and both corruption controls. Recheck sparse and dense
costs in the actual game before promoting any Zig lighting change.

For [D146](scripts/lighting/README.md#d146-engine-check) require
actual Zig calls on the mixed fixtures, exact queue order, published
SKY and BLOCK values, layer state and edits in both signed bands.
Reject a no-dispatch build and an east/west swap. Run repeated
sweep timing separately from correctness and matched gameplay.
For [D149](scripts/lighting/README.md#d149-queue-timing-evidence)
require all 640 alternating measurements and comparison markers
before reporting scan, drain and total costs. Exclude short runs,
incomplete dispatch and unavailable counters.

For [D150](scripts/lighting/README.md#d150-borrowing-the-light-layer)
require matching signed layers and ordered events on both paths,
unchanged invalid inputs, both corruption controls, matching hashes,
actual Minecraft layer ownership and separate D149 transfer modes.
Do not count the standalone sweep as a live lighting comparison.

For [D155](scripts/lighting/README.md#d155-keep-zig-spans-through-the-sky-increase-queue)
check the exact ordered output from both reads, raw traffic and
clear/reuse. Require the actual compact FIFO drain receipts before
claiming engine coverage. Include blocked controls, propagation,
publication, edits, restart and process RSS in deployment comparisons.

For [D167](scripts/lighting/README.md#d167-whole-column-through-propagation)
keep the 107-section open-neighbor diagnostic separate from D34 and
D57. Require both exact drains and six complete process logs with
RSS samples to report this comparison.

For [D170](scripts/lighting/README.md#d170-direct-sky-propagation)
also reject a swapped-axis kernel, compare each secondary direction
against a scalar model and check ordered publication notifications
through both drains and all three placement/removal pairs. Keep the
D167 process and RSS requirements. This fixture cannot pass P5.8.

For [D171](scripts/lighting/README.md#d171-packed-secondary-light-updates)
keep the closed case, reject incorrect flags with unchanged counts
and compare two 1,248,897-pair mixed drains in order, including all
native appends. Check 21,828 open and 5,564 blocked face cells each
time. Retain raw storage, publication, edit and D167 timing checks.

For [D172](scripts/lighting/README.md#d172-amplified-reload-with-interior-dispatch)
validate all inputs, selectors and 216 FULL requests per route including
warmups. Preserve the normal control, a second independent control, and
enabled reloads in both orders. Verify the complete direct prefix
before dispatch. Require agreement on ordered SKY operations, writes,
publication, notification counts and the final 5×5 window. Report
control drift as a failure. No observer timing or RSS earns D34 credit.

For [P5.1 D168](docs/phase5-clipboard.md#d168-checkerboard-block-light-across-restart)
both checkerboards must retain every recorded state, light level and
biome through restart. Require each lifetime's original BLOCK capture
to match a fresh native solve using all 12 initialized geometry owners.
[D169](docs/phase5-clipboard.md#d169-fresh-light-import-ordering) also checks the visible gradient before a pending donor runs and after its repair, removal and replacement. No projected arrays may escape before their PRE task.

For [D173](docs/phase5-clipboard.md#d173-isolated-clipboard-prerequisites)
run every P5.1 and P5.2 prerequisite suite in a fresh Gradle task for the
linked replay. Require the selected methods and allocation checks. Reject
missing, extra, modified or skipped reports and changes of receipt between
lifetimes. Preserve M1 as an independent full build requirement.

### P5.8 interactive performance (D57)

Repeat the same route, seed, world state, render/simulation distances (8/8),
resolution, FPS settings, mods and hardware on the played build and candidate.
Use actual presentation intervals during active play to verify stable 60 FPS.
Report median, p95, p99, longest gap and 1% lows, including generation stalls.
Keep setup and pauses separate. Require peak client process RSS including
native memory at most 4 GiB. Compare cold and contiguous generation median,
p95 and mean with the played build, targeting a 30–50% reduction in elapsed
time. Keep vanilla comparisons, TPS, reload, D53 and D55 independent.
Do not promote a kernel benchmark or a sampled FPS counter to a pass.
The [D127 private replay](docs/phase5-performance-priorities.md#d127-flight-on-ffd67d8)
checks active TPS and map controls. Its software renderer and the
serial low-heap generation probes cannot earn D57 or D34 credit.

### Required alongside remaining P5.8 validation and before review

All four checks below are mandatory. TODO counts as failure. Prior reports
predate this scope. Revalidate performance on the final code, then require
the entire gate and D43 review. Keep raw results, versions, seeds, coordinates,
proof artifacts, generated storage keys, before/after state and failed trials.
Use the [P5.10–12 fixture and evidence map](docs/phase5-coverage.md)
and the [P5.13 inventory](docs/phase5-clipboard.md) to track each claim.

**P5.10 — arithmetic and proof evidence**

- Run DyadicReferenceTest in P5.1. Require the [D113 controls](docs/phase5-coordinate-alignment.md#d113-sparse-dyadic-reference)
  for compressed shifts, signed cancellation, block reconstruction
  and chunk and region floors. Retain the negative truncation and
  adjacent owner checks. These do not establish a TREE predecessor.
- Run the [signed portal controls](docs/phase5-coordinate-alignment.md#signed-portal-counterexamples-at-8f016a6).
  Require counterexamples to truncation, omitted lifts and dropped
  carries at all six widths. Check the raw and adjusted half-block
  phases separately. Require both orders of quarter-step motion and
  scaling, the inverse, unchanged Y and signed numerical phases.
- [D107](docs/phase5-coordinate-alignment.md#d107-binary-tower-threshold)
  requires both indexTranslation and stableHeight in the standalone
  check and treeDivisor in the linked replay. Retain the modulo-31
  counterexample, zero-phase, [unshifted index](docs/phase5-coordinate-alignment.md#d107-fresh-index-control-and-rebuild) and changed-boundary controls and
  gridCannotIdentify.
- [Finite products](docs/phase5-coordinate-alignment.md#d2-finite-product-owners-on-d109)
  require equal owners across three product spellings and an independent
  binary expansion. Exercise signed unit displacements, forced digest
  and key hash collisions, changed exponent, slab and dimension, eviction,
  stale edits, two fresh reopens and separate legacy spellings.
- [D108](docs/phase5-coordinate-alignment.md#d108-java-17-divisor-trial)
  requires all 42 divisors, nine larger dyadic controls, lifted width
  fallback, both signed traversals, integer-only rejections, and identical
  behavior at the 262,144-unit work boundary. Use GridResidueTest, the
  Java 17 probe and teleportCommandDispatch. Keep command latency separate
  from P5.8 terrain measurements.
  For [D111](docs/phase5-coordinate-alignment.md#d111-explicit-reduction-refusals) distinguish
  invalid syntax, invalid domain, unsupported arguments and exhausted
  query resources in GridResidueTest. Check all three axes, repeated
  failures, unchanged clipboard grammar and successful recovery. Require
  teleportCommandDispatch to reject these without moving or queuing travel.

- Test ordinary, arbitrary-precision, paged, compact exponential and named
  inputs, including googolplex, TREE(3) and each new supported magnitude.
  Use independent numerical oracles for tractable analogues, including
  small towers and independently constructed expressions. Check signed
  carries, borrows, simplification, floor division, exact remainders,
  fractions, comparison and serialization. Test alternate construction
  orders with both equal and unequal values. Include performance evidence
  for repeated local steps as absolute magnitude grows.
- For [independent player fractions](docs/phase5-coordinate-alignment.md#d105-player-fractions-at-scaled-anchors)
  require `affineWithResidual` and `scaledPageWithResidual` in the
  standalone and linked replays respectively, with axiom checks and
  both previous negative controls. Compare the finite expanded oracle
  with signed scaled displacements and pasted axes in GridResidueTest.
  Require both sides of the sparse half-block cut and exact return.
  Keep numerical entry, independent equality and storage checks separate.
- For [dense splits](docs/phase5-performance-priorities.md#d102-compact-region-lookups)
  check signed values across 32-bit, 64-bit and paged boundaries for
  every positive power-of-two int grid. Independently compute the
  Euclidean remainder, subtract it and divide. Require under 256 bytes
  per split in the warmed 32,768-query ordinary region scan.
- For [signed leaves](docs/phase5-coordinate-alignment.md#d101-signed-leaf-encoding)
  check canonical bytes both ways against BigInteger across the full
  signed 16-bit interval and both signs of each wider test boundary.
  Reject redundant sign extension and short reads before endpoint reuse.
- For [structure cells](docs/phase5-coordinate-alignment.md#d100-signed-structure-cells)
  compare all 4,096 native widths with independent signed integers and
  both cell faces, including negative floors. Check paged spans and
  compact exponents. On warmed repeats require less than 512 KiB for
  the seven sparse width probes and less than 2 MiB for the five
  first-use lookups in a new grid. Preserve legacy named chart offsets.
- For [high zero padding](docs/phase5-coordinate-alignment.md#high-zero-padding)
  compare signed sums and serialized bytes with independent finite
  integers across page and root changes. Require the huge periodic
  face sum below 4 MiB of allocation alongside the D85 shift check.
- For [signed high cancellation](docs/phase5-coordinate-alignment.md#signed-high-cancellation)
  require signed dense, paged and radix-split controls, canonical bytes,
  inverse arithmetic, changed-frame and wrong-dimension cases. Keep
  periodic face subtraction below 1,536 KiB and 16 projected columns
  below 8 MiB of allocation. Retain the full signed corner and native
  stronghold oracles.
- Independently verify the relevant mathematics and formal proofs in the
  [17 December 2026 paper](https://hexagonmath.org/2612.03285v1) before
  using any derived alignment. Record pinned sources, toolchain, definitions,
  axioms, theorem statements, build and negative controls, and independent
  derivations for every required modulus. Distinguish symbolic arithmetic,
  proven local alignment, continuous numerical progression and proven
  equality across representations. Each requires its own evidence.
  No unproved equality may choose a new or duplicate persistent identity.
  The [linked tower grid proof](docs/phase5-coordinate-alignment.md)
  establishes local phases only. Include a wrong-phase negative control
  and test any saved-chart migration independently before changing ownership.

- D50 requires an evaluation and proof record for each family in PLAN.md,
  including googolplex, power towers, Graham’s number, TREE(n), factorials
  and composite expressions. Compare with independently computed small
  cases, including negative inputs to supported operations, modulus one,
  powers of two, odd prime powers, mixed factors and non-coprime bases.
  Exercise cuts just below, at and above reduction thresholds and both
  signed carry directions. Verify actual consumer moduli, including those
  for portal scaling and fractional positions. Reject unjustified reductions
  and report open mathematical obligations for any unsupported case.

**P5.11 — continuous movement and persistent consumers**

- For every boundary, cross through the predecessor, boundary and successor
  and back on X, Y and Z at both signs. Include walking, flight and vehicle
  movement as appropriate to each axis, sub-block offsets, carries and
  negative floors. A teleport, an injected named offset or a symbolic
  predecessor derived from the same chart does not prove numerical entry.
  Require independently established boundary values and actual successive
  movement. Smaller analogues validate the machinery separately.
- In GameplayPositionTest repeat quarter steps out and back from the
  previous parse at region and slab indices ±2^7, ±2^15, ±2^23 and ±2^31.
  Check signed floors, sparse residuals and opposite slot changes.
  Keep the live travel requirements separate.
- Require `logicalSignedBoundaryTravel` in both the writer and the fresh
  verifier for P5.1. Cross signed 2^63, 2^4096, 10^4120 and the finite
  analogue 2^65538 − 1 on all axes, out and back in quarter steps.
  Compare native travel, floor contact, flight, mounted packet moves,
  block edits, pending ticks and fractional login against independent
  integers. Require the original trigger time, priority and tie order
  across all four corner chunks. Under [D129](docs/phase5-coverage.md#d129-signed-scheduler-records)
  preserve all four NORMAL ties and four additional priorities per
  route at the same deadline. Require eight independent writer and
  eight reopened records with matching addresses, deadlines, priorities
  and insertion order. Reject preexisting reader output, changes to
  the writer, duplicate orders and substitution of a default priority.
  Include all 16 records in the P5.13 input hashes.
  Observe unpowered lamps switch off
  after restart, with old work due by the first full eligible scheduler
  pass and fresh work on its exact deadline. Require new order values
  beyond the restored queues. Compare full block states, sky and block
  light, biome cells and generator column occupancy. Recover all three
  copied axes and XYZ from the other process, rejecting clipped forms.
  Check the divided and multiplied horizontal floors, residuals, unchanged
  Y and inverse maps at every step against integer quarter counts. In
  PortalScalingTest require thirds across signed edges and independently
  constructed googolplex eighths on both sides of region edges. Check
  real portal and dimension transfers independently.
  Under [D118](docs/phase5-coordinate-alignment.md#d118-ordered-nether-division)
  verify the 70,000-place signed Nether fixture, shared adjacent endpoints,
  independent quotient, inverse and paste under PortalScalingTest. Require
  scaling both horizontal axes together to allocate under 26,000,000 bytes.
  In ExactDecimalTest check signed gaps, repeated digits and the terminating
  tail against BigDecimal and the canonical binary encoding.
  [D148](docs/phase5-coordinate-alignment.md#d148-ordered-portal-products)
  tightens the allocation limit to under 8,000,000 bytes per direction
  for both axes together. Require both PortalScalingTest ordered scans
  in P5.4, including shared input boundaries, unchanged Y, opposite
  floors, exact inverse and command paste. Also require the ordered
  division and reverse product cases in ExactDecimalTest. Check shared
  tail boundaries, signed factors through both int extremes, gaps past
  signed int range and independent canonical product bytes.
  For [D151](docs/phase5-coordinate-alignment.md#d151-compact-binary-grid-steps)
  require both binary grid tests in DecimalPowerTest. Compare signed
  quotient, remainder, product, inverse and hash against independent
  expanded values and the canonical terms against general normalization.
  In PortalScalingTest require both signed compact fold crossings and
  local block remainder checks. Verify inverse paste, unchanged Y and
  exact section and region ownership. Require under 2,048 allocated
  caller bytes each per compact sector round trip and per whole-block
  destination in the fixed fixtures. Keep D118 CPU and p95 screens.
  Reopen materialized decimal coordinates through their compact
  expression. Keep this evidence separate from numerical TREE entry
  and from the real platform clipboard checks in P5.13.
- Match dimension, block and fractional player coordinates, chunk, section,
  region and storage owner, deterministic terrain, biomes and lighting.
  Edit blocks, move entities and schedule events. Compare persistence after
  save and restart and after fault injection and recovery. Check simultaneous
  multiplayer interaction, independent envelopes, both Nether scaling
  directions, other dimension travel, navigation, maps, compasses and anchors.
  Resolve equivalent expressions to one world and the same edits and queues.
  Verify no alias, duplication, wrap, drift or disconnected symbolic chart.

**P5.12 — creation, generation and migration**

- For the optional [D133 vein path](scripts/terrain/README.md#private-ore-placement),
  check capacity recovery without redrawing, ordered visits and edits,
  native exposure, custom iteration and nested failures. Require real
  private execution, restart and matched performance before deployment.
  Run the [D136 comparison](scripts/terrain/README.md#whole-chunk-comparison-for-the-vein-experiment)
  in fresh directories. Require successful writer and verifier cases,
  Zig batches in both trial lifetimes and before the first FULL result,
  and identical normalized chunks, scattered positions and extension
  records. Run resource comparisons separately with capture disabled.

- For [D157](docs/phase5-performance-priorities.md#d157-staging-only-mixed-island-light)
  require both IslandLightGridTest methods and
  mixedSealedAndOpenGroupsStayIndependentWhenAnOpeningMoves in P5.6.
  Cover the last direct cell, signed heights, clipped rows, all missing
  neighbors, both Zig transfers and active mask reuse. Recheck the
  light above and below a sealed group after opening and closing it.

- In P5.6 require the [D153](docs/phase5-performance-priorities.md#d153-island-skylight-cutoffs)
  signed, clipped and editable island tests in all storage layouts.
  Require
  fullHeightIslandFloorsKeepSignedTopsAndClippedEditsAcrossRefresh,
  emptyIslandSkyGroupsReadEachSectionOnceAndKeepExcludedRoofs,
  logicalIslandGroupsHaveDaylightAndRespectNativeRoofEdits and
  aRoofBeyondTheWindowShadesItsOwnLogicalGroup in CanonicalWindowLightingTest.
  Keep real propagation, restart, timing and process memory checks.

- In P5.6 require [D145](docs/phase5-performance-priorities.md#d145-private-light-snapshots)
  uniformSnapshotsProjectIndependentInitializedLight. Retain uniform
  SKY and BLOCK without backing arrays through two projections. Require
  initialized, independently writable live copies at both halos and
  every interior section. Compare mixed and sparse snapshots against
  the published voxel field even with pending imports.

- In P5.6 require the six [D144](docs/phase5-performance-priorities.md#d144-freezing-feature-writes)
  FeatureContributionTest cases for signed physical positions, state
  identity and overflow, owner changes, native order and rejected
  metadata. After warmup, freezing 64 batches of 1,024 writes with
  55 states must allocate less than the old 512 KiB position arrays
  alone on the calling thread. Require FeatureRecipeCacheTest coverage of parallel
  recipes, eviction by byte budget and exact reconstruction.
  Keep the production performance comparison separate.
- In P5.6 require privateOreShortcutsRequireKnownHooksOnTheLoadedFeature.
  [D135](docs/phase5-performance-priorities.md#d135-private-ore-callback-compatibility)
  retires the production iterator override. For P5.12 require the
  [separate callback fixtures](scripts/terrain/README.md#third-party-ore-callbacks)
  at priorities 900 and 1100. A foreign wrapper or redirect must see
  each loop and may veto writes without affecting the next replay.
- In P5.6 require all three [D131](docs/phase5-performance-priorities.md#d131-private-ore-targets)
  target checks in GenerationWritesNativeFeatureTest. Keep the native
  and private section states, success and next random draw identical
  through nested failure. Test reset after early success, independent
  cursors, exhaustion and custom iterator callbacks.
  [D132 gameplay evidence](docs/phase5-coverage.md#p56-restart-on-d131)
  covers restart on the private cursor build. Keep resource checks open.
- In P5.6 require the three [D128](docs/phase5-performance-priorities.md#d128-pending-light-sections)
  pending section checks in GenerationLightColumnsTest. Check signed
  traversal order, selective removal, fallback, replacement, cancellation,
  retention, unload and publication. After warmup, 16 sweeps of 8,192
  parked rows must allocate under 64 KiB per light type on the writer.
  Continue to require independent D34 and D57 results.
- In P5.6 require all five OreBandGeometryTest methods for
  [D126](docs/phase5-performance-priorities.md#d126-clipped-island-groups).
  Check signed seams, shared samples, sky-only and mixed overlaps,
  both ends of clipped shapes and gaps across groups. Enlarging the
  unqueried space from a 432-row window to 4,064 rows must add at most
  16 KiB across the 64 host probes including explicit air checks.
  Preserve the independent SkyIslandsTest separation bounds.
- In P5.6 require the [seven lighting and seam methods](docs/phase5-coverage.md#stale-lighting-reports-and-counters)
  in the corresponding Gradle reports. Require a measured mixed-seam
  allocation. Fail if the JVM cannot supply valid counter samples.
- In P5.6 also require all six [D123 light queue tests](docs/phase5-performance-priorities.md#d123-light-queue-growth).
  On 131,072 position and flag pairs, allow at most 110% of payload
  on warmed growth, under 16 KiB each on drain and a steady moving wave,
  and at most 1,024 retained words when empty. Check both ends, interleaved
  order, trim, serialization and exclusion of custom or nonempty queues.
- In P5.6 require the two [D124 source tests](docs/phase5-performance-priorities.md#d124-blocked-sky).
  Compare uneven roofs against vanilla at signed heights. A repeated
  direct source sweep must preserve the published section and indirect
  light below a closed roof. Exercise the last direct cell, a neighboring
  shaft, roof changes and the separate atmosphere below.
- Require [D109](docs/phase5-performance-priorities.md#c3-island-light-at-fbdc0ff) in
  CanonicalWindowLightingTest. Close and reopen a cross-edge island
  shaft on all four faces at positive and negative physical floors.
  Reject a missing profile as proof of direct light. Restore both
  adjacent dark imports and bright imports below an excluded roof.
  Check both interiors and the independent lower atmosphere.
- Inventory every vanilla preset and dimension including Overworld, Nether
  and End. Run fresh creation, entry, movement, save and reopen on integrated
  and dedicated servers. Repeat with datapack-defined worlds and dimensions,
  modded presets and dimensions, dynamic registration and custom generators.
  Exercise unknown identifiers. Verify automatic logical ownership before
  first use, original terrain and gameplay semantics wherever compatible,
  dimension identity, lifecycle cleanup and no silent bounded fallback.
  Under [D119](docs/phase5-worldgen.md#d119-active-dimension-types) require
  RuntimeWindowTest to reject stale short, tall and explicitly logical
  dimension types before first use and stale tall entries on reopen.
  Include matching keys and values, changed scale, direct entries,
  live and detached routes, and same-session retry with the original
  metadata. Repeat on the packaged candidate using production mappings.
  Verify [primary creation](docs/phase5-worldgen.md#primary-save-creation)
  before and after the first metadata write, failed or interrupted setup,
  same-session ownership, metadata replacement and restart. Never claim
  an existing uninitialized world solely because its region data is absent.
  Require [primary noise spawn](docs/phase5-worldgen.md#primary-noise-spawn)
  in the real Overworld. Check both type records and all storage routes,
  native spawn, a first remote shift, edit, exact relog and return. Test
  an unrelated player joining with spawn outside the loaded frame,
  forced chunks, death without a home and a changed global spawn.
  Require the [native Nether pair](docs/phase5-worldgen.md#native-nether-pair)
  to preserve both registry keys, the exact divided X and Z, unchanged
  Y and the original remembered source through a linked round trip. Check
  before and after restart, unrelated saves and properties, existing
  native regions, unsupported scales, cold portal creation, walking and
  actual entity transfer independently of prepared player travel.
  Under P5.6 test the [End fountain search](docs/phase5-performance-priorities.md#end-fountain-search-at-first-entry)
  across all native orientations and signed section edges. Check live
  palette changes, missing columns and unknown predicates. Require a
  closed buried fountain and an active upper fountain to be found and
  removed during native crystal respawn. Keep all 289 arena storage reads.
  Under [D121](docs/phase5-performance-priorities.md#d121-generating-dark-sky)
  require CanonicalLightingTest in P5.6 to check 254 extension sections
  and two halos in order. Verify explicit SKY after native updates,
  all initialized packet bits, detached copies, and no change to BLOCK,
  no-SKY dimensions or the split native enable batch. Compare retained
  bytes and reopen with edits before claiming a saving.
  For the [configured deep window](docs/phase5-performance-priorities.md#d121-configured-deep-sky)
  install the Overworld domain before refresh and verify canonical save
  preserves 256 independent dark layers and 256 uniform SKY tags.
  Under [D120](docs/phase5-performance-priorities.md#d120-saving-dark-sky)
  require GenerationLightSerializationTest in P5.6 to save 1,024 untouched
  initialized dark layers under 256 KiB of thread allocation. Check live
  and queued mutations independently, cleared and exposed layers, native
  packet masks and bytes, and a reopened column with an edited neighbor.
  Keep the ordinary native zero omission and bright controls.
  Require [section palette encoding](docs/phase5-performance-priorities.md#repeated-section-palettes)
  to preserve native NBT bytes, independent ownership, codec identity and
  edits. Compare each saved dry terrain section with a fresh codec call.
  Run both pristine terrain and void cases in both server lifetimes.
  Require PristineTerrainChunkTest to reject unknown mutable tags, detect
  nested edits, preserve the cache budget and consume each approval once.
  Check capacity eviction, serialization object reuse and server shutdown.
  Check regenerated terrain beside edited blocks and a named chest, then
  verify that the later target edit and neighboring edits survive restart.
  Require [private placement](docs/phase5-performance-priorities.md#private-placement-pages)
  tests for sparse and dense owners, exact order, retired strands, tick flags,
  signed halo coordinates, index widening and draining workers on failure.
  Require the [native End arena](docs/phase5-worldgen.md#native-end-arena)
  to detach away from zero and survive restart with distinct gateway
  state. Verify isolation from the bundled End in both save orders.
  Measure [arena readiness](docs/phase5-performance-priorities.md#end-arena-readiness)
  from transfer through the first live dragon tick and record the longest
  server tick gap. Require a single dragon matching the controller, its
  removal from the distant frame and the same UUID on a second entry.
  Check the platform, credits acknowledgement, replacement player,
  spawn and remote home. Exercise real portal collisions, non-player
  transfers, dragon death, resummoning and recovery separately. Preserve
  untouched native regions and custom dimension types without a fight.
  Require [Single Biome editing](docs/phase5-worldgen.md#single-biome-creation-screen)
  to display the played biome, keep datapack choices and preserve the
  selected biome through registry merge, save and restart. Re-create a
  copy with a different biome and verify the original is intact. Check the
  startup generator and unedited presets independently. Run the actual
  creation screens and verify FULL generation, spawn and re-entry as
  well as the P5.1 editor suites. Exercise all nine native
  [Superflat choices](docs/phase5-worldgen.md#custom-superflat-worlds),
  custom layers, dedicated settings, cancelling and editing copies.
  Compare columns and structure overrides to native generation, including
  deferred layer features and D2 bedrock replacement. Verify a single
  Void start platform across translated frames and save/restart.
  For [automatic flat dimensions](docs/phase5-worldgen.md#automatic-flat-dimensions)
  require `AutomaticFlatTest` and both lifetimes of `logicalAutomaticFlatFull`.
  Check the authored floor, deferred torch layer, light and biome
  across a distant chunk edge, including the edit and native relog.
  In both lifetimes check the entire column on each side for torch
  copies above and below the source band. Require [D110 inventory](docs/phase5-worldgen.md#d110-delayed-flat-layers)
  to distinguish the authored layer from an otherwise identical inline
  biome placement on creation and after a codec round trip.
  Reject changes to the recorded generator before reopening any store.
  In the signed flat replay compare full states and both light channels
  down the four sampled columns outside the edited band. Check stored
  and generated biome identity in every sampled quart on both runs.
- Exercise incompatible generators and require an explicit diagnosis.
  Record unsupported cases as failures. Check existing saves for unintended
  changes. On disposable copies verify opt-in migration, interrupted conversion,
  collisions, rollback, restart and new dimensions added to older saves.
  Include ambiguous save and dimension paths, detached readers, native
  region files, a changed or missing storage layout, mismatched journal
  endpoints, conflicting frame owners and unrelated temporary files.
  Require the P5.1 ownership suites as well as actual server restarts.
  For [density provenance](docs/phase5-worldgen.md#density-provenance-on-reopen)
  verify the original packaged reference bits, fixed and legacy generators
  in the same process, interruption before layout, unknown or conflicting
  provenance, late readers and an offline copy with unchanged originals.
  Require the [5.7.8 storage replay](docs/phase5-worldgen.md#published-578-storage-replay)
  on the release candidate. Match all region, entity and POI payloads at
  zero and signed distant frames through two reader restarts. Require the
  negative control to detect the withheld End region. Verify original and
  copied file hashes and reject mixed native and logical storage.
  On separate compact stores require both the candidate and 5.7.8 to
  read the other's 48 signed slot records across 24 owners. Compare
  every file hash. Reject any leakage into another slab or a column.
  For [compact region lookups](docs/phase5-performance-priorities.md#d102-compact-region-lookups)
  require fresh admission after misses, collision isolation even for
  equal key hashes in one bucket, explicit errors for malformed buckets,
  numeric alias reuse, unchanged legacy paths and dirty eviction recovery.
  Under [D115](docs/phase5-performance-priorities.md#d115-region-durability)
  withhold a dirty region at eviction and truncate a staged append before
  sync. Require refusal on repeated attempts, no gap on append, no early
  column publication, successful restoration, retry and reopen. Cover
  last-entry deletion and recreation, partial writes and zero progress.
  Require under 2,048 allocated bytes per absent probe and under 1,024
  per resident or shuffled probe on the warmed 4,096-query scans.
  Run `python3 scripts/crash_fuzz.py --compact --jobs 1 --cases 1000`
  on Linux through the memory guard. Require compact writer and verifier
  receipts, real process kills and damaged tails with zero failures.
  Preserve P2.3 and its separate legacy result. For both runs require
  [D103](docs/phase5-performance-priorities.md#d103-crash-outcomes)
  per-case writer exits and acknowledgements. Require SIGKILL during
  an operation and after an acknowledgement. A clean DONE must follow
  all 80 operations with exit zero. Reject out-of-order messages,
  unconfirmed kills, invalid tail targets and malformed verifier replies.
  Run `python3 -m unittest discover -s scripts -p test_crash_fuzz.py`
  under the guard. Never pool runs from different drivers.
  Compare saved edits beside reconstructed FULL terrain, features, climate,
  lighting and portal anchors after two real restarts in each runtime.
  Run the [automatic noise profiles](docs/phase5-worldgen.md#automatic-noise-enrollment)
  through storage, travel, edits, actual FULL generation and relog.
  For [mixed terrain seams](docs/phase5-performance-priorities.md#mixed-terrain-seams)
  check all 4,097 offsets per axis including both single-contributor
  endpoints against a separate two-tile blend. Require under 96 allocated
  bytes per warmed point across sample, material and climate together on
  a JVM with allocation counting. Preserve raw output bits and seed grids.
  For [native ring searches](docs/phase5-performance-priorities.md#native-ring-searches)
  require NativeRingSearchTest and genNativeRingDemand under P5.6.
  Check independent placements, repeated requests and failure delivery.
  Verify that indexed structures remain visible before the first search
  and match all 128 biome-adjusted positions in native order afterward.
  For [private feature bands](docs/phase5-performance-priorities.md#private-feature-bands)
  require OreBandGeometryTest under P5.6. Compare block, biome and
  height results to separate columns through signed halos, joins,
  islands, forests and wider reads. Keep the warmed nine-owner sweep
  under 192 KiB of allocation and preserve the solid count.
  For [ore floor queries](docs/phase5-performance-priorities.md#native-ore-floor-queries)
  check every native size against the rectangle, threshold, scan order
  and random state in Minecraft. Preserve host conflicts and the
  original witness eligibility checks. Require the 312,464-column
  rejection fixture to allocate under 100 bytes per query on pass three.
  In P5.6 require RawOffsetSamplesTest for [reentrant native misses](docs/phase5-performance-priorities.md#d112-raw-noise-ownership).
  Exercise identical raw keys in two nested frames, successful and failed
  outer callbacks, immediate inner reuse, worker isolation, signed zero
  and unchanged retained size. Keep inactive native lookups uncached.
  In P5.6 exercise [nested ore writes](docs/phase5-performance-priorities.md#nested-host-lifetime).
  A failed inner write must restore the winning outer rule, preserve the
  original observed state for custom predicates and release the final guard.
  For [checkerboards](docs/phase5-worldgen.md#checkerboard-biome-sources)
  compare every codec scale against vanilla and independent signed cell
  calculations. Preserve ordered repeats. Reject a changed scale or list
  before reopening storage. Require `logicalCheckerboardFull` and
  `logicalTaggedCheckerboardFull` in both lifetimes with matching
  palettes and runtime queries on both sides of a distant cell boundary.
  On restart walk back across the boundary and return. Check every
  quarter step, section, copied axis and full command. Compare the
  reopened [checkerboard columns](docs/phase5-worldgen.md#reopened-checkerboard-columns)
  across the ore optimization, including block states, light and biomes.
  Archive the writer's edited FULL columns before starting the reader.
  Require byte-identical decompressed state, light and biome captures
  across the restart of each dimension. Also require the saved command
  and axes, in both dimensions of the scaling check, to match the
  position recovered after login and the last return step.
  Use `scripts/checkerboard_replay.py` on both fixtures to verify every
  stored quart cell against independently calculated signed residues.
  For [registered random spreads](docs/phase5-worldgen.md#d100-random-spread-candidates)
  compare every registered spacing and spread through the installed
  placement hook with independent cell and draw calculations. Exercise
  frame shifts, signed coordinates, collisions, changed seeds, bounds,
  modded callbacks and both traversal orders. Require under 128 bytes
  per call in the warmed 16,384-call fixture and retain its ordered
  candidate fingerprint. Keep P4.5 eligibility and FULL checks intact.
  For the [native End center](docs/phase5-worldgen.md#d99-end-center-and-island-sampling)
  compare the captured projection with exact membership and distance
  checks at both signed integer extremes. Retain the pre-change density
  and biome checksums, including translated frames and both blend edges.
  Require custom erosion to respect Y. In DimensionGenerationProfileTest
  keep warmed allocation under 128 bytes per biome and 8 bytes per
  repeated island sample over 8,192 calls each. Compare actual BIOMES
  and NOISE output, then repeat through FULL, restart and the vanilla runs.
  For [authored End sources](docs/phase5-worldgen.md#d98-authored-end-biomes),
  compare fixed and checkerboard BIOMES with independent signed cells,
  runtime queries, both void edges and translated frames. Compare NOISE
  against stock End sources on occupied central and outer islands. Reject
  owner changes and incompatible versions. Test through FULL and restart.
  Across 8,192 warmed calls require less than 16 allocated bytes per call
  on average for each of the authored biome and native band probes.
  Verify the entire Nether feature band including Y 128–255.
  For [Amplified sources](docs/phase5-worldgen.md#d96-amplified-biome-sources),
  compare authored fixed and checkerboard islands across frames. Require
  agreement of BIOMES, surface, decoration, runtime and ore queries.
  Check scale 30 in the decoration halo. Reject unsupported palettes,
  unknown versions and owner mismatches. Compare the empty-group shortcut
  against every point of mixed, full and empty terrain, including candidate
  changes within a chunk. Require less than 256 KiB of allocation for
  1,024 open-atmosphere table probes. Repeat through FULL and restart.
  For [tagged sources](docs/phase5-worldgen.md#checkerboards-from-biome-tags)
  check order, deletion, replacement, live reload diagnostics and reopen.
  Require the saved dimension to retain the original tag reference.
  Cover both tall and [short source windows](docs/phase5-worldgen.md#registered-runtime-windows)
  in both P5.1 lifetimes. Require the original and runtime type keys to
  resolve independently in the real join packet. Check registration
  collisions, changed source fields, clipping, old saves and stale registry
  references. Verify live joins and respawns separately from packet tests.
  Interrupt enrollment before each marker. Refuse a changed policy and
  prove that every store rechecks ownership before opening.
  Test [nested paths](docs/phase5-worldgen.md#nested-dimension-paths)
  with the child first, the parent first and a later addition after
  restart. Reject directory aliases and conflicting store roots. Apply
  the same collision checks to offline copies before creating any files.
  Verify that pending player returns prevent copy publication. Substitute
  a link to a different save with the same registry key and policy after
  binding. Reject all three store opens before recovery or writing, retain
  both saves and reopen the originals. Check temporary frame writes, legacy
  payloads and section coordinate directories independently. Require
  both `logicalAutomaticParentFull` and `logicalAutomaticNoiseFull`
  in the write and verify lifetimes. Check different saved blocks at
  identical logical coordinates in the parent and child.
  Open the same unfamiliar key in two saves with different generators.
  Verify separate frame ownership, map persistence, HUD and copy behavior.
  Require P5.6 [packaged density dispatch](docs/phase5-worldgen.md#density-dispatch-in-packaged-worlds).
  Check remapped class literals and access in every production JAR and
  preserve unrelated implementations with colliding names. Compare the
  named and packaged router outputs across translated horizontal and
  vertical frames, including End islands and the climate cache. Repeat on
  lit FULL chunks and a copied pre-fix save with edits and pristine gaps.
  In P5.6 require a nested foreign dimension with the same generation salt
  as a bundled dimension. Compare FULL terrain, biomes, ore, cross-edge
  patches and an isolated block edit after eviction and process restart.
- Require the complete [D56 matrix](docs/phase5-worldgen.md) on actual
  integrated and dedicated FULL chunks. Reconcile the live inventory with
  every supported path, deliberate exclusion and unresolved case. Missing
  evidence and required unsupported cases fail. Keep P4.5 and P5.6 intact.
  Require P5.6 to compare every [vanilla placement](docs/phase5-worldgen.md#vanilla-registration-baseline),
  modifier order, biome slot, named random selector branch and legacy
  per-biome ore selection. After Fabric modifications compare the
  [bound recipe order](docs/phase5-worldgen.md#bound-extension-placements),
  placement keys, stages and biome filters against each fixed biome,
  including the empty control. Require matching plans after eviction
  and restart. Check the two legacy worlds independently for leaked
  placements from unrelated biomes and unattached registry entries.
  In `genRegisteredExtensionPatchFull`, retain the [live inventory](docs/phase5-worldgen.md#live-extension-inventory)
  across eviction and independent restart. Require [both executed reports
  and all twelve raw writer files](docs/phase5-worldgen.md#d158-registered-placement-restart-evidence).
  Independently check checkerboard and translated Nether recipe order,
  ordered patch and ore writes and the shared edge. Compare the real dimension
  key, source biome slots, selected seed keys, rejected assignments and
  nested patch dependency. A reproducible exclusion is still an open
  compatibility case. Keep the inventory separate from generated blocks.
  Require the two [Nether glowstone placements](docs/phase5-worldgen.md#nether-glowstone-extensions)
  in all three checkerboard biomes. Compare generated positions on
  restart below the native band and across translated FULL frames above
  it. Require emission 15 and adjacent air 14. Keep unlit probes, old
  feature streams and existing storage owners intact.
  For [Nether lava springs](docs/phase5-worldgen.md#nether-lava-springs)
  check every assigned stream in all five native biomes, preserving
  earlier placement salts. Require a still, emitting source and exactly
  one matching native zero-delay fluid tick per spring, in the same
  order on translated frames and on independent restart. Check a later
  replacement, unchanged owners and rejected height and fluid inputs.
  After the restart checks, activate the center through the native
  ticket manager. Require natural interior outlets, flowing lava in
  previously empty cells, retained sources and scheduled follow-up
  work. Never excavate a path or invoke the fluid handler directly.
  Require [Nether fire patches](docs/phase5-worldgen.md#nether-fire-patches)
  across all five biome plans. Keep earlier recipes and salts intact.
  Reject mismatched ground, water, foreign outputs, oversized or
  out-of-band attempts. Match ordinary fire and light across translated
  FULL terrain and restart. Require a separate fixed biome assigning a
  soil vein before a foreign placement of the native soul fire patch.
  Require actual soul fire on generated soul soil, exposed faces,
  identical locations on restart and no fresh target noise on load.
  Verify [mushroom patches](docs/phase5-worldgen.md#nether-mushroom-patches)
  in every assigned native biome and with unfamiliar placed feature keys.
  Require uniform and motion-blocking origins, an empty source, both
  vertical edges, earlier writes, no live light reads, and rejection of
  skylit and unsupported recipes. Compare translated FULL positions and
  propagated light. Require actual red and brown placements and identical
  saved locations, types and light on restart without target regeneration.
  Preserve every older owner and seed stream.
  Require [Nether floors and plants](docs/phase5-worldgen.md#nether-ground-and-vegetation).
  Compare exposed floors across both signs, source columns, assembled
  terrain and private owners. Verify unchanged legacy surfaces, assignment
  order and salts. Reject unsafe plant states, heights, spreads and work
  budgets. Require actual roots and fungi with native survival checks,
  including edge positions, ordered restart evidence and the original
  primary spawn workload. Compare all previous-owner output on reopen.
  Keep all unverified placements visible in the live inventory.
  Verify [basalt pillars](docs/phase5-worldgen.md#nether-basalt-pillars)
  across all five native Nether biome plans. Require unchanged earlier
  recipe order and salts, old-owner reopen, invalid envelope rejection,
  native footing and open-shaft comparisons including adjacent owners
  and the lower halo. Check 51 of 53 D64 checkerboard assignments with both
  remaining gaps identified. Require real multi-block shafts in natural
  air, translated FULL comparisons and an identical saved checkerboard
  shaft list after restart without target regeneration. Keep the
  remaining unsupported assignments open until verified.
  Verify [weeping vines](docs/phase5-worldgen.md#nether-weeping-vines)
  against native positions, states and random draws. Require D65 to
  select 52 of 53 checkerboard assignments and report the remaining
  huge crimson fungus gap. Preserve earlier plans on reopen. Exercise
  the full 22-block descent, horizontal edges, negative and positive
  slices, hidden conflicts, support and native-only seams. Require
  actual wart blocks, bodies and aged tips in translated FULL chunks,
  native survival where support is visible and identical saved locations
  and ages after restart without regenerating the target.
  Require [huge fungi](docs/phase5-worldgen.md#nether-huge-fungi) in
  D66, retaining the prior recipe order, seeds and save markers. Check
  all 53 assignments in the three-biome board and both native forest
  plans separately. Reject unsafe predicate, output, height, work and
  planted variants. Compare stems, caps, shroomlights, vines, placements
  crossing chunk boundaries and random draws against native generation.
  Interrupt each position of a full strand with a stem. Require real
  rooted stems, shroomlight emission, propagated light, translated
  FULL comparisons and persistence without new target noise. Verify
  warped growth independently of the crimson checkerboard.
  Verify [Basalt Deltas](docs/phase5-worldgen.md#basalt-deltas) in D67.
  Reconcile all 91 assignments across the five native Nether biomes.
  Check all five new placements, admission limits, old markers, seeds
  and order. Require real growth through horizontal and vertical edges,
  correct host replacements, matching random draws and light. Check magma
  post-processing in the actual recipient and preserve every spring tick.
  Require an independent placement replay to identify still delta lava
  before excluding it from the spring comparison. Prove actual pool,
  rim, column and rock placements on the server, including translated
  FULL terrain and restart. Track twisting vines separately.
  For [D68](docs/phase5-worldgen.md#nether-twisting-vines) require
  all 91 registered assignments with the new placement confined to the
  warped forest slot. Preserve prior recipes and owner markers. Compare
  the native floor search, random stream, supports, ages and complete
  strands across column and band edges. Check hidden conflicts in both
  directions. Verify on live translated FULL chunks and restart. Require
  actual crimson and warped forests in eligible standard extensions.
  For [D69](docs/phase5-worldgen.md#standard-nether-climate) verify
  all five source biomes for each sign of remote Y. Compare the two
  climate channels across exact tile seams, the native ordered lookup,
  stored palettes, runtime queries, feature owners, exposed nylium and
  column reads. Check translated FULL data, restart and negative
  enrollment cases. Preserve fixed and checkerboard choices and every
  earlier owner. Reject unsupported climate selection before publishing
  any storage marker. Rerun the complete performance comparison.
  For [D70](docs/phase5-worldgen.md#nether-plant-support), require changed
  floors to resolve in owner order across chunk and band boundaries,
  including hidden supports. Recheck actual plant survival, both fire substrates,
  pillar shafts and identical positions on restart. Reopen v11 without
  changing its terrain rules or marker.
  Require the [translated Nether inventory](docs/phase5-worldgen.md#translated-nether-inventory)
  from the P5.6 verification lifetime. Match each assignment by
  biome, step and index against the vanilla 1.20.1 ledger. Require
  the placement, configured feature, implementation, modifier order,
  seed and shared recipe identity in both frames. Reject a missing,
  stale or partial plan even if the total count matches.
- Exercise an unfamiliar assigned biome, ore and cross-edge non-ore patch,
  unassigned and excluded controls, a looted mineshaft across frames, a
  working village and fortress spawns. Prove unique starts, pieces, writes
  and gameplay through edits, eviction, reverse order, concurrency, restart
  and interrupted recovery. Unsafe D19 overlap must block publication.
- Freeze baseline bands before terrain polish. Compare unchanged paths
  byte-for-byte and version intentional changes. Run the full D34 matrix
  on the combined build under D52–D55, plus separate identical-pack
  controls without UNBOUND. Require strictly lower process p95 RSS in
  unrounded bytes for every vanilla comparison group. Keep P5.12 open
  until executable checks, pinned real packs and gameplay evidence exist.

**P5.13 — lossless copy and paste**

- Require [D147](docs/phase5-clipboard.md#d147-assembling-exact-selections)
  in P5.2. Check both signs at the 192-bit and scale-64 literal
  boundaries, exact parsed destinations and all three large writers
  against independent envelopes. On pass three require under 5 MiB
  per 70,000-digit quoted axis, XYZ or inspection in the mixed fixture
  and under 8 KiB for its ordinary XYZ control. Retain D104 and D117.
  Require all 21 independent X11 controls in the same fresh report,
  including the four large reads and three inspection lengths.

- Require [D139](docs/phase5-clipboard.md#d139-queued-copy-cancellation) in P5.2. Cancel a direct copy or supersede an inspection before the worker starts. Neither may run the formatter. Retain client ownership checks after formatting. Verify the untouched selection and exact replacement over 65,536 characters through independent X11.

- Use the [copy path and evidence map](docs/phase5-clipboard.md) to
  check coverage. Require all 52 real selections from one P5.1 archive
  in a fresh private replay. Keep the independent synthetic checks.
- Require [D125](docs/phase5-clipboard.md#d125-restart-records) for combined
  evidence. Run the server, package and native stages in order under D55.
  Reject mismatched classes, changed launch inputs, stale reports and
  incomplete stages. A successful standalone reader cannot satisfy this check.
  Follow with [D154](docs/phase5-clipboard.md#d154-rendered-restart-selections)
  rendered and verify on the same build. Require 208 exact keyboard
  fields after the Overworld return, both scale directions, the original
  selection restored, an ordered run receipt and normal saved shutdown.
- [D116](docs/phase5-coordinate-alignment.md#d116-packaged-coordinate-reader).
  Run `python3 scripts/packaged_coordinate_replay.py JAR REPORTS`
  under D55 on the selected JAR and matching P5.1 restart evidence.
  Check 52 selections, 208 clipped fields, 156 clipped arguments, both routes through
  portal scaling, exact Y and a shape-preserving route swap. Keep
  the independent native clipboard and movement requirements.
- Check [finite product selections](docs/phase5-coordinate-alignment.md#product-selections-through-x11)
  from the native clipboard. Read the previous edit via pasted XYZ, write
  via independently pasted axes and verify the final four owners after
  reopening. Each changed fraction, clipped selection or split must fail.
- Inventory every copy path, including the inspector, keyboard shortcuts
  and coordinate text actions. Capture actual clipboard text and feed it
  through the real coordinate parser and command consumer. Check each axis
  and complete positions, exact signed integer and fractional components,
  symbols, equivalent forms, negative sub-block values, rational values,
  sparse long decimals, display truncation and both sides of the current
  65,536-character export threshold. Verify compact text for immense inputs.
  Also read actual axis and XYZ selections over 256 KiB and 1 MiB with
  an independent X11 process. Require both parsers to reject clipped text.
  Use pasted signed positions and their Nether counterparts to resolve
  structure cells at spacings 17, 27, 34 and 4,096. Require agreement
  with the independent, unsplit coordinates at each step.
  Cross the End center on X and Z in both directions at −1,024 and
  +1,040. Check the parsed X11 selections in translated frames.
  Include distant signed controls with identical low sector words.
  No distant control may acquire the central biome or island.
  At both End band edges, paste signed quarter-step traces across three
  overlapping frames. Check exact section and region ownership, projected
  fractions and independent three-cell indices after every X11 readback.
  Require live movement and persistence separately.
  For both [reopened checkerboards](docs/phase5-coordinate-alignment.md#reopened-checkerboard-selections)
  capture each of the eight quarter steps before and after Nether
  scaling. Replay both the independently generated position and the
  actual server receipt through X11, command parsing and single-axis
  paste. Reject every clipped selection. Require all receipts for credit.
  Include the two original writer poses and their scaled counterparts
  in [placement checks](docs/phase5-coordinate-alignment.md#clipboard-ownership-after-restart).
  Derive section, sector and region quotients independently of the
  coordinate splitter. Check X borrow, local region slots, the full
  slab key and the numeric routing digest after paste.
  Compare all 32 [signed selections](docs/phase5-coordinate-alignment.md#signed-x11-selections)
  from the compact reader with P5.1 writer receipts. Require the same
  exact fractions through both the axis and whole-command paths.
  Require the [signed diagonal paste](docs/phase5-coordinate-alignment.md#signed-diagonal-paste)
  trace to continue from the reconstructed axes for all eight signed
  boundaries. Check 272 scaled and unscaled poses against independent
  floors, fractions and routing keys. Retain separate native movement
  and receipt requirements.
  Also require all 64 synthetic named chart poses and 256 independent
  clipboard reads in `scaledChartSelections`. Continue both sides of
  portal scaling from the returned axes. Keep this chart test separate
  from numerical entry and receipt-backed travel.
  For [D106](docs/phase5-coordinate-alignment.md#d106-frozen-server-selections),
  require all 16 signed writer receipts before the verifier starts.
  Reject replacement during reload, stale evidence, absent or duplicate
  routes, malformed axes, inconsistent Y or wrong dimensions.
  Require [exact independent writer bytes](docs/phase5-clipboard.md#d160-independent-restart-positions)
  for all 52 commands and 156 axes. Reject consistently altered copies,
  sign swaps and reordered Nether steps even with intact return walks. Require
  the signed test exactly once in each lifetime. Feed the same archive
  to X11 for the signed and both checkerboard tests.
  Compare 32 more [scaled selections](docs/phase5-coordinate-alignment.md#signed-scaled-selections)
  with the saved writer and independent compact-side offsets. Require
  rejection of alternate binary and Base64 encodings even with valid
  checksums. Keep the 70,000-digit clipboard allocation regression under
  32 MiB on the third copy and paste without changing the wire format.
  For [D117](docs/phase5-coordinate-alignment.md#d117-compact-paste-scratch)
  tighten the third paste to less than 14,000,000 allocated bytes.
  Keep decoded bytes independent of verification scratch. Reject
  alternate encodings even when the canonical serialization is shorter.
  For [D114](docs/phase5-coordinate-alignment.md#d114-exact-paste-ranges)
  also require paste under 15 MiB on pass three. Reject changed
  high bytes even when low bytes, checksum and binary contents match.
  Verify the retained clipboard after all six native failures, with
  each axis alone and in XYZ, through both parser paths.
  For [D104](docs/phase5-coordinate-alignment.md#d104-clipboard-to-storage)
  require the writer alone under 8 MiB on that pass. Compare compact
  teleport and inspection text against independently framed signed bytes
  for all three Base64 tail lengths. Include negative values and exact
  residuals below 10 raised to the power −2,147,483,648.
  Through private X11 check the same 48 signed slots used in the
  cross-version replay, including sparse fractions on all three axes.
  Require 192 independent reads, both parsers and clipped text rejection.
  Seed a new compact store from independent integers. Use the actual XYZ
  commands to read and the three parsed axes to edit. Close and reopen,
  verify all 48 edited commands by the original keys through both parsers
  and reject leakage into either neighboring slab or the unscoped column.
  Count exactly 24 owner files and 24 bodies. Require the cross-version
  and real server restarts separately.
  Under P5.2 require ExactDecimalTest to check [contiguous fractional endpoints](docs/phase5-coordinate-alignment.md#contiguous-fractional-endpoints),
  immutable integer translations, signed run comparisons and unchanged
  bytes. Reject overlapping, unmerged, empty, named and noncanonical runs.
  Exercise both sides of X/Z chunk edges at a vertical sector carry
  on both signs, including compact powers and local TREE(3) offsets.
  Check each parsed position in overlapping 256-block pages against
  independently specified physical voxels and retain all three fractions.
- Reject ellipses, rounded previews, display summaries, bare paths and
  ambiguous or incomplete text. Exercise asynchronous selection changes,
  clipboard write/read failures and platform limits. Require exact equality
  with the position selected at copy time. A clipped single axis must fail
  in both the inspector and command even when the remaining digits form a
  different valid decimal. Check the actual retained clipboard after a
  failed write verification. An explicit failure is safer than
  silent substitution and still leaves the affected case outstanding.
- During same-connection native corrections and respawns, verify that no
  copy combines the old origin with the new pose. Delay credits, inspection
  replies and clipboard writes. Repeat F3+I while an older write is
  queued. Only the newest inspection may reach the clipboard. A miss
  or absent target must retire the old write. Check a changed block, a
  replacement block entity with identical state and an entity removed
  or replaced under the same ID.
  Require all seven [inspection cases](docs/phase5-resume.md#p513-rendered-inspection-ownership)
  in order before the first packaged shutdown. Verify both the number
  of native writes and the final clipboard contents in each case.
  Drive F3+I and Shift+F3+I on the same fractional entity with distinct
  server and client NBT. Reject leaked native identity and position tags.
  Exercise embedded NULs, whitespace, formatting codes, literal escapes
  and Unicode through clipboard readback and both native NBT argument
  parsers. Escapes must never change command syntax or a coordinate.
  Keep unrelated players active. Check repeated corrections with identical frame and pose. Require fresh view
  identity even for a fully acknowledged, unchanged origin. On respawn,
  frame or binding change, require a fresh transfer. Exercise the packaged
  client and real play connection as well as isolated packet tests.
- For long pastes, verify selected-axis replacement and whole destinations.
  Exercise confirmation, cancellation, revocation, a stale connection,
  malformed pages, replay, timeout, server restart and cross-dimension
  persistence. Delay START and the final decoded destination across a
  same-pose correction. Verify that the old paste cannot travel or
  earn credit, the new view can retry, and ordinary movement and
  unrelated connections retain their own authority. Require two active
  uploads in the [server replay](docs/phase5-resume.md#p513-concurrent-pastes).
  Confirm exact movement on the unaffected connection, rejection of the
  corrected player's outstanding credit and exact arrival for both the
  uninterrupted upload and a fresh retry. The [private X11 diagnostic](docs/phase5-resume.md#p513-inspector-paste)
  and P5.1 server replay cover separate parts of this path. Require an
  integrated rendered-client run as well. Require three ordered integrated
  server lifetimes, the exact post-restart F3+C text, rejection of a
  confirmation retained across disconnect and a fresh successful paste.
  In the second lifetime, require three distinct acknowledged views across
  two identical-pose corrections on one connection. Reject the earlier
  confirmation. Independently [hold START, credit and final delivery](docs/phase5-resume.md#p513-delayed-play-messages)
  across corrections and verify exactly one terminal reply per attempt.
  Require [D175](docs/phase5-clipboard.md#d175-correction-racing-a-paste-cancellation)
  through coordinatePasteTravel. CANCEL before or after the tick must
  leave exactly one correction rejection. Require silence for valid
  cancellation, isolation by transfer ID and exact retry arrival.
  Paste into the End, restart there, read F3+C through
  the parser, return and verify the original Overworld position. See
  [the extended replay](docs/phase5-resume.md#p513-corrections-and-end-restart).

### Historical 5.7.8 GitHub prerelease checkpoint

D39 defers the multi-hour P5.8 matrix for this prerelease. Run `python3 scripts/gate.py 5 --prerelease`
for the build, P5.1–P5.7 and accepted human gate. The invocation archives its prerelease result
separately from the full Phase 5 result. Report the existing measured timing and hardware evidence
with the sample scope in the release notes. D38 pauses work after syncing and verifying the prerelease.

For the 5.7.8 publication, D41 accepts the existing focused evidence and defers completing the
combined prerelease gate. Retain the incomplete gate and prior reports as they were observed.

### Regression run before Phase 6

On memory-constrained hosts, `UNBOUND_PARITY_LOW_MEMORY=1` opts both Minecraft peers into the same G1 settings with the original 3 GiB maximum. The driver records the JVM options. Under D55, the Linux memory reserve applies independently of GC selection. Keep at least 2 GiB for the system. Stop at 3 GiB of MemAvailable minus SReclaimable to allow 1 GiB for sampling and shutdown. Refuse missing counters. A stopped run is incomplete. Start a fresh archive and keep failures. Compare results only within matched runs.

With this option the combined GameTests and D35 also wait for Gradle to exit before launching each server. The exported game command retains the 3 GiB maximum. The combined run keeps its world, logs and raw XML in a sibling `gametest-…-launch/` directory. Only the filtered XML in `gametest-…/` is checked. A low memory abort fails the run.

Complete these checks and the full D34 matrix before the Phase 5 review. Coordinate before launching visible clients.
Verify both `/unbound tp` and native `/tp` dispatch, permission checks, exact arrival,
repeated requests and failed travel. Record tick rate and tick duration before, during and after travel
and during continued exploration. Wait for Kyoki’s explicit approval at both review stops (D43).

- **Nether travel.** Rerun P5.4 and enter live portals with ordinary movement. Check both
  8:1 directions at signed near and far coordinates, including fractional X/Z, unchanged
  logical Y, destination reuse, and a safe return. Use controlled exits to verify exact mapping.
  The bounded native cases are `logicalPortalWalkingAtSignedDistances` and
  `logicalPortalRetainsSubUlpResidual`. Run the latter in both write and verify lifetimes.
  Run `logicalPortalWalkingAtGoogolplex` alone in a fresh native runtime. This dedicated
  selector loads both portal dimensions from the Normal preset. It separately records
  FULL preparation of the existing Nether exit’s safety area before survival ignition.
  `logicalPortalWalkingAtColdGoogolplex` observes missing safety columns at the native request,
  then checks the exact safe arrival, return, and persisted positions without preloading the halo.
- **Coordinate progression.** Verify exact successors, carries and local movement across representative
  magnitude and frame boundaries. Targets include a googolplex (`10^(10^100)`) and `TREE(3)`.
  Exercise the range in memory and use short native movement segments from prepared frames for
  actual threshold crossings. A setup jump is fixture preparation. The measured crossing follows
  ordinary movement. D40 requires `logicalNamedChartWalkingProgression` to walk from
  TREE(3)−1 to exactly TREE(3) within the named chart for the prerelease. D46 now requires independent numerical
  entry evidence in this phase under P5.10 and P5.11.
  `logicalCompactCoordinateFull` uses the compact identity opt-in for a bounded live googolplex
  window. Record its separate writer and verifier lifetimes.
- **World behavior.** Check sky and block light, terrain and constructed roof shadows, and light
  restoration after removing an obstruction. Exercise native player spawn and mob spawning on
  fresh terrain. Let a spawned mob acquire a target and follow a path using its normal AI.
  Run `d35NormalSkyIslandBehavior` and `d35AmplifiedSkyIslandBehavior` on fresh worlds.
  Reopen the bounded fixture and check the exact position, edits and lighting again.
- **Map altitude.** Run P5.3 with the native two-lifetime anchor fixture. Verify both Y 60 and Y 200 are visible,
  Y 59 and Y 201 are excluded by default, and switching back restores previously explored ground colors.
  Run `python3 scripts/travel_replay.py --map` in a fresh game directory. After flight, open the held
  chart with M, select a higher layer, reopen it, track the player, scroll by holding the control, and restore Ground.
  Require `map-result.txt` and the original travel report. Check both slider ends repeat until release
  and that opening the controls never pauses the server. Verify locked and out-of-slice maps cannot be edited.
- **Storage bound.** Use disposable local windows around the chosen addresses. Compare visited
  and persisted owners with the same small footprint near origin. Keep existing saves untouched
  and exclude any generated journey through the intervening coordinate range.

---

## Phase 6 — Seamless client

**Done means:** crossing a rebase threshold is indistinguishable from walking.

| ID | Check | How / threshold |
|---|---|---|
| P6.1 | Real retained-working-set translation in signed X/Y/Z and diagonals: chunks/holders/entities/passengers/containers retain identity; blocks, block entities, ticks, POIs, lighting, tickets, tracking and registered state remain exact, including vertical edits and restart recovery. Canonical 1536 windows have six ready 256 pages, retain five per vertical shift, and one authoritative owner per section. Incoming preparation is async and old-coordinate jobs fenced; commit performs no limbo, teleport, unload/reload or synchronous whole-world save | `gametest-passed liveTranslationNoUnload` |
| P6.2 | Ordered transaction/predecessor identities and bounded physical deltas; duplicate/delayed/reordered/stale packets are handled, missing predecessors resynchronize, and movement/interactions are fenced around frame acknowledgments | `junit-passed FrameShiftPacketTest` |
| P6.3 | Actual scripted movement executes 20 real live transactions plus automatic threshold crossings. Camera residual ≤0.001 beyond expected motion, preserved visible coverage, zero entity pops. Walking, elytra, falling and vehicles exercise signed axes/diagonals; renderer meshes/chunks and current/previous positions survive without mesh-clearing origin setters | `python3 scripts/client_probe.py` |
| P6.4 | Particles, sounds, projectiles, leashes, active redstone, AI, arrows, doors, beds and open containers survive actual live rebases; tick ordering and gameplay continue throughout preparation/commit (probe + server GameTest) | `gametest-passed transientStateSurvivesRebase` |
| P6.5 | Actual rendered client/server checks with vanilla renderer, Sodium 0.5.13, and Sodium 0.5.13 with Iris 1.7.6 on Minecraft 1.20.1: boot, load, cross live rebases and exit cleanly | `python3 scripts/compat_smoke.py` |
| P6.H | **Human gate:** Kyoki crosses rebases on foot, elytra and falling and does not notice | `checks.py human-gate 6` |

Note: 1.20.1 has no client GameTest API; P6.3 is an instrumented probe, so P6.H carries real weight.
Approved vertical thresholds: shift 256 at abs(physicalY)>=128; prefetch from 64, earlier for velocity/measured latency. FULL always includes complete terrain/lighting. Frame metadata keeps 2048-block logical units and versions its bounded page offset separately from storage; existing saves receive no automatic conversion. Stop after machine checks with a fresh rendered paused client; human acceptance stays pending, before Phase 7.

---

## Phase 7 — Multiplayer

**Done means:** players at unrelated logical places in one dimension coexist and can meet without desync or corruption.

| ID | Check | How / threshold |
|---|---|---|
| P7.1 | Frame slot allocator: N ≥ 64 concurrent clusters get disjoint physical slots; reuse after release; exhaustion handled | `junit-passed FrameSlotAllocatorTest` |
| P7.2 | Merge and split: two clusters meet (one rebases into the other's frame) and separate again; checksums invariant | `gametest-passed clusterMergeSplit` |
| P7.3 | Per-player logical authority survives relog and cluster reassignment | `gametest-passed playerAuthoritySurvives` |
| P7.4 | Independent saves: players at 10^12 and −10^12 edit, server restarts, both edits present | `gametest-passed independentFarEdits` |
| P7.5 | Dedicated server with ≥ 4 mock players for 30 minutes of scripted movement: zero errors, no desync | `python3 scripts/mp_smoke.py` |
| P7.H | **Human gate:** Kyoki plus at least one other client play together at distant coordinates | `checks.py human-gate 7` |

---

## Phase 8 — Soak & release

**Done means:** survives long unattended abuse, stays in budget, rebuilds bit-for-bit.

| ID | Check | How / threshold |
|---|---|---|
| P8.1 | 24h soak (random walk, elytra, falling, digging, portals): zero errors, no leaked chunks/entities, heap slope ≈ 0 | `python3 scripts/soak.py --hours 24` |
| P8.2 | Corruption fuzz at world scale (kill -9 every 1–10 min for 6h) leaves the world loadable and consistent | `python3 scripts/world_fuzz.py` |
| P8.3 | Performance: MSPT p99 within +15% of vanilla at equal load; chunk I/O within +25% | `python3 scripts/perf_budget.py` |
| P8.4 | User docs: install, config, commands, limits, recovery | `checks.py docs-present` |
| P8.5 | Reproducible release: two clean builds produce identical JARs | `checks.py reproducible` |
| P8.H | **Human gate:** final acceptance | `checks.py human-gate 8` |
