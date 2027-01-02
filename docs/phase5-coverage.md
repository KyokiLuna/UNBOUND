# Phase 5 acceptance evidence

Source inventory at f711985. Read with [GATES.md](../GATES.md) and
[the clipboard inventory](phase5-clipboard.md). These are requirements
for a future aggregate. All four commands remain TODO. A file or test
name identifies where to check an assertion. It gives no execution credit.

## Evidence common to every row

- Bind a new run directory to the selected commit, local diff, source
  and fixture hashes, dependencies, Java version, build flags, remapped
  JAR digest and environment. Check class origins and archive the exact
  command, exit and raw output for each stage. Preserve earlier runs.
- Keep the Gradle XML for each required **method** under
  `build/test-results/test` before another build. A class with one
  passing method can satisfy `junit-passed` despite missing methods.
  Require the expected suite, class, unique case names, complete totals
  and no failures, errors or skips. Record allocation counters enabled.
- Use the gate's explicit GameTest directory, including
  `GAMETEST_JUNIT_WRITE.xml`, `GAMETEST_JUNIT.xml` and both process
  logs. Match cases to their intended lifetime. Most names in
  `gametest-passed` currently match either process. Persist the same
  writer selections, world version and launch evidence through all consumers.
- Reject a missing suite, same-named unrelated case, duplicate, skip,
  failed subprocess, stale XML, mixed build, interrupted run or altered
  input. Exercise those controls against the aggregate itself. Check that
  a full Phase 5 run schedules every new suite. Keep a refused D55 launch
  separate from a test failure. Only the runner writes a phase result.

## P5.10 | Exact arithmetic and proofs

The [alignment ledger](phase5-coordinate-alignment.md) contains prior
derivations and replay details. Use four independent conclusions.

| Claim | Fixture and assertion | Required record and limit |
|---|---|---|
| Symbolic arithmetic | ExactIntegerTest, ExactDecimalTest and GridResidueTest compare carries, borrows, canonical bytes, simplifications, floors, residues, division and exact fractions with independent finite integers and decimals. Test aliases, opposite signs, unequal construction orders and signed cancellation. | P5.1 and P5.2 method XML. Add timings for repeated local steps on identical paths as absolute magnitude grows. |
| Local alignment | Audit the pinned source and definitions with proofs/coordinates/audit_archive.py. Rebuild the dependency closure. Require check.sh and check_tree.sh with the staged changed boundary, including the wrong zero phase and index shift failures for the specified reasons. | Archive hashes, Lean version, dependency manifest, standalone and linked theorem statements, axioms, controls and full console. Check each consumer modulus and lift separately. |
| Numerical progression | DyadicReferenceTest reconstructs blocks from independent shifts, signed cancellation and low carries across compressed spans. Compare the chunk and region floors, adjacent owners and wrong truncation. Require the live P5.11 path below. | P5.1 XML and independent predecessor witnesses for each claimed crossing. No independent numerical TREE(3) predecessor is established here. |
| Equality and ownership | Run scripts/product_owner_replay.py on the selected JAR. Check three product spellings against independent binary expansion, unit offsets, forced digest and key collisions, changed exponent, dimension and slab, eviction, stale verifier and two reopens. | Preserve write, stale, edit and both verify logs and manifests with verified.json. Require exactly eight changed bodies across normal and collision roots, unchanged read-only reopens and separate legacy spellings. General equivalence and migration remain open. |

### Required controls

| Gate row | Decisive assertion | Receipt |
|---|---|---|
| D107 and D105 | Require indexTranslation, stableHeight and affineWithResidual standalone. Require treeDivisor, scaledPageWithResidual and gridCannotIdentify linked. Keep the modulo-31 counterexample. Equal phases can coexist with unequal integers. | Both proof transcripts and both negative controls, plus GridResidueTest signed residual and paste checks on both sides of the half-block cut. |
| D108 and D111 | Compare Java 17 against the previous evaluator and expanded finite controls on all 42 divisors and nine larger dyadic widths. Require full denominator lifts, signed traversals, integer-only refusals and the same 262,144-unit boundary. Distinguish syntax, domain, unsupported and exhausted work across X/Y/Z, repeats and recovery. | [Phase probe](../scripts/phase_probe/README.md) per-fork data, GridResidueTest and teleportCommandDispatch. Check unchanged pose and no queued travel on refusal. Keep command time apart from generation. |
| Signed portal phases | GridResidueTest negativeHalfAndItsCarryRejectAllThreeBoundaryMutants and quarterStepsCommuteWithPortalScalingInBothDirections cover the six widths. Check raw and adjusted half, omitted lift, dropped carry, truncation, exact inverse, both operation orders and unchanged Y. | Method XML plus separate real portal transfers in P5.4. |
| D50 | For googolplex, towers, Graham, TREE(n), factorials and composites record a proof per supported operation. Compare independently expanded small inputs and threshold neighbors, modulus one, odd prime powers, powers of two, mixed factors and non-coprime bases. Include signed displacements, both carry directions, fractional and portal lifts. | GridResidueTest finite towers, factorial products, last digits, explicit unsupported and work-limit controls, TowerReduction and linked proofs. Maintain the unproved cases in the alignment ledger. No fallback phase or writable key for an undecided equality. |
| D101 and D102 | ExactIntegerTest compares signed 16-bit and wider boundary encodings both ways and rejects redundant extension and short reads. GridResidueTest checks 32-bit, 64-bit and paged splits against subtraction of the Euclidean remainder followed by exact division on every positive int dyadic width. | P5.1 XML and warmed 32,768-query ordinary region scan below 256 allocated bytes per split. |
| D100 | GenerationStructureGridTest checks 4,096 native widths, both faces, signed floors, paged and compact operands and unchanged legacy chart offsets. | P5.6 XML. Seven warmed sparse queries below 512 KiB and five fresh-grid placements below 2 MiB. |
| D85, padding and cancellation | ExactIntegerTest signedPaddingPreservesCanonicalPagesAcrossRootSplits and highCancellationPreservesSignedPageAndRootBoundaries compare signed sums, inverses and bytes. StrongholdRingTest checks independent native rings and corners, changed frames and wrong dimension. | P5.1 XML. Require periodic face addition below 4 MiB, shift below 16 MiB, subtraction below 1,536 KiB and 16 projected columns below 8 MiB. |

