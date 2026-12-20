# UNBOUND — plan

Target: Minecraft Java 1.20.1 · Fabric · Java 17. Singleplayer first, multiplayer in Phase 7.
Outcome: a player can travel, fall, climb and dig in ±X, ±Y, ±Z without meeting a coordinate boundary.
"Unbounded" means **unbounded addressing with finite storage**: only visited or modified chunks cost disk,
and logical coordinates use exact paged/symbolic integers and sparse exact fractions. It does not mean pre-generated or infinitely stored.

## 1. Architecture in one page

| Layer | What it is | Rule |
|---|---|---|
| **Logical** | Authoritative world identity: `SpaceId` + exact X/Y/Z (paged/symbolic sector + checked local) | Never narrowed to `double`/`long`. Lives in `spatial/` (pure Java). |
| **Frame** | A chunk-aligned offset (`SimulationOrigin`) mapping logical to physical for one player cluster | Changed only by a rebase transaction. |
| **Physical** | A normal vanilla dimension holding the active working set, kept far inside vanilla limits | Vanilla never sees an out-of-range coordinate, so vanilla packets and saves need no changes. |
| **Pager** | Moves chunks between residency tiers, keyed by logical coordinates | The only code that touches region files for UNBOUND dimensions. |

```
logical chunk key ──(frame)──> physical chunk pos        vanilla simulates here (small ints)
        │                                                        │
        └── Pager: HOT (loaded) → WARM (compressed RAM) → COLD (logical region files) → ARCHIVE
```

Rebase = translate a loaded cluster by a frame delta and rewrite every absolute position that
vanilla stores. The hard part is **state**, not arithmetic: structures, block entities, POIs, ticks,
item frames, lodestones, leashes, brain memories, respawn positions and so on all store absolute positions.
Phase 3 builds one generic **position-bearing-state registry** and uses it for save, load and rebase.

### Tiers ("every flavor")

- **Residency:** hot / warm / cold / archive (Phase 2).
- **Spatial:** block → section → chunk → region → superregion (seed domain) → exact index (Phases 1, 4).
- **Simulation fidelity:** full tick / reduced / frozen with catch-up on load (elapsed-time catch-up for crops, etc.) / unloaded (Phase 5).
- **Storage elision:** pristine, regenerable chunks are not written (Phase 2, `D3`).
- **Coordinate:** bounded dense optimization vs paged/symbolic exact values behind one API (Phase 1).

### Frame sizing (decided, tunable constant)

Attempt 1 used 8,192-block sectors with a 6,144 threshold, which forces a rebase every ~6k blocks and
therefore demands a perfect invisible rebase. Attempt 2 widens the frame to a power-of-two
`FRAME_SECTOR_BLOCKS` of 131,072 (2^17) with a rebase threshold at 0.75 of a sector, defined once in
`FrameConstants`. A rebase then happens rarely, so a visible, correct rebase ships first (Phase 3) and the
seamless one comes later (Phase 6). Phase 3 measures float jitter at the frame edge and may adjust the constant.
The Y axis uses the same machinery with its own window size (decided in Phase 3c from measurement).

## 2. What "done" means

Every phase has (a) **deliverables**, (b) **checks** (`GATES.md`, run by `scripts/gate.py`), and (c) a one-paragraph
**completion statement** saying what is true of the mod when the phase is done. Phases 3, 5, 6, 7 and 8 also
have a **human gate**: Kyoki plays it and writes `STATUS: ACCEPTED` in `acceptance/phaseN.md`. Automated and
human results are reported separately in `STATUS.md`: *machine-complete* vs *accepted*.

## 3. Phase map

