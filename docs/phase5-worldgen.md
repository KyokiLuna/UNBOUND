# Phase 5 world generation and compatibility

**Required under D48, D56 and P5.12. Partial implementation.** D58
opened this work after the performance checkpoint. Continue with
automatic enrollment, retaining D46–D50. Repeat all affected measurements
and the full Phase 5 gate on the combined build before D43. A performance
playtest cannot authorize Phase 6. Keep both formal reviews pending.

## Existing behavior and first tests

The 2026-12-22 world-generation directive used `492b6a7` as a reference.
The following observations are from the source at `930e3a2`. Verify the
mapped Minecraft 1.20.1 APIs against generated Yarn sources at implementation.

- `ExtensionOreGeneration.discover` follows indexed biome assignments,
  then restricts execution to stock ore and scattered ore. Keep the ore
  algorithm and `genRegisteredExtensionOreFull` as controls. The present
  test attaches an ore to lush caves, checks a deep dark exclusion and
  compares two translated underground frames. Its one-chunk write reach,
  vertical halo and host assumptions cannot authorize other features.
- `VerticalTerrainGeneration.oreBiomes` selects named biomes and an
  island list. Trace actual sampling in terrain, ore geometry and biome
  sources as well as registry membership. Reconcile existing island
  decoration with assigned features to prevent double population.
- `LogicalChunkGenerator` and `FeatureIsolation` already separate native
  generation, projected starts, references and private population. Trace
  their real commit barriers and use those ownership mechanisms. D19's
  overlapping storage windows remain a risk for edits and one-time state.

Implement in this order, writing failing tests first.

1. Freeze fixed-seed FULL output and cost in disposable worlds. Trace
   the same logical chunks through the native band, a partial projection,
   deep extensions, sky islands, both Nether extensions and the End.
   Inventory current successes, omissions, duplicates and unsupported
   cases. Preserve working native paths byte-for-byte.
2. Use Fabric to attach an ordinary ore and a bounded non-ore block
   patch to an unfamiliar eligible underground biome. Select it through
   the real biome source or extension adapter. Make the patch cross an
   edge. Include an unassigned entry and an excluded biome. Compare
   exact FULL locations, valid hosts and write counts in two independent
   frames, reversed order, eviction and a fresh server process.
   Fix without branching on a test namespace, biome, mod or block.
3. Prove a complete mineshaft across an ownership boundary with the
   same looted cart after return. Then exercise a functioning settlement
   or fortress through return travel. Widen to the entire matrix below,
   including both village behavior and fortress spawns. Keep fixtures
   out of shipping resources and the production JAR.

## Vanilla registration baseline

The [1.20.1 placement reference](../src/test/resources/golden/vanilla-features-1.20.1.tsv)
is a test fixture for P5.6 and D56. It records registration before Fabric
modifications. Never use it as a runtime feature list or eligibility rule.
The 2026-12-23 audit compared 64 biome, 231 placed feature and 194
configured feature JSON documents from Loom's extracted 1.20.1 server
and the mapped development JAR. All 489 parsed documents matched.

To reproduce the reference, read `data/minecraft/worldgen/` in each JAR.
Use the path under each registry without the JSON suffix as its key in
the Minecraft namespace. Emit one row per placed feature, sorted by ID.
Follow its `feature` key to the configured implementation type. Retain
modifier types in their original order, including repeated types. For
each biome's `features[step][index]`, append `biome@step.index` to the
corresponding row. For random selectors append `configured@branch` for
each named `features[branch].feature` or `configured@default` for a
named fallback. Use zero-based positions. Sort the two lists of incoming
references lexically. A dash denotes an empty column.

Of 231 placements, 189 have direct biome assignments. Another 25 occur
through 44 named random selector branches. The five inline branches have
no placement key. The remaining 17 have neither kind of incoming edge.
Do not infer that these 17 are unused. Other consumers include structure
pools, template processing and gameplay. Resolve those paths separately.

| Input biome group | Assignments | Distinct placements | Ore placements | Other placements |
|---|---:|---:|---:|---:|
| All 64 vanilla biomes | 2,491 | 189 | 39 | 150 |
| Three deep biomes | 137 | 59 | 26 | 33 |
| Seven sky biomes | 309 | 63 | 26 | 37 |
| Deep and sky combined | 446 | 77 | 28 | 49 |
| Three Nether extension biomes | 53 | 30 | 10 | 20 |

The groups follow `VerticalTerrainGeneration.oreBiomes` and `upperBiome`.
These are input counts. Placement success, generated blocks and gameplay
remain separate measurements. The 1,330 direct ore assignments cover
37 ordinary and two scattered placements. All 39 have biome filters.
`ore_gold_extra` occurs only in the three badlands biomes. Keep that
restriction even though it shares a configured feature with ordinary gold.

All 40 directly assigned vanilla random patches fall outside the current
`BoundedPatch` chain. Thirty-four use a simple block child and six a
block column. Thirty-five use heightmaps and five use height ranges.
The existing replacement fixture cannot validate any of those chains.
Before adding a reusable adapter, verify the child state provider, host,
survival, vertical read and write bounds, support, water and ticks. Check
the same site against hand-authored island decoration for duplicate writes.