## P5.11 | Crossing and retaining a position

| Requirement | Fixture and assertion | Receipt and gap |
|---|---|---|
| Ordinary and paged carries | GameplayPositionTest.pastedQuarterStepsCrossSignedRegionAndSlabWidthsInBothDirections resumes from each previous parse. Compare region and slab indices ±2^7, ±2^15, ±2^23 and ±2^31, both slot changes, exact floors and sparse residuals on return. | P5.1 XML. Preserve the live crossing evidence separately. |
| Independent signed movement | SignedBoundaryGameTest.logicalSignedBoundaryTravel uses signed 2^63, 2^4096, 10^4120 and 2^65538 − 1. Compare quarter-step X/Y/Z positions, floor contact, flight, mounted packets, fractional login, section and region against independent integers, out and back. | Both P5.1 lifetimes exactly once, distinct processes, all eight UNBOUND_SIGNED_BOUNDARY routes with 49 writer and 97 verifier steps each. Check materialized decimal to compact reopen. The finite analogue has its own label. |
| Saved state and due work | SignedBoundaryEvidence.terrain compares full states, light, biome cells and occupancy. Route checks edits and lamps in four corner chunks. Compare trigger time, priority and tie order before and after reload, first eligible overdue pass, exact new deadline and fresh order above restored work. | Same world in both process logs, raw terrain and queue captures, successful final retirement. Require fault recovery independently through CrashWorker, crash_fuzz.py and logicalTravelRecoveryAtomic. |
| Horizontal scale and clipboard | SignedBoundaryEvidence.checkScale compares both directions to integer quarters at every step. copy and paste recover XYZ and each axis with clipping rejection and unchanged Y. PortalScalingTest checks thirds, independently constructed googolplex eighths, signed region edges, 70,000 places and both axes together below 26,000,000 B. ExactDecimalTest compares gaps, repeated digits, terminating tail and shared endpoints with independent decimals and encoding. | P5.1, P5.2 and P5.4 XML, frozen writer selections and [P5.13](phase5-clipboard.md). Require real portal and End travel separately. |
| Independent live consumers | Check occupied return and residual isolation via logicalPlayerResidualSurvivesOccupiedRebase, coordinatePasteIsolation and FrameOwnershipTest. Match edits, entities, events, queues and lighting across equivalent owners. Exercise logicalAnchorsWrite, logicalAnchorsFarAway, logicalRecoveryCompassAfterRemoteDeathAndRespawn, MapAltitudeReplay, real portals, gateways, entity transit and namedChartSafeGroundAndRecall. | P5.1, P5.3–5, P5.7 and P5.9 logs, map client evidence and per-player traces. Full simultaneous interactions, navigation, crash recovery and equivalent-expression ownership across all routes are open. |

Require the predecessor, boundary and successor in **both directions**
at both signs on every axis, including the supported movement modes.
Record the independently obtained starting integer and native movement
sequence. Direct arrival, a chart-relative predecessor and shared residues
cannot certify that sequence. Keep old ownership until identity and a
non-destructive migration have independent evidence.

## P5.12 | Creation, generation and migration

Use [the worldgen ledger](phase5-worldgen.md) for each fixture's
original seed, owner and comparison data. The rows below group the
requirements in [GATES.md](../GATES.md) by consumer. Keep every
per-placement check, budget and negative control in that document.
Each live comparison needs its original, translated, evicted and
reopened output on the selected build. Record setup, FULL, activation,
edited state and restart independently.

### Enrollment and lifetime

| Coverage | Assertion and fixture | Records to compare |
|---|---|---|
| Fresh worlds and unknown types | Enumerate vanilla presets including the three native dimensions, configured packs, modded presets, dynamic registration and custom generators on integrated and dedicated servers. AutomaticDimensionTest, DimensionRoutingTest and RuntimeWindowTest check D119 registry keys, direct values, scales, short, tall and explicit types, stale reopen, detached readers and same-session retry. Reject incompatibility before first write. | P5.1 method XML and remapped replay, new-world and per-dimension registry snapshots, live join and respawn plus packet, storage and unload logs. Preserve declared gameplay and expose any bounded fallback as failure. |
| Primary ownership | FrameOwnershipTest, FramePersistenceTest, StorageReopenTest and PrimaryReplay check before and after metadata, interruption, replacement and ownership. Exercise actual noise spawn, first shift, edit, relog, return, distant join, forced chunks, homeless death and changed spawn. Never infer newness from absent regions. | Primary type pair and region, entity and POI paths, original and reopened metadata, native join and client logs. Use both server types. |
| Nested and short dimensions | NestedDimensionTest and logicalAutomaticParentFull, logicalAutomaticNoiseFull and logicalAutomaticShortFull check parent first, child first and late addition, distinct edits at identical positions, altered policy, type collision and clipping. Reject substituted save links before any store opens. Check interrupted markers, pending returns, frame temps, legacy paths and coordinate directories as well as offline copies. | Both P5.1 lifetimes. Preserve both originals. Repeat one unfamiliar key in two saves with different generators and compare independent maps, HUD and copy. |
| Native Nether and End | P5.4 portal and entity fixtures check registry keys, exact scale, unchanged Y, remembered return, unsupported scales, unrelated properties and regions, cold creation, walking and collision. EndArenaReadinessTest and logicalEndFightLifecycle, logicalEndGateways and endBreakableFountainLifecycle check both save orders, separate gateway states, detachment, dragon UUID and removal, platform, credits, respawn, death, resummoning and recovery. | Transfer logs through first dragon tick and maximum tick gap, both saves after restart and custom no-fight control. FountainSearchTest must keep 289 reads and test both fountains, orientations, signed edges, palette edits, missing columns and unknown predicates. |
| Editors and flat worlds | SingleBiomeEditorTest, SuperflatPresetTest and AutomaticFlatTest check datapack choices, registry merge, copy editing, cancellations, all nine presets, custom settings, deferred layers, structure overrides, D2 bedrock and a unique Void platform. D110 distinguishes inline biome placements from authored torch layers through codec round trip. Reject a changed generator. | Actual screens, dedicated settings, original save hashes and FULL spawn and re-entry. Both logicalAutomaticFlatFull lifetimes need the signed edge, relog, edit, full torch scan, four columns of states and both lights and stored and generated quart biomes. |