| # | Phase | One-line outcome | Human gate | Review stop |
|---|---|---|---|---|
| 0 | Ground truth & harness | Build, unit, headless GameTest and gate runner work; vanilla limits ledger exists; `/unbound unstick` works | no | **yes** |
| 1 | Logical core | `spatial/` imported, widened frame, Y axis, golden serialization, magnitude fuzz | no | **yes** |
| 2 | Pager | Tiered logical storage, crash-safe, pristine elision, scale proven | no | **yes** |
| 3 | Frame & rebase engine | Correct (visible) rebase of a live world incl. state, save/reopen at nonzero frame, Y rebase | yes | **yes** |
| 4 | Worldgen over logical coords | Deterministic, frame-independent generation at any magnitude, seam-free, vertical strata | no | no |
| 5 | Gameplay systems | Exact `/unbound tp`, native `/tp`, HUD, spawn/respawn, portals, all dimensions, D34 | yes | **yes** |
| 6 | Seamless client | Invisible rebase (live translation), client continuity, Sodium/Iris compatibility | yes | **yes** |
| 7 | Multiplayer | Multiple frames/clusters in one dimension, merge/split, per-player saves | yes | no |
| 8 | Soak & release | 24h soak, corruption fuzz, performance budget, docs, reproducible release | yes | no |

Dependencies are linear: a phase's gate requires the previous phase's gate to have passed (`M7`).

## 4. Phase detail

### Phase 0 — Ground truth & harness
**Deliverables:** Loom project on pinned toolchain; JUnit; headless GameTest run; `scripts/gate.py` and meta-checks;
`LIMITS.md` generated from decompiled sources with file:line evidence; `/unbound unstick` (see §5).
**Completion statement:** *A clean checkout builds, tests and boots a headless server under test with one command each;
every claim about vanilla's coordinate limits in this project is backed by cited source; a player trapped in the
void can always get out.*

### Phase 1 — Logical core
**Deliverables:** Tier A of `SALVAGE.md` imported into `dev.kyoki.unbound.spatial` with its tests; `FrameConstants`;
a vertical logical axis; compact canonical serialization with golden files; seeded magnitude fuzz;
entity-specific files removed.
**Completion statement:** *The project has one tested, Minecraft-free model of logical position, chunk, region, and frame
that is exact from 0 to 10^100 on all three axes, serializes canonically, and cannot be narrowed by accident.*

### Phase 2 — Pager
**Deliverables:** residency tiers with budgets; logical region-file store (directory trie, bounded fan-out);
write-ahead log + atomic publish; pristine-chunk elision with a worldgen-version stamp; routing of an UNBOUND dimension's
chunk I/O through the pager (ZERO frame).
**Completion statement:** *Edits at arbitrary logical chunk keys survive crashes and restarts, disk use scales with edited chunks only,
and nothing outside the pager touches UNBOUND region files.*

### Phase 3 — Frame & rebase engine
Split into **3a** position-bearing-state registry; **3b** hard (visible, loading-screen) rebase with unload/reload through the
pager; **3c** vertical rebase.
**Completion statement:** *A live world can be moved to a nonzero frame and back with all blocks, entities, block entities, ticks,
structures and the player preserved exactly (modulo translation); a crash at any point of a rebase recovers to the old or new frame,
never between; reopening at a nonzero frame restores the player's exact logical position. The rebase is visible, and that is acceptable.*

### Phase 4 — Worldgen over logical coordinates
**Deliverables:** frame-independent generation with captured logical contexts; superregion seed derivation with density/climate blending
(vanilla noise is periodic at 2^25); isolated feature-owner inputs and deterministic contributions, complete native structure metadata
available from STARTS, logical placement and stronghold rings; `Stratum` interface; the original void default was superseded by the Phase 5 terrain policy (`D2`).
Partial slabs project complete finite source columns, including light and population; the D19 overlap-edit storage limitation remains.
**Completion statement:** *Generating a chunk gives the same result in any frame and at any magnitude, terrain and biomes match vanilla
statistics near and far, independent charts agree at identical logical positions across superregion borders (natural cliffs remain,
`D21`), and the vertical extent beyond the vanilla band is defined and safe.*