The static comparison in
`build/gates/phase5/restart/requirements/connections/vanilla-features/inventory.json`
reconstructed every assignment and named branch from the rows. Separate
mutations removing a placement, moving a biome slot, changing a selector
fallback and swapping modifiers all failed. `VanillaFeatureInventoryTest`
checks the bootstrapped registries and passes each biome separately
through the legacy selector. Include `BoundedPatchTest` for unsupported
placement controls. D55 declined compilation in `compile-inventory.log`.
The [candidate replay](#candidate-replay-at-54450aa) subsequently passed
both suites. The live fixtures below cover selected assignments only.

### Bound extension placements

`LogicalChunkGenerator.extensionPlacements()` reads the immutable recipe
list that feeds extension generation. It never initiates discovery. An
absent result means no plan has been built. An empty list means the world
selected zero recipes. Authored sources build their plan at bind. Legacy
sources build it on first use. Sampling initialization clears the prior
plan. The snapshot is allocated only on request and contains no live
world or feature references.

The reported key is the one used to seed the placement. Inline ores
without a key keep their original ordinal seed. The 1.20.1
`PlacedFeatureIndexer.collectIndexedFeatures` orders by generation step
and an index based on feature equality. Two equal placements can share
an index. An execution plan alone cannot enumerate aliases, unassigned
registry entries, rejected features or named branches of selectors.
Keep those checks separate from the plan and the generated block checks.

`genRegisteredExtensionPatchFull` reads the actual stage lists after
Fabric registration in two fixed worlds, a foreign world and an excluded
control. It compares ordered keys, step and filters to both expected
assignments and the bound plans. The test saves those rows with the block
locations for comparison after eviction and process restart.
`genRegisteredExtensionOreFull` checks both legacy worlds after generation.
Only the ore attached to lush caves belongs in their extension plans.

Evidence under `build/gates/phase5/restart/requirements/connections/resume-54450aa/placement/`
starts with the missing plan, step and key accessors in `red.log`.
The Gradle rebuild in `build.log` produced SHA-256
`68af2783a2bf8e9a1f327e371b7ac758da88b1bd4701d1987253bce88008ff86`.
All 89 standalone JUnit cases passed including the six P5.6 suites.
For the isolated gate, `build/test-results/test` received an unchanged
copy of `verification-xml/` after archiving the previous reports.
No Gradle test task or combined gate is credited from this run.
All 12 intermediary cases passed again in `packaged/candidate.log`.
The published save fixture passed in `packaged-storage-fu_gv2j6/`,
including the deliberate missing region. Performance is unmeasured here.

P5.6 passed both headless lifetimes in `build/gates/phase5/run-sv5boh8v/`.
The filtered reports contain four writer and 26 verifier cases, including
a boot harness in each. The writer, eviction return and independent
verifier agreed on the four plan rows, 346 patch blocks and 331 ore
blocks. Both legacy plans agreed, including 89 ore blocks and 254
eligible hosts in the excluded control. The Nether and End each passed
1,000 fresh FULL pairs and three occupied 32×32 checksum passes.
Post-fountain retirement completed in 3,822 ms. The isolated gameplay
heap was 896 MiB with a 2,176 MiB supervised job budget. The minimum
after slab was 4,131 MiB. This development-class run does not cover
unseen modpacks, all registered features or the paired P5.8 matrix.

## Single Biome creation screen

The bundled Single Biome preset pairs a small startup Overworld with
the logical Overworld that receives the player. In Minecraft 1.20.1
`CustomizeBuffetLevelScreen` reads the primary generator. The biome
overload of `LevelScreenProvider.createModifier` normally uses
`DimensionOptionsRegistryHolder.with`, which replaces that same primary
generator. Applying this to the bundled preset used to leave the played
dimension on plains and replace its cheap startup world instead.

The client now recognizes the startup generator paired with a fixed
`single_biome_surface` logical Overworld. Read that Overworld's source
when opening the screen. Hide only the internal startup biome by ID.
Resolve the selected key in the current registry and replace just the
logical generator in a fresh, frozen registry. Use the current fixed
extension policy for an explicit edit. Keep the type, sampling key,
noise settings, coordinate identity, section layout and ore policy.
Keep the original options for other dimensions and their ordering.
The modifier delegates to Minecraft outside this pair.

On Re-create, `CreateWorldScreen.create` asks `WorldPresets.getWorldPreset`
for the editor. Supply Single Biome only when Minecraft has no answer and
the paired definition is present. Opening a save does not run the edit
operation. Old worlds whose startup generator was already replaced by
the former editor lack this signature. Recovering their intended choice
still requires an explicit migration on a copy.

### Editor evidence

Under `build/gates/phase5/restart/requirements/connections/automatic/primary/`,
`recreate-junit/` passed 101 tests across 20 suites with no skips.
The five editor checks exercised the actual chooser constructor and
modifier, a nested datapack biome, native and deep biome queries, the
other five preset controls, registry merge, JSON and compressed NBT.
Re-creating a copy and changing its biome left the source settings
byte-for-byte intact. The list widget loaded under Fabric. Its filter
was tested separately from drawing or clicking the list. D55 recorded
a minimum of 3,415 MiB available after slab during the Gradle run.
The remapped production JAR in `primary/build/` has SHA-256
`1ffb8aa537b51e6b82dce375eda7612a28f21351e8228ec171b0ae36f168290e`.

In `roundtrip-client.log`, `roundtrip-server.log` and `roundtrip-copy.log`,
JVMs 27108, 27164 and 27261 shared a disposable world under
`world-zJcXvOHU/`. The first applied the live modifier and wrote 520 bytes
of compressed world-generation settings plus a separate storage record
for chunk (-31, 72). The server and the next client recovered the
`archipelago:basalt/shore` selection, seed -781615, all seven dimensions,
the startup generator and the original writer's record under
`unbound:overworld`. The last client also found the Re-create editor.
The minimum D55 sample was 3,621 MiB after slab.

These processes used Fabric development classes with the remapped JAR
as a data pack. The live server preflight in `server-admission.log` found
3,992 MiB after slab against 4,992 MiB required. Verify rendered choices,
FULL generation and spawn, portal behavior, actual save/rejoin, packaged
execution and performance separately.

## Custom Superflat worlds

Both Minecraft 1.20.1's client modifier and dedicated
`ServerPropertiesHandler` call `DimensionOptionsRegistryHolder.with` with
a flat generator. On the bundled startup and played Flat pair, copy
the selected flat configuration into the logical generator and retain
the startup world. The screen opens a private, editable copy. Untouched
presets and saves without a `superflat` field retain the old generator.
The new field requires `layers_v1`, a matching biome and flat settings.
Check the saved native configuration against its codec round trip.
A missing block or changed biome must not quietly become air or plains.

The native generator derives its settings on a separate copy before
workers start. Minecraft moves non-motion-blocking states from its
layer array into top-layer features during that step. Preserve these
features, biome decoration, lake selection and the difference between
omitted, empty and explicit structure sets. Apply native layers to the
original 384-block band. Project the result into each physical window.
The logical column sampler uses that same band and applies D2's
breakable bedrock replacement. Nonempty profiles use the authored biome
in lower terrain. Unsupported extension features remain diagnosed by
the existing placement adapter.

An empty layer stack or one made entirely of air keeps empty space
below the source band. The native Void starting platform belongs to
logical spawn. In translated frames project the 33 by 33 platform
around logical (8, 8), retaining the center cobblestone and native
feature height. Physical zero at distant origins receives no duplicate.
The zero-origin path still uses Minecraft's implementation.

### Superflat evidence

Under `build/gates/phase5/restart/requirements/connections/automatic/superflat/`,
the production JAR in `build/` has SHA-256
`264bd85aa21417d27a21e68086e18effec66899fb7812f2b100b49c485f05a59`.
`restart-client.log`, `restart-server.log` and `restart-copy.log` used
Fabric development classes and that JAR as a data pack. In
`world-dpw1eIqj/`, JVMs 29624, 29743 and 29863 read the same 582 bytes
of compressed settings with seed -781615. They checked the custom
`archipelago:basalt/shore` biome, granite, sandstone, water, the deferred
snow position, seven dimension entries and a separate region payload at
chunk (-31, 72). The dedicated settings path produced an equal generator
NBT value. The returning client recognized the Flat editor. D55's
minimum was 3,592 MiB available after slab across these processes.

After fixing checkerboard test initialization, all 109 focused tests in
21 suites passed without skips in `corrected-tests-junit/`, including
all eight cases in `SuperflatPresetTest`. See `selection.log`,
`p51-prerequisites.log` and `corrected-tests-gate.log` for the counts,
P5.1 unit prerequisites and P5.2 result. Minimum available memory after
slab was 3,290 MiB in `corrected-tests.log`. The custom
layer case compared 98,304 block positions before decoration and 512
heightmap readings against Minecraft. The native layer feature then
placed snow in all 256 columns. Column samples matched at vertical
offsets of -256, 0 and 256 blocks. All nine built-in choices survived
NBT round trips. The Void test compared all 1,089 platform cells with
the original after both horizontal shifts and found no duplicate at
physical zero, including at opposite signed googolplex sector origins.

The GameTest preflight in `server-admission.log` found 3,828 MiB
after slab against 4,992 MiB required. A rendered edit,
full server startup, real structure and feature placement across
boundaries, lighting, spawn, gameplay, crash recovery and performance
remain open. Old worlds whose startup generator was already overwritten
still need separate handling.

## Automatic flat dimensions

For a fresh secondary dimension with an exact Minecraft
`FlatChunkGenerator`, the server constructor now supplies the world
registries to the same selection step as native noise worlds. Keep
the authored `DimensionOptions` in the save. Bind a separate generator
and registered physical window to the actual world key. The performance
control hooks the common selection step before either adapter runs.

Native flat generation places its first layer at the bottom of the
chunk and clips its stack at the source height. The `dimension_v1`
description therefore records the original band separately from the
expanded window. Existing `layers_v1` presets retain their prior band.
Apply the same boundary to column queries, vertical extensions, light,
biome selection and ore placement. Keep the native feature height
limits. An empty world remains empty below the authored floor.

The `flat_v1` owner contains the saved generator description including
ordered layers, structure overrides, features, lakes and biome. It
also records the runtime type and, on expansion, the original type.
Reopen only on an exact match. The test changes layer material and
thickness, biome, both flags, structure selection and floor. It also
checks the distinction between an omitted override and an empty list.
The original definition reopens region, entity and POI records.

### Automatic flat evidence

Evidence under `build/gates/phase5/restart/requirements/connections/automatic/flat-dimensions/`
includes the original bounded selection in `before/result.log`,
four passing cases in `storage-tests.log` and the production, GameTest,
review and test build in `combined.log`. The new suite loads three
datapack types with floors at -128, 0 and 48. It checks columns across
three vertical pages at signed googolplex sector origins before and
after an NBT round trip. This samples remote frames directly.
Continuous entry remains a separate requirement.

The JAR in `build/` has SHA-256
`72fa48d900d6e56fb0d676e5bfe8ab7d65b8372d54e9dbfa40416a510cf08a92`.
In `native-write.log` and `native-read.log` server-side development JVMs
3042 and 3124 used that JAR as a resource pack. Each loaded the reef
fixture, decoded its native dimension record and generated nine
source chunks. A test world supplied block access to the actual
deferred layer feature. The canonical light solver produced block
light 14 at the torch and sky light 15 above it in all 2,304 columns
per process. The second process read the first process's marker in
each of three stores in `reef-l9aqpewP/`. Minimum memory after slab
was 3,448 MiB across the two processes.

Seven sequential JUnit Platform runs passed 189 tests in 32 suites
without skips or aborts. See `summary.log` and the individual logs for
`p51storage`, `p51others`, `editors`, `p52`, `geometry`, `lights` and
`projections`. The server preflight found 3,752 MiB available after
slab against 4,992 MiB required. All 92 Python tests and seven static
checks passed in `../../flat-dimension-final.log`.

The two-process diagnostic does not exercise FULL scheduling, the
server tick loop, real entities or the packaged client. Require both
lifetimes of `logicalAutomaticFlatFull` in P5.1 for distant FULL
terrain, a native step across the chunk edge, an edit and login after
restart. Test structures, live lighting and performance separately.
Custom generator subclasses, primary world controllers, modified
registry contents under unchanged keys, migration of existing native
data and missing window registrations remain open. Unsupported fresh
worlds emit diagnostics and do not count as compatible.

## Fixed-source adapter

The fresh single-biome surface preset specifies `extension_generation`
as `fixed_v1`. Missing metadata preserves the existing material-based
cave assignment, including on old fixed-source worlds. Reject unknown
versions, other biome source implementations, island, flat, debug, End
and native-only profiles for this adapter. Never infer this version
from a save's coordinate identity. The native noise band, logical
addresses and seeds stay unchanged. This is a versioned change to
fresh extension content only. No conversion of existing worlds.

For this path the generator captures the fixed source's registry entry.
BIOMES, the finished palette, the direct and locate queries, private
geometry and placed-feature discovery use that same entry. The plan is
built on world binding after Fabric registration. Existing ore placements
keep their stream and order. Nested patches use the keyed placement and
step with the same logical column and source-band owner. The native
`random_patch` implementation calls `replace_single_block` with no
nested modifiers. Direct block and block-state tests read the host.
Only simple block replacements with no fluid, block entity or random
ticks qualify. The overlay retains the original host and rechecks it
before merging each final write into the recipient.

The current proof permits one optional in-square shift, biome filters,
at most 4,096 tries, horizontal spread through 16 and zero vertical
spread at the band's base. Each horizontal offset stays between −16 and
31 inclusive. Other patch shapes, block behavior and placements need
additional adapters. Report unsupported assignments on this path with
dimension, step, placement, implementation and reason. The original
ore path still needs an audit of third-party rules and modifiers.
Unassigned registry entries never join the placement plan.

Multi-noise and sky selection, generator enrollment, registry revision
changes, general diagnostics, nonlocal structures, the full before/after
byte comparison, D19 overlap recovery and D34 remain open. The Nether
profile is eligible for this fixed adapter but requires separate live
fixed-source coverage. This fixture uses a disposable paged underground
world. It does not cover integrated creation or migration.

### Dedicated server evidence on 2026-12-23

Evidence under `build/gates/phase5/restart/requirements/features/`:

- `controls-iB1H1DOK/` at `b6de9ee` and `fixed-PpZaSO4I/` on the adapter
  passed the same seven preset, terrain and registered ore controls.
  Each terrain comparison uses two independent translated FULL snapshots.
  The logged before/after rock, air and ore counts agree. The ore fixture
  retained 89 ore blocks and 254 eligible hosts in the excluded biome.
  These counts cannot certify byte identity across builds.
- `genRegisteredExtensionPatchFull` in `fixed-PpZaSO4I/` uses Fabric
  assignments and an unfamiliar biome. Two independent worlds request
  adjacent chunks in opposite order. A third unassigned biome supplies
  the original terrain. Every block in both columns matches across
  translated frames. The difference from the control contains 346 patch
  blocks and 331 ore blocks at valid heights on valid hosts. At least one
  adjoining pair straddles the edge. The west column's last X can only
  be reached by a negative offset from its east neighbor. The same
  locations persisted through eviction and a new JVM with no new target
  NOISE calls. The test counts final writes, not intermediate attempts.
- `after-dispatch-junit/` passed 46 focused Java tests, including actual
  codec dispatch and rejected placements. `checks.log` records 89 Python
  tests and the static checks. The isolated GameTest server had a
  1,280 MiB heap and minimum 4,650 MiB available after slab across
  the targeted run. Server delays reached 199 ticks during synchronous
  generation. No TPS, RSS parity or timing result follows from this run.
- Remapped mod SHA-256
  `071c40d091d2d1e5b62ba59c38f61abb961a0e7b3ed2ce6d412ee49ee4f901fd`
  in `build-tested/`. GameTests exercise the development classes. The
  packaged JAR passed the shipping-resource and mapping checks.

The expanded P5.6 gate passed in `build/gates/phase5/run-7pbr79vg/`
with both executed-test reports in `gametest-xq5y9wr9/`. Nether and
End each matched 1,000 fresh FULL pairs plus the 32×32 occupied area
before a shift, after the shift and after returning. Both lifetimes
ran the patch test. D55 minimum after slab was 4,126 MiB, with one
lag warning in the writer and eleven in the verifier. This is a
single gate result. Full Phase 5 and the D43 review remain pending.

## Ore conflicts at a mineshaft

The seed-zero Normal start at chunk (4479, 4224) crosses both horizontal
512-block region edges. A native andesite vein from the east used a
private stone/deepslate input after the preceding owner had laid a rail
and cleared the tunnel. The first FULL snapshot had a chest cart embedded
in rock at (71694, 6, 67588). See `continuity-d8Eeyy1I/`,
`cart-debug-ytcESTE7/` and `origins-lN00EsqH/reports-launch/probe.log`
under `build/gates/phase5/restart/requirements/mineshaft/`.

Fresh logical generators in the six supplied presets opt in to
`feature_merge=ore_hosts_v1`. Older saved generator descriptions without
this key retain their output, including the potential conflict. Unknown
versions fail decoding. No existing region or cart is rewritten. Keep
the D25 owner order. At the original native ore and scattered ore writes,
retain the first conditional input for each position. An explicit
unconditional write supersedes it. Before replay, check the actual
destination against the original block, state or tag rule. For random
or unfamiliar predicates require the identical observed state, without
drawing again or repeating a mod callback. A rejected position cannot
publish its pending block entity, removal, tick or post-processing.
Charge the optional predicate array and exact-state guards to the
existing recipe budget.

The test uses a real server inventory menu with a simulated player and
takes one stack from the formerly embedded cart. It compares normalized
structure NBT, the block states inside all 152 piece boxes, references
and logical ownership across 80 lit FULL chunks, four cart UUIDs and
positions, three untouched loot tables and the remaining opened inventory.
The first two-process run `guarded-Yf7yF5DD/` passed the outward horizontal
shift in reverse chunk order, return and restart. Each snapshot counted
22 traversable region-crossing corridor pieces, 294 rail occurrences,
955 fence occurrences, 393 webs and seven spawners. Boxes can overlap.
The isolated 896 MiB server heap kept the 1,280 MiB non-heap allowance.
D55 minimum after slab was 4,561 MiB.

This covers the winning host for stock ore placement, without rerunning
air exposure or the full feature against a different neighborhood.
Arbitrary writers, dependent multi-position side effects, independently
regenerated structures, badlands variants, D19 vertical overlap, crashes,
real player travel, other structures and post-change D34 are still open.

### Combined gate and End arena writes

At `ef7437b` the expanded P5.6 also requires public NOISE for all
80 columns on first entry and no public NOISE for those columns
throughout each later visit, including between ticks. The cart must
have air above the rail. Both `run-fq18dwap/` and `run-484tw05g/`
logged all four visits, 1,000 FULL pairs per dimension and the occupied
32×32 Nether and End checksums. Both verifiers subsequently exhausted
the Java heap (896 MiB and 768 MiB respectively) around the End
fountain fixture. Neither is a passing gate. See the [failure
record](../WALL_OF_SHAME.md) for the crash reports and admission stops.

The fountain test now waits for idle unloading and drains the arena
in short native unload windows, awaiting the storage worker after each
window and synchronizing at the end. It reads all 289 saved columns by
address, checking FULL status and exact chunk coordinates. The separate
640 MiB diagnostic in `mineshaft/drain-EYLM4kCA/reports-launch/` passed
this test and the restarted mine. It is a test harness change, without
a production change to save scheduling. It cannot establish play-time
memory use, crash safety or D34 parity.

The focused suite in `mineshaft/metadata-junit/` passed 46 Java tests.
`mineshaft/640-checks.log` records 89 Python tests and static checks.
The remapped production JAR in `mineshaft/build-tested/` has SHA-256
`01fec6c0952e60be667b12e0f88e12b4850eece431889cfe339fb18d14970215`.
The gameplay tests ran development classes. The packaged JAR passed
the shipping resource and palette mapping checks.

## Storage ownership before enrollment

The Minecraft 1.20.1 server constructs entity storage before the chunk
manager in `ServerWorld` lines 218–230. The existing constructor hook
now binds the actual dimension key and the normalized session directory
before this first store opens. See `LevelStorage.Session.getWorldDirectory`
and `DimensionType.getSaveDirectory` lines 84–94. The Overworld uses the
save root and the Nether and End have special paths. For other dimensions,
the key includes the namespace and the complete path. The logical
generator's sampling identity can be shared across test worlds and must
never choose their storage owner.

Region, entity and POI stores use the same live decision. A save name
or nested dimension path containing `dimensions/unbound` previously
caused a false match. A fresh logical directory whose inferred legacy
ID would differ records `unbound-storage-owner` atomically before the
first pager opens. An existing ambiguous store without that record
requires recovery on a copy. Never create a marker to make an old
world pass. A detached reader cannot open a marked directory without
the live decision. Unmarked detached paths retain historical inference.
A legacy generator refuses native region payloads before pager setup.
No automatic migration or retagging is included.

Each store creation rechecks the on-disk layout against the live
decision. The server stop callback retires the frame, route and layout
caches. Recovery checks the persisted frame and both rebase endpoints
before deleting only temporary frame, journal and player-return files.
A live frame cannot be requested or committed for another dimension.
Player compatibility stamps follow the actual open frame for the
registry key, including its namespace, and reject directory aliases.

On 2026-12-23 the focused run in
`build/gates/phase5/restart/requirements/connections/route-final-junit/`
passed 170 tests across 35 suites with no skipped cases. Thirteen new
cases cover frame, directory and layout ownership. The initial failures
are in `owner-red-junit/`, `route-red-junit/` and
`route-reopen-check-junit/`. P5.1 requires all three new suites.
The replay used Minecraft's registry-backed dimension settings and
save paths, opened all three pager stores, saved a chunk edit, cleared
the caches, rejected a detached reader and missing or conflicting
ownership records, and read the edit back after restoring the intact
record. Recovery tested both sides of a symbolic frame commit. D55
minimum after slab was 3,635 MiB. `route-build/` holds the remapped
production JAR with SHA-256
`5f8b813b877ebba5ac97a24911820459a6d188d061a26641f6c0b82e549135ae`.
The tests ran development classes and did not launch this JAR.

## Nested dimension paths

Minecraft stores `foreign:blue/valley` below `foreign:blue`. Creating
the child can create the parent's directory before the parent has a
world. Previously that directory caused a fresh native noise parent to
stay bounded. The explicit generator path rejected enrollment. After
an interrupted parent owner write, coordinate identity setup also refused
to proceed even when all other entries belonged to children.

The automatic selector, storage binding and first compact identity write
now check the same directory shape. On a matching dimension path each
non-setup branch must reach a separate regular owner file with the exact
descendant key and a recognized density record. Stop at that boundary.
The child still compares its own full generator policy when opened.
Empty unmarked subdirectories, unrelated files, conflicting records,
temporary child owners and links cannot establish ownership. Existing
native data remains outside automatic conversion. The logic runs during
world construction, outside generation and per-chunk storage operations.

The native directories come from `ServerWorld` line 227 (entities),
`ThreadedAnvilChunkStorage` lines 165 and 192 (region and POI) and
`ServerChunkManager` line 90 (data). A live child cannot become one
of the parent's stores or occupy a directory beneath it. Conversely,
a parent already registered or marked on disk protects its storage
from child enrollment. The server stop reset retires these checks with
the routes. Separate saves can reuse the same dimension IDs.

The GameTest datapack pairs `unbound_test:valley` with
`unbound_test:valley/automatic`. Both request the same authored type,
noise settings and fixed biome. `logicalAutomaticParentFull` saves an
emerald block and `logicalAutomaticNoiseFull` saves a diamond block at
the same remote address in their respective dimensions. Both must
reach lit FULL, accept travel and movement, save, relog in a second
process and find their own edit. The selection-order test separately
forces both orders since a server can enumerate either key first.

Unknown or unmarked child trees cannot establish a fresh parent.
Dimensions that overlap storage roots need a disjoint path adapter
before they can both run. Independent native and modded save layouts,
dynamic registration and live restart coverage remain open.

Evidence from 2026-12-23 is under
`build/gates/phase5/restart/requirements/connections/automatic/nested/`.
`red.log` failed both setup paths. `lite.log` passed four cases.
`overlap-red.log` then reproduced two unsafe registrations.
`overlap-green.log` passed all seven cases including compact region,
entity and POI edits after clearing routes and frames. This run preceded
the extra linked-ancestor guard and its eighth case. The server fixture
compiled separately. `gates-green.log` and `reports.log` cover the report
checks, including omitted write or verify cases. These tests use simulated
reports. D55 declined the registry and server runs. Recompile the final
sources, then verify the new automatic selection test and both server
lifetimes before relying on the result in a world.

### Storage paths on later opens

The dimension key and density policy can be identical in two saves.
Reading the same owner string after substitution of an ancestor directory
therefore does not establish which save will undergo frame recovery.
The new checks inspect the dimension path again when opening each store,
including the selected pager root and section coordinate directory.
They reject links at reserved top-level entries and parent traversal
under `dimensions`. The detached legacy reader normalizes harmless dot
components before deriving the space name. Atomic metadata writes open
the temporary file with `NOFOLLOW_LINKS`.

The tests in `NestedDimensionTest` substitute a second same-key tree with
a pending frame file, redirect individual roots, replace the owner and
identity records and simulate an interrupted layout. `StorageReopenTest`
also covers detached legacy and section stores. `FramePersistenceTest`
checks that a failed frame write leaves memory, disk and an unrelated
file intact, then retries after removing the link. P5.1 requires all three
suites. These checks assume an exclusively owned session. They do not
protect against concurrent filesystem mutation, hard links or arbitrary
links deeper inside region payloads. No conversion is attempted.

Pending verification on 2026-12-23. D55 declined the focused compiler
in `automatic/nested/links-main.log` and the separate 5.7.8 source and copy
hash check in `automatic/nested/copy-578-manifest.log`. Only the suite list
was checked against the gate and report test after adding frame coverage.
Rebuild before running these tests and the registered server lifetimes.

## Logical generators in other namespaces

The 2026-12-23 regression in `connections/foreign-red-junit/` reproduced
a refusal before the entity store opened for `pack:valley/deep`. The
server now checks the decoded generator both at bootstrap and when
selecting logical gameplay. The old namespace still recognizes historical
worlds. Explicit `unbound:logical` generators work with other registry keys
at the storage boundary. The parking dimension refuses logical enrollment.
Two independent saves may use the same identifier with different generators.
The storage test writes an edit, resets frame and directory caches, rejects
an attempted switch to native and reads the original edit back.

Server rebase and recovery, safety, teleportation, simulation, anchors,
maps, compasses and HUD transmission use the live world. MapState can
deserialize without a server. Persisted marker or center data identifies a
logical chart at that point. Tests exercise native and logical MapState
serialization and copying for one foreign key and retain an unknown marker
version. The bundled portal route cannot infer a foreign dimension's
scale or destination. It reports unsupported transfers to its endpoints
instead of substituting the local physical position.

Each client world outside the historical namespace requests its mode
once from a server advertising `unbound:dimension_mode`. The reply must
match the active connection, world ID and request UUID. A pending request
blocks vanilla F3+C and F3+I fallback. Knowing the mode never supplies an
origin. Exact copies still require the matching decoded HUD origin.
Real connection changes, the interval before channel advertisement,
the remote client and custom portal graphs need further testing.

The expanded `genRegisteredExtensionPatchFull` adds an independent
`unbound_test:valley/deep` fixture with the same generation salt as
`unbound:testpatcha`. It checks both FULL columns against the original,
places a diamond block in only the new world and requires the edit to
survive eviction, return and restart. The original two generation orders,
excluded biome, patch and ore checks still apply.

The second focused run in
`build/gates/phase5/restart/requirements/connections/foreign-replay-junit/`
passed 189 tests from 41 suites with no skips. Both server and review test
classes compiled. D55 minimum after slab was 3,789 MiB. P5.2 passed all
nine required suites in `foreign-hud.log`. The four P5.1 JUnit suites
passed separately in `foreign-owner.log`. The production JAR in
`foreign-build/` has SHA-256
`895623689fe9bcf42d253830245829b19de73a4e07b2c6b6361df712f60f80db`.
The tests used development classes. With 4,809 MiB available after slab,
the smallest standalone game budget of 4,992 MiB was unavailable.
The expanded server fixture, packaged client and D34 reruns are pending.

**Remaining coverage**. Explicit generators need more runtime coverage. The session map requires further
proof for individual dynamic unloads, simultaneous server lifetimes,
filesystem aliases, and readers that run before server construction.
No registry-wide adapter, migration, server restart or resource verdict
follows from a local store reopen. Keep P5.12 and D19 open.

## Automatic noise enrollment

The first native adapter operates on a decoded Minecraft noise generator
in a new dimension. Its registry key can have an unfamiliar namespace and
nested path. The author need not select the UNBOUND generator codec.
Minecraft 1.20.1 `ServerWorld` reads `DimensionOptions.chunkGenerator()`
at line 224, before entity storage at 227 and the chunk manager at 229.
The constructor hook selects the generator and dimension type together
before the World constructor. Already tall worlds keep the original type.
The registration and saved `DimensionOptions` still encode the original
type and generator. The adapter
constructs a separate runtime generator per world. Live frame identity
and the terrain salt both use the actual dimension key on this new path.

| Authored settings | Source with a recognized adapter |
|---|---|
| Overworld or Large Biomes | Overworld multi-noise list, registered non-void fixed biome, direct checkerboard or tagged checkerboard |
| Amplified | Overworld multi-noise list or [supported fixed and checkerboard palettes](#d96-amplified-biome-sources) |
| Nether | Nether multi-noise list, registered non-void fixed biome, direct checkerboard or tagged checkerboard |
| End | Native End biome source or [registered non-void fixed and resolved checkerboard sources](#d98-authored-end-biomes) |

The generator and source classes must match, including rejection of a
fixed-source subclass. Check the noise shape before selection. All rows
require a runtime 4,064-block window starting at -2,032. It may be
authored directly or selected as a [registered window](#registered-runtime-windows).
The new runtime retains the source settings entry, uses compact numeric
slabs and rechecks ore hosts. Fixed sources use the existing versioned
extension path. Selection runs during construction under the storage lock.
It adds no feature calls or neighborhood reads to the chunk pipeline.
The content and placement rules of the selected generator still apply.
Source identifiers and the noise shape do not establish equivalence of
changed registry contents under the same identifiers.

A fresh empty directory gets an atomic `unbound-storage-owner` record
before coordinate and layout markers. The record includes the dimension
ID, adapter and content versions, settings key, biome policy, type key
where present and encoded dimension type. An interrupted setup with an
intact record can resume under the same policy. Mixed native payloads,
changed owners, unknown policies and incomplete owner writes require
recovery on a copy. Late stores reread the policy before opening.
An ordinary nonempty native directory keeps its original data. Unknown
generators, incompatible dimensions and existing native saves get a
bounded-world diagnostic during construction. They remain open work,
including clipped source bands, the primary native keys, custom sources, modified
settings, late registration, dynamic unload and safe migration. Legacy
namespace routing and the internal parking world remain separate.

P5.1 now requires `AutomaticDimensionTest` and both lifetimes of
`logicalAutomaticNoiseFull`. The datapack fixture has a custom type,
fixed cavern biome and `minecraft:noise`. Check the original biome and
lighting at FULL, move to the signed googolplex fixture, run the command,
walk across a chunk edge, save the edit and reconnect after restart.
The GameTest registry merge now includes non-Minecraft namespaces.
Its former filter omitted the P5.6 foreign patch fixture. This change
is confined to the test harness. Runtime generation, integrated and
dedicated launch, crash replay, portal semantics, rendering, resource
cost and the complete P5.12 matrix still require evidence.

### Automatic noise evidence

On 2026-12-23 the Gradle selection in
`build/gates/phase5/restart/requirements/connections/automatic/full-focus-junit/`
passed 86 tests in 18 suites, no skips. D55 minimum after slab was
3,685 MiB. Ten new cases cover the five profiles, source retention, native
controls, biome policy changes, late readers, interrupted setup
and reopening an edit. The initial failures in `unadapted.log` and
`late-check.log` were reproduced using a standalone JUnit Platform
launcher on the exported test classpath. The P5.1 JUnit prerequisites
passed in `ownership.log` and P5.2 passed in `hud.log`. The 92 Python
tests include a check that dropping either lifetime of the new P5.1
case invalidates the archive.

In a separate storage diagnostic, `process2-write.log` and
`process2-read.log` used JVMs 11893 and 11935 on `changes-Xv8AF7Xa/`.
Each initialized the built-in registries, loaded ServerWorld, selected
the adapter independently and opened the region under the exact ID
`foreign:blue/valley`. The second JVM verified the saved edit at
chunk (-10, 39) and the original writer PID. This used a standalone
Fabric JUnit launcher, without starting a live world. The remapped
JAR in `automatic/build/` has SHA-256
`e9e690d2c1b954e794886ae3df67b6f3a1a560745642588287776beeed711e50`.
Tests used development classes. The production JAR includes the refmap
and excludes the GameTest classes and test dimension resources.

The standalone JUnit Platform run in `automatic/full-gpu.log` passed
all 1,000 regular tests at a 320 MiB heap with GPU required, no skips
or aborts. All five device checks used the AMD GPU. The 10,000 terrain
boundaries had zero field and surface differences. `automatic/ids.log`
matched the previous 990 Gradle test IDs plus the ten additions after
normalizing the display of one injected `java.nio.file.Path` parameter.
D55 recorded a minimum of 3,813 MiB available after slab. The separate
640 MiB heap server run requires 4,992 MiB available after slab before
admission, including runtime overhead and the reserve. Only 4,419 MiB
was available after the regular tests. Live P5.1 and P5.6 remain open.

### Preset and foreign registry reopen at d6797e8

The following diagnostics used Minecraft's registry loader and the
development classes on the Fabric JUnit classpath. Each wrote a unique
NBT payload at chunk (-10, 39) in each logical dimension. A second JVM
reloaded the registries and checked the exact owner, payload and distinct
writer PID. Evidence is under `connections/automatic/`.

* `registry-{write,read}.log` used the main and GameTest resource trees
  and decoded 79 dimension definitions. Both `unbound_test:valley/automatic`
  and `unbound_test:valley/deep` selected the cavern biome and retained
  independent edits in `pack-GMuQ7YDk/` across JVMs 13530 and 13569.
  The former used compact slabs and its own sampling key. The latter
  used canonical sections with `unbound:overworld` as its sampling key.
* `preset-1-{write,read}.log` used the remapped JAR as a data pack
  without test resources. Minecraft merged the dimension registry with
  each of Normal, Large Biomes, Amplified, Flat, Debug and Single Biome.
  All 18 logical Overworld, Nether and End entries reopened in
  `preset-DGziappl/` across JVMs 13748 and 13790. Each preset retained
  three bounded Minecraft keys and the internal parking dimension.
  All 24 stayed outside the pager in both processes. The six logical
  Overworld settings were respectively Overworld, Large Biomes, Amplified,
  UNBOUND Flat, UNBOUND Debug and Overworld with a fixed biome.

These checks exercise decoding and storage. They did not execute packaged
bytecode, start a server, spawn a player or generate FULL chunks. Bounded
keys still require entry, portal and fallback checks. The user-facing
P5.12 requirement remains open.

## Registered runtime windows

A 384-block physical Overworld cannot satisfy the existing Phase 5
2,048-block slab shift. Replacing only the generator also leaves the
native column heights in place. Minecraft 1.20.1 reads the type in
`ServerWorld`'s call to `World` before it constructs the chunk manager.
`World` retains the registered key. `PlayerManager` sends this key and
the separate world key on join and respawn. The synced registry includes
dimension types via `SerializableRegistries`.

During `RegistryLoader.load`, collect the decoded dimension types for
that invocation. Append derived types in source ID order after the
authored entries and before freeze. Each short type has a distinct
`unbound:window_v1/<namespace>/<path>` key. Copy the time, skylight,
ceiling, heat, natural flag, scale, beds, anchors, fire tag, effects,
ambient light and monster settings. The runtime minimum is -2,032 and
both height fields are 4,064. The source type stays registered with
its own original heights. A transient reference on the derived record
identifies the source object in this registry. A conflicting data pack
entry cannot acquire this reference by matching names or field values.
This reference is never written to disk or sent to the client.

At the start of `ServerWorld` construction, resolve the source and
runtime entries in the same registry. Require a supported generator and
complete source band. Choose a single local `DimensionOptions` for the
base world, chunk manager and storage. Preserve the original world key.
A new expanded world records both type keys and both encoded types in
its storage owner before writing either format marker. Existing native
stores retain their original dimensions and region files. Missing or
changed policies on enrolled saves stop the open. The earlier directly
authored tall policy stays byte-compatible.

The three primary Minecraft keys still need native spawn, portal and
dragon fight integration. Automatic expansion of short types currently
targets other world keys. Clipped bands, changed registry content,
unrecognized generators and late additions without a matching registered
window remain unsupported. A generated type key can affect third-party
type checks even when the world key and all non-height fields agree.
Test with real packs. Also remeasure registry load, join packet size,
client memory and the complete D34 matrix. The test-only performance
mixin keeps embedded native controls on their authored types. The
separate pristine native control does not load production mixins.

### Runtime window evidence

Evidence in `build/gates/phase5/restart/requirements/connections/automatic/windows/`
on 2026-12-23 uses development classes. In `retest.log` all 29 storage
and registry tests passed. The seven new tests include actual
`GameJoinS2CPacket` encoding and decoding with a nested custom type.
Both types resolved with the expected height and the same world key.
Four stock type families under a foreign world key matched the source
codec outside the three changed height fields. Clipping, old regions,
mixed registries, changed content and authored key collisions are
covered. The packet run used no live connection.

`integrated-registry-write.log` and `integrated-registry-read.log`
loaded the production and GameTest data packs with Fabric's test mod.
JVMs 15628 and 15670 wrote and reopened distinct payloads at chunk
(-10, 39) in all three valley fixtures under `pack-6R5Srq3R/`.
The short source remained 384 blocks, with a registered 4,064-block
runtime. The tall and explicit worlds retained their respective layouts.
All four embedded native benchmark options kept their original objects
in both processes. The lowest D55 sample was 3,884 MiB after slab.
The remapped JAR in `windows/build/` has SHA-256
`e99d87a6db222ce03325f0c5275545d621c91d454c41c098f9b3d40904dd4753`.
This diagnostic does not exercise a running world, FULL generation,
live network traffic, movement or packaged bytecode. P5.1 requires
`logicalAutomaticShortFull` as well as the tall fixture on both server
lifetimes. P5.12 remains open.

The standalone JUnit Platform run in `after-compile.log` passed 1,007
regular tests without skips or aborts. `ids.log` matched all 1,000 prior
IDs plus the seven additions. All five device checks reported the AMD
GPU. The 10,000 production boundaries included 628 corners and had zero
field and reconstructed surface differences. The test heap was 320 MiB.
The lowest D55 sample after slab was 3,579 MiB. This excludes the slow
suite and supplies no gameplay performance verdict.

The exported Fabric development class in `transformed.txt` calls the
selector at bytecode offset 6, stores the result in slot 6 and reads
its type at 22. The base constructor follows at 45, generator lookup at
206, entity storage at 247 and the chunk manager at 329. The 92 Python
tests in `connections/short-types.log` include removal of each lifetime
from each automatic fixture. Those are archive checks only.

## Checkerboard biome sources

On new compatible noise dimensions, preserve the scale and every ordered
biome ID, including repeats. The vanilla biome set loses that information.
`CheckerboardSourceAccess` reads the original list and scale. The storage
owner records both under `checkerboard_v1`. Changing either prevents
reopening the region. The logical generator codec uses
`checkerboard_generation: quart_v1` only for the new behavior. Omission
keeps old logical saves on their previous path. Inline or void entries,
subclasses and unsupported Amplified palettes
still need adapters. A stable ID alone cannot certify unchanged registry contents.

Minecraft 1.20.1 `CheckerboardBiomeSource.getBiome` shifts signed quart
coordinates by the scale plus two using Java's integer shift rules.
Preserve the effective shift for all 63 encoded scales. A generation
context reduces each sector origin once modulo one pattern period in
quart units. The period is the ordered list length times the cell width.
The bounded remainder and signed local offset determine the cell, so
the per-sample lookup does no large-integer arithmetic. Existing named
charts retain their local offsets. This gives no new proof of numerical
entry into those charts or independent expression equality.

The native biome worker, extension palettes, captured runtime lookups and
ore filters use the same frame. Discovery visits each distinct biome
once. Direct calls outside the owning generation context retain vanilla
sampling. Third-party callers, live features across edges, lighting,
gameplay, recovery and performance still need verification.

P5.1 requires `logicalCheckerboardFull` in both server processes. The
short Nether fixture starts with Nether wastes in the native and lower
bands. Its remote walk crosses from crimson forest to soul sand valley
near googolplex. Shifting Z by one additional sector prevents cancellation
between the large signed coordinates from masking a physical-only lookup.
Check both lit FULL chunks, stored biome queries, the edit and relog.

### Checkerboard evidence

Under `build/gates/phase5/restart/requirements/connections/automatic/checkerboard/`,
`reduced-junit/` passed 96 tests in 19 suites with no skips. They
include 3,087 vanilla comparisons and 9,261 independent signed grid
checks, each with a second frame. Six scales also matched independently
calculated residues for two different compact powers. Native BIOMES,
deep palettes, runtime lookups and ore geometry agreed for Overworld,
Large Biomes and Nether settings. The lowest D55 sample was 3,461 MiB
after slab. `reduced-gate.log` covers P5.2 only.

In `tight-write.log` and `tight-read.log`, Fabric JVMs 24312 and 24367
loaded the packs, preserved all four native benchmark generators and
matched both remote cells. All four valley region payloads at chunk
(-10, 39) survived process restart under `pack-ZRlhmbZL/`. The remote
biome check and the local storage check are separate. The minimum D55
sample was 3,680 MiB. The remapped JAR in `build/` has SHA-256
`419f12b126c312275008b30fcd56185081eeea47317e12fdb1fadf11d3399f50`.
`javap.log` matches the pinned ordered-list and scale field mappings.
The server preflight in `server-admission.log` found 4,021 MiB after
slab against 4,992 MiB required. The live walk, FULL restart test and
packaged gameplay remain open.

### Checkerboards from biome tags

For automatic noise dimensions, the original biome source can name a
tag. Minecraft 1.20.1 `SaveLoading.load` decodes dimensions before
`DataPackContents.refresh` installs tags. Resolve the list during
world construction after that refresh. Keep the reference in the
authored options and use an immutable direct list for generation.
The `checkerboard_tag_v1` storage owner includes the scale, tag ID and
every biome key in order. Direct lists retain `checkerboard_v1`.
Explicit logical `quart_v1` configs still require a direct list because
they lack the automatic owner's check.

On a successful pack reload, compare the named list and reverse
membership with the snapshot. In `SimpleRegistry.populateTags` a
missing tag can leave its original list in place while removing
membership from each registry entry. Log the affected world and
tag and keep the current generator stable. Reject a stale list for
late enrollment. An unresolved, empty, void or inline source remains
unsupported. A mismatched owner stops a reopen before storage access.
This protects cell placement. Changes to biome definitions under
unchanged keys and other reloadable features need separate coverage.

P5.1 now requires `logicalTaggedCheckerboardFull` alongside the direct
control. Both must walk the signed remote boundary and keep the edit
through restart. The new dimension has a separate world and player.
Live reload logging, FULL chunks, walk and relog, real external packs,
integrated gameplay and combined performance are still outstanding.

#### Tagged checkerboard evidence

Under `build/gates/phase5/restart/requirements/connections/automatic/tagged/`,
`before.log` reproduced the bounded generator and `stale.log` the
missing-tag bug. After both fixes, `summary.log` reconciles 65 JUnit
tests with the ten P5.1 suite names. The three standalone JVMs used
Gradle classes with the final source and its deletion test compiled
separately on the same classpath. No skipped tests. The owner tests
rejected a different tag with the same members, a direct list and
the original tag in reverse order. Restoring the original order reopened
the same directory. The reload test also removed a tag without
clearing Minecraft's old list.

In `server-write.log` and `reopen.log`, Fabric processes 14040 and
14136 loaded actual dimension JSON and the biome tag through
`RegistryLoader` and `TagGroupLoader`. Both retained all four native
benchmark controls. The authored source encoded the tag reference.
The runtime source encoded the three ordered keys. Direct and tagged
sources both returned crimson forest west and soul sand valley east
at the signed googolplex fixture with an extra Z sector. The second
process read the first process's edits at local chunk (-10, 39) for
five valley dimensions in `process-kUB38eUY/`. Those reads and the
remote samples are separate. No server or client was admitted at
3,464 MiB after slab in `admission.log`.

The combined Gradle build in `complete.log` compiled all source sets
used here. The final Gradle classes passed all 17 automatic dimension
and checkerboard tests again in `final.log`. The remap in `production.log`
produced a JAR with SHA-256
`11f76a2a32ab69621b67e3e76c0c8f9f16152aee6059dbd5e678aef33fed47b5`.
The archived checks in `static.log` cover seven static checks and 94
Python tests. `m4.log` covers only M4. The lowest monitored sample in
the final build was 3,105 MiB after slab. These build and test memory
samples do not measure gameplay RSS.

## Density dispatch in packaged worlds

The previous production JAR at `b2e0c53` retained Yarn simple names
as strings. Under Minecraft 1.20.1 intermediary mappings, all eleven
compared classes had different names. This bypassed the seven positional
leaf cases, the End island field, the Y gradient and climate cache checks.
The separate keyed double-Perlin surface hook still ran. Its scaling
and coordinate rounding do not implement general density binding.
In development a foreign function named `EndIslands` was instead
replaced by UNBOUND's End kernel.

Use remapped class literals for those roles. Widen class visibility
for ten nested types. Interpolated noise already has public access.
Keep the existing shifted-noise field checks, native sampler ownership,
seed version and per-frame cache admission. The collision test passes
an unrelated temperature node through the actual router binding.
P5.6 now checks the intermediary access widener and class loads in
`LogicalNoise` and `GenerationQuartCache`. The check uses JDK 17
`javap` and the pinned Yarn build 10 intermediary IDs. Recheck these
against the mapping archive on a toolchain change.

### Density evidence and remaining risk

Evidence is under `build/gates/phase5/restart/requirements/connections/automatic/density/`.
`before.log` records the runtime names from the intermediary game
archive and the old selector. `collision.log` records the wrong End
field in the development runtime. The new packaging check rejected
the old JAR in `oldguard.log`. For a separate diagnostic build, compile
the changed classes with Fabric's access widener, remap the nine class
files with TinyRemapper 0.10.3 and map the access rules with the game
classpath. Compare the original access rules before adding the ten
new targets. The resulting `probe.jar` passed `probe-gate.log`.
With access applied to the actual intermediary classes, `dispatch.log`
found all eleven publicly accessible and matched all seven positional
class objects against the remapped selector. This checks class identity
only. It does not compare sampled terrain or launch a packaged game.

The named Fabric test JVMs in `chart.log` and `profiles.log` executed
17 tests without skips, including the same-name case. They used
separately compiled production classes, Fabric's widened named types
and the installed mixins. These tests used interpreted Java with a
164 MiB heap. Peak child RSS was 285,956 KiB. The lowest passing
D55 sample was 3,124 MiB after slab. Do not use these as client
performance measurements.

To repeat the intermediary experiment, compile `NativeChartSamplingTest`,
`DimensionGenerationProfileTest` and `WorldgenSampling` against the
widened named classes. Remap the separate test mod to intermediary using
the actual Minecraft and production classpaths. Keep test classes out
of the JAR under test. Start a disposable server-side Knot loader with
the pre-remapped game, the original Fabric API distribution, the test
mod and the artifact under test. Disable development mode and exclude
the development mappings and Fabric's development JUnit initializer.
Check the runtime namespace, class loader and code source of
`LogicalNoise` before discovery. Use the mapped test classes from
Knot's context loader. Run the named-cache suite separately because
it also reflects on Yarn method and field names.

After replacing the two name-based test lookups, the server-side
Knot run in `release.log` confirmed `intermediary` and a code source
of `probe.jar` (SHA-256
`b3d3309db897aa6cfcc48f5da2159876e5cf8c7fe699083ed7c35171918b477b`).
Fabric Loader 0.15.11 and Fabric API 0.92.2 loaded the test mod
separately. All 11 tests passed, including the foreign name collision,
worker sampling at compact coordinates and the End field. The
`validated.log` comparison found matching test names in both XML
reports for those suites. These are two runs of the same cases.
The intermediary JVM used a 166 MiB heap and peaked at 249,276 KiB
RSS. The lowest D55 sample was 3,161 MiB. This was a loader and
registry test. No live server started.

D55 declined the full Gradle job in `classes.log`. The JAR in
`build/libs` at that point still had SHA-256
`11f76a2a32ab69621b67e3e76c0c8f9f16152aee6059dbd5e678aef33fed47b5`.
It predates this repair. Repeat the runtime and packaging checks
after a full rebuild. Do not distribute either diagnostic artifact.

The old content version alone cannot distinguish a named run from
a packaged run that missed the bindings. An existing packaged save
may have stored edited terrain next to omitted pristine sections.
Reconstructing these sections with corrected fields could produce
a seam. Keep the change out of releases until the previous and new
builds have been compared on copies and a versioned migration path
protects the old generator where needed. No original save or installation
was opened. Recheck FULL terrain, climate, lighting, portal anchors,
feature ownership and D34 performance with the actual production JAR.

## Density provenance on reopen

Content version 11 covers two different samplers. In a controlled comparison
on 2026-12-23, 411 of 900 raw binary64 outputs differed between the original
packaged build at `b2e0c53` and the `0c9a1b4` diagnostic. Each cell counts
changes among 75 scalar samples. These counts do not measure changed blocks.

| Profile | Origin | Opposite signed googolplex sectors | One page up |
| --- | ---: | ---: | ---: |
| Overworld | 50 | 50 | 65 |
| Nether | 15 | 15 | 15 |
| End | 9 | 15 | 12 |
| Amplified | 50 | 50 | 65 |

The actual dimension key and the existing adapter policy now precede a
final line in `unbound-storage-owner` for every logical generator, including
explicit presets. Fresh directories record `density_v1 logical` atomically
before identity and layout. Missing, conflicting and unknown records on
existing logical terrain stop opening before setup. The three store types
recheck the selected owner. Builds with the old policy comparison reject
the new record. The published 5.7.8 release predates the owner check and
can ignore it. Keep the original installation and original save together
for rollback. Never point the prerelease at the new copy.

The diagnostic copy path uses `density_v1 packaged_v11`. At construction the
dimension gets a separate generator with the same settings and biome source.
Its density router traverses the original graph with an identity visitor
and keeps the second noise configuration pass. The original surface hooks
still execute. The choice persists in the owner across sessions and stays
immutable through sampling resets. The authored generator codec, atlas seed,
coordinate identity and region format are unchanged.

### Offline copy limits

`scripts/density_copy.py` is a Linux diagnostic for a closed world with
independently confirmed generation exclusively from the published
[5.7.8 release](https://github.com/KyokiLuna/UNBOUND/releases/tag/v0.0.1-phase5.7.8)
or exclusively from the packaged `b2e0c53` build. It needs
the source directory, a new destination outside the source, `--creator-jar`
with the exact original artifact and a repeated
`--confirmed-packaged-dimension namespace:path` for every logical store.
The JAR digest verifies the supplied binary. Establish the save's history
separately from launch and creation records. Never infer provenance from
version 11, the currently installed loader, or the presence of a JAR.

The tool takes a shared Linux record lock against Minecraft's exclusive
`SessionLock.create` lock. It rejects links, special files, absent or mixed
layouts, active rebase journals, interrupted markers, native payloads inside
claimed stores, unconfirmed stores and existing versioned owners. It checks
the coordinate identity against the physical window and recorded format.
Before creating a destination it compares confirmed paths in both directions
using the same reserved components as the live dimension registry. A child
below its parent's `data` or `region` directory conflicts. A deeper path
such as `caves/region/deep` is independent when `caves` has no owner.
Pending player returns also stop publication. In `automatic/nested/`,
`copy-nested-red.log` reproduced 16 overlapping registrations and an
interrupted return. `copy-nested-green.log` passed all 14 Python tests.
Only unmarked `unbound` paths qualify for the published build. An older
development build with a later owner format requires its own exact digest.
Native startup regions outside these paths stay intact. It copies into
a new directory, preserves existing policy bytes and writes level metadata
last. Preserve the source and leave an interrupted destination isolated.
Use a different empty destination for a new attempt. No in-place conversion.
An old named run, another packaged binary, mixed histories, missing locks,
special native root paths, foreign nodes that collided with old names,
foreign unmarked ownership and unknown settings remain unsupported.
The explicit density marker alone cannot detect a changed datapack.

### Density copy evidence

Evidence is under `build/gates/phase5/restart/requirements/connections/automatic/density-ownership/`.
`packaged.log` and `fixed.log` replayed the same separate test mod in two
server-side Fabric Knot loaders using the two hashes above. `comparison.log`
compares every keyed value. `PackagedDensityTest` fixes the original samples
as SHA-256 digests over every 75 big-endian binary64 values in test order.
Use seed `0x71ca1`, all fifteen router fields and physical points
`(x,64,x/2-1)` with Java integer division for `0,17,-72,2048,-8195`.
Each sample runs under the matching active generation context.
`retained.log` passed every digest and fresh-generator isolation in the
intermediary diagnostic JAR with SHA-256
`bcb99a4de6865e1869007c91edb5b6d1ceffc9cad9bafad44d534f153fa1146e`.
This is an isolated remap of the four changed production units over the
previous probe. No test classes went into it. D55 minimum was 3,100 MiB.

`storage-final.log` passed five isolated ownership and layout tests.
`copy-final.log` passed six Python tests including a competing lock.
`replay-final.log` created twelve marker payloads in compact region,
entity and POI stores at four signed chunk positions. A diagnostic copy
reopened in two separate JVMs, read all twelve in each and left 31 original
file hashes unchanged. This fixture used real storage and synthetic level
metadata. Neither an actual player save nor a running server was used.
Rebuild through Gradle, run all registration tests in both namespaces,
compare real edited and reconstructed FULL chunks and repeat performance
and client acceptance before distribution. P5.12 remains open.

### Published 5.7.8 storage replay

On 2026-12-23 the release at `87b02d2` matched GitHub's artifact digest
and the published SHA256SUMS file. The accepted binary digest is
`eae9069bb1e3c5c698eb85c5b8c25ce01155c84b0163167c717f2c97c9ac21b4`.
The `LogicalNoise` class and its nested classes, both sampler mixins and
the quart climate cache are byte-identical to the old `b2e0c53` artifact.
`LogicalChunkGenerator` and `GenerationContext` changed. Repeat the router
and FULL checks against the actual published build before relying on terrain
equivalence. The 900-sample comparison above used `b2e0c53`.

Run `python3 scripts/packaged_storage_replay.py RELEASE_JAR CANDIDATE_JAR CLASSPATH_FILE`
under Java 17 on Linux. The last argument is a file containing the
colon-separated absolute paths to Loom's merged intermediary Minecraft
1.20.1 JAR, the game libraries and Fabric Loader. Exclude the named game,
project classes and mod JARs. The replay uses separate JVMs and checks
the code source of the loaded storage class. The small test program in
`scripts/fixtures/` uses intermediary names from Yarn build 10 directly.
It is outside all production source sets. The reference classpath on this
machine is `build/gates/phase5/restart/requirements/connections/automatic/density-ownership/release-cp`.

In `build/gates/phase5/packaged-storage-blak2ygs/` the original JAR wrote
36 NBT records across compact slabs in the Overworld at zero and Nether
and End at opposite signed googolplex sector displacements on all axes.
The candidate was the isolated remap identified above. Each of two JVMs
read all records, including scheduled block tick positions and delays,
fractional entity positions and POI record positions. Each also read
the same stored keys from both adjacent diagonal horizontal frames,
checked both neighboring vertical slabs were empty and reread the starting
view. Withholding the End region from a separate copy caused the expected
missing record at chunk X −4096. All 91 source files retained their hashes.
The copy had exactly the original files minus the session lock plus three
owner records. All 93 retained their hashes across both reader processes.
`verified.json` pins the artifacts and programs. D55 minimum was 3,142 MiB.

This is a storage test with fixture NBT and synthetic level metadata.
No live world initialization, engine movement, entity simulation, tick
execution or chunk generation was exercised. Repeat on the Gradle artifact
and in real worlds with externally confirmed histories. Server, client and
release router admission failures are recorded in
`automatic/prerelease-ownership/` beside the reference classpath directory.

## Discovery, lifetime and execution

After registry composition and biome modifications, derive an immutable
plan per world and actual dimension, generator, registry revision and
content version. Inspect dimension metadata, biome sources, tags, settings,
configured and placed features, carvers, structure sets, template pools,
templates, processors and custom generators. Follow selectors, decorators
and nested dependencies. Preserve dependency paths and report cycles or
missing inputs. Leave registered but unassigned entries inactive.

Publish complete plans atomically. Bind work to a revision and reject
stale publication. Handle supported reloads, restart-only changes, late
dimensions, unload, cancellation and reopen. Release retired references
and scratch storage after success or failure. Keep registry scans and
diagnostic deduplication out of chunk generation.

Keep terrain, carving, placed features and structures on separate stages.
Preserve native execution where valid. Use isolated execution only with
known reads, writes and side effects. Select by behavior. A shared config
type does not certify another implementation. Supply reusable adapters
for generators, biome sources, placement modifiers, features, carvers,
structures and processors. Test a working sample under unfamiliar IDs.
Declare and validate each adapter's terrain eligibility, stage, inputs,
order, random stream, horizontal and vertical read and write bounds,
side effects, serialization and thread requirements. If access escapes
its contract, withhold the affected commit and report the dependency.
Provide needed masks, neighborhoods and live context before retrying.
Do not clip writes, run unknown Java against a fake world, silently omit
content, substitute vanilla terrain or fall back to bounded coordinates.

### Ownership and persistence

Derive one owner from world, dimension, exact logical address, generation
version and the actual source feature or structure. Use certified D46–D50
alignment. Report unresolved arithmetic before allocating an uncertain
identity. Keep physical coordinates bounded with no logical ceiling.
Frame origin, visit order, worker count and cache state must not affect
content. Preserve seeds, salts, placement streams, steps, heights, biome
filters, terrain adaptation, dependencies and read-after-write behavior.

Build complete contributions with bounded neighborhoods. Apply only
recipient pieces in stable order, including inter-feature conflicts.
Never repopulate native overlap. Handle concurrent player envelopes,
cancellation, retries, failed writes and interrupted saves. Resolve D19
overlaps or explicitly block unsafe publication until edits, opened loot
and entities remain authoritative across both windows. Blocked cases
stay open. Preserve existing saves, prohibit automatic retrogen, version
fresh generation and test old/new seams and reversible migration on copies.

Keep structure placement, starts, references, valid bounds, terrain
influence, pieces, junctions and completion state through projection and
restart. Preserve spacing, separation, exclusion, weights, competition,
uniqueness, biome rules and authored spacing between layers. Search
locally from the target using bounded work, never outward from logical
zero. Return an explicit unresolved result when necessary. Follow each
successful locate result to a usable generated destination.

## Required coverage and evidence

Every row is open. Include all variants, unfamiliar namespaces and modded
counterparts. Apply suitable habitat, surface, space and dimension rules
in every eligible logical direction. Respect intentional empty terrain,
flat, debug, single-biome and custom generation. Record deliberate
exclusions with evidence, separately from unresolved implementation gaps.

| Family | Required generated content and gameplay checks |
|---|---|
| Terrain | Noise settings, density, climate, biomes, surfaces, strata and stone variants, blending, oceans, rivers, shores, aquifers, lava, fluids, lighting, heightmaps, spawn surfaces, scheduled ticks and custom terrain. Check fluid joins. |
| Underground | Carvers and masks, ravines, canyons, cave biomes, geodes and shells, fossils, amethyst, dripstone, sculk catalysts, springs, lakes, disks, boulders, monster rooms, buried features, spawners and container contents. |
| Plants and climate | Trees, roots, canopies across chunks, patches, flowers, grass, mushrooms, vines, bamboo, coral, kelp, seagrass, icebergs, ice spikes, snow, freezing, Nether fungi and End chorus. Check native order, sky exposure, supports and waterlogging. |
| Jigsaws and settlements | All villages including abandoned variants, outposts, ancient cities, trail ruins, bastions and modded pools. Check weighted choices, fallbacks, junctions, processors, projection, foundations, roads, paths and template entities. Require supported accessible island layouts. Reject sealed underground villages. Revisit residents, jobs, beds, bells, POIs and raids. |
| Other Overworld structures | Normal and badlands mineshafts, strongholds, mansions, desert pyramids, jungle temples, swamp huts, igloos and ruined portal variants. Check traps, spawns, basements, portal rooms and loot. Preserve D22's first 128 stronghold candidates and square outer rings. |
| Coasts and oceans | Monuments, warm and cold ruins, shipwrecks including beached variants and buried treasure. Check water depth, flooding, guardian spawns, archaeology, discovery and explorer maps. Exclude dry rock where water is required. |
| Nether | Fortresses, every bastion type, fossils and ruined portals above and below the native band. Test fortress and bastion competition, bounds, bridges, lava, inhabitants, loot, blaze spawners and fortress spawn rules. |
| End | Cities, ships, shulkers, elytra frames, chorus, islands, spikes, fountains, gateways, exit links and dragon state. Preserve harmless void. No cities in empty space or duplicate central fights and unique progression. |
| Gameplay | Locate, maps, references, advancements, biome and structure spawn overrides, block entities, loot seeds, post-processing, fluids, scheduled ticks, POIs, lighting, collision and persistence at the destination. |

## Terrain tuning after compatibility

Measure equal eligible volumes at matched seeds. Keep current UNBOUND,
native terrain and each identical pack without UNBOUND as distinct
references. Freeze numerical acceptance bands before tuning. Justify
deviations. Isolate modest, reversible changes from compatibility work.
Publish before/after distributions, version changes, per-seed diffs and
reproducible visual review coordinates.

- **Caves.** Study `VerticalTerrain.normalize`, interpolation, joins and
  carvers together. Measure void volume, player-passable connectivity,
  tunnel and chamber widths, dead ends, vertical links, solid stretches,
  breaches and seams. Improve deficient connections while retaining
  mining stretches and occasional chambers. Check aquifer leaks, plugs,
  repeated layers, missing light, unsupported fluids and unintended cave
  carving on islands. Repeat CPU/GPU equality checks.
- **Mineshafts.** Count usable completed starts per eligible volume,
  connected corridor length, natural cave intersections, clipped pieces
  and duplicates by depth. Preserve buried finds, supports, rails, webs,
  carts and cave-spider spawners. Distinguish badlands. Require complete
  networks across horizontal and vertical seams without identical stacks
  or a flat per-slab placement rate.
- **Ores.** Separate standard, scattered and large noise veins. Track
  biome additions, modded hosts, height providers, noise-based counts,
  attempts, successes, blocks per eligible host volume, exposure discard,
  exposed fraction, vein sizes and dry stretches by biome and depth.
  Detect source-band stripes and duplicate joins. Correct omissions
  before abundance. Respect absolute heights, rarity, progression and
  dimension scarcity. Document compatible height mapping. No blanket
  multipliers.

## Acceptance artifacts

- Generate a machine-readable inventory from each running preset and
  dimension and a readable support matrix. Include ID, origin if known,
  dimension, biome or structure set, stage, dependency chain, chosen
  path, reason and evidence. Track registration, eligibility, generation,
  persistence and verified gameplay independently. Count eligible sites,
  successful starts and completed pieces separately. Preserve P4.5.
- Pin hashes, versions, seeds, settings, commands and per-seed output
  differences for integrated and dedicated vanilla-equivalent worlds,
  datapack-only runs, Fabric fixtures, real terrain and biome mods, ores,
  structures and mixed packs. Include a disabled entry, an unfamiliar
  implementation sharing a config, missing dependencies, cycles and an
  adapter exceeding its bounds. Required unsupported paths remain failures
  with a reproducible case and next action in the coverage record.
- Exercise origin, both signs on every axis, joins, corners, chart seams,
  multiple layers, independent frames, trillion-block, arbitrary-precision
  and supported symbolic addresses. Compare cold, shuffled, concurrent,
  evicted, saved, restarted and crash-recovered FULL chunks. Compare exact
  identity, blocks, biomes, published light, starts, piece state, entities,
  POIs, scheduled ticks, edits, consumed loot and regeneration counts.
- Run D34 and D52–D55 unchanged at 8/5 and 12/12 on the combined build.
  Each cold and contiguous group requires median, p95 and mean generation
  within 60 ms of vanilla, CPU time and physical disk I/O at or below it
  and lower p95 process RSS by unrounded bytes. Measure reload, sustained
  travel and visible arrival. Report each matched pack separately, including
  unavailable controls. Preserve the 2 GiB host floor and D55 supervisor.
- Profile transient allocation, retained heap, native buffers, RSS,
  repeated private work, wasted cache space and slow three-column requests.
  Share only equivalent immutable inputs. Bound scratch lifetimes, avoid
  full neighborhood copies per feature and require new evidence before
  enlarging caches. Compare large Zig batches with Java including transfers,
  synchronization, boundary costs, exactness and fallback.
- Add executable P5.12 regressions and report actual gate summaries,
  performance deltas, blockers and review sites. Preserve earlier failures.
  Continue independent work while unsupported cases are investigated.
  Neither inventory membership, density results nor locate alone proves
  compatibility.

## Candidate replay at 54450aa

On December 23 the guarded build compiled production, test, GameTest
and review classes, then packaged the production mod with Gradle
`remapJar`. See `build/gates/phase5/restart/requirements/connections/resume-54450aa/`.
The candidate SHA-256 is
`1c375f0f332900080cee17110f4ecd5419d1dac7c5796ccde4aef546267cd803`.
Both palette and density remapping checks passed, along with M2, M4,
M5, M6 and M8 individually. The 71 focused Java tests passed in
`focus-xml/`, including the vanilla biome inventory, patch controls,
nested dimension ownership, frame persistence and later storage opens.

The published 5.7.8 writer and this candidate reader passed the
storage-only replay in `build/gates/phase5/packaged-storage-x35ze8i7/verified.json`.
Each of two independent reader processes recovered all 36 records.
Hashes matched for all 91 original files and 93 copy files. Removing
an End region from a separate test copy triggered the expected refusal.
This leaves live FULL generation across old and new chunk boundaries,
restart under gameplay load and matched performance measurements open.

Before rebuilding with the live placement checks, all 1,080 regular
JUnit tests passed with `UNBOUND_REQUIRE_GPU=1`, including the physical
AMD Custom GPU 0405 (RADV VANGOGH). See `regular.log` and `regular-xml/`.
A standalone JUnit Platform launcher selected the compiled test root and
excluded the slow tag. It reported no aborted or skipped tests. The
lowest guarded memory reading after slab was 4,872 MiB.

In `packaged/`, Fabric Knot in the intermediary namespace loaded
`LogicalNoise` directly from the byte-identical candidate named
`probe.jar`. The unchanged separate test mod from the density copy
experiment passed all 12 cases in `PackagedDensityTest`,
`NativeChartSamplingTest` and `DimensionGenerationProfileTest`.
The packaged-v11 compatibility mode matched the original raw-bit digests
for all 900 samples across four profiles and three frames, while the
fresh generator kept its own output. These reference bits are from
`b2e0c53`. The storage writer in the preceding replay was 5.7.8.

### Live extension inventory

`LogicalChunkGenerator.extensionInventory()` is an on-demand server-thread
snapshot. It returns empty until an extension plan exists. Sampling reset
clears the plan. Capture repeats the native placement indexing for the
current extension biomes and checks every selected recipe against the
bound list, including its object identity, order, step, seed and filter.
A mismatch, a missing named placement or a different value for its key
fails capture. No diagnostic graph is kept by the generator. The normal
generation path keeps its existing policy and streams.

The snapshot distinguishes the live dimension key from the generator's
sampling salt. It lists source biomes, named placements sorted by key,
inline placements by reference, configured keys, implementation IDs,
ordered modifiers and child edges. Each assignment identifies an exact
biome, step and slot, with either a recipe index and seed key (null for
an ordinal seed) or a reason. Two equal placements can share an index
without erasing the source slot. A registered node without a direct
assignment may still be a dependency. Edges cover random patches,
weighted, simple and boolean selectors, vegetation patches and roots.
An empty edge list cannot certify the absence of other dependencies in
an unfamiliar implementation. This inventory covers placement selection
only. It cannot certify generation, side effects or persistence.

The P5.6 patch fixture emits `world/extension-inventory.json` in its
disposable GameTest world. The original five entries covered two translated fixed
worlds, an excluded control, a foreign dimension sharing the sampling
salt and a three-biome Nether checkerboard. The last uses Crimson Forest
in place of the legacy group's Basalt Deltas. Both groups contain 53
slots, but the checkerboard has 24 distinct placements and eight ores.
Keep their controls separate.

To see the placement matrix for this replay, run from the project root.

```sh
d=build/gates/phase5/restart/requirements/connections/features-2dc51d1/live
python3 scripts/memory_reserve.py --peak-mib 160 -- sh -c \
  'python3 scripts/extension_inventory.py "$1/runtime/world/extension-inventory.json" > "$1/matrix.md"' sh "$d"
```

The reader follows child nodes iteratively, checks for dependency cycles
and invalid references even in unassigned graphs, and checks slot order
and recipe decisions. Its reachability counts refer to the known graph
in that dimension. Unreachable entries may have native consumers. A
malformed report fails validation. Exit 2 indicates missing recipes,
including legacy policy exclusions. Exit 0 describes selection only.

The isolated writer and verifier in `features-2dc51d1/live/` each ran
the boot test and `genRegisteredExtensionPatchFull` on the rebuilt
development classes. The diagnostic used a 448 MiB heap, 192 MiB
metaspace, 64 MiB code cache and 64 MiB direct buffer caps with a
1,312 MiB supervised budget. Minimum memory after slab was 3,691 MiB.
The JSON matched after eviction and across both processes, SHA-256
`088f770d1e2628deae9665b03a541c03476de85c67efeec0ef3094506aa5792d`.
The three populated fixed worlds retained both assignments, the
excluded biome had none, and the generated 346 patch and 331 ore
blocks matched at all three inspections, including the separate
foreign edit check. The board selected 22 slots and rejected 31,
covering 12 outer placement failures and 19 unverified implementations.
The board check inspects the loaded plan without generating board
terrain. It does not replace the checkerboard gameplay tests.

The standalone JUnit launcher passed 44 focused tests, including all
six P5.6 suites. The separate intermediary loader passed 27 against
the production JAR, SHA-256
`436d4694de6474285d2b8d0c84b93b201d6e349fd9214d3baf20243acd766096`.
The 119 Python tests passed, including invalid slots, rejected decisions,
cycles and nested reachability. Five individual checks (M2, M4, M5, M6
and M8) and both mapping checks passed. The 5.7.8 storage replay
`packaged-storage-nz3ehcaa/` recovered all 36 records in each restart,
detected the missing region and preserved all 91 original and 93 copied
files. This is focused evidence. Full P5.6, P5.8, P5.12 and the combined
gate remain open on this build.

### Nether glowstone extensions

Fresh dimensions using the logical Nether terrain profile now persist
`extension_v1 glowstone` immediately before the density line in their
storage owner. This applies to explicit generators and automatic
enrollment, including fixed and checkerboard sources. The marker is
independent of the dimension name and coordinate identity. A complete
matching owner can resume after interruption. An existing owner without
the extension line retains the old recipe set, including a confirmed
packaged v11 copy. Reject mismatches and unknown versions. This change
does not enable retrogen. Keep the storage owner with the dimension.
An offline removal of just this line would be indistinguishable on a
cold start from a previous owner. Active stores still check the entire
record on subsequent opens.

Discovery follows the actual assigned placement key and generation
step. The implementation must be the stock glowstone blob with its
native default configuration. The accepted chain is one native count
(constant, uniform or biased to bottom within 0–256), one in-square
shift, one uniform height range inside the Nether source and the
biome filter, in that order. The check inspects the actual providers
before sampling. Unknown providers and out-of-band anchors remain
unsupported. The two stock placements share a configured feature
but keep separate keyed random streams and their native draw order.
Existing inline ore ordinals are unaffected.

The 1.20.1 GlowstoneBlobFeature starts in air below netherrack,
basalt or blackstone. Its 1,500 candidate draws reach seven blocks
horizontally and eleven below the start. With the six adjacency
reads, an in-square origin needs local X/Z from −8 through 23 and
a vertical halo of twelve below and one above. The existing private
owner covers this range. Its overlay retains the original destination
state and rechecks that host at publication. An emitting cluster can
reach an otherwise empty section or column, so plans containing this
feature must evaluate neighboring owners even for empty recipients.
The existing BLOCK reconciliation scans the resulting emitter states.
Keep the source band, the dark SKY contract and the old unlit probes.

The development server pair in `connections/glow-0c097cd/board/`
ran `genRegisteredExtensionPatchFull` with a 448 MiB heap. The
five-dimension inventory matched across eviction and restart, SHA-256
`4ebdc6c850deda5a1906005f5d94e8449cfd7b84e5bf9510729595a269d4a4f2`.
The Nether checkerboard selected 28 of 53 assignments, up from 22.
The six additional assignments use two keyed placements. The other
25 remain unsupported. In sector −10³⁰ both processes found the
same 31 emitters at level 15 and 114 exposed faces next to level 14
air, including four across chunk boundaries. The fixed fixtures
retained all 346 patch and 331 ore positions. See `board-write.log`
and `board-compact-verify.log`. The first verifier was refused before
launch. Smaller native pools let the retry finish under the same
system reserve. These checks establish neither general compatibility
nor performance parity.

In the separate positive sector +10³⁰ run, `upper/selected-single.xml`
records the selected `genUpperNetherFull` case. Both translated frames
matched at 52 glowstone sources and 184 exposed faces each. No exposed
faces crossed a chunk edge in this pair. The rock, air and ore counts
were 751,971, 288,413 and 4,002. The server saved and exited cleanly.
The inventory checker exited 2 as expected for the missing assignments
listed in `board/matrix.md`.

All 110 focused JUnit tests passed on the named development classes
(`focus.log`).

#### Shifted floors and comparison with the previous policy

The original height-only validator rejected Y −1 through 127 for
a source starting at −64 with height 192. The fixed-offset check
now uses the source minimum. Relative anchors stay relative.
`before.log` captures the rejection. `focus-shape.log` records 110
passing tests including shifted floors and both clipping directions.

The two private server runs `prior448/` and `current448/` used this
same implementation and the unmodified `genUpperNetherFull` test from
0c097cd. Both started with fresh terrain. The first had the previous
two-line logical owner in each Nether test dimension. The second
created new owners. The launcher checked the owner text
after shutdown. Neither case touched an existing user world.
The reader in `Compare.java` checked record CRCs, compared logical
record keys, physical column coordinates, section indices and biome
data, and decoded every palette index in all 254 sections of nine
FULL chunks per frame. Of 9,363,456 positions per frame, exactly 308
air blocks became glowstone with emission 15. No other block states
changed. Both centers retained 4,002 ore blocks. See `compare.log`.

| Owner | Selected test seconds | Server lifetime seconds | CPU seconds | Peak RSS KiB | Input / output blocks |
|---|---:|---:|---:|---:|---:|
| Previous | 6.801 | 62.915 | 181.39 | 792768 | 469864 / 85168 |
| Fresh | 6.311 | 68.034 | 172.44 | 762920 | 473024 / 85368 |

These are single observations from separate 448 MiB development
servers in that order. CPU, maximum RSS and block operations are
child process totals from getrusage, including startup and saving.
The selected test includes both frame requests and validation.
The longer total time and higher I/O need further measurement.
This comparison cannot establish a speedup or vanilla parity.

After the shifted-floor fix, `upperFinal/selected-single.xml` and
`boardFinal/selected-{write,verify}.xml` each include the boot harness
and the one selected case. The positive frames repeated 52 sources
and 184 exposed faces each. The negative frame repeated 31 sources,
114 lit faces and four across the boundary, including on restart
without target noise generation. Its saved positions and inventory
were byte-identical to the previous run. Each server used a 448 MiB
heap, 152 MiB metaspace, 32 MiB code cache and 24 MiB direct limit.
The lowest guard sample was 3,578 MiB after slab.

The remapped production JAR, SHA-256
`6f50bb3c2d4aced3c48e9aa5e210d3bb133c26a26a2c2b154b1e0b793d0cb96c`,
passed all 29 selected intermediary tests including native provider
inspection and both recipe streams (`production/launch.log`).
All 119 Python tests, M2, M4, M5, M6, M8 and the palette and density
mapping checks passed. The 5.7.8 storage replay
`packaged-storage-nr4fvwu8/` read 36 records on each of two restarts,
detected the missing region and left all 91 source and 93 copied files
unchanged. That replay covers storage only. The live GameTests above
ran on the development classes. The new `boardFinal/matrix.md`
matches the previous report and still exits 2 for 25 unsupported
assignments. P5.12, performance revalidation and the full gate remain open.

### Nether lava springs

D60 records `extension_v2 glowstone springs` before the density line
for new logical Nether owners. Pre-D59 saves keep the legacy policy
and D59 saves keep glowstone only. Existing density and extension
records must agree on the complete policy before a store can open.
Keep the owner file with its dimension. The earlier warning about
manual removal of a version line still applies.

Discovery follows the assigned native spring feature and exact still
lava configuration. Retain registration keys, step order, biome tests
and all valid-block, rock, floor and hole checks in the native feature.
The configuration is significant. The shared `spring_lava` placement
uses Overworld host rocks, so assignment alone does not predict a
successful placement in Nether rock. Four biomes assign open, closed
and shared lava placements. Basalt Deltas assigns the delta and
double-count closed streams. No selection depends on the names.

Reuse the checked count, square, height and biome placement chain.
Uniform height anchors use the signed source minimum. The actual
1.20.1 very-biased sampler draws k up to max, l up to k−1, then
a height up to l−1+inner. Verify both anchors, the nonempty first
range and max−2+inner before accepting that provider for springs.
Water, flowing fluids, unknown placement chains and heights outside
the source are unsupported by this adapter.

SpringFeature reads its origin and six immediate neighbors. A
successful placement writes the source and requests a normal
zero-delay fluid tick. The private region records that request in a
bit set on the write slot. Later replacement clears the bit. The
immutable contribution translates the bits into its column order,
including the direct encoding used after palette overflow. Count
the optional bit set against the existing cache budget. Only the
recipient publishes an update after checking the final host and
placing the source. Clipping or rejecting a write drops its tick.
A native proto chunk owns the pending tick. Fresh activation uses
D24 ordering and the save path retains execution order.

Under `connections/springs-503fd7b/`, the initial ownership test in
`red.log` detected the old version. All 113 focused tests in `focus.log`
passed after implementation. They include placement discovery across
the five Nether biomes, negative provider and fluid inputs, prior
owner records and overwritten ticks under both position encodings.

The two positive sector +10³⁰ frames matched full center snapshots in
`upper/selected-single.xml`. Both had 207 queued spring sources, 52
glowstone emitters and 184 lit faces. The independent reader
`CheckSprings.java` checked saved record CRCs, palettes, lights and
updates across nine FULL columns in each frame. Both had 1,857 still
sources with level 15 light. Each had a corresponding lava update
at normal priority. The ordered lists matched after translating the
column coordinates, including delays. The centers had zero delay
at first activation. By shutdown at LastUpdate 19 their serialized
delay was −11, giving a deadline of 8. The eight neighbors retained
unactivated zero-delay updates. See `readback.log`. The two dimensions
use different storage roots even though their generated terrain agrees.

The independent negative sector −10³⁰ writer and verifier in
`board/selected-{write,verify}.xml` selected 37 of 53 biome slots
across the checkerboard. Both processes recorded 194 springs with
matching still lava, level 15 light and ordered normal zero-delay
updates in the center chunk. The verifier had no target noise calls.
Both processes retained the 31 glowstone emitters, 114 lit faces,
four cross-boundary faces, 346 patch and 331 ore blocks. The live
inventory matched after eviction and restart, SHA-256
`169f5a13ebea29d3b4e3dd9ee9e226ad7764f2fd567c27c08cd1b93606089569`.
The 16 rejections in `board/matrix.md` still make the reader exit 2.
The three servers used two processors, a 448 MiB heap, 152 MiB
metaspace, 24 MiB direct limit and 32 MiB code cache. The lowest
guard sample was 3,567 MiB after slab.

`center.log` compares these new positive frames with D59
`glow-0c097cd/upperFinal/`. Storage keys within each dimension and
all saved section biome data matched. In each frame all 1,857 changed
blocks became lava. Their previous states were 1,825 netherrack,
six blackstone, four gravel, three magma, two gold and 17 quartz ore
blocks. The center difference was one quartz ore at local X 6, physical
Y −397, local Z 10. Spring and ore hosts compete in the new ordered
plan even though the existing ore keys and seeds remain identical.

The remapped JAR SHA-256 is
`88cd0336e2e7348ca0486e3074a15a00c1e3948b4b792f50211347ef00a98cef`.
All 42 intermediary tests in `production/launch.log` passed, as
did the 119 Python tests, palette and density mapping checks and the
individual M2, M4, M5, M6 and M8 checks. The 5.7.8 storage replay
`packaged-storage-58bsu5fl/` read 36 records in each of two restarts,
caught the missing region, and preserved 91 original and 93 copied
files. These are storage and selected packaged tests. The live
GameTests used development classes. Flow after actual activation,
other feature implementations, modpack compatibility, complete
performance validation and the combined Phase 5 gate remain open.

#### Repeat generation under both stored policies

Two further private servers ran the same pinned 0c097cd version of
`genUpperNetherFull` on this implementation. The first began with
D59 owner records and fresh terrain. The second had no prior owner
and selected D60. Both used 448 MiB heaps, a 136 MiB metaspace limit,
16 MiB direct limit, 24 MiB code cache, two processors, tier 1 JIT
and the D55 supervisor. The lowest guard sample was 3,523 MiB.

| Owner | Selected case s | Lifetime s | JVM CPU s | Peak RSS KiB | Input / output blocks |
|---|---:|---:|---:|---:|---:|
| D59 priorN | 15.146 | 102.358 | 98.71 | 676612 | 398776 / 85400 |
| D60 currentN | 17.491 | 107.246 | 105.94 | 679004 | 454776 / 85744 |

`PolicyReplay.java` checked each translated neighborhood against the
corresponding reference. The D59 run matched the 503fd7b development
fixture in `glow-0c097cd/upperFinal/` across all 18 FULL columns,
including section data, heightmaps, block ticks, block entities and
structures. No fluid updates appeared. D60 reproduced `upper/`
on the same fields with 1,857 updates per frame and the same ordered
fluid work. See `prior-policy.log` and `current-policy.log`.
`owner.py` retained the owner text on shutdown. CPU, peak RSS and
input/output are child process lifetime measurements via getrusage.
This single fixed-order comparison saw 15.5% more time in the selected
case, 7.3% more lifetime CPU and 2,392 KiB higher peak RSS. These
adverse observations require further profiling. They do not measure
per-request latency, p95 RSS or matched vanilla performance.

#### Natural flow after restart

The D60 restart fixture now requests native block ticking for the
center chunk only after comparing the complete saved queue. A
temporary radius-one ticket changes FULL level 33 to block-ticking
level 32 and registers the center with the simulation distance
tracker. The test waits for the ticking future. The server processes
the scheduled updates through its own fluid scheduler. The test
does not invoke a fluid callback, request an additional fluid tick,
or change any blocks. It releases its ticket on success or failure.

The isolated writer and verifier in
`connections/flow-3ca49c0/board/selected-{write,verify}.xml`
ran the boot case and `genRegisteredExtensionPatchFull` on development
classes. The verifier found the same 194 queued sources and two
interior sources with a single air outlet below or beside them.
After three polls, both outlets contained flowing lava with a
follow-up update in the world scheduler. Both source blocks remained
still lava. See `board-verify.log`. The two processes also matched
the five-world inventory, glowstone, patch, ore and foreign edit
checks. The lowest D55 guard sample was 3,530 MiB after slab.
This covers the first flow and follow-up scheduling in the negative
checkerboard fixture. Propagation across ownership boundaries, later
simulation, and saves after flow still need separate checks.

### Nether fire patches

D61 gives freshly enrolled Nether generators the owner line
`extension_v3 glowstone springs fire`. Prior owners keep their exact
recipe revision. The previous D60 and D59 revisions and older owners
without extensions must still open with unchanged bytes. A missing
part, mixed revision or incompatible packaged density is an error.

Inspect the registry assignment, not the placement name. The
1.20.1 `NetherPlacedFeatures` chain uses count, square, uniform height
and biome. `NetherConfiguredFeatures` supplies a random patch whose
nested placement filters for air and an exact substrate immediately
below. `ConfiguredFeatures.createBlockPredicate` uses a two-term
conjunction. The adapter verifies the native predicate classes,
offsets, singleton block lists, constant state provider and default
fire state. Direct references to the air block and Netherrack or soul
soil are required. The built-in assignment has up to five patches,
96 trials each, horizontal spread seven and vertical spread three
with four blocks of margin. Include the floor read when checking the
reachable band. Bound the combined attempts and the private 3×3
neighborhood. Other chains remain unresolved.

Keep `RandomPatchFeature`, `PlacedFeature.generateUnregistered` and
`SimpleBlockFeature` responsible for sampling, native survival checks
and writes. Keep native recipe order and the per-key random streams.
The region can write into air even when a recipient has no ore hosts.
An ordinary proto-chunk placement does not invoke the live
`FireBlock.onBlockAdded` callback. These placements introduce no
synthetic fire tick. The native FULL tests cover post-processing,
survival at inspection and light. Later spread, extinguishing, entity
contact and frame-crossing fire gameplay require separate evidence.

The original ownership test failed with the D60 marker in
`connections/placement-c683a78/red.log`. All 24 initial placement and
ownership checks passed after the change in `first.log`. In
`board/selected-{write,verify}.xml` the five-world inventory now
selects 42 of 53 checkerboard assignments. The three ordinary
and two soul fire assignments bind, with 11 other assignments still
unresolved. Both processes found 13 ordinary fires, 49 exposed faces,
31 glowstone emitters and 194 spring ticks. Both natural spring
outlets flowed on activation. No soul fire generated in that center.

In `currentUpper/selected-single.xml` the two translated upper Nether
centers matched complete snapshots, including 20 ordinary fires each
and 88 exposed air faces. Each also retained 52 glowstone blocks and
207 spring updates. The independent saved-record reader compared
18 FULL columns to `flow-3ca49c0/currentWeightTiming/`. Across
18,726,912 block positions the only changes were 152 air blocks
becoming fire in each frame, including 25 edge positions per frame.
The positions and states matched after translation, as did biome
palettes, structures, block entities and block ticks across revisions.
Six floor blocks per frame were subsequently changed by other writes
to gold ore, quartz ore or soul sand. A private placement condition
does not guarantee the identical floor material after all owners
publish. See `CheckFire.log`. The two frames retained 1,857 emitting
sources each, with identical translated fluid tick order and deadlines
in `CheckSprings.log`.

#### Foreign soul fire placement

The `unbound_test:valley/embers` fixed Nether fixture assigns a native
ore vein replacing Netherrack with soul soil before ordinary fire and
`unbound_test:blue_embers`. The last assignment reuses the stock
configured soul fire patch with a different placement key and count.
All three bound in order. The world generated the supporting blocks
itself. No test code placed a fire or supplied a floor at the probe.

After adding the fixture, the isolated six-world write and restart in
`serial/selected-{write,verify}.xml` found five soul fires on soul soil
and six ordinary fires, with 36 exposed faces, in sector +10³⁰. Three
of those soul fires were on the east edge. Both processes compared
positions, default states, emission, exposed-neighbor light and
placement survival. The second process loaded the saved section with
zero target noise calls. The negative checkerboard, natural spring
flow and existing foreign placement and edit checks also passed.
The complete inventory matched across eviction and restart. Each
world reported 293 graph nodes after adding the two fixture placements.

The isolated resource copy retained the six relevant dimension
definitions and the required UNBOUND Overworld bootstrap, with the
full feature and biome registry. The runner used one active CPU,
Serial GC, a 408 MiB heap and the unchanged D55 supervisor. The
lowest available-memory sample after slab was 3,276 MiB. This is
focused development evidence. The full P5.6 run, integrated clients,
stock soul-soil terrain and later gameplay still need verification.

#### Packaged fire discovery and remaining assignments

The production JAR in `connections/placement-c683a78/package/candidate.jar`
has SHA-256 `7eca4c88b4d5023ffcbda11ff10eaa8540bcb31f614e70e7590ee2effea93d8e`.
All 123 focused checks including the AMD GPU, 47 intermediary checks
on the production JAR and 119 Python tests passed in `final.log`,
`production/launch.log` and `python.log`. Both mapping checks passed.
The storage-only comparison with 5.7.8 in `packaged-storage-wy2g6i3e/`
verified 36 records twice, detected a missing region and preserved 91
original and 93 copy hashes.

The live inventory checker exited 2. See `inventory.md` for the eleven
missing assignments. Six mushroom assignments use a rarity filter and
either a height range or a heightmap. Others require weeping vines,
crimson fungi, crimson forest vegetation, basalt pillars and crimson
roots. The actual 1.20.1 weeping vine feature can descend 22 blocks
from its start, exceeding the 16-block writable halo. The pillar can
descend to a floor, with additional downward reads for its base.
Both require explicit cross-band handling before publishing writes.
The current adapter makes no general claim for other random patches.

### Nether mushroom patches

D62 gives fresh logical Nether owners the exact line
`extension_v4 glowstone springs fire mushrooms`. An existing owner keeps
its recipe version. The bootstrap test reopens the current marker,
D61, D60, D59, the original logical owner and the packaged legacy
density owner. Invalid mixtures must fail before rewriting the marker.
A separate discovery test compares the order and salts of every older
recipe in all five native Nether biomes.

The adapter recognizes structure, independently of the placed key.
Yarn 1.20.1 `VegetationConfiguredFeatures` and `ConfiguredFeatures`
create a random patch with a constant simple block child filtered by
air at zero offset. Only the default red and brown mushroom states
qualify. `VegetationPlacedFeatures` uses rarity, in-square, a uniform
range or motion-blocking heightmap, and biome filtering in that order.
The native modifiers, random patch and configured child execute in
the private owner. A single attempt can reach one neighboring column
in either horizontal direction. The vertical proof includes the floor
read below the lowest possible attempt and an origin one block above
the source's last row. Unsupported spreads, filters, work budgets,
outputs and height providers are rejected with reasons.

The native heightmap modifier skips an empty column. Its bottom is
the start of the source band. Its upper sample may be the first row
of the next band. The bounded scan sees earlier writes including
fluids and ignores the halo at both ends. A test replaces a high lava
source with a mushroom and checks the lower floor is selected again.
The ore height cache retains its original meaning.

`MushroomPlantBlock.canPlaceAt` checks tagged ground or light below
13 and an opaque full cube. `ChunkStatus.FEATURES` runs before
`INITIALIZE_LIGHT` and `LIGHT`. Missing block-light storage returns
zero. In a private no-sky owner only the approved child may read that
pre-light value. No physical light lookup can reach an unrelated live
column. Skylit placements remain unsupported. FULL lighting may later
reach 13 or higher near fire or lava. Record those cases separately
from survival in low light. A placement check alone cannot establish
subsequent random-tick or neighbor-update behavior.

#### Placement and independent restart

Evidence is under `build/gates/phase5/restart/requirements/connections/mushrooms-4d35497/`.
The owner regression failed against 4d35497 in `red.log`. All 29 targeted
cases passed after the changes in `green.log`.

The six-world registered patch replay used separate servers for
`direct/selected-write.xml` and `direct/selected-verify.xml`, one
active CPU, 408 MiB Serial GC heaps and the unchanged primary spawn
workload. The resource selection included the required Overworld
bootstrap and all registered features and biomes. No live fixture
or user save was opened. Both inventory hashes were
`0612a34f1094adecbcbdef6fd9463f62bc6ea6c2296a87526f5e7d0ce6fe0fcd`.

| Center in a remote frame | Red | Brown | Light ≥ 13 | Fire | Soul fire |
|---|---:|---:|---:|---:|---:|
| Checkerboard −10³⁰ | 7 | 1 | 0 | 13 | 0 |
| Embers +10³⁰ | 30 | 7 | 0 | 6 | 5 |

The foreign biome assigned `unbound_test:canopy_caps` (red,
motion-blocking) and `unbound_test:cavern_caps` (brown, uniform)
after the three existing assignments. Both used a rarity of one for
the fixture only. The checkerboard used the original vanilla recipes.
All 45 center locations, types and light levels matched on reopen,
with zero new target noise calls. The checkerboard still had 31
glowstone sources, four exposed cross-edge faces, and 194 queued
springs before activation. Two natural outlets flowed on activation.

The live inventory in `inventory.md` selects 48 of the 53 checkerboard
assignments. It exits 2 for five remaining gaps. Weeping vines, crimson
fungi, crimson forest vegetation, basalt pillars and crimson roots stay
visible. This fixture covers three source biomes. It cannot establish
general mod or dimension compatibility.

#### Translated upper Nether

`currentTerrain/selected-single.xml` exercised `genUpperNetherFull`
with both target stores initially absent. The 376 MiB Serial GC
diagnostic loaded the primary Overworld spawn from copied test-only
region, entity and POI files of the last D61 run. The target dimensions
were generated in this process using the AMD device. The same height
and light checks ran on both translated centers. Each gained two brown
mushrooms and retained 20 fires, 52 glowstone sources and 207 scheduled
springs. The selected test took 19.711 s. Different startup conditions
and new checks preclude attributing that timing to mushrooms alone.

The independent region reader compared both 3×3 neighborhoods to the
D61 output in `connections/patch-2165271/currentOptimized/`. See
`previousBuild.log` and `previousBuild-springs.log`. It found identical
storage keys, biomes, structure records, block entities and block
tick lists. Across 9,363,456 block positions in each frame the only
changes were 26 brown and 13 red mushrooms replacing air, including
16 edge positions. The translated coordinates, states and light levels
of all changes matched. All 1,857 still lava sources per frame retained
level 15 light and matching immediate updates.

The candidate in `package/candidate.jar` has SHA-256
`90e7fd300ad81714085902cdad7b6b5722d492c9506cf77393c2784dd8d960c0`.
All 52 packaged tests and 119 Python cases passed. Both mapping checks
and M2, M4, M5, M6 and M8 passed separately. The storage-only replay
of 5.7.8 in `build/gates/phase5/packaged-storage-fsh254oe/` matched 36
records on each of two launches, preserved 91 original and 93 copied
file hashes and detected a deliberately missing region.

The combined development suite in `wide.log` passed 128 cases with
a 216 MiB heap. It required the physical AMD Custom GPU 0405 for
terrain and base noise on all four profiles. Keep the incomplete
164 MiB run separate. P5.6, D34, D53, D57, P5.12 and the complete
Phase 5 gate still need validation on the integrated build.

#### Recipe revision replay on identical code

The one matched pair in `priorSmall-single.log` and
`currentSmall-single.log` used the same classes, observer, copied
primary spawn data and 344 MiB Serial GC heap. Only the first run
started with D61 markers in the two otherwise empty target dimensions.
Both D61 markers remained unchanged and the fresh targets selected D62.
The selected test took 18.978 s with D61 and 19.014 s with D62
(+36 ms, +0.19%). Total supervised elapsed time was 59.925 and
60.410 s, with combined user and system CPU of 63.274 and 63.099 s.
This single pair compares UNBOUND recipe revisions. It cannot establish
vanilla timing or resource parity.

`priorSmall-policy.log` matched the original D61 sections and ticks,
and `currentSmall-policy.log` matched the earlier 376 MiB D62 run.
Each comparison covered 18 FULL columns, 18,726,912 block positions,
heightmaps, structures, block entities, block ticks and 3,714 fluid
ticks in order, using absolute deadlines for already overdue updates.
`sameBuild.log` and `sameBuild-springs.log` independently confirmed
the same 39 mushroom changes per frame and matching spring checks.

### Nether ground and vegetation

D63 changes only fresh Nether extension owners. The new record is
`extension_v5 glowstone springs fire mushrooms flora`. D62 and earlier
owners keep their earlier column queries, ground and discovery.
The bootstrap regression checks valid and malformed owner records.
Every old recipe, salt and relative order is compared in all five
native biomes.

In the new extension, exposed Netherrack gets a single soil layer
in Soul Sand Valley and the corresponding nylium in Crimson Forest
or Warped Forest. This applies only where the existing extension biome
sampler actually supplies those biomes. The ordinary material sampler
still supplies three biomes. Fixed and checkerboard biome sources
can supply both forests. Other authored biomes keep their rock.
The rule preserves native bands and avoids unsupported claims about
the complete vanilla surface sequence, depth, gravel, soul sand,
wart variations or a custom surface implementation.

The same lattice and join formula determine exposure in the owned
chunk, private feature region and D63 column query. The latter aligns
to the chunk origin first. A uniform Netherrack cell needs proof of
solid coverage in the next cell before it can bypass the surface test.
In the fixed-biome test, four sources at both signs of sector 10¹⁰⁰
covered 1,048,576 positions and 3,004 exposed Netherrack floors below
the final row. Public blocks matched private geometry and column queries
throughout, including the last row. The independent expected floor
test uses the preceding revision's rock and the air block directly above.

The native patch uses a uniform height and a biome check at the
column origin. Adding an in-square shift would move it. The separate
forest implementation uses CountMultilayerPlacementModifier to scan
motion-blocking floors in the source band. Verified constant counts,
bounded spreads and a per-owner work limit precede native placement.
The native weighted provider still makes its draws. Every possible
output is checked before the provider runs, including rare outcomes.
Unknown providers, foreign outputs, invalid work budgets and footprints
beyond the horizontal and vertical write halo stay unsupported.

#### D63 checks and limitations

Evidence under `build/gates/phase5/restart/requirements/connections/roots-993da57/`.
The fresh marker failed on 993da57 (`red.log`). The candidate passed
41 development tests (`green.log`), 55 intermediary tests
(`production/launch.log`) and 119 Python tests (`python.log`).
`package/candidate.jar` has SHA-256
`aa19fbce7382f4056a491409c756f342649a0466072d6133412b592b1122c82b`.
The 5.7.8 storage-only replay in `packaged-storage-7sew_oke/` matched
36 records on both restarts, preserved 91 original and 93 copy hashes,
and detected a deliberately missing region.

The isolated `FloraReplay.java` diagnostic loaded vanilla block tags
and registered recipes. For each of 24 seeds it compared native
`PlacedFeature.generate` to the source-band placement loop over the
same synthetic stacked floors. It compared ordered positions, states,
write flags, depths and the next random draw. Every resulting plant
passed its native support check. See `trace2.log`.

| Native recipe | Writes | Outside the origin column |
|---|---:|---:|
| Crimson root patch | 217 | 152 |
| Crimson forest vegetation | 32,013 | 10,227 |
| Warped forest vegetation | 27,046 | 8,610 |
| Nether sprouts | 21,910 | 6,771 |

The live inventory remains at its last verified 48/53 under D62.
The new board test expects 50/53. That expectation, natural support
and persistence are unverified. D55 refused the full writer. Two
additional diagnostics with reduced primary spawn coverage ran out of
heap before exercising the Nether fixture. The diagnostic hook is absent
from the project and candidate JAR. Keep both the regular replay and
performance gates open. Weeping vines, huge crimson fungi and basalt
pillars remain unsupported. Stock forest biome selection, broader
surface parity and custom rules still require work.

### Nether basalt pillars

D64 adds the registered native basalt pillar to fresh Nether extension
owners. The selection requires the native implementation and default
configuration, an assigned key, a verified count provider, in-square
origins, a uniform in-band height range and the biome filter in order.
The actual placement key and stage still determine the random stream.
Previous owners keep their recipe sets, ordering and seeds. No existing
owner is rewritten.

The generator uses the native feature against private terrain. The shaft
can descend into the lower 16-block halo. Its height check terminates
an open descent. The four arms and the 7 by 7 footing reach at most
three blocks horizontally. The pinned 1.20.1 bytecode for
`BasaltPillarFeature.generate` at offsets 409–451 stops the footing
search after three downward steps, with one further support read.
The decompiled loop alone obscures that exit. Out-of-range reads see
air and writes stay in the private view. A recipe exceeding 65,536
potential writes per source column and band is reported as unsupported.
The bound counts five positions per possible shaft row plus four arms
and 49 footing cells per origin. Air recipients cannot use the empty
ore-section shortcut.

Evidence is under `build/gates/phase5/restart/requirements/connections/nether-9cb347c/`.

- The owner test initially found the D63 marker in `red.log`.
  `combined.log` passed 55 focused Fabric tests. The registered
  checkerboard used the generator's ordered distinct biome list. Of
  53 assignments the D62 plan selects 48, D63 selects 50 and D64
  selects 51. Both remaining gaps, weeping vines and huge crimson
  fungi, have recorded rejection reasons. The five individual Nether
  plans add a pillar only in soul sand valley.
- Across 16 controlled shafts, the native feature with an independent
  map and the private overlay agreed on the next random draw, final
  positions, original hosts and basalt states after freezing. The test
  observed 512 writes outside the source chunk and 450 below the source
  band. The counts can overlap. `mapped-final/vanilla.log` passed 68
  tests with the same counts in the intermediary namespace.
- The diagnostic mod uses the D63 candidate with the changed main
  classes remapped by Tiny Remapper. Test classes are in a separate
  archive. The storage reader in `intermediary/probe.jar` and the final
  diagnostic contain identical data for all 1,010 entries. In
  `build/gates/phase5/packaged-storage-j7bdyxgf/` the published 5.7.8
  fixture matched 36 records at both restarts. The 91 original and 93
  copied files retained their hashes. Removing the control's End region
  triggered the expected failure. This covers storage only.

The changed GameTests compiled. They compare translated shaft positions
against columns before decoration, recording vertical runs of three or
more basalt blocks that replaced air. The negative checkerboard requires
a nonempty list and the same list after restart without new target noise.
The last verified live inventory is still D62 at 48/53. D63 and D64
need standard server evidence. The host lacked the D55 headroom for
the normal spawn workload. Full release packaging, cross-owner
collisions, gameplay and matched performance remain open.

### Nether weeping vines

D65 selects the registered native weeping vine implementation with
default configuration and a bounded count, square, uniform source
height and biome filter. Earlier owners keep their existing recipes.
A start can sit six blocks below the origin and place 17 blocks
including the tip. Only this recipe extends the lower write limit
to 22 blocks. The existing geometry margin covers the extra rows.

A separate bit marks native strand writes through both palette and
direct encoding. Wart blocks retain normal placement rules. Before
writing a strand, check every visible host, visible support and earlier
claims including the hidden tip or support. Reject strands crossing
into the native-only band. Keep the original tip age when clipping.
An earlier proposal reserves its cells even if it lost a conflict.
This conservative rule can suppress a later strand. It avoids deciding
ownership from the visible part alone. A recipient with vine writes
uses a temporary bitset of 256 bits per row plus 33 rows for claims,
about 49 KiB at height 1,536 before object overhead.

Evidence under `build/gates/phase5/restart/requirements/connections/vines-eda05cb/`:

- `red.log` caught the old owner and missing recipe. Registry checks
  select 48, 50, 51 and 52 of 53 checkerboard assignments for D62
  through D65 respectively. D65 still reports `minecraft:crimson_fungi`.
- `intermediary/vanilla.log` passed 87 tests with a remapped diagnostic
  build and separate tests. Across 256 controlled seeds, the native
  feature on an independent map and the private write, freeze and
  publication path agreed on positions, states and the next random
  draw. Of 4,589 tips, 3,155 crossed a horizontal owner boundary.
  The deepest reached 22 rows below the origin. Other tests cover
  sliced conflicts, native seams and palette overflow.
- `build/gates/phase5/packaged-storage-0yj2i0u_/verified.json` records
  36 published 5.7.8 records on each of two reader restarts. All 91
  original and 93 copied files kept their hashes. The missing End
  region was detected. This covers storage only.

The GameTests compiled in `game-build.log`. The last live inventory
remains D62 at 48/53. Standard server runs for D63–D65, translated
FULL comparisons and restart checks of natural placements remain open.
Also outstanding are foreign features rewriting a strand in the same
owner, live cross-owner conflicts, release packaging and performance
including the memory cost of the extra claims.

### Nether huge fungi

D66 selects the registered natural huge fungus implementation in fresh
Nether plans. Older markers retain their exact selection. Both natural
forest variants use the native layer search with the source-band height
and the biome filter. The check uses implementation and configuration,
so a foreign placement key can use the same path and its own seed.

The vanilla height test compares candidate Y plus height plus one with
the generator's height. In a zero-based source this keeps the tallest
cap inside the band even when the stem doubles to 26. A thick stem
extends one cell horizontally. A cap can reach four cells from the
center, and a crimson cap can emit up to 11 descending vine cells.
These fit the existing private neighborhood. The adapter reports
nonzero source bottoms, planted mode, different base or output states,
unverified replacement predicates, tag-backed or oversized replacement
lists and unsupported layer counts or placement graphs. Only direct
matching-block lists at zero offset with at most 128 entries and at
most 1,024 layer probes per recipe per band are certified here.

Native stems may replace a weeping vine. Keep the working overlay
identical for later reads and random draws. When the owner freezes,
omit remaining fragments of a cut strand and preserve subsequent
writes over them. This deliberately avoids publishing an orphan. The
untouched-strand comparison and this conflict rule are separate tests.

Evidence under `build/gates/phase5/restart/requirements/connections/fungi-dd9aefb/`:

- `red/mapped.log` reproduced a stem replacing a tip with all 16 body
  blocks still pending. `strand/mapped.log` passed 14 tests including
  cuts at each of 17 positions, preserving both adjacent strands.
- `native/mapped.log` passed 15 tests on the remapped Minecraft and
  UNBOUND classes without Fabric hooks. Across 256 seeds per variant
  the actual native generator on independent map storage and on the
  private overlay matched final block positions, states and next random
  draw. This includes wrong-floor and near-ceiling controls. Both
  variants reached height 26. Crimson produced 21,341 writes including
  12,587 outside the source column, 559 lights and 527 vine tips.
  Warped produced 19,090 writes including 11,012 outside the column,
  562 lights and zero vine tips. These controlled origins bypass layer
  discovery and do not measure live biome frequencies.
- `fabric/registration.log` passed all 50 tests in six suites through
  Fabric's intermediary server loader. This interpreted diagnostic
  overlays the D66 main classes on the D65 probe with a separate test
  archive. Both native write counts repeated. The three-biome board
  binds 53 of 53 assignments. The five single-biome plans add huge
  fungi only in the two forests. The ownership test reopens the current
  marker and all older versions and rejects malformed combinations.
- `build/gates/phase5/packaged-storage-ltcm_fd3/verified.json` matched
  36 records from 5.7.8 in each of two reader processes. All 91 original
  and 93 copied hashes were stable. Withholding an End region triggered
  the expected failure. This proves storage compatibility for that
  fixture only. The expanded P5.6 selector requires the new fungus
  and contribution tests. All 119 Python tests passed in `python.log`.

`game-final-build.log` confirms compilation of the live fixtures.
The checkerboard requires rooted stems, exposed shroomlight with
emission 15 and adjacent air at 14, and saved positions on restart.
The translated upper Nether pair compares relative stem, cap, light
and exposed-face lists. These server tests have yet to run. D62 at
48/53 remains the last verified live checkerboard inventory.

The checkerboard omits warped forest and basalt deltas. The vanilla
baseline also lists twisting vines, delta features, both sizes of
basalt column and basalt and blackstone blobs outside this fixture.
These need additional adapters and live evidence. Other open items
include naturally generated warped growth, cap and stem collisions
between owners, foreign placements that recreate air in previously
written cells, full release packaging and matched performance.

### Basalt Deltas

D67 uses vanilla's delta, basalt column and netherrack replacement
implementations. Both sizes of column and both replacement rocks
share the same implementation checks. A key selects the seed stream.
The configured feature, block states, providers and placement chain
determine eligibility. Earlier Nether owners keep their existing plans.

The layer modifier samples the source band including earlier private
writes. The column and replacement searches use its original height
limits. This prevents a descending blob search from starting another
shape at the bottom of a neighboring band. The resulting writes can
cross the boundary. From an in-square origin the column center can
move eight cells and the reach adds three more. A vertical search moves
at most five cells before adding at most ten rows above its start.
The replacement radius is at most twelve. Pool reach includes both
the Manhattan disk and the rim shift. All fit in one horizontal neighbor
and the existing vertical halo. The validator bounds work per recipe
before accepting a provider and rejects unverified states or graphs.

The private overlay carries a separate bit for delta lava and magma.
A replacement clears it. Both palette encodings transfer it to the
recipient, including writes that cross an edge. Charge its capacity to
the owner cache. After the original host matches, mark the surviving
magma for post-processing at the actual recipient position. Vanilla
does not schedule a spring update for the pool. The GameTest-only
hook records those accepted writes during synchronous private replay.
Compare their states to lit FULL terrain, require no spring tick on
pool lava, and require exactly one saved update for every other lava
source. The three-biome checkerboard continues to require a spring
update for every source. The new hook never ships.

Evidence under `build/gates/phase5/restart/requirements/connections/deltas-dc55000/`:

- `compact/native.log` passed 17 tests with the intermediary game.
  Each of the five native placements ran at 64 controlled origins
  with an independent map and with the private overlay. The following
  final states, original hosts, coordinates and next random draws
  matched. Counts across horizontal and vertical edges can overlap.

| Native placement | Changes | Outside column | Below source | Above source |
|---|---:|---:|---:|---:|
| Delta | 4,505 | 3,064 | 0 | 0 |
| Small basalt columns | 3,526 | 2,264 | 0 | 555 |
| Large basalt columns | 42,864 | 30,239 | 0 | 9,750 |
| Basalt blobs | 24,488 | 15,762 | 447 | 5,043 |
| Blackstone blobs | 24,488 | 15,762 | 447 | 5,043 |

- The pool cases contained 669 rims and 3,836 lava sources. A real
  ProtoChunk at negative X and negative test Y recorded the rim once
  and no spring tick for adjacent pool lava. The scatter test checks
  overwritten cells and distinguishes equal lava states from different
  features across the direct encoding fallback.
- `game-build.log` compiled the live fixture. Fabric loaded all 13
  placement access targets and applied the test-only replay injection
  to `NetherDeltas` in `fabric/exported.log`. `python.log` passed 119
  tests after adding the placement suite to P5.6.
- `fabric/access.log` passed 21 tests including the five-biome
  inventory. D67 selected 90 of 91 assignments. The only remaining
  omission was `minecraft:twisting_vines` in warped forest. The
  original three-biome board still selects all 53. For RAM reasons,
  this diagnostic used two processes. Fabric exported the transformed
  placement classes and accessor interfaces in the first process.
  The second loaded these ahead of the intermediary game and ran the
  real registry bootstrap and UNBOUND discovery with JUnit. This does
  not cover unrelated Fabric transformations or a running server.
- `intent.log` passed four ownership tests including an interruption
  after the fresh v9 intent, each previous revision, and rejection
  of a changed marker on late region, entity and POI opens. The larger
  automatic-dimension suite compiled but D55 declined its launch.
- In `build/gates/phase5/packaged-storage-9dwig0b5/` two restarts
  each recovered 36 records written by the published 5.7.8 mod.
  All 91 source and 93 copied hashes held. The withheld End region
  triggered the expected failure. This reader was a diagnostic overlay
  on the previous candidate. The replay covers storage only.

These checks leave live frequency, lighting, actual spring ticks,
pool integrity across competing owners, structure interactions,
translated FULL terrain, restart, release packaging and performance
open. This also leaves ordinary stock extension selection at three
biomes. An inventory of five biomes does not make the two forests
appear in those worlds. Verify actual biome selection independently.

## Nether twisting vines

D68 adds a candidate for the one unselected warped forest assignment
in the D67 five-biome inventory. The fresh v10 marker keeps v9 and
earlier saves on their own recipe sets. The placement policy checks
the feature and configuration type, count, square, source range and
biome filter. It bounds the horizontal spread to one neighbor, the
floor searches to 524,288 source rows and writes to 65,536 cells per
placement stream. Unverified graphs require a reported rejection.

In 1.20.1 the registered configuration uses width 8, spread height 4
and maximum height 8. The native implementation steps down before the
first height check. A floor at the highest source row can start a
strand at the first row above the source. Doubling height can reach
the sixteenth row above the source. The private region exposes source
limits for that search while retaining the full write halo. The same
recipient handles all rows. The state identifies growth direction.
Before publishing, check the terminal state, order, competing claims
including hidden rows, terrain endpoints, visible support and hosts.
A later cut retires the strand without inventing a tip.

Evidence in `build/gates/phase5/restart/requirements/connections/twisting-0629731/`

- The changed production classes, tests and GameTest compiled against
  the named development classpath. The production changes and focused
  test remapped to intermediary. These are incremental diagnostics.
- `intent.log` passed four ownership tests spanning interrupted intent,
  old markers and changed late opens. `python.log` passed 119 checks,
  including the P5.6 selector that failed in `gate-red.log`.
- `geometry/Probe.java` ran the ordered writes, immutable contributions
  and publisher with stand-in block identities. D67 failed to tag rising
  strands in `baseline.log`. Both directions passed 4,148 slice and claim
  checks and 289 cuts in `probe.log`. This isolates strand handling.
- D55 declined the first native jobs. The 60 MiB JVM exhausted heap
  during Minecraft bootstrap in `fabric/rising.log`. The new native
  comparison, real registry inventory, live FULL chunks, save replay
  and performance remain unverified. P5.12 still reports TODO.

Standard Nether extensions still choose among three biomes.
`VerticalTerrainGeneration.biome` and `oreBiomes` both omit the forests.
`NetherFloors.surface` selects valley soil or the original host for this
path. Nylium is currently selected only for authored forest biomes.
Update biome storage, lookup, private placement geometry and exposed
surfaces together under a new saved policy. Check both signs of remote
Y and compare translated quarts and restart before claiming coverage.

## Standard Nether climate

D69 targets the two forests missing in the standard extensions.
Older owners through v10 keep their original rules. Fresh Nether owners
record the v11 extension policy. Fixed and checkerboard declarations
still control their own biome selection. The native stratum is unchanged.

For the standard Nether preset the candidate reads the ordered entries
of the decoded multi-noise source. Feature selection uses the unique
registered biome keys in that order. The new temperature and humidity
channels sample two independently salted 128-block noise fields from
the existing exact terrain tile identities and blend weights. Each
four-block biome cell samples at its origin. The noise inputs are bounded
local offsets. The climate values are floats for the vanilla noise
point API. Logical coordinates remain exact.

The native linear lookup takes the first equal-distance entry in source
order. That avoids carrying the search tree's previous best leaf across
worker queries. Biome-only palettes, terrain palettes, runtime lookups,
private geometry and exposed netherrack use the same selection. Only an
exposed netherrack face can change to nylium or valley soil. The terrain
density and material channels keep their earlier seeds.

The v11 standard path requires the registered Nether parameter list
with keyed entries. A source needing a nonzero additional channel, an
unregistered biome or a different unadapted parameter list requires a
separate adapter. Resolve the generator against the recorded revision
before writing a fresh marker or setting up the storage layout.

Evidence in `build/gates/phase5/restart/requirements/connections/forests-28df462/`

- `pure.log` passed ten terrain tests. 1,008 independently translated
  temperature and humidity pairs agreed across both coordinate identity
  formats, positive and negative symbolic corners, seams and interiors.
  Both samples use the same noise implementation. This is coordinate
  consistency evidence only.
- `intent.log` passed five storage tests including a deliberately
  rejected plan, a subsequent v10 reopen, interrupted v11 setup and
  late reader checks. The tests exercise the resolution callback
  without constructing the Minecraft climate source.
- `gate-red.log` showed the missing P5.6 suite requirements.
  `reports.log` passed 35 runner tests after adding them.
- The new interpolation test compares the registered preset, both
  signs of remote Y, palette reads, runtime queries, private terrain,
  chunk writes and columns. The translated FULL fixture checks all
  91 assignments and every center quart in each frame. Neither result
  has been established. Fabric hook application, actual forest coverage,
  survival, placement, lighting, persistence and performance remain open.
- D55 declined the integrated compiler and the gate jobs. Only the
  terrain and storage subsets compiled. The class-only development
  dependencies under `named/` are disposable and remain available for
  the next incremental compile. No new gate result or JAR was published.

## Translated Nether inventory

P5.6 now requires a separate comparison of live placement assignments.
The `genUpperNetherFull` GameTest exports both standard Nether plans
to `nether-extension-inventory.json` in the disposable world. The runner
rejects this file if it already exists after the write lifetime. On
successful verification it copies the raw reports beside the archived
XML. The `nether-inventory` check requires the successful test in the
verification XML from that invocation.

The reference is `src/test/resources/golden/vanilla-features-1.20.1.tsv`.
Invert the incoming biome references to recover every expected slot.
Check the five source biomes in preset order, exact generation step
and zero-based position, placement key, configured feature, native
type, ordered modifiers and seed. Each placement at one stage must
use one recipe throughout the plan, with no aliasing to another
placement. Require both named dimensions, 91 selected slots each,
and identical node lists and assignment records. This reference is
specific to the vanilla test dimensions. A modded biome needs its
own reference. These checks do not attest to generated block counts,
lighting, persistence, climate distribution or resource cost.

Evidence in `build/gates/phase5/restart/requirements/connections/verification-8976515/`

- `pair-tests.log` passed six Python tests. Synthetic mutations covered
  missing, duplicated, swapped and reseeded slots, different native
  metadata, a missing frame and a permutation of recipe numbers.
- `d62.log` compared the earlier three-biome live control in
  `mushrooms-4d35497/direct/runtime/world/extension-inventory.json`.
  All 53 registered positions matched the independent ledger. Strict
  selection correctly rejected the five then-unbound assignments.
  Neither that archive nor a synthetic pair can satisfy the live gate.

## Integrated Nether checks at 91abd9d

Evidence under `build/gates/phase5/restart/requirements/connections/resume-91abd9d/`.
D55 admitted the sequential reruns after the earlier low-memory stop.

- `registry.log` matched 91 positions and 37 distinct placements in each
  vanilla JAR against the reference. The control moved the same warped
  forest slot in both frames and failed as expected. This checks the
  reference independently of agreement between the two frames.
- `python.log` passed all 123 runner tests. `build.log` and `count.log`
  record 1,147 Java tests across 227 suites with no skips or failures.
  The build compiled GameTests and required GPU execution on RADV
  VANGOGH. It checked 1,008 climate translations, the five-biome
  interpolation fixture with 3,004 exposed floors, and twisting vines
  with 9,501 changes including 6,853 edge changes.
- `storage.log` points to `build/gates/phase5/packaged-storage-bog3jpya/`.
  The new JAR (SHA-256
  `1481d93b97d93939a9c1e067f4d36148f29e30c82bb52ea21cf30fadd2c879ea`)
  read 36 prerelease records per restart twice and detected the missing
  region control. All 91 original and 93 copied files retained their
  hashes. This covers storage readers only.
- `meta.log` passed M2, M4, M5, M6 and M8 individually. `p512.log`
  still reports TODO. The above checks cannot establish live placement
  selection, cross-mod compatibility, save migration or vanilla parity.

## Nether plant support

The v11 checkerboard produced a plant over a basalt floor even though
the native feature had validated its own private terrain. At the merge,
the plant and its floor occupy different cells. Comparing just the
original block at the plant's position cannot detect a changed floor.

D70 uses `extension_v12 glowstone springs fire mushrooms flora pillars vines fungi deltas twisting forests support`
only on fresh Nether owners. The generator still runs the native
features with the same seeds and private reads. For a recipient with
roots, forest vegetation or fire, index only the proposed dependent
cells. Inspect the nine source columns of each contributing band
in publication order. The first change to each floor wins because
the proposals start from the same immutable terrain. The sparse
index lives for one recipient. The lowest visible plant can have its
floor one row below the view. Include the owner of that row even in a
plan without vines. The larger vine halo already includes it.

If the floor changes, check the winning replacement with the native
ground rules for roots, sprouts and small fungi. Keep both fire patch
predicates intact. Ordinary fire requires Netherrack and soul fire
requires soul soil, including soil placed by a vein. Never restore a lost
floor over a pillar. Keep the earlier owners' original arbitration
even if their terrain contains a detached plant. No saved chunk or
player edit is rewritten. This covers the registered small plants
and both kinds of fire on these extension floors. It does not certify arbitrary
modded predicates, subsequent fluid flow or every support dependency.

Evidence in `build/gates/phase5/restart/requirements/connections/ground-1276d3b/`

- `red.log` failed the fresh marker assertion. `paired/` passed
  the original plant regression across restart and exposed the
  separate fire failure. `fire/archived.xml` identifies the floor as
  still lava. `fire-red.log` reproduced it with two competing writes.
- `units.log` failed the new nylium case without loaded tags. The
  fixture now binds and restores the nylium tag. `units2.log` and
  `units2-xml/` passed 106 cases across 15 suites. These include the
  order of competing soil and lava writes, plants above an invisible
  floor at three band offsets, both v11 and v12 registered climate
  lookups, every existing owner revision and interrupted setup.
- `replay/` archived two executed cases for the write and three for
  verification, including the boot harness in each. The nine checkerboard
  columns retained 431 roots, 49 small fungi and three basalt shafts.
  Two of two outlets flowed on activation. The fixed biome retained
  six ordinary fires and five soul fires. `replay-launch/verify-console.log`
  shows all five standard biomes in both translated centers. The paired
  scans agreed on 448 roots, 44 small fungi, one ordinary fire and nine
  soul fires. The delta replay accepted 235 writes and each center had
  149 spring ticks. `ledger.log` independently checked all 91 assignments
  against the ledger and their counterparts in the second frame.
  This selected replay does not complete P5.6 or P5.12. CPU, RSS and
  disk comparisons after this change are pending.

### Nether pair 12

At 9771ac2, `python3 scripts/gate.py 5 --only P5.6` failed in
`build/gates/phase5/run-4pyfty91/`. The remap check and required JUnit
suites passed. Excluding the 125 and 103 skipped selectors from the two
129-entry reports, the writer passed 4/4 and the reader passed 25/26
(including boot). The sole failure was `allDimensionsBaseline` in the
Nether. Pair 12 is a selection ordinal, not the execution count. The
last progress message was 150/1000. This run cannot certify the End
sequence or occupied checksums.

In the launch's `runtime/generation-diffs/3908429419/{a,b}.snbt` the
first and only differing character is byte 10881 (one-based). Section
−9, BlockLight byte 1927 (zero-based), low nibble differs 0 vs 1. This
is local X 14, Z 0 at Y −129 in the external light layer below the
−128 floor. The nine retained FULL chunks on each side were light-on.
Re-reading the captured BlockLight arrays across those neighborhoods
found the same single difference in the center. This isolates the
observed data. Both north neighbors carry level 2 at local X 14, Z 15
at the same Y. The cause is still open. Keep both full serialized light arrays
in the comparison and track the north donor and lower halo across
retirement and restore.

### Primary save creation

D71 follows both startup calls to the two-argument
`LevelStorage.Session.backupLevelDataFile`. The integrated client and
dedicated server write metadata before constructing the world. The
Overworld shares that root with the lock, datapacks and player data.
An empty-directory check after publication therefore missed compatible
new primary generators. The three-argument normal save is independent.

The session checks the uninitialized properties and root before writing.
Only a regular lock and optional local datapacks directory are expected.
The same session records the published file and hands its evidence to
the primary world once. Check lock and metadata file keys, sizes and
modification times, reject links and unexpected entries, and allow an
empty player directory from the save handler. Verify again before writing
ownership. A previously recorded owner must still match the complete
policy before interrupted identity setup can resume. Paths without
session evidence retain the original freshness check.

In `build/gates/phase5/restart/requirements/connections/primary-9771ac2/`,
`red.xml` retained native noise in the fresh compatible case. The six
suites in `green-xml/` passed 57 tests. The regression uses real session
locking, metadata replacement, save-handler creation and reopening with a
minimal metadata payload and an already tall, registered noise dimension.
It verifies the owner, coordinate identity and section layout. Existing
metadata, initialized properties, unrelated saves, swapped properties,
unexpected files, player content, native region directories, symlinks and
altered metadata did not authorize enrollment.

This does not supply spawn, portal or dragon hand-off for the bundled
presets. Full live primary gameplay, dedicated startup, crash injection,
storage migration and performance validation remain open.

The private Sodium/Iris replay in `package-6sufcgw2/rendered.log` used
production JAR SHA-256
`5eb28d3306f17ae09512bf1806e2f3cfdd9f37ec4943bda866487cf722a28bde`.
The first primary open reported the bundled startup generator. The
second open correctly required migration of the now existing native
root. Nether and End still lacked a matching logical window. Gameplay
in the separate UNBOUND dimensions preserved all 70,164 characters on
F3+C after restart, rejected stale confirmation and accepted a new paste.
Both integrated server lifetimes saved and stopped. The private client
sampled 1,706,472 KiB peak RSS. This was a correctness check, outside the
matched performance matrix and the human review.

### Extension boundary light

The retained north neighbor in pair 12 supplied level 2 at Y −129.
Four native-provider regressions put a glowstone block in a solid floor
or ceiling, 13 blocks north of the witness. The only path to the witness
crosses the light-only layer outside the build range. Vanilla gives 1 at
the witness. Replacing the target's array with a fresh extension or saved
dark array left 0 after UNBOUND reconciliation, despite the surviving 2
across the edge. See `connections/halo-bb6349a/red.xml` under
`build/gates/phase5/restart/requirements/`. This reproduces the mechanism
and values without assuming the original emitter was glowstone.

The previous scan excluded both vertical light layers unconditionally.
Capture the generator and frame's boundary decision before the native
lighting task is queued. For each initialized vanilla column, include
positive light in outer extension padding in the same native update
queues as the rest of the column. This also applies when a saved-light
certificate stops being reusable. No layer is assigned a constant result.
Keep hidden source geometry, the projected native light layers and paged
boundary geometry authoritative. The Nether feature band extends to
256 even though its density generator stops at 128.

The test checks the full 2,048-byte target layer against the native
solve, then removes the emitter and requires darkness. The fresh case
flushes a batch after leaving the submitting context. The saved case
dispatches a captured task. A separate regression checks hidden sources
under a different consuming context. P5.6 now also requires the canonical
lighting, window and saved-light suites. Performance needs a new
comparison on both fresh generation and reload.

The 16 required suites passed 119 cases with no skips after the repair
(`halo-bb6349a/gate-xml/`). All 124 Python tests passed. The rebuilt
production artifact has SHA-256
`ab2ece738316ecb0bda7c443b2b994c8af0fdd844b16581619209fa5fa051a6d`.

At 2287b29 the complete P5.6 replay in `run-a46qcu1i/` passed both
server lifetimes. Of 129 listed selectors per JVM, 125 and 103 were
filtered respectively, leaving 4 writer and 26 reader cases including
boot. The original order of all 1,000 Nether pairs now passed, as did
1,000 End pairs, both 32×32 occupied shift and return comparisons
(three 1,024-cell passes per dimension), and the translated Nether
inventory with all 91 assignments. D55 sampled at least 7,681 MiB after
slab adjustment. `connections/halo-bb6349a/full.log` records the
single-check summary.

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

### Primary noise spawn

The creation guard and generator selection are independent. Before D72
a stock-height fixed plains Overworld stayed on native noise even after
a verified initial metadata write. The earlier primary fixture supplied
a type that had already been expanded. D72 lets eligible ordinary noise
primaries request their own registered window. The original dimension
key and the native properties remain in place. Record both source and
effective type. Reject mismatched policy before opening any store.

Yarn 1.20.1 `MinecraftServer.createWorlds` and `setupSpawn` (362–447)
write the first spawn directly to the primary properties. Reconcile it
with the exact spawn after the search and optional bonus chest. The
normal `ServerWorld.setSpawnPos` hook cannot observe these writes.
`prepareStartRegion` (460–487) installs a START ticket and waits for
441 chunks. Capture its actual manager, type, position, radius and key,
then release it only after vanilla preparation including forced chunks.
The ticket would otherwise retain the old physical frame. Leave native
primaries untouched. Keep native Normal as the rendered benchmark's
staging world through the existing test-only adapter hook. Check that
staging separately when rerunning P5.8.

The session and spawn suites in
`build/gates/phase5/restart/requirements/connections/primary-c375539/`
record the original failure in `red.xml` and 47 passing cases in
`units-xml/`. The new fixture checks the original 384-block type,
the 4,064-block runtime type, root owner, region route, incompatible
reopen and matching reopen. All 127 Python tests passed in `python.log`.

The private integrated replay in `package-_5v2pwd7/` used Sodium 0.5.13
and Iris 1.7.6 with production JAR SHA-256
`6c5a518d7cf42534f660df95ba8f2b3e03188df0f89cb5bc79e5b1c98173dc84`.
The helper installs the original Normal multi-noise generator and settings
in the primary slot via the vanilla holder API. It does not replace the
generator after creation or override the production adapter. Use
`scripts/clipboard/stage.gradle` and `stage.py` as for the private clipboard
run, then `python3 scripts/clipboard/rendered.py --primary FRESH_PACKAGE_DIRECTORY`.
Require two enrollments, joins and complete saves in order.

The server and client agreed on a 4,064-block `minecraft:overworld`.
After survival entry the test used spectator travel to
`1000000000037.625 345.5 -1000000000019.125`. An emerald block rendered
under the player, persisted through shutdown and rendered again. The saved
logical spawn remained outside the remote window. The exact HUD, player
position and spawn survived reopen and the return to the starting position.
Both shifts finished. See `rendered.log`, `launch.json`, `primary-result.txt`
and `primary-c375539/trial.log`. Sampled peak RSS was 2,289,420 KiB. The
minimum D55 sample after slab was 6,470 MiB. Preparation took 88,728 ms
and 79,559 ms. Restart reported a 3,306 ms backlog. This private 2/5
software-rendered diagnostic also logged offline authentication, narrator,
icon and missing pack errors. D34, D53 and D57 still require measured runs.

Remaining work includes startup at an unprojectable spawn, independent
new arrivals, death and respawn, automatic bundled preset ownership,
portal and dragon controllers, dedicated servers, other generators,
migration and performance. Both native Nether and End remained bounded
in this replay. The bundled preset still has a separate bootstrap generator.

### Native Nether pair

Vanilla 1.20.1 constructs the Overworld before its other dimensions
(`MinecraftServer.createWorlds`, 362–409). Remember the save properties
on the session only after the primary storage selection succeeds. Clear
that reference before opening another primary and when the session closes.
Expanding the stock Nether requires both this reference and the usual
generator, type, ownership and freshness checks. An existing enrolled
Nether cannot be reopened as native when the primary is unavailable.
Use the actual `DIM-1` directory from `DimensionType.getSaveDirectory`.

For a logical source, distinguish the two world keys chosen by
`Entity.tickPortal` (2729–2755) from the earlier bundled portal graph.
Check the destination instance, logical mode and relative dimension scales
before using exact 8-to-1 scaling. The dimension type scale factors are
metadata. No logical coordinate becomes a floating point value. Retain
the native keys through the search, arrival safety checks, travel journal
and remembered Nether entry. A foreign world's generator still does not
specify a portal graph.

The registered-window test failed on bounded noise in `nether-red.xml`.
Seven focused suites passed 55 cases in `pair-xml/`. The tests cover
all three storage paths, session isolation, reopening with and without
an enrolled primary and an untouched native region. See
`build/gates/phase5/restart/requirements/connections/primary-c375539/`.
A separate receipt test rejects missing, reordered or substituted
enrollments and travel markers. All 127 Python tests passed.

The private `--primary` replay now continues the D72 procedure through
a prepared Nether round trip after the remote restart. Production JAR
SHA-256 `ff351a2ba5cf7375188d06a26ef26d5ad97e0b2a7c342029c11248bab1fcf7ab`
passed in `package-jrlcewvf/`. The client and server observed both
4,064-block native worlds. Both server lifetimes opened logical
Overworld and Nether stores. The second lifetime verified the original
emerald block, then replaced that test area with a dry linked portal
aperture. Both portals were created with the native frame API. The
helper called the actual player's `moveToWorld` in each direction.

| Dimension | Exact X | Exact Y | Exact Z |
|---|---:|---:|---:|
| minecraft:overworld | 1000000000037.625 | 345.5 | −1000000000019.125 |
| minecraft:the_nether | 125000000004.703125 | 345.5 | −125000000002.390625 |
| minecraft:overworld | 1000000000037.625 | 345.5 | −1000000000019.125 |

The expected decimals are independent of the portal conversion helper.
The server retained the exact entry anchor in the Nether and cleared it
on return. The HUD and player agreed on both sides. The final Overworld
shift restored the starting position and the projected spawn. Both
shutdowns completed. The test uses spectator travel and prepared apertures.
It leaves walking, ignition, cold discovery, vehicles, independent
players, unsupported scales and the native dragon controller open.
The native End remained bounded. The original bundled graph is separate.

See `rendered.log`, `primary-result.txt`, `launch.json` and
`primary-c375539/pair.log`. Sampled peak RSS was 2,323,272 KiB and
the minimum D55 sample after slab was 6,210 MiB. Spawn preparation
took 87,684 and 82,454 ms. The server reported backlogs of 3,123 and
3,245 ms. Offline authentication, pack, icon and narrator diagnostics
persisted. These are isolated correctness observations with no paired
vanilla comparison. P5.8 and P5.12 remain open.

The final 55-case replay (`recheck-xml/`) also exercised mismatched
properties on the same session. P5.4 passed in `run-w2q8ocpu/` using
the same production sources. The filtered reports contain one writer,
seven verifier methods and a boot per lifetime. Both passenger recovery
faults matched their intended boundaries. This regression covers the
existing portal graph and dedicated test dimensions independently of
the native-key integrated replay. Minimum D55 sample after slab was
7,015 MiB. See `primary-c375539/pair-gate.log`.

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

## Native End arena

D74 applies the primary session and properties check to the short
native End as well as the Nether. The runtime type keeps the authored
type object as its source. For `minecraft:the_end` the dragon controller
requires either the actual End type key or that exact registry object
as its source. End-like terrain or visual effects alone confer no
authority. Vanilla's constructor checks the key before creating its
controller. The replacement window has a different key.

The native controller lives at logical zero. While moving away, clear
its players and DRAGON ticket, detach the controller and publish a copy
of the gateway order to the save properties. Preserve the in-memory
controller on same-session returns. After a dormant restart, instantiate
it from level.dat only when the origin becomes active. The bundled
`unbound:the_end` controller keeps its dimension-local
`unbound_dragon_fight` record. Route the write in `ServerWorld.saveLevel`
before the persistent-state flush. Leave unrelated worlds alone.
The vanilla `EnderDragonFight.toData()` snapshot sets `isRespawning`
to false. A saved gateway list proves neither mid-ritual recovery nor
live dragon continuity. Previously mixed records have no reliable
provenance and are never automatically rewritten as a repair.

The two native endpoints retain their registry keys. The player enters
at (100, 49, 0) over obsidian. The credits branch resolves the matching
Overworld and waits for the client's respawn request. Non-player entry
keeps native platform creation. This requires separate entity tests.

Evidence under `build/gates/phase5/restart/requirements/connections/end-ebd07e2/`
includes the failing stock-height enrollment (`red.xml`), 56 passing
focused Java cases (`green-xml/`) and 127 Python tests (`python.log`).
The paired fixtures check all three stores, source identity, unrelated
sessions, different properties, owner reopen and untouched native
regions. The expanded receipt check requires both native secondary
worlds in each lifetime, independently of registration order.

`build/gates/phase5/package-ez2iy28g/` ran the production JAR with
SHA-256 `c98592e4b7478f274740f5cee682a849935dc7029785bbbd4a3137222c98d2ab`
and a separate test driver on a private Sodium/Iris display. The driver
swapped the first two native gateway indices in the disposable world
before moving the empty End to the frame containing
(-1000000000037, 49, 1000000000019). Both lifetimes checked the dormant
frame and the order in save properties. The second also recovered the
Overworld edit and exact spectator pose, completed linked Nether travel
both ways, entered the restored origin arena, checked the gateway order
and platform, closed the actual credits screen and verified a new player
instance with the same UUID at the original global spawn. This exercises
`moveToWorld` directly. It leaves actual block collision, remote beds,
non-player arrival, custom controllers and crash recovery open.

The guard's lowest passing sample after slab was 6,069 MiB. Sampled
peak client RSS was 2,276,368 KiB. Spawn preparation took 93,410 and
81,503 ms. The second lifetime logged 2,202 ms behind on login and
20,906 ms behind during End entry. The End rebase finished at 18:07:02,
the advancement arrived at 18:07:03 and the dragon legacy scan started
at 18:07:07. The backlog warning followed at 18:07:23. Profile that
interval independently before attributing the delay. The usual offline
authentication, icon, pack and narrator errors remained. See
`arena.log`, `rendered.log` and `primary-result.txt`. This was a capped
correctness run without a vanilla peer. P5.8 and P5.12 stay open.

After shutdown a separate read of both compressed NBT gateway arrays
found the native order beginning `1, 6` in level.dat and the bundled
order beginning `6, 1` in its persistent state. The remaining 18 entries
matched, both were complete permutations and DIM1 had no duplicate
fight record. See `gateways.log`. This covers one observed save order.

P5.4 passed in `run-5nj23fy9/`. Its filtered reports contain one writer
and seven verifier methods plus both boots. The bundled fight fixture
saved its world while checking that the native save properties retained
the sentinel record. The two entity transit errors were injected after
passenger admission and after persistence proof. The lowest guard sample
after slab was 6,703 MiB. See `gate.log` for this individual check.

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

### Signed flat columns and light

D89 extends the [signed crossings](phase5-coordinate-alignment.md#signed-scaled-selections)
in `unbound_test:crossing`, a datapack dimension with a stone layer,
a plains biome and no configured structures, lakes or feature pass.
The writer records the complete block states and sky and block light
at the northwest corner of each of four chunks, outside [−48, 48).
Compare the region above and below the walking fixture again after
restart. Palette names and properties allow comparison across processes.
Keep the older section and occupancy data independent. Compare air
occupancy to the generator column, and stored and generated quart
biomes to the expected void or plains key.

In the positive void the opaque walking platform covers [s−1, s+3]
in both horizontal axes. At (0,0) below it the shortest side path to
direct sky is min(2−s, s+4) blocks. Vanilla 1.20.1
`ChunkLightProvider.getOpacity` charges at least one per lateral step.
`SkyLightStorage` reads the next stored section's bottom row through
an empty gap. Require sky 12 under the centered platform and 13 under
the shifted one, 15 at every other sampled void position and no block
light there. Keep the original full sky check above the platform.

The GameTest primary Overworld reports existing data requiring
explicit migration. These fixture results cover the separately
enrolled flat dimension only. Fresh primary creation, arbitrary
custom generators and safe migration retain their own requirements.

### Reopened checkerboard columns

D90 extends the checkerboard restart path in
`CompactCoordinateGameTest`. The writer uses the real command to
select the predecessor of 10^(10^100) and walks east to the address
independently expressed as 2 × 5 × 10^(10^100−1). The distant Y
and negative Z with a sector offset remain live. After verifying the
login and edit, the new reader walks west in four native quarter steps
and east in four more. It never recreates the corridor. Check the
expected signed floor, fraction, logical section, unchanged Y and Z,
physical position and original frame at each step. Reassemble all
three quoted axes from zero and separately parse the whole command.
These checks exercise the server parser, independently of X11
readback. They do not establish continuous numerical entry into a
named chart.

After the native light queue completes, `CheckerboardReplay` records
the west and east chunks to a test-only gzip file next to the writer
marker. Each column starts with physical X, Z and the two Y bounds.
In Y, Z, X order store the full palette index, both light nibbles
and the registry key at each aligned biome cell. End with the palette
in first-use order including state properties. Compare decompressed
bytes. Different process-local raw IDs cannot mask changes. The
observation file is never a world input.

In `build/gates/phase5/restart/requirements/connections/ore-c3711f1/`
the same candidate reader reopened `stock/` written at c3711f1
and `optimized/` written by D90, each with a distinct GameTest JVM.
The writer and reader XML files include the executed checkerboard
selector on both runs. Both readers passed all eight steps, 32
server paste checks per reader and the saved edit and exact player
checks. The 2,080,768 blocks, both light channels, 32,512 biome cells
and 35 palette entries matched across the two reopened saves.
`board.log` records 11,282,864 identical decompressed bytes with
SHA-256 `5ce82764341d7106e31db737dd846ad6c8ae040b74d8c13fcd129cf65d0bcefc`.
The two readers retained minimum after-slab memory of 3,777 and
3,745 MiB, with 2,319 and 2,415 ms of startup backlog respectively.

The comparison is between two reopened versions of the same seed
and fixture. It cannot establish first-arrival versus reload
equivalence or behavior for all dimensions. The tagged checkerboard
replay in `tagged/` separately passed write and verify including all
eight quarter steps, with 30 block states and 2,080,768 samples.
Its dimension key contributes to the seed. Do not compare its block
data to the other dimension as if the two were identical.

Run `python3 scripts/checkerboard_replay.py CANDIDATE --reference PRIOR`
on the two same-dimension `checkerboard-reopened.gz` files, then
repeat with only the tagged file. The independent check computes
10^(10^100) modulo 48, uses Euclidean division on the signed phase
plus the physical coordinate and compares all quart cells against
the three authored keys. Both sets of 32,512 cells passed
(`board-oracle.log`, `tagged-oracle.log`). Negative controls cover
a wrong biome, swapped columns, skipped palette indices, truncation
and differing bytes on both sides of a buffer boundary.

The separate `registered/single.xml` run of genRegisteredExtensionOreFull
found 89 matching ore positions across the translated frames and
254 eligible hosts in the excluded biome. The actual registry and
native FULL checks passed. This fixture uses a scattered ore.
The regular OreFeature height loop has its own [allocation and native
argument tests](phase5-performance-priorities.md#native-ore-floor-queries).

P5.1 now requires the two archived reader observations through
`checks.py gametest-passed`. Reject a capture that exists before
verification. Copy each fresh file beside the invocation XML and
require exactly one passing case in each lifetime. The checker
streams the capture and checks each cell against the independent
phase calculation. A separate comparison with a previous build
uses the optional reference path above. All three real report
pairs passed individually in `archive.log`. The independent
server launches used the standalone 512 MiB profiles. This is
partial P5.1 and P5.6 evidence. The full combined gate is open.

### D91 seam and clipboard replay

In `build/gates/phase5/restart/requirements/connections/veins-1c9e0b7/`
two fresh GPU-enabled writers and two separate reader JVMs completed
the same fixtures after the [seam change](phase5-performance-priorities.md#mixed-terrain-seams).
The direct and tagged writers used 480 and 464 MiB heaps respectively,
64 and 32 MiB direct buffers. Both readers used 416 MiB heaps and
32 MiB direct buffers. All had 128 MiB metadata and 48 MiB code limits.
Each writer saved the edit and player, each reader passed all eight
quarter steps after login. Minimum available RAM after slab across
the four processes was 3,469 MiB. Each process reported a startup
backlog, ranging from 40 to 51 ticks.

| D91 compared with D90 | Reopened bytes | States | Biome cells | SHA-256 |
|---|---:|---:|---:|---|
| Direct | 11,282,864 | 35 | 32,512 | `5ce82764341d7106e31db737dd846ad6c8ae040b74d8c13fcd129cf65d0bcefc` |
| Tagged | 11,282,679 | 30 | 32,512 | `5d2041e5bc2ca639a321b47d8508314105f18495f07d85a3e47cbdc1e287fa02` |

Both comparisons were byte-identical to their respective D90 readers
(`board.log`, `tagged_board.log`). The independent biome calculation
passed on both. The P5.1 archive reader now retains the 16 server
selection files per fixture beside the XML and observation. It rejects
stale writer evidence, incomplete or misplaced commands, missing axes,
and inconsistent return visits. Both selectors passed the archived
checks in `archive.log`. See [X11 evidence](phase5-coordinate-alignment.md#reopened-checkerboard-selections)
for the separate numeric checks. This is targeted coverage of two
dimensions, with the full enrollment and compatibility matrix still open.

### D92 edited terrain before save

D91 compared two reopened worlds. D92 also captures each writer after
FULL generation, corridor preparation, the ordinary crossing and the
edit. Wait for both light neighborhoods before sampling, before the
explicit player and world save. The pre-save observation has the same
format as the [reopened columns](#reopened-checkerboard-columns).
The separate observation files never supply terrain, light or biomes
to the server. Freeze the writer's capture and step-zero selections
alongside its executed XML before launching the reader.

The P5.1 checker now requires both server lifetimes, the two complete
captures, the original and scaled command and axes at step zero and
all eight return poses. A single mismatched byte fails the comparison.
The original independent biome and palette checks still apply. The
test harness rejects an earlier reader file before verification and
refuses to reuse an archive with a preexisting writer capture.
Negative controls include overwriting the original observation during
verification, withholding it, changing its content and replacing the
writer's return position with step one.

Under `connections/columns-e008067/`, `candidate/` and `tagged/` each
have a fresh writer and separate reader with executed XML, frozen
writer observations and reopened captures. The GPU ran on AMD RADV.
Both exact comparisons in `archive.log` passed for the two columns
in each dimension, including both light channels, 4,161,536 blocks
and 65,024 biome cells combined. Each reader also matched its D91
reference in `board.log` or `tagged_board.log`, with the same SHA-256
values as in the D91 table. The independent biome calculation passed.
This covers the edited, lit fixture after arrival. It does not settle
the distinct first-arrival lighting failures in the Amplified matrix.

The packaged storage replay in `storage.log` matched 36 records per
restart for two readers of 5.7.8 output. It preserved all 91 original
and 93 copied files and detected the missing End region. This tests
storage only. After pinning the original solid count, the five focused
geometry and worker tests passed in `pin.log`.

## D93 native ring demand

The native server calculator is still created by the same generator,
including the authored Superflat branch. In the pinned 1.20.1 source,
ServerWorld calls tryCalculate during construction. The calculator's
per-set lambda (method_46711 in the named bytecode) indexes structures
and submits one 112-block biome search per finite ring candidate.
The only reader of the future is getPlacementPositions. The new hook
keeps indexing eager, places a demand signal in the corresponding
calculator, and invokes the original search on the first native join.
There is no global cache. Unrequested suppliers are reachable only
through their calculator. Completion, a synchronous scheduling failure
or a failed worker all reach the same result for subsequent calls.

Logical starts and locate continue to use LogicalStrongholds, with D22
and its exact outer queries unchanged. Other calculators remain eager.
A native consumer requesting every finite position now pays the first
search cost there. Test that path independently before accepting it.
Changes to external consumers that inspect the private future map or
replace vanilla's join still need compatibility tests.

In `connections/climate-f18e9b6/explicit.log` all three demand tests
passed. With an explicit plains preference, seed 12345 and the native
Overworld sampler, the eager and deferred calculators produced identical
ordered lists of 128 positions. Repeated lookup reused the same list.
The earlier `fixture.log` includes ten passing StrongholdAdapterTest
cases and the failed tagless bootstrap comparison. P5.6 now also
requires genNativeRingDemand on a server with installed tags. See
[the measurements](phase5-performance-priorities.md#native-ring-searches).

## D96 Amplified biome sources

Automatic enrollment now recognizes an Amplified fixed source or an
ordered checkerboard if every resolved key has an island rule. The
current rules cover plains, forest, birch forest, taiga, grove, meadow
and mushroom fields. The owner prefixes the fixed or board identity
with `island_biomes_v1`. The explicit logical codec requires
`island_biomes: authored_v1` together with one compatible fixed or
checkerboard version. Existing multi-noise profiles and unmarked
logical saves retain their terrain policy. Tag pinning remains on the
automatic path.

The captured source supplies the biome for the actual block column,
including anchors outside the target chunk. Shape, layer and underground
noise retain their existing inputs. Choose the biome before the podzol
decision. This lets surface queries, ore geometry and decoration use
the same source as the runtime and stored biome. The BIOMES-only path
can skip constructing the island chart for authored palettes.

A missing surface or vegetation rule rejects the entire selection
with the first unsupported key. A fresh automatic world then stays
bounded with the bootstrap warning. A key match cannot establish that a
pack preserved the behavior behind that key. Custom surface rules,
unsupported keys, End boards and migration from bounded storage remain
open. Repeat the new cases through FULL generation, lighting, spawning,
multiplayer and restart before closing P5.12.

### Empty island groups

The upper terrain table covers the inclusive square from 0 through 15
on X and Z. For one vertical group, each endpoint of each horizontal
candidate range is monotone. If the endpoint values differ across the
square, use ordinary point sampling. Otherwise the candidate set is
constant. Clamping the center of each ellipse to the square minimizes
both squared terms of its distance. Use the original square root and
1.36 cutoff, including the optional second satellite. If every lobe
misses, all 256 point samples would return the existing air column.
The group then needs only a shared empty marker. The separate decoration
halo still samples its own anchors.

Evidence in `build/gates/phase5/restart/requirements/connections/islands-bf1ae3f/`:

- `red.log` reproduced both enrollment and codec failures. In
  `tables.log` all 36 cases passed. Reordering a board or changing to
  fixed rejected the reopen. The unchanged owner recovered edit 57.
  At scale 30, the native masked shift uses single quart cells. A
  non-aligned 32 by 32 halo matched the independent cell calculation.
  Opposing googolplex sector terms cancel in the scale-zero board
  oracle. Four pairs of translated 80-block columns matched all 81,920
  block states, including mycelium, snow, podzol and fixed mushroom
  decoration. These are overlapping frames with known positions.
  Continuous numerical entry still needs the P5.11 movement evidence.
- Direct points matched the table in 128 charts at signed offsets,
  including partial groups, empty, mixed and filled terrain and cuts
  inside the square. In `before.log` the 1,024 empty probes allocated
  1,114,112 bytes. The new implementation passed the 256 KiB ceiling.
- `Profile.java`, `before.log` and `after.log` compare the same 128
  ordinary compact-identity charts at seed 154. Each scans 1,712 blocks
  from Y 320, testing each section for land and reading a 4 by 4 biome
  grid. The first pass warms the code. Over the next five passes,
  median time went from 104.054 to 85.963 ms and thread allocation
  from 8,631,024 to 7,862,464 bytes. Both saw 383 occupied sections
  and checksum 5027483186983703151. This reproduces the old section
  loop through the column API, excluding the new section early exit.
  It measures neither full chunk latency nor process RSS.

The Gradle build in `compact.log` produced SHA-256
`05ed2aaf4dee30ccfcc4ee1aaa4f9f237de0465a67eaa3ce28ba4bbbacd1a9b1`.
The packaged reader reopened the 36 prerelease records twice, detected
the missing region and preserved 91 original and 93 copy file hashes
(`packaged-storage-ax8eujhq`). All 142 Python cases and the individual
M2 and M4–M8 checks passed. The extra 24-suite mixed run exhausted a
208 MiB G1 heap. The diagnostic 256 MiB Serial GC rerun was stopped
after 194 s in a distant stronghold fixture. Both are incomplete.

## D98 authored End biomes

The automatic adapter now accepts recognized End noise settings with
a registered non-void fixed source or a resolved ordered checkerboard.
The owner adds `end_biomes_v1` to the source policy. A logical generator
uses `end_biomes` version `native_v1`. Omission preserves old behavior.
The rule keeps the authored cell throughout Y 0–255 and the void outside.
It leaves End island noise in place, adds no extension ores or dragon
authority and disables pristine elision for these sources. Custom noise,
unresolved or void palettes and arbitrary source subclasses still need
adapters. A stable registry key alone cannot detect all content changes.

The frame captures native feature bounds once, separately from the
terrain profile when needed. In particular the Nether noise shape ends at
128 while native features can reach 255. Presence checks use the captured
bounds and preserve page translation overflow checks. Callers needing
exact endpoints still compute them. A versioned column source can answer
a runtime biome query with the captured grid or fixed entry without
installing its old noise router over a more recent one.

Evidence under
`build/gates/phase5/restart/requirements/connections/end-e5bbe07/`

- The original tests in `red.log` found an unsupported adapter and an
  ignored version. After repair, `native.log` passed all 44 focused
  cases. The storage fixture retained marker 98 after reopening. A
  changed source or reordered list failed before frame publication.
- At seed 154 the fixed and direct checkerboard fixtures compare
  20,736 projected quart positions with independent expectations and
  runtime queries, including void on either side. With P = 10^(10^100),
  sectors P and 1 − P sum to one. Each of three frames shifts X and Z
  oppositely and translates the page by 0 or ±256 blocks.
- Two stock-source logical End columns contain actual End stone, one at
  the center and one on a distant island. The new paths match all
  786,432 block states across 12 NOISE columns. The isolated structure
  accessor returns no starts. This leaves FULL decorations, structures,
  live edits, real restart and dynamic reload to exercise.
- 12,900 lighting windows agree with the original exact intersection
  across four profiles, five signed sectors and five page offsets.
  Four overflow controls still throw. The third 8,192-call samples below
  use worker-thread allocation and elapsed times from `red.log`,
  `band-red.log` and `combined.log`. These isolated scans cannot establish
  client FPS, chunk latency or matched vanilla CPU, RSS and disk use.

| Probe | Matches | Before, bytes | After, bytes | Before, ms | After, ms |
|---|---:|---:|---:|---:|---:|
| Authored checkerboard | 2,732 | 4,653,056 | 0 | 19.572 | 1.007 |
| Native lighting band | 1,024 | 16,513,536 | 0 | 22.905 | 0.437 |

Gradle produced the remapped JAR and compiled both test source sets
(`compact.log`, SHA-256
`76b1320bd58781eb9738913dc3c9e1b4e46daf8e6bf634436c7253dc958f6d19`).
The mixed Gradle classpath replay passed all 171 tests across 24
suites in 52.602 seconds on a 208 MiB G1 heap (`final.log`).

A second Gradle classpath replay passed all 126 cases in 19 other
suites in 76.227 seconds on the same heap budget (`land.log`). Both
warmed probes again measured zero allocated bytes. The separate
[clipboard replay](phase5-coordinate-alignment.md#d98-signed-end-clipboard-crossings)
checks exact position and cell ownership. The packaged reader reopened
36 prerelease records twice, preserved all 91 original and 93 copy file
hashes, and caught a missing region (`packaged-storage-oo88itqd`).
All 142 Python tests and M2 and M4–M8 passed individually. The full
Phase 5 gate and fresh human review remain pending.

## D99 End center and island sampling

The central End biome is a disk of radius 64 **chunks** at logical
zero. In the axial section this includes block −1,024 and stops at
+1,040 exclusive. The island field has a separate native square
through ±1,024 blocks with a transition through ±2,048. Keep these
two predicates separate. Yarn 1.20.1 `TheEndBiomeSource.getBiome`
uses floored chunk coordinates for the disk and samples erosion at
the chunk center. `DensityFunctionTypes.EndIslands` is independent
of height, but an authored erosion callback may depend on height.

A signed physical displacement can reach at most 2^31 blocks. At
the current sector width of 131,072, sector 16,385 still misses
the outer square after even the largest possible cancellation.
The projection establishes exact membership of both sector indices
in [−16,384, 16,384] before deriving a local offset. Working in
chunks bounds each sum by 2^28. Check the disk box before squaring,
and the island box before rebuilding block offsets. Keep checked
quart-to-block multiplication, even when the frame cannot reach
the center. Distant frames continue sampling the translated atlas.

A lazy projection belongs to exactly one generation capture. Each
seeded End island leaf publishes at most one immutable (projection,
physical X, physical Z, value) entry. Identity distinguishes even two
distant captures with identical finite bounds. The entry cannot keep
a generation context, worker or world alive. Simultaneous misses
may repeat a calculation. The atlas uses the existing ordered
primitive blend. Erosion callbacks and the biome source still run
at each Y. No routing, persistent identity or terrain version changed.

Evidence in
`build/gates/phase5/restart/requirements/connections/end-sampling-9cf0003/`

- The instrumented pre-change build in `red.log` supplied the three
  pinned checksums in DimensionGenerationProfileTest. It failed the
  provisional fingerprint check and exceeded the allocation target.
  The third scans of 8,192 quarts and repeated density probes used
  159,916,032 and 58,671,104 allocated bytes. The same scans under
  `green.log` measured 328,896 and 1,216 bytes. This workload repeats
  eight columns. The checksums include 1,200 separate original field
  samples around blend boundaries and signed googolplex frames.
- `edge.log` passed 24 cases. At 2,601 points the captured disk and
  square agree with both exact reference functions. The checks cover
  18 overflow controls and an erosion callback switching at Y 64.
- `EndBatch.java` and `measure.sh` compared the compiled 9cf0003
  classes with the candidate overlay in separate Fabric processes,
  Serial GC, one active processor and a 184 MiB heap. At seed
  0x71ca1, generate four fresh End columns at each of zero, (P, −P)
  and (−P, P) sectors with P = 10^(10^100). Z chunk offsets are
  respectively 0, −1 and 350. X offsets are 1, −3, −1 and 1.
  For each frame omit the first column from measurements only.
  Compare the complete ordered biome keys and raw block IDs of all
  twelve columns. `original.bin` and `candidate.bin` match byte for
  byte across 12,288 quarts and 786,432 blocks. Both SHA-256 values
  are `ac71bf61940c7cd69e460cadf7232c12d2edc0738dc994dd5e706efaa1059e59`.

| Median per column | Center before | Center after | Distant before | Distant after |
|---|---:|---:|---:|---:|
| BIOMES caller bytes | 1,553,096 | 21,192 | 13,536,036 | 45,920 |
| NOISE caller bytes | 455,616 | 365,496 | 2,306,660 | 339,480 |
| Combined elapsed ms | 20.616 | 13.507 | 336.616 | 9.336 |

These small timing samples include pauses in a constrained process.
The original distant samples varied widely. Thread allocation omits
other workers. The fixture uses empty structure starts and ends after
NOISE. FULL, edits, restart, client FPS, process RSS and the complete
D34 vanilla comparison remain open.

Gradle compiled production, GameTest and JUnit code in one bounded
process and remapped in a second (`gradle-compile.log`, `remap.log`).
JAR SHA-256
`06f399de2629f9b4e0ca83774571585fa3bf17aa6653afa291c22aea4b3ce8dc`.
Archive integrity, all 142 Python cases and individual M2 and M4–M8
checks passed. The packaged reader preserved all 91 original and 93
copy file hashes, reopened 36 prerelease records twice and detected
a missing region (`packaged-storage-opy4wbfk`). The [X11 center
test](phase5-coordinate-alignment.md#d99-signed-end-center-crossings)
passed all 384 additional reads.

The combined 20-suite worker exhausted a 180 MiB Serial GC heap
(`compiled.log`). All 99 cases passed with zero skips at 224 MiB
G1 in 13.637 seconds (`mixed224.log`). Separately, `EndRace.java`
compared four workers sharing a single island leaf against private
serial samplers for frames at 0, 1, P and −P with opposite Z.
Synchronize the four workers before each request, rotate frames
every fourth request and check that the thread-local context clears
on return. All 4,096 comparisons passed (`race.log`). This tests
interleaving and publication only. Multiplayer remains open.

## D100 random spread candidates

`RandomSpreadStructurePlacement.getStartChunk` reaches the logical
placement hook for every query in a generation capture. The vanilla
placement has immutable spacing, separation and spread type. Once
a [logical cell](phase5-coordinate-alignment.md#d100-signed-structure-cells)
is known, its canonical column seed, salt, draw bound and ordered X/Z
draws are identical throughout that cell. For spacing one and zero
separation both offsets are always zero. Keep the original getter
sequence on subclasses. Frequency, exclusions, terrain and biome
eligibility remain separate decisions.

Check the native query envelope before reuse, including spacing one.
Use at most 64 immutable entries per capture, allocated on first use.
A slot hit requires equal seed, salt, spacing, separation, spread type
and containment on both axes of the half-open cell. No other frame
reads the table. Races and collisions can evict an entry. They cannot
publish a partial result. A shared vanilla ChunkPos contains only final
physical coordinates. No entry retains a registry, placement or world.
Vanilla 1.20.1 sources checked for this change include
`RandomSpreadStructurePlacement`, `StructurePlacement`, `SpreadType`,
`Random.create(long)` and `ChunkPos`.

Evidence under
`build/gates/phase5/restart/requirements/connections/spread-feded8c/`

- `red.log` and `weights.log` agree on the ordered fingerprint of the
  16,384-call fixture. Third-pass allocation fell from 3,868,672 to
  632,832 bytes. The registered hook returned the expected candidate
  for all 1,728 checks covering 18 random-spread sets, signed
  googolplex frames, cell neighbors, two seeds and a translated frame.
  Check deliberate slot collisions, changed draw rules, query bounds
  after a hit and an instrumented subclass separately.
- `SpreadBatch.java` ran via `measure.sh` against feded8c and a candidate
  overlay. Each Fabric process used a 176 MiB Serial GC heap and one
  active processor. Use compact numeric identity and seed 71, with
  X sector 0, P or −P and opposite Z, where P = 10^(10^100). Visit
  all 18 registered spreads in sorted registry order at each chunk
  of [−32, 32)². Repeat in row order and in a permutation using
  index 1,301 × j modulo 4,096. Compare every packed ChunkPos in four
  scans per frame and order. The 1,769,472 outputs in `original.bin`
  and `candidate.bin` are byte-identical, SHA-256
  `e12f7e442233d81a50c98616f4438bcb46d5ab0553c277bb24d8e29b4e78fd65`.

Medians of scans two through four, each 73,728 calls including the
installed hook. Allocation covers the calling thread. Elapsed samples
include pauses under a restricted heap.

| Sector X | Order | Bytes before | Bytes after | ms before | ms after |
|---|---|---:|---:|---:|---:|
| 0 | Row | 15,925,248 | 6,036,480 | 425.17 | 76.22 |
| 0 | Permuted | 15,925,248 | 14,290,880 | 429.96 | 388.70 |
| P | Row | 17,344,512 | 6,412,480 | 480.71 | 75.80 |
| P | Permuted | 17,344,512 | 15,450,432 | 503.12 | 418.08 |
| −P | Row | 17,344,512 | 6,412,608 | 501.85 | 86.70 |
| −P | Permuted | 17,344,512 | 15,450,688 | 508.30 | 452.66 |

This measures start selection. P4.5 actual structure eligibility,
FULL generation, modded registries, persistence, multiplayer and
matched vanilla performance need their own evidence.

### D100 isolated package and storage replay

The reserve supervisor declined the normal Gradle compilation twice.
The existing Gradle output stayed intact. In the same evidence directory,
`lowmem.sh` compiled all 516 production sources with Java 17, debug
information and annotation processing disabled, excluding prior compiled
classes and resources. TinyRemapper 0.10.3 used the project Yarn mappings
and Minecraft library in a separate process. As a control, remapping
the prior named development JAR this way matched all 21 prior production
classes from the five changed sources byte for byte. The complete
control differed on 63 entries across the full archive, so the isolated
diagnostic uses the previous Gradle package for every unchanged source,
mixin, refmap and resource. `assemble.log` verified all 24 newly compiled
and remapped classes and all 1,030 retained entries. The resulting
`prodcheck/build/libs/` JAR has SHA-256
`ed875412b01cd0d53b1acb89617b95fa5a5bd3a574156a7303bc5545030ff07c`.

- Archive integrity, jar-clean, palette-refmap and density-remap passed.
  `jargrid.log` passed all 54 cases across six suites with production
  classes loaded from that JAR (`jarclasses.log`). The wider named
  arithmetic replay (`arithmetic.log`) passed 119 tests in 20 suites.
  Counts overlap. The Python suite passed all 142 checks.
- `build/gates/phase5/packaged-storage-tuyh62zn/` used the published
  5.7.8 writer. The diagnostic reader recovered all 36 records on
  each of two restarts. All 91 original and 93 copied file hashes
  stayed unchanged. The withheld region was detected.
- A fresh Gradle build, official M4 on that output and live Phase 5
  replays remain outstanding. Keep this diagnostic separate from a
  review or release artifact.

### D109 flat reef inventory warning

Both P5.6 boots in `run-1ja0p530/gametest-g6vnr6nq-launch/`
reported a missing stable placement key for step 10, inline
`minecraft:fill_layer` in `unbound_test:valley/reef`. The fixture
declares granite ×2, sandstone and torch, with features and lakes
disabled. SuperflatTerrain constructs the native settings on a private
copy. Non-motion-blocking flat layers become inline fill features.
ExtensionOreGeneration.discover rejects this unkeyed non-ore entry
for extension and ExtensionInventory records the rejection. The
missing placement identifier does not identify a missing dimension.

The existing P5.1 logicalAutomaticFlatFull contract requires the
source band [−128,64), granite at −128, sandstone at −126, delayed
torch and BLOCK 14 at −125, air at −124 and the cavern biome after
restart. P5.6 alone does not run that fixture. Keep the native
source band and do not manufacture a repeated torch layer. To
classify this entry as authored-only, require source provenance and
tests below and above that band, including a separate inline
datapack feature that cannot qualify just by having the same type.
Keep anonymous placement compatibility open pending that evidence.

The follow-up P5.1 at 68b50a9 in `run-x_yzwsnp/` passed
logicalAutomaticFlatFull. The reef writer generated a fresh column
and saved its edit and player. The reader verified the exact frame,
native login and persisted data, including the delayed torch and
light assertions. This resolves the authored layer check on D109.
The off-band and independent inline placement controls remain open.

### D110 delayed flat layers

For P5.1 and P5.12, distinguish the native source placement from a
feature supplied by a biome. Minecraft 1.20.1 FlatChunkGeneratorConfig
copies enabled biome entries, nulls non-motion-blocking cells in its
private column and appends anonymous FILL_LAYER placements in height
order. Each height is relative to the source floor. The reef torch at
height 3 is at −125 in the band [−128,64).

Only the explicit server inventory inspects this structure. It checks
the configured biome by identity, inherited top-step prefix, null count,
layer thicknesses, state, height, anonymous entries, native feature,
absence of modifiers and separation from the original biome entries.
Match by entry identity when assigning the reason. If these checks
fail, retain the original diagnostic. This identifies the native pattern
in the tested generator. A mod rewriting the factory to emit structurally
identical replacements is outside that evidence. No inference from
feature type, ordinal alone or a missing registry key is sufficient.

The raw discovery warning about missing keys remains. The inventory
explains why the native placement has no extension recipe. No change
to generator selection, salts, eligibility, writes, migration, saves
or the layer's native block update. Inline biome entries still require
an extension policy. The diagnostic does not supply one.

Evidence under `build/gates/phase5/research/2151601/hosts/`:

- `twin/red.log` reproduced the ambiguous reason. An extra test pack
  adds a second snow placement with the same stage, height 6, state
  and empty modifier list. On creation and after dimension codec reload
  the independent entry must keep its rejection, the authored layer
  must have its own explanation and neither may acquire a recipe.
  `twin/candidate-build.log` passed the 13 Superflat and vanilla
  inventory cases in a standalone Fabric launch.
- `reef/{lowRun,highRun}/write.xml` caught one injected torch each,
  at (15,−317,13) and (15,67,13). Both are one source height away
  from the real layer. Inspect actual cells when a palette may contain
  a torch. A stale palette entry alone cannot fail the test.
  `reef/full/` passed the two clean lifetimes on the original main
  classes. Both sides of the distant horizontal boundary must have
  zero torch blocks outside the band in the current physical window.
- `twin/inspect/` passed `logicalAutomaticFlatFull` with the new main
  and GameTest classes, including one explicit inventory check per
  process and the original edit, relog, lighting and biome assertions.
  Java 17 with 896 MiB heap, D55 2688 MiB per process. Both processes
  ran the same compiled trees (digest recorded in each verified JSON).
  Writer and reader p95 RSS were 859,435,008 and 752,447,488 bytes.
  Reader CPU rose from 112.538 to 118.951 s in this one diagnostic
  pair. These are independent disposable saves and include startup
  and extra diagnostic work. They establish no performance result.
  Full P5.1, P5.6, packaging and D34 still need fresh runs.

## D119 active dimension types

P5.1 and P5.12. A world already at full height could skip the
short-window source check. A stale entry from a previous registry
could therefore select storage using one type while clients
resolved its key to another. Minecraft 1.20.1 Yarn build 10
World.java:129–134 retains the type entry and key and uses the
local scale. PlayerManager.java:194,442 sends the type key at
join and respawn. SimpleRegistry.getEntry(RegistryKey) returns
the registered reference from the key map.

Check that reference before selecting a generator or publishing
any storage route. Check short, already tall and explicitly logical
worlds. Reject an unregistered direct entry or a foreign reference,
even with a matching key and encoded value. A rejected primary
must clear the logical-primary flag before trying to open any
endpoint. Validate before consuming the session's first-write
evidence, so a valid retry can still prove creation. No new key,
file conversion, registry scan or per-chunk work.

The server hook supplies its active manager. The detached
beforeEntityStorage fixture has no registry and cannot establish
liveness. A custom wrapper returning other reference objects for
the same key needs a compatible adapter. A refusal surfaces that
gap. This does not authenticate every biome, generator setting or
feature under a stable key. Dynamic replacement of a running world
and multiplayer reload remain open.

### Replay

Under `build/gates/phase5/research/47cc283/registry/` see
intent.txt, env.txt, check.sh, red.log, green.log and verified.log.
The original registry tests did not exercise the full-height bypass.
Two new tests failed against 47cc283. The repaired run passed 36
tests, then 65 with extra ownership, routing and nested-directory
coverage. The late/ negative control takes creation evidence before
the registry check. Only refusedTypeDoesNotConsumeTheFirstPrimaryWrite
failed. Retrying the valid 3.25 type after refusing a stale 7.5
type returned a native NoiseChunkGenerator. See latecheck.log.

RuntimeWindowTest covers two real datapack registry loads. Check
untouched metadata on refusal, unchanged owner bytes on reopen,
no detached entity route and recovery of the POI route with the
current entry. A stale request during a live binding must leave
its existing route usable. Check the current network registry via
a GameJoinS2CPacket round trip. Use a mapped class literal when
initializing ServerWorld in this test.

**Packaged comparison.** D118's diagnostic remap plus the
CanonicalStorageBootstrap family. package/stage.sh checks
that only this source changed across 516 production files.
Clean JAR, palette and density checks passed. New SHA-256
`f7807fd3692a6da05cdc8dc9c1ac5aed988552fdd1ab28d0205294bd3ed63e09`.
In package/intermediary/ compile.sh separately remaps the six
test suites against the named production tree. run.sh starts
a fresh Fabric SERVER Knot process per JAR using Java 17, four
processors, 512 MiB heap, D55 1,856 MiB. The driver checks the
intermediary namespace and the actual bootstrap code source.
verify.py compares the probe bytes and XML test identities.
The same 65 tests passed on D119 and failed in exactly four
places on D118. Those four accepted stale or unregistered input.
No skips or errors. See isolated/, previous/ and identities.log.
This checks packaged code with disposable registries and session
lifetimes. It does not run a dedicated gameplay server.

Separately `build/gates/phase5/packaged-storage-d6xkud8t/` passed
two 36-record reopens, both signed directions and the missing
region control. packaged-coordinates-ivgj2j3c checked 52 earlier
selections, 208 clipped fields and 156 clipped arguments. Require
the ordinary Gradle artifact, fresh gameplay lifetimes, integrated
and dedicated servers, D34 and D57 before acceptance.

### D158 registered placement restart evidence

The P5.6 runner now keeps the complete writer output of
`genRegisteredExtensionPatchFull` under `extension-restart/` beside
the executed GameTest XML. Check the six plans in
`extension-inventory.json`, the ordered patch and ore positions in
`extension-patch.txt` and the ten other nonempty position and event
files. The Java fixture checks the detailed side effects of those ten
files. The archive checks their presence and byte identity.

Before launching the reader, copy the files and keep the writer hashes
in memory. After the second server exits, compare both copies with
that first record. Require exactly one successful case in each lifetime.
Bind the files, both XML reports and the invocation directory in
`verified.json`. Recheck that record when consuming the gate. A missing
reader, stale folder or altered writer fails even on unfiltered runs.
Historical XML alone cannot satisfy the new gate.

These expectations apply only to this named fixture. Check all 231
vanilla registrations against the golden ledger, the named selector
branches by configured parent, and seven custom registrations against
the test datapack. Check custom patch children, shared children,
source biomes, selected keys and the empty control. The 53 checkerboard
slots have 24 recipes. For these slots and both 91-slot Nether plans,
reconstruct the order from biome slots in the ledger. Follow the
1.20.1 PlacedFeatureIndexer and TopologicalSorts traversal, including
first encounter, stage, ordered successors and reversed postorder.
These fixtures use distinct keyed placements. Extending the check to
arbitrary packs requires accounting for different keys whose placed
features compare equal. This check makes no general equivalence claim.

Evidence on 2027-01-02 in `build/gates/phase5/research/69961c9/inventory/`.
The red tests accepted XML alone and the same recipe permutation in both
Nether frames. In suiteFinal.log 76 focused tests passed. In replay.log
the three archived e544013 captures each had 12 raw files, 295 nodes
and 64 assignments across six plans. Replayed each in a temporary
directory without changing the original. Rejected ten mutations including
foreign seed substitution, leaked control assignments, a broken patch
dependency and an identical branch change in every plan. In oldore.log
the Java and Zig archives still matched on five FULL snapshots, scattered
positions and all extension records. Replaying the surviving bytes cannot
prove what existed at writer shutdown in an older run. D55 refused
the new P5.6, P5.8 and Phase 5 launches. Fresh generation, all other
P5.12 compatibility cases and process performance remain open.

### D158 fresh restart at c564793

On 2027-01-02 the filtered P5.6 invocation in
`build/gates/phase5/run-2cq7jiu_/` passed. See GAMETEST_RUN.log,
P5_6.log, gametest-epuzc_m4/extension-restart/verified.json and
the two sibling XML reports. The 1,920 MiB isolated GameTest servers
ran sequentially. The writer ran seven cases, the verifier 29,
including the harness in each. Both exited cleanly. The D55 minimum
was 7,915 MiB after slab. This set ran with production Java lighting.
The D162 private queue is absent from both servers.

All 12 captured files matched the original writer evidence after
reopen. The patch comparison found 346 patch blocks and 331 ore
blocks, including a cross-chunk patch and the independent edit in
the foreign dimension. Both translated Nether plans matched all 91
vanilla assignments. The looted mineshaft fixture kept its identifier.
The Nether and End each completed 1,000 fresh FULL comparisons with
entity checks, then three 32×32 checksum passes with an occupied
horizontal shift and return. The End also checked its central spike.

The verifier reported up to 10,247 ms behind during the batch.
Measure sustained ticks independently. The result covers the named
P5.6 fixtures. It leaves general P5.12 registration, new custom
generators, dynamic dimensions, migration and performance open.