### Durable storage and generation

| Coverage | Assertion and fixture | Records to compare |
|---|---|---|
| Existing worlds | DensityOwnershipTest, PackagedDensityTest and density-remap check reference bits, legacy and fixed generators together, late opens, absent or conflicting provenance, pre-layout interruption, remapped access and colliding names. Check native regions, layout, owner, journal endpoints, temporary files and detached readers before opening. | Hash originals and disposable copies around opt-in conversion, interruption, conflicts, rollback, restart and added dimensions. Compare named and packaged routers and lit FULL across horizontal and vertical frames including climate, End, earlier edits and pristine gaps. |
| Cross-version reads | packaged_storage_replay.py checks published 5.7.8 and candidate payloads, withheld End region, mixed storage refusal, zero and distant owners and both directions for compact stores. | Two independent readers, file hashes and negative log. Require 48 signed records in 24 owners each way without slab or unscoped leakage. Match FULL reconstruction, light, climate, features and portal anchors through two real restarts per runtime. |
| D102, D115 and D103 | RegionColdStoreTest checks aliases, collision buckets, malformed keys, stale misses, legacy paths, dirty eviction, truncated stage, repeated refusal, retry, deletion, short and stalled writes. Check no premature publication. crash_fuzz.py and test_crash_fuzz.py require real kills both during work and after acknowledgement, ordered exits and all 80 operations for DONE. | Warm 4,096-query scans below 2,048 B per miss and 1,024 B per resident or shuffled probe. Require a fresh 1,000-case Linux compact campaign with writer, kill, tail and verifier records. Reject invalid or ambiguous outcomes. Preserve separate P2.3 and interrupted runs. |
| D109, D120 and D121 | CanonicalWindowLightingTest checks four shaft faces, signed floors, missing profiles, dark and bright imports, excluded roof and lower atmosphere. CanonicalLightingTest checks 254 sections plus both halos, initialized packets, detachment, native enabling, BLOCK and no-SKY controls. GenerationLightSerializationTest checks 1,024 untouched dark layers below 256 KiB, live and queued changes, cleared and exposed layers, ordinary zero omission, bright controls and neighbor reopen. | P5.6 XML, packet masks and bytes, retained sizes and edited reopen. Use the configured Overworld before refresh. Require 256 independent layers and 256 uniform tags on canonical save. |
| Palettes and pristine chunks | SectionPaletteNbtTest, DryTerrainRegenerationTest and PristineTerrainChunkTest compare codec identity, fresh bytes, detached edits, unknown tags, nested changes, one-use approvals, bounded eviction, reuse and shutdown. | Both lifetimes of pristineTerrainRegeneratesBesideEdits and pristineVoidElisionKeepsEdits. Compare the named chest and later edits on both sides. |
| [D126 sky ore searches](phase5-performance-priorities.md#d126-clipped-island-groups) | Five OreBandGeometryTest methods check signed seams, shared density corners, air reads, exact shape edges and mixed-window agreement. | The focused Normal and Amplified FULL cases still require a complete restart replay on this build. |
| Private bands and native calls | OreWritesTest, OreContributionTest and OreBandWorkTest exercise signed halos, sparse and dense growth, widening, order, retirement, tick flags, nested failures, final guard release and worker drain. OreBandGeometryTest compares separate columns and solid count. GenerationWritesNativeFeatureTest compares native rectangles, witness, hosts, scan order and draws. RawOffsetSamplesTest checks reentrant frame success and failure, inner reuse, signed zero, worker isolation and inactive misses. | P5.6 XML. Require the warmed nine-owner sweep below 192 KiB and third pass over 312,464 rejected columns below 100 B per call. |
| Mixed seams and structures | VerticalTerrainTest checks 4,097 offsets per axis against a two-tile oracle. TerrainBlendTest checks raw bits and seed grids. NativeRingSearchTest and genNativeRingDemand check initial visibility, demand, repeats, failure and all 128 positions in order. GenerationHaloTest checks installed spread candidates, independent cells and draws, collisions, changed seeds, callbacks and both orders. | Require mixed sample, material and climate below 96 B per warmed point, ordered spread fingerprint and 16,384 calls below 128 B each. Retain P4.5 and FULL evidence. |
| Checkerboards and tags | CheckerboardGenerationTest and both logicalCheckerboardFull and logicalTaggedCheckerboardFull compare every scale, repeats, ordered tags, removal, replacement, saved references and rejected reopen. Compare both cell faces, runtime queries, quarter-step return and scaled commands. | Require both processes, four before/after captures and checkerboard_replay.py signed quart and decompressed byte checks, plus the [clipboard replay](phase5-clipboard.md). |
| End and Amplified sources | DimensionGenerationProfileTest, SkyIslandsTest and vertical FULL cases compare D98–99 fixed and checkerboard End BIOMES, NOISE, both void edges, center extremes, custom erosion Y and translated blend checksums. D96 checks island surface, decoration, ore, runtime queries, scale-30 halo, empty and mixed candidates. Reject mismatched owners and versions. | For 8,192 calls each require End biome below 128 B, repeated island below 8 B, authored biome and native band each below 16 B. Require 1,024 atmosphere probes below 256 KiB. Check Nether through Y 255. Repeat FULL and restart. |

### D56 feature compatibility

For each case below keep the registry and biome assignment, recipe,
order, modifiers, seed, accepted and rejected writes, observed blocks
and subsequent native behavior. Preserve prior owners, salts and order
for each policy. Require actual FULL on integrated and dedicated servers,
translated frames in both directions and independent restart without
target regeneration. Compare locations, states and both light channels.
Reproducing an exclusion describes the gap. It cannot close it.

| Coverage | Fixtures and decisive checks | Additional evidence |
|---|---|---|
| Registry binding | VanillaFeatureInventoryTest, genRegisteredExtensionOreFull and genRegisteredExtensionPatchFull compare the full vanilla ledger, Fabric changes, selectors, legacy ore choices, biome slots, stages, filters, empty, unassigned and excluded controls. Exercise foreign nested keys with the bundled salt. | Retain the live plan separately from FULL, including dependencies and rejected assignments. Match after eviction, edit and both lifetimes. No leakage into two old worlds. |
| Glowstone and lava | genUpperNetherFull, OreContributionTest and DeltaReplay distinguish two glowstone placements in three board biomes and all spring plans across five native biomes. Check 15/14 emission, source identity, replacement, input rejection and unique ordered zero-delay ticks. | Compare below and above the native band. After reload require ticket-driven natural lava flow into empty cells with sources and follow-up ticks, excluding independently identified pool lava. |
| Fire, mushrooms and exposed plants | BoundedPatchTest, PrivatePatchTest, OreContributionTest and live translated columns cover ordinary fire, foreign soul fire after soil, red and brown mushrooms, roots and fungi. Check negative substrates, water, height, work, unsafe outputs, both edges, origins and no live light reads for private attempts. | Preserve substrate order, natural survival and primary spawn workload. Retain actual positions and propagated light on both signs. |
| D64–66 | Compare basalt footing, adjacent and hidden shaft support, weeping vine descent through 22 blocks, aged tips, wart, huge fungus stems, caps, vines and shroomlights with native draws. HugeFungusTest and OreContributionTest check invalid plans and stem interruptions at every strand position. | Preserve historical 51/53 and 52/53 inventories with exact exclusions. Require 53/53 under D66, real shafts and lighting, and separate crimson and warped forests. |
| D67–70 | NetherDeltasTest, TwistingVinesTest, OreContributionTest, DimensionGenerationProfileTest and the translated Nether pair check all five Delta additions, rim, rock, column, pool, magma recipients, spring ticks, warped-only vines, hidden conflicts, signed climate seams, ordered biome selection, nylium, supports and prior v11 reopen. | Keep the P5.6 verify-only inventory. Require all 91 slots by biome, step, index, implementation, placement, configuration, modifier sequence, seed and shared identity in both frames. Preserve fixed and board sources and reject unknown climate before publication. |
| Structures and gameplay | genMineshaftLootContinuity, GenerationStartsGameTest, GenerationStructureGameTest and GenerationOverlapGameTest cover portions of the start, write and loot requirements. Require unique starts, pieces and writes across reverse and concurrent scheduling. D19 unsafe overlap must block publication. | Still require real village gameplay, fortress spawns, edits, eviction, interrupted recovery, pinned mod and datapack fixtures and independent comparisons without UNBOUND. |

Freeze unchanged reference bands and version intentional changes.
Require the complete P5.8 D34 comparison on the combined candidate,
including strictly lower raw p95 RSS in **each** group, plus the separate
D57 route. A diagnostic allocation change gives no process RSS credit.

### Stale lighting reports and counters

At f711985 the local eight-case GenerationLightSerializationTest XML
omitted all three D120 cases. The 19-case CanonicalLightingTest XML
omitted both required D121 cases. Keep copies under
`build/gates/phase5/research/f711985/continuation/worldgen/` as negative
controls. The old VerticalTerrainTest report includes a 262,144-byte
mixed-seam sample. The source could also return early with no sample
when counters were disabled.

The P5.6 candidate requires these seven methods in their own class XML.

- GenerationLightSerializationTest requires
  `savingInitializedDarkSectionsDoesNotExpandTheLiveRows`,
  `initializedSkySavesOwnTheirBytesAcrossLiveAndQueuedChanges` and
  `queuedDarkSkySurvivesAPagerReopenBesideEditedLight(Path)`.
- CanonicalLightingTest requires
  `deepExtensionQueuesIndependentCompactInitializedSkyIncludingBothHalos`
  and `configuredDeepSkyStaysCompactThroughCanonicalSave`.
- VerticalTerrainTest requires
  `mixedSeamsAllocateOnlyReturnedSamplesAfterSeedWarmup` and
  `signedSeamsMatchAnIndependentTwoTileBlendAtEveryBlock`. Require
  enabled counters and nonnegative samples for the allocation check.

The signature check guards against omissions. A matching old method
list can still be stale. Require a fresh build and inspect actual sample
markers, including UNBOUND_MIXED_SEAM_BYTES and UNBOUND_SAVE_DARK.
Other optional allocation probes in GenerationAtlasTest, OreWritesTest,
OreContributionTest, VerticalTerrainTest and GenerationLightSerializationTest
still need independent counter evidence before crediting their budgets.
D55 initially declined the Python controls, focused Gradle tests and P5.6 before
launch. Commands and admission logs are alongside the controls.

### D122 coverage replay

At f711985 with the D122 patch, the ordinary Gradle build in
`build/gates/phase5/run-xtpoao76` passed 1,284 cases, zero skipped.
The separate hardware task ran five more tests on the AMD VANGOGH GPU.
The Python suite passed 161 tests. See
`build/gates/phase5/research/f711985/continuation/resume-1535/`.
The compiler inputs for the reader are pinned in `../green/sources.sha`
and the remapped JAR digest is in `packages.sha`.

`evidence.py` checked the archived three-case reader, eight-case
serialization and 19-case lighting reports. The method verifier found
two, three and two omissions respectively. It accepted the older seam
report with both methods, which illustrates why the method list alone
cannot establish freshness. It rejected the earlier native clipboard
report for its missing run identifier. All seven lighting and seam
methods passed in the fresh build. The observed mixed-seam allocation
was 262,144 B for 4,096 samples. The dark save used 139,264 B for
1,024 layers. The real P5.6 GameTest lifetimes and matched performance
remain separate evidence.

### P5.1 restart on D122

The compact gameplay profile used 1,920 MiB heaps with four active
processors, an isolated Gradle exporter and a 3,584 MiB D55 budget.
D122 sources were unchanged during both lifetimes. The filtered
reports in `build/gates/phase5/run-oaxudd7z/gametest-owglj904/` contain
10 writer and 20 verifier cases. The server's generic 133-case count
includes filtered methods. Both reports, the console logs and
`resume-1535/routes.py` from the D122 evidence directory were checked.

- Eight writer routes at 49 steps each and eight verifier routes at
  97 each gave 392 and 776 steps. Only Crossing4 and Crossing5 changed
  to compact decimal representation on reopen.
- The verifier executed bigTeleportExact, teleportCommandDispatch,
  vanillaVerticalTeleport, coordinatePasteTravel and coordinatePasteIsolation.
  Both checkerboard pairs matched across restart. The GameTest primary
  remained on its preexisting flat storage path. This does not demonstrate
  fresh primary enrollment.
- Backlog warnings were 3,067, 25,482 and 14,823 ms for the writer and
  2,703 ms for the verifier. They cover batches of work. No individual
  teleport timing or active-play TPS verdict follows.
- The focused runner reported
  `GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`.

The selected Gradle JAR subsequently matched the 52 frozen selections
and rejected 208 clipped fields and 156 clipped arguments. The swapped
Nether control failed as required. See `packaged-coordinates-t3gzht8p`.

### P5.6 restart on D122

The isolated 1,920 MiB server profile passed under the 3,584 MiB
supervisor budget. The two process logs and filtered XML are in
`build/gates/phase5/run-6pdiq410/` under `gametest-zehdnynk-launch`
and `gametest-zehdnynk`. The writer executed seven cases and the
verifier executed 29. The focused runner reported
`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`.

- Nether and End each reached 1,000 fresh FULL pairs. In each dimension
  the occupied 32×32 comparison reached all 1,024 cells at baseline,
  after the shift and after return. The highest backlog warning was
  28,127 ms. This stress workload cannot establish active gameplay TPS.
- The same looted minecart UUID survived the two sector changes and
  independent restart. The verifier counted 152 pieces, 22 crossings,
  294 rails, 955 supports, 393 webs and seven spawners.
- Both translated Nether inventories matched all 91 assignments and
  each other. Each frame queued 149 springs. The checkerboard queued
  194, with two natural outlets and two flowing locations observed.
- P5_6.log records the remap check and each of the seven required
  lighting and seam methods. This leaves the broader D56 compatibility
  inventory and real pack, migration and performance checks open.

### P5.12 integrated primary on D122

On 2027-01-01 in `build/gates/phase5/package-2bjek3ti/` the production
JAR matched [the D122 remap](phase5-performance-priorities.md#d122-build-and-cross-reopen).
The private offline client ran Fabric API 0.92.12, Sodium 0.5.13
and Iris 1.7.6 at view 2, simulation 5, 854×540, software rendering
and 30 FPS cap. Both integrated boots enrolled the primary Overworld,
Nether and End with noise_v1, version 11. Each reported its own window.
Both saves completed, with exit 0. See launch.json, rendered.log and
primary-result.txt, and the guard transcript in
`research/f711985/continuation/resume-1535/primary.log`.

The fixture verified primary spawn, a rendered edit, remote restart
and the dormant End. It traversed both directions through the Nether,
closed credits, unloaded the live dragon and verified the same UUID
on the second End visit and return. The two dragon windows had 95
and 66 ticks with maximum gaps of 544,404 and 251,481 µs. The server
also logged a 2,029 ms backlog. Peak sampled client high water was
2,046,664 KiB. D55 recorded 7,598 MiB minimum after slab. The menu
reported missing local assets. This route supplies no D57 frame
comparison, exhaustive generator coverage or D43 review.

### P5.10 and P5.11 finite product owners on D122

`research/f711985/continuation/resume-1535/products-1wzlsisu/verified.json`
binds the product replay, source and D122 JAR. Java 17 matched 40 compact
records across normal and forced collision stores and two separate
legacy records. The stale verifier failed at payload 15 as required.
Only eight region bodies changed after editing. Two independent
readers left the edited file manifest unchanged. The controls establish
the [finite fixture](phase5-coordinate-alignment.md) only. They do
not establish independent numerical entry to TREE(3) or arbitrary
expression equality.

### D122 remaining focused gameplay at 31b4114

On January 1 the same production artifact and unchanged gameplay
sources ran under a 3,584 MiB D55 budget per gate. The standalone
server used four active processors and a 1,920 MiB heap. Each row
has a separate restart and a focused runner pass. See
`build/gates/phase5/research/31b4114/replays/` for supervisor logs,
commands and JAR identity. The following directories are relative
to `build/gates/phase5/`. Counts are from the filtered XML including
the harness boot in each process. A single boot is not gameplay coverage.

| Gate | Run / filtered reports | Write / verify cases | Largest catch-up warning ms |
|---|---|---:|---:|
| P5.3 spawn, lodestones, maps, compass, POIs and vehicle login | run-f8yn7_i_ / gametest-nnk8ld8c | 2 / 6 | 3,736 |
| P5.4 portal scaling, travel, gateway and ignition | run-edlnjvev / gametest-2dqlqeju | 2 / 9 | 2,276 |
| P5.5 void and mixed-chart recall | run-j1ocb5cq / gametest-ospf4n52 | 1 / 3 | 2,537 |
| P5.7 simulation catch-up, pending events, ticks and postprocessing | run-n16kk331 / gametest-aueuk04h | 1 / 7 | 13,246 |

The gate summary for each was
`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`.
The warnings describe stress fixtures. They do not measure steady
play, slider input, D57 presentation, or a complete phase run.

P5.9 also passed individually in `run-2jnk4z6l/P5_9.log` with
`d35-rxtge6tx/` as its disposable root. All nine required lifetimes
completed. Signed-distance walking ran once. The sub-ULP residual,
Normal sky islands and Amplified sky islands each passed a write
and verification. The warm and cold googolplex portal fixtures
ran separately. The largest backlog warning was 23,808 ms. The
portal cases exercise their selected coordinates. They cannot prove
independent numerical entry to a named magnitude.

All five supervised invocations exited zero, the lowest passing
sample was 7,486 MiB after slab and the production digest remained
unchanged. The subsequent full invocation required 12,058,624 KiB
after slab and found 8,874,048. The two-server comparison needed
10,485,760 and found 8,868,928. Both were refused before launch
(complete.log and paired.log). No combined verdict or new paired
performance measurements were generated. Preserve the existing
phase result and both historical failures and focused passes.

### P5.6 restart on D123

At 210cfee the supervised 1,920 MiB standalone server profile
passed the focused gate. See `build/gates/phase5/run-yw17ltsc/`,
`gametest-cl9oogmr`, its launch directory and P5_6.log. The filtered
reports contain seven writer and 29 verifier cases. Nether and End
each generated 1,000 fresh FULL pairs and completed 1,024 cells
before the shift, after the shift and on return. Both translated Nether
inventories matched all 91 assignments. The six new queue checks and
the existing seven lighting and seam checks passed. The largest
stress backlog warning was 31,790 ms. Active gameplay TPS remains open.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

In `build/gates/phase5/research/210cfee/generation/` D55 refused
the 7,168 MiB comparison at 8,344,032 KiB after slab and the 5,120
MiB standalone diagnostic at 8,330,960 KiB. Their required budgets
including reserve were 10,485,760 and 8,388,608 KiB. Neither launched.

### P5.6 restart on D124

At 9dfd13e the fresh writer and verifier completed seven and 29
filtered cases respectively. See `build/gates/phase5/run-712zrcy0/`,
`gametest-con3hjtg`, the two launch logs and P5_6.log. The configured
1,920 MiB server used the 3,584 MiB D55 supervisor profile. Both
dimensions completed 1,000 fresh FULL pairs, then 1,024 cells in
each of the three comparisons. Both Nether inventories matched all
91 assignments. All 15 required lighting and seam methods passed.
The largest batch backlog warning reached 24,071 ms. This leaves
active gameplay TPS open. The [build digest](phase5-performance-priorities.md#d124-build-evidence)
matched before and after the run.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

Under `build/gates/phase5/research/9dfd13e/generation/` the paired
and standalone Amplified 8/5 launches failed admission before either
could start. Available memory after slab was 7,218,840 KiB against
10,485,760 required for the pair and 7,217,844 against 8,388,608 for
the single process. There is no replacement D34 or D53 measurement.

### D125 finite ownership and restart

At 9dc4bd4 the [D125 server and clipboard run](phase5-clipboard.md#d125-results-on-d124-lighting)
also exercised automatic noise, parent, short, flat and both checkerboard
fixtures. The packaged product replay in
`build/gates/phase5/research/026f65e/chain/products-7skhqimq/` used the
same D124 JAR. It rejected the stale verifier without changing storage,
edited four regions each in the normal and forced collision stores,
and rechecked 40 compact and two legacy records on two further JVM starts.
This covers the tested finite product aliases only. General equivalence,
continuous entry at exceptional magnitudes and complete registry coverage
remain open.

### D129 signed scheduler records

The four scheduled edits at each signed boundary previously all used
NORMAL priority. A reader that defaulted every priority to NORMAL
could match the writer. Keep that four-way tie. Four blocks above
each edit, add a second edit with the same 10,000,000-tick delay.
Schedule EXTREMELY_LOW, HIGH, EXTREMELY_HIGH and LOW in that order.
Inspect the actual native queues after movement. Preserve the separate
short lamp deadlines, fresh work ordering and ticking eligibility checks.

The signed fixture records the route, physical BlockPos key, deadline,
priority and insertion order in both JVMs. The verifier writes its own
observation before comparing against the writer. Each process checks
that the live blocks belong to the route and that the native queue
contains exactly one matching tick at each edit. The external checker
derives all eight physical keys independently from the four corners,
requires one deadline and strictly increasing insertion orders in the
original submission sequence, then compares both files byte for byte.
This checks persisted queue contents. It does not wait ten million ticks
or establish the execution sequence of the far-future edits.

Freeze the writer with the original 16 signed selections before the
second launch. Reject early reader files, missing outputs and changes
to the writer. Include both sets of eight files in packaged and X11
input hashes. Older 58-file archives retain their historical scope
only. Do not manufacture scheduler records for them. The negative
controls also mutate the same field in *both* files. Equal copies of
a bad priority, packed address, deadline within a tie, duplicate order,
route header or truncated queue must still fail.

Local runs are in `build/gates/phase5/research/8d37b11/continuity/`.
See red.log, red-ticks.log, runner.py, commands.txt and tick.sha256.
The initial negative fixture lacked its temporary runtime directory.
The corrected test failed on the missing tick records. The old runner
also accepted early and changed tick observations. The control in
`game/` used the D128 runtime and the original four edits. Its two
checkerboards matched after restart and all eight signed routes passed.
The separate `ticks/` run uses the same production classes, a rebuilt
test mod and a new disposable save. Each launch uses one 896 MiB JVM
and four active processors, with 2,688 MiB allowed under D55.
The old launch directory supplies templates only. Compare each world
to its own writer. No common seed between the two runs is assumed.

The writer and verifier each ran logicalSignedBoundaryTravel,
logicalCheckerboardFull and logicalTaggedCheckerboardFull. All eight
routes retained their eight real queued edits, including 32 non-default
priorities across the matrix. The 392 writer and 776 reader steps
include the independently calculated decimal boundary at Crossing4
and Crossing5, whose readers used the compact encoding. Each checkerboard
matched its own 2,080,768 block and light samples and 32,512 independent
biome cells after restart. The verifier made eight more quarter steps
in each checkerboard. See tick-write.log, tick-verify.log and the
74 files under ticks/reports. The writer backlog reached 22,438 ms
and the reader backlog reached 2,235 ms. Do not convert these batch
warnings into gameplay TPS. The server saves and exits succeeded.

The D128 JAR with SHA-256
`a9c0e74159ca70aace01942e70adde5fc499314271939d43b66b5be50453585c`
passed `build/gates/phase5/packaged-coordinates-866uwsc8/` on that archive.
All 52 selections matched. The reader rejected 208 clipped fields,
156 clipped arguments and the shape-preserving scaled route swap.
No P5.10 general equivalence claim follows. P5.11, P5.12 and P5.13
still require the full consumer matrix and current combined gates.

The standalone X11 run in x11/ checked the packaged report and all
74 inputs before running on a private snapshot. All 52 selections
and 13 additional controls passed. Busy X sockets and a failed AMD
probe preceded a successful display ownership check and clipboard
run. See x11.log, x11/console.log, methods.log and final-python.log.
The three named GameTest checks and all 176 Python tests passed,
as did M2 and M4–8 individually. D55 declined M1, the combined
clipboard server stage, P5.8 and the full gate before launch.
This is supplemental evidence without a D125 combined verdict,
hardware measurements or performance parity.

### P5.6 restart on D131

D132 repeated P5.6 at 560d894 under the [capped gameplay profile](phase5-performance-priorities.md#d132-capped-gameplay-on-d131).
See `build/gates/phase5/run-k_byb7fg/`, P5_6.log, the gametest-efviqztr
reports and corresponding launch logs. All seven writer and 29 verifier
cases completed, including both 91-assignment Nether plans. The End
and Nether each matched 1,000 fresh FULL pairs and three passes of
1,024 checksum cells through occupied rebases. Minimum sampled memory
after slab was 3,932 MiB. A batch catch-up warning reached 40,034 ms.
Do not use this batch as evidence for gameplay TPS or numerical entry
into a symbolic coordinate. The optional Zig trial was disabled.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

### P5.6 and P5.12 ore replay on D136

[Java and Zig](phase5-performance-priorities.md#d136-matched-ore-evidence)
matched five vertical FULL snapshots, a scattered placement sequence
and the registered patch restart. These focused development servers
cover the selected profiles and one extension setup. They leave the
full generation and migration matrix, third-party runtime combinations
and packaged resource comparison open.

### D142 terrain delivery in the travel fixtures

P5.1, P5.11–13. On 6f5ea88, three independent disposable GameTest
writers used the same 19 P5.1 selectors, three active processors and
the D140 native pools. Reuse only the frozen development launch inputs
and classes, always creating a new directory and world. Replace the
launcher with the JVM by exec, without a Gradle or Python parent under
the supervisor. Budget the heap plus 32 MiB direct, 128 MiB metadata,
64 MiB code and 544 MiB other native space under D55. Capture on heap
exhaustion and exit immediately. Never use this procedure on a player
save. See `build/gates/phase5/research/6f5ea88/ownership/` for capture.py,
commands.txt, the three GC logs, ArraysAt.java, Chains.java and the
aggregate reports. Heap dumps are temporary and private.

The 320 MiB startup control failed while preparing spawn. At 448 MiB
the original writer reached the first checkerboard capture. At 512 MiB
it passed the signed writers and reef, then exhausted heap with
CompactAtlas. These phases differ. Do not infer rates from snapshot
differences. A read of the HotSpot dumps followed instance fields
and reference arrays, matching object IDs to nonempty byte and long
arrays. Count a body once, track aliases separately and exclude array
headers from payload bytes. Only the direct reference paths establish
the following queue counts.

| Heap | Queued chunk packets | Chunk section payload bytes |
|---|---:|---:|
| 448 MiB | 360 | 17,569,231 |
| 512 MiB | 1,045 | 28,711,810 |

In Yarn 1.20.1 ClientConnection.send queues packets until a channel
opens. RebaseHarness mock players have no channel. Their old connection
therefore retained chunk sections and copied light arrays throughout the
fixture. This observation cannot be credited to an actual client's RSS.

The PathsTo.java join also follows LightData through the sky and block
ArrayLists to their backing arrays. The 2,090 lists on 1,045 queued
chunk packets contained 59,631,616 bytes in unique 2,048-byte rows
(14,205 full, 7,854 zero, 122 other repeated planes and 6,936 mixed).
The 448 MiB snapshot had 11,726,848 bytes of light rows in 720 lists.
These are payload sizes, not retained sizes of the entire graphs.
The class counts alone could not distinguish live lighting from packet
copies. Saved the digests in dighash.log and removed only the three
diagnostic dumps.

Only the signed route and compact FULL mock players now use
TerrainPacketConnection. Send normal vanilla chunk and incremental
lighting packets through the actual packet writers and constructors.
Compare physical positions, heightmaps, section bytes, light masks,
cardinality and every light row. Reject trailing data. Release both
section views and the wire buffer even on failure. Pass through callback
traffic and other packet types. Keep all existing movement, ticket,
persistence, signed scheduler and coordinate checks. The specialized
network probes still own their own connections. No production,
benchmark or real network behavior changes.

A delivery assertion in both lifetimes requires an actual chunk and
incremental light packet for a known FULL chunk on each compact route.
With inherited ClientConnection behavior the short-world test failed
this assertion in redrun/write.xml. With the receiver, the 448 MiB
writer passed the checkerboard save, all eight signed writer routes
and the reef. It exhausted heap on CompactAtlas. See green448.log and
midgreen/write-gc.log. The server waited for chunk work during save.
The largest backlog was 39,409 ms. No restart credit for this run.

### D142 travel world retirement

With delivery alone, launch480.log reached TaggedBoardAtlas and exhausted
heap during the last checkerboard save. A new assertion immediately
after the old fixture release failed in retireRedRun/write.xml. Exiting
the fixture had not established zero loaded holders and a drained
storage manager. TestServer can exhaust the unload budget before
ThreadedAnvilChunkStorage.unloadChunks processes the remaining callbacks.
Leaving a player and removing tickets alone does not wait for those writes.

The compact tests now finish disconnect and ticket release, restore
distances and require an idle, unforced secondary world. Reuse the
P5.6 post-fountain routine on this world alone. It gives native tick
and unload processing bounded windows with no extra gameplay tick.
Join the storage worker's write fence and check both holder count
and shouldDelayShutdown. Keep the final assertion and timeout.
No forced eviction or cache clearing. Existing P5.6 stage labels on
post-travel entries identify the shared helper. No P5.6 credit.

D55 declined the next standard-pool launch. A separate 416 MiB trial
ran out of heap preparing primary spawn. The next 448 MiB diagnostic
used a 16 MiB direct cap, 112 MiB metadata cap, 48 MiB code cache and
the same 544 MiB other native allowance, for 1,168 MiB including heap.
The unchanged reserve and headroom apply. Keep the comparison to the
earlier 448 MiB failure qualitative because the native pool caps differ.
The direct Java 17 compilation and classpath overlay cover just the four
changed GameTest classes and nested classes. No production overlay.

In bounded448.log all eight signed writer markers and seven compact
save and retirement pairs completed, including CompactAtlas. The
tagged checkerboard captured 2,080,768 samples before the JVM ran
out of heap. G1 reported 445 MiB live after a full collection. The
largest server backlog was 25,368 ms. No writer XML or restart credit.
D55 refused the planned two-processor 448, 432 and 432 MiB variants.
The 19-selector suite remains open on these changes.

### D142 focused restart

Two fresh processes ran logicalAutomaticShortFull and
logicalSignedBoundaryTravel plus the server boot check. See soft424.log,
smallverify.log, soft424/executed/ and smallchecks.log. Each lifetime
used a 424 MiB heap, two active processors, G1 with string deduplication,
SoftRefLRUPolicyMSPerMB=0, first-tier compilation and a 24 MiB code
cache. Other caps match bounded448. D55 budget 1,120 MiB, minimum
passing samples 3,572 and 3,646 MiB after slab. Both exited zero
after saving all dimensions. The largest reported tick backlogs were
5,234 and 3,225 ms. This is a functional test only.

Filter skipped harness methods before counting cases. Three remain in
each XML. Freeze the writer selections and tick records before restart.
The short world preserved the exact player position, frame and block
edit. Packet checks and retirement passed in both lifetimes. All eight
signed routes completed 49 writer and 97 reader steps each, including
compact representation on two reader routes. All 64 scheduled records
matched, including 32 mixed priorities. The 34 archived files include
both XML reports, 16 selections and eight pairs of tick records.
The standard checks.py result for these two methods was
`PASS: logicalAutomaticShortFull, logicalSignedBoundaryTravel`.
This does not cover the other 17 P5.1 selectors, a live socket,
general numerical entry, a performance gate or human acceptance.

All 55 gate report tests passed. The separate P5.1 gate request
was declined by D55 before it could launch. Keep the focused
restart result separate from that request.

### P5.1 combined restart at 168fe05

January 2. `build/gates/phase5/run-39ei2x86/` and the independent
reader in `build/gates/phase5/research/2f463e1/lighting/travelCopy.log`.
D55 admitted 5,120 MiB for the focused gate, minimum sample 7,789 MiB
after slab. Each standalone server had a 1,920 MiB heap. No saves
or installations were reused. Retain the earlier small-heap failures.

P5_1.log accepted all 19 selectors including both teleport commands,
paste isolation, interrupted placement and occupied recovery. The
filtered writer and verifier XML contain 10 and 20 executed tests
respectively, including the boot checks. The injected failures at
placement, before commit and after commit exercised the recovery
fixtures. The writer logged a 16,284 ms backlog. These tests cannot
establish active TPS or frame pacing.

All eight signed routes completed 49 writer and 97 reader steps each.
The finite, radix and TREE(3) origin markers also appeared. The
named chart starts from a supplied expression. This does not prove
independent construction of a predecessor for TREE(3).

Replayed the independent [D160 reader](phase5-clipboard.md#d160-independent-restart-positions)
against `gametest-rm43039b/`. The signed tick pairs and both reopened
checkerboard columns matched. The 52 commands and 156 individual
selections agreed byte for byte, including 144 compact axes and
12 literal axes. Ordered payload length 99,433 bytes, SHA-256
`c7592370e1df11a930b81f3345f1102885c60b047b95d0d0b8fc1982a5caeed4`.
This establishes the server portion only. The fresh package,
platform clipboard and client remain separate checks.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`
for P5.1 only.