### Phase 5 — Gameplay systems
**Deliverables:** exact scalable `/unbound tp`; paged logical HUD/F3 and coordinate inspector; spawn, respawn, bed, lodestone stored logically; map/compass behaviour documented;
portal scaling (exact ÷8 and ×8); durable continuation pages; no logical build floor/ceiling, bedrock or void damage; Nether and End on the same machinery. Default and Amplified Overworld have underground strata and sky islands, Nether extends both ways in every preset, and End retains islands with harmless vertical void (`D2`, `D33`).
Before Phase 6 starts, meet D34 and complete the regression run in `GATES.md` for portals,
ordinary movement at extreme coordinates, lighting and shadows, spawning and mob AI. Use
in-memory coordinate checks and bounded disposable movement fixtures. The planned
text-based save storage is separate.
**Completion statement:** *Normal survival mechanics work at any coordinate in all three dimensions, and no player can be permanently stuck.*

### Phase 6 — Seamless client
**Deliverables:** asynchronous incoming preparation and one retained-state server-thread translation across signed X/Y/Z/diagonals,
with old-coordinate work fenced; no movement limbo, teleport, working-set unload/reload or synchronous whole-world save.
Canonical 1536-block windows[-768,768) comprise six ready 256-block pages; shifts retain five, with one authoritative section owner.
Keep 2048-block logical coordinate units; separately version bounded page-offset metadata and storage, leaving existing saves untouched.
Ordered acknowledged frame transactions fence movement/interactions and resynchronize missing predecessors. Client chunk/render-mesh,
current/previous entity, particle, sound and camera state survives. Verify 20 live transactions plus automatic threshold crossings and
active gameplay, with vanilla renderer, Sodium 0.5.13 and Iris 1.7.6. End with a fresh rendered paused review client, human acceptance pending.
**Completion statement:** *Crossing a rebase threshold is not distinguishable from walking: no loading screen, camera discontinuity, chunk flicker
or entity pop, verified by instrumented probes and by Kyoki playing it.*
Note: 1.20.1 has no client GameTest API, so client checks use an instrumented client probe plus the human gate.

### Phase 7 — Multiplayer
**Deliverables:** frame slot allocator for multiple clusters in one physical dimension; cluster merge and split (rebase of one
into the other's frame); per-player logical position authority; independent logical saves.
**Completion statement:** *Several players can be at unrelated logical places in one dimension and meet without desync or corruption.*

### Phase 8 — Soak & release
**Deliverables:** 24h randomized soak; long corruption fuzz; performance budget vs vanilla; user docs; reproducible release build.
**Completion statement:** *The mod survives long unattended abuse, stays within its performance budget, and a release artifact can be rebuilt bit-for-bit.*

## 5. The void problem (`/unbound unstick`)

In an unbounded-Y world there is no floor to the void, and at terminal velocity (~78 blocks/s) a falling player will never reach one.
Plan, in order of arrival:
1. **Phase 0:** `/unbound unstick` — permission level 0 (works without cheats), kills the caller, 30 s cooldown, plus a hold-to-confirm keybind (client part in Phase 5).
2. **Phase 3/5:** vanilla void damage and `minBuildHeight - 64` death are disabled in UNBOUND dimensions only once Y is unbounded.
3. **Phase 5:** if a player has fallen through empty space for N seconds, offer a recall prompt (nearest known safe location).

## 6. Risks (and the gate that retires each)

| Risk | Retired by |
|---|---|
| Vanilla limits are not where memory says | `P0.5` limits ledger from decompiled source |
| State that stores absolute positions is missed in rebase | `P3.1` registry covers every vanilla entity/block-entity type |
| Crash mid-rebase corrupts a world | `P3.5` fault injection at every step |
| Worldgen differs between frames | `P4.1` frame-independence |
| Disk fills with pregenerated chunks | `P2.4` pristine elision |
| Rebase is visible forever | Phase 6 + human gate |
| Agent drift and opaque hooks (attempt 1: 807 KB status) | `M2`; thin hooks with ordinary implementation classes; no numerical mixin cap |
| Agent redefines the goal to match its output | gate runner + human gates + `WALL_OF_SHAME.md` |
