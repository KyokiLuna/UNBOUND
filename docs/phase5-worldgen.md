# Phase 5 world generation and compatibility

**Required under D48, D56 and P5.12. Implementation pending.** Finish
the current P5.8 optimization first. Then work through this plan with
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
