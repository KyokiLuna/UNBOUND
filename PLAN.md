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

### v2 architecture directive (D51)

Every logical value that can grow through legitimate gameplay needs an exact,
extensible representation. Apply this rule to coordinates and to other growing
state such as elapsed ticks, cumulative distances and counters. For each
value, document its meaning, owner, producers, consumers and persisted form.
Distinguish intentional game rules from accidental limits of a machine type.
Keep the ordinary fast path exact through promotion, arithmetic, comparison,
save, restart and migration.

Give each subsystem its own enforceable budget. A small simulation window
alone cannot bound the cost of rendering, transmitting or saving a value.

| Subsystem | Bound independently | When work exceeds a budget |
|---|---|---|
| Physical simulation | Resident state, work per tick and queued work | Schedule resumable work and preserve logical event order |
| Rendering | Visible working set, frame time, upload bytes and GPU memory | Defer updates and label abbreviated displays. Keep exact copy data separate |
| Networking | Bytes per message, in-flight state and processing per peer | Stream validated pieces with backpressure and bounded reassembly |
| Storage | Buffer sizes, outstanding operations and bytes per batch | Page or stream writes and publish only recoverable complete versions |

Avoid materializing an entire magnitude to process a local change. Account
for aggregate queues as well as individual operations. Under exhaustion,
retain the last valid state, expose delays or failures and support safe retry
or cancellation. Never round, wrap, truncate or alias authoritative values to
fit a budget. This v2 directive leaves the current Phase 5 gates in force.

Kyoki’s [full v2 steering brief](docs/UNBOUND-v2-Steering.md) supplies the
proposed scope, fixtures and source references. Treat its vanilla findings
as hypotheses to reproduce with the pinned Yarn sources and active mixins.
The proposed v2 order is to audit non-coordinate limits in a separate ledger,
then follow a travel statistic from award to client display and durable save.
Verify saturation first, independent movement categories, zero distance for a
frame shift, exact totals after disconnect and restart, and client resync.
Keep gameplay changes opt-in, preserve legacy saves and give unsupported
clients and mods explicit compatibility behavior. See [v2 verification](GATES.md#v2-architecture-verification-d51-planned).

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
| 5 | Gameplay systems | Exact `/unbound tp`, native `/tp`, HUD, spawn/respawn, portals, all dimensions, D34, D46–D50 and D56 world generation | yes | **yes** |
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

[D142](docs/phase5-coverage.md#d142-terrain-delivery-in-the-travel-fixtures)
keeps compact and signed travel fixtures from retaining chunk packets
for channels that never open. Require packet decoding on the simulated
connection. Keep the actual multiplayer, client and resource gates.

#### Additional requirements for the Phase 5 review

Under D55, keep at least 2 GiB for the host throughout builds, tests
and profiling. Use the Linux supervisor for disposable runs. Its early
stop adds 1 GiB of headroom and the preflight also budgets the job's
expected peak. The supervisor samples available memory and cannot reserve
pages from unrelated processes. Keep review saves separate.

Under D53, prioritize RAM while tuning timing, CPU time and disk I/O
together for loading and sustained play. Each cold and contiguous
generation group must use strictly less p95 resident memory than its
vanilla peer. Track allocation separately. Keep all other D34 and D52
requirements in GATES.md.

#### Native work (D54)

Use Zig exclusively for new native code and JNI bindings. Keep the work
explicit on both sides of each call. Identify who allocates each buffer,
how much work the batch can request, where bytes are copied, and when
ownership ends. Trace failure and fallback paths as well as success.
For example, a lighting worker can lend a buffer to a synchronous Zig
call and reuse it on return only if no native pointer survives the call.

Profile the largest RAM, CPU, GPU and disk costs. Replay large batches
against Java, verify exact results and measure the entire path including
setup, transfers, calls, fallback and cleanup. Establish actual gameplay
gains and compatibility before shipping native changes.

[D133](docs/phase5-performance-priorities.md#d133-zig-vein-batches)
extends D54 to whole stages when profiling supports a broader change.
Kyoki also authorizes trials spanning several stages of a subsystem.
[D155](docs/phase5-performance-priorities.md#d155-compact-zig-output-through-the-increase-queue)
keeps Zig output compact through the queue and measures the cost of
decoding it at the consumer. Check raw traffic and publication too.
Apply that scope across the mod. Include the producers, working
storage and downstream consumers in a Zig trial when that can remove
repeated conversion, copying or recalculation. Charge native scratch
at the maximum concurrent worker count and check peak process memory.
Choose the boundary by measuring the whole path. For example, compare
height discovery, blocked-column detection, propagation and queue
preparation together if a smaller call spends its gains on transfers.
For generation and lighting, consider moving interdependent loops and
their scratch data together. Compare end-to-end costs before choosing
the boundary. Leave logical coordinates exact in Java and keep world
mutation, randomness and mod callbacks under their existing owners.
Use the [D136 server comparison](scripts/terrain/README.md#whole-chunk-comparison-for-the-vein-experiment)
to check the Java and Zig paths across independent worlds and restarts.
Keep snapshot I/O out of performance measurements.
[D137](docs/phase5-performance-priorities.md#d137-vein-process-costs)
found higher process RSS with both scratch reuse and Zig.
[D138](docs/phase5-performance-priorities.md#d138-heap-residency)
traced the isolated difference to resident heap pages. Check heap
growth, post-collection usage and collection frequency on the actual
server workload before widening the private ore path.

[D140](docs/phase5-performance-priorities.md#d140-palette-guard-state)
keeps JVM synchronization with the on-heap palette and avoids an extra
object per container. Check constructor, copy, contention and restart
behavior before attributing changes to memory use in gameplay.

[D141](docs/phase5-performance-priorities.md#d141-descending-zig-skylight-groups)
tests the broader Zig scope on descending skylight groups.
[D143](docs/phase5-performance-priorities.md#d143-counting-skylight-sources-during-discovery)
counts possible sources during height discovery. Test both short
and sustained use. Keep the
Java oracle and require matched loaded behavior and costs before use.

[D144](docs/phase5-performance-priorities.md#d144-freezing-feature-writes)
tracks the memory held by completed feature recipes separately from
transient generation and the pager. Keep placement order, exact host
predicates, callback ownership and metadata intact across eviction
and regeneration. Check both small and diverse state palettes.

[D145](docs/phase5-performance-priorities.md#d145-private-light-snapshots)
keeps uniform light compact in private cached projections. Account for
the cost of expanding writable copies on publication. Apply D54 across
the mod wherever profiles warrant it. For the next Zig lighting trial,
compare passing one descending group through classification, light
writes and event preparation against D143. Include the cost of moving
prior light into native memory, peak scratch space per worker, skipped
sections and the final transfer into the native Minecraft queue.

[D153](docs/phase5-performance-priorities.md#d153-island-skylight-cutoffs)
retains full physical heights in the live profile. Four compact
layouts reduced allocation but missed the edit CPU screen. Keep the
signed 16-group regression. For another attempt, compare whole-group
reads and actual edits through Java and Zig, including clipped roofs
and the cost of converting to the neighbor grid.
[D157](docs/phase5-performance-priorities.md#d157-staging-only-mixed-island-light)
borrows the existing physical rows only while deciding which groups
need a grid. Recheck propagation and publication after each roof edit.

[D146](docs/phase5-performance-priorities.md#d146-zig-through-the-lighting-queue)
tests the mixed Zig path through publication and block edits. Retain
these checks when widening the boundary. Kyoki permits replacing
interacting stages across the mod in Zig. For lighting, profile queue
expansion and draining alongside source discovery. If they dominate,
compare a group that owns its propagation scratch in Zig with the
current per-section transfer. Account for retained memory on every
worker. Check the [maximum span count](docs/phase5-performance-priorities.md#d159-tight-skylight-span-bound)
on both transfers before changing native buffer sizes. Keep exact
logical axes in the Java spatial core.
[D162](docs/phase5-performance-priorities.md#d162-bounded-zig-queue-in-the-engine)
verified the 800-span worker through publication and edits. Retain the
Java path while investigating slower queue drains and the regressions
on workloads with no native dispatch.

[D161](docs/phase5-performance-priorities.md#d161-reload-perimeter-and-g1-pauses)
prioritizes saved-light repair through downstream SKY propagation for
the next wider Zig comparison. Instrument actual lease and fence outcomes
and queue work on the target and its dependencies. Compare the whole
operation through publication. Treat the contiguous route perimeter
as a profiling clue only. Keep writer and reload costs separate.
[D163](docs/phase5-performance-priorities.md#d163-island-repairs-on-reload)
found that adjacent island sections often need thousands of source
corrections on restore. Compare a Zig section classifier and compact
increase queue through native propagation. Preserve stale-source checks,
unknown roofs, edge ordering and publication. Do not infer reuse from
route shape.
[D164](docs/phase5-performance-priorities.md#d164-zig-saved-light-classifier-and-queue)
verified the compact queue alongside the real repair loop. Compare
the live provider through publication with all consumer costs included
before changing the shipped path.
[D165](docs/phase5-performance-priorities.md#d165-repair-through-native-publication)
matched ordered provider drains and edits. Check page allocation and
mixed p95 under repeated adjacent imports before deployment.
[D167](docs/phase5-performance-priorities.md#d167-tall-neighbor-propagation)
permits deeper Zig implementations within measured physical engine
work. Start with secondary propagation, including downstream effects
and resource accounting. Keep exact logical arithmetic in spatial.
The tall trial regressed median total cost and stays experimental.
[D170](docs/phase5-performance-priorities.md#d170-direct-sky-propagation)
moves the open-column secondary write decisions into Zig. Require a
preflight before mutation, exclusive ownership and evidence from
mixed terrain and live restart before any production use.
[D171](docs/phase5-performance-priorities.md#d171-packed-secondary-light-updates)
keeps a compact prefix while Minecraft propagates into a second chunk.
Next establish eligibility on a real perimeter trace with decreases.
[D172](docs/phase5-performance-priorities.md#d172-real-sky-repairs-at-the-loaded-perimeter)
tests actual server dispatch only in complete interior air sections.
Keep every edge native. Compare a repeated Java control separately
from both route orders. Resolve publication differences before
considering deployment or attributing gameplay performance.

[D166](docs/phase5-clipboard.md#d166-independent-route-swap)
requires both readers to reject the swapped walk.
[D168](docs/phase5-clipboard.md#d168-checkerboard-block-light-across-restart)
adds a separate BLOCK solve over initialized terrain to both captures.
Trace the missing light at the eastern edge and pin the triggering
schedule before accepting the combined P5.1 and clipboard chain.
[D169](docs/phase5-clipboard.md#d169-fresh-light-import-ordering) reproduced the failed field during split imports. Require the combined task to preserve the published gradient through adjacent repairs, edits and the full restart chain.
[D173](docs/phase5-clipboard.md#d173-isolated-clipboard-prerequisites) runs the travel and clipboard unit prerequisites in a fresh directory before the server. Retain the same unit evidence through restart, packaging, X11 and rendered verification.
[D175](docs/phase5-clipboard.md#d175-correction-racing-a-paste-cancellation) checks both delivery orders of CANCEL and the end-of-tick view check. Require the live handler and the delayed rendered reply on a fresh build.

[D150](docs/phase5-performance-priorities.md#d150-borrowed-skylight-sections)
compares staged and borrowed light arrays through the same Zig sweep.
Keep each borrow local to one mixed section. Measure GC, queue drain
and publication before judging the transfer change on gameplay.

#### Interactive performance (D57)

[D139](docs/phase5-clipboard.md#d139-queued-copy-cancellation) skips canceled selections before formatting. Keep view checks on the client and verify native readback.

For D57 compare to the December 22 8/8 playtest build. Target stable
60 FPS and 30–50% less generation time within 4 GiB peak client RSS.
Profile frame delivery and generation together. Use the [D127 tick
diagnostic](docs/phase5-performance-priorities.md#d127-tick-margin-during-the-packaged-flight)
to separate server work from between-tick stalls across both commands
and subsequent flight. Test Zig batches on
bounded terrain data with the exact Java reference before integration.

Under the January 1 brief, start with the [ordinary and tail costs](docs/phase5-performance-priorities.md#january-1-amplified-control).
Test one change at a time. After D107–108, attribute retained arrays before
comparing sparse snapshots, ore scheduling, lighting predictions and immutable
sharing. Keep separate counterexamples for arithmetic, alignment, identity and
entry. Require equal byte budgets, failed-write recovery and real restart tests
before changing residency. The proposed papers guide experiments. They do not
replace any gate. The live moving window remains behind D43.

For D109 reconcile [imported SKY](docs/phase5-performance-priorities.md#c3-island-light-at-fbdc0ff)
against the active island group on both sides. If an edge reveals stale
direct sources, recheck its section before native propagation. Keep the
lower atmosphere independent and preserve the excluded roof.

Use the [P5.10–12 coverage map](docs/phase5-coverage.md) to separate
proofs, movement and persistent ownership from each other. Require
live world creation and restart on the same measured candidate.

For [P5.13](docs/phase5-clipboard.md) track every copy path through
readback, parsing and real gameplay. Replay a single frozen P5.1 archive
through the selected packaged reader and then private X11. Use the
[D125 restart records](docs/phase5-clipboard.md#d125-restart-records)
to detect changes between stages. [D154](docs/phase5-clipboard.md#d154-rendered-restart-selections)
binds the same 52 selections to the rendered client after its return.
Keep restart, server dispatch and independent clipboard ownership checks.

[D147](docs/phase5-clipboard.md#d147-assembling-exact-selections)
sizes compact output from the stored runs and assembles the selection
once. Keep the literal conversion behind the existing magnitude and
scale checks. Compare all three writers with independent text and
signed binary envelopes, then check actual receiver behavior.

[D135](docs/phase5-performance-priorities.md#d135-private-ore-callback-compatibility)
retires D131 cursor reuse in production. Preserve the original iterator
and third-party operations. Only shortcut an isolated floor lookup or
enter the private Zig diagnostic with the known ore handlers. Recheck
callbacks, FULL terrain, restart and resource use together.
Use the [D132 capped server](docs/phase5-performance-priorities.md#d132-capped-gameplay-on-d131)
for gameplay when constrained. Keep matched performance runs separate.

For [D130](docs/phase5-performance-priorities.md#d130-generation-headroom)
profile the common generation path for total CPU and the busiest neighbor
requests for p95. Track runs of slower requests separately from tick work
and actual presentation intervals. Keep the three rejected lighting trials
out of the build.

[D152](docs/phase5-performance-priorities.md#d152-resource-margins)
compares all six generation budgets for each workload. Prioritize
shared work across ordinary and neighbor-heavy requests when widening
Zig trials. Check changes in process residency alongside time saved.
Keep rare-work optimizations separate from gains on common requests.

For [D129](docs/phase5-coverage.md#d129-signed-scheduler-records)
keep both equal and mixed priority work at the same deadline in
the signed travel fixture. Archive native queue observations before
and after restart. Bind them to the same coordinate replay as the
player's pasted position.

For [D128](docs/phase5-performance-priorities.md#d128-pending-light-sections)
reuse entries during the server's pending light sweep. Measure parked
and installed rows separately, then check mixed live reloads against
vanilla. Keep all ordinary readers and unsharded writers unchanged.

For [D126](docs/phase5-performance-priorities.md#d126-clipped-island-groups)
avoid allocating density samples for private island queries that need
only the silhouette, biome or empty space. Verify the generator's
vertical separation bounds before skipping any host searches.

For [D122](docs/phase5-performance-priorities.md#d122-continuation-reads)
reuse the verified successor in paged coordinate reads. Require identical
cycle detection, terminal errors, HUD cleanup and cross-version reopens.

For [D121](docs/phase5-performance-priorities.md#d121-generating-dark-sky)
start each dark extension SKY section with its own initialized zero layer.
Allocate bytes only on demand. Keep both halos and native column enabling.

For [D120](docs/phase5-performance-priorities.md#d120-saving-dark-sky)
keep explicitly initialized dark SKY compact through raw chunk serialization.
Keep missing, cleared and mutable layers distinct. Validate packets and reopen.

For [D119](docs/phase5-worldgen.md#d119-active-dimension-types)
validate the live dimension type before claiming storage or consuming
first-write evidence, including types already at full window height.

For [D118](docs/phase5-coordinate-alignment.md#d118-ordered-nether-division)
consume terminating decimal runs and zero gaps in order when scaling
to the Nether. Retain exact carries and compare canonical bytes.

[D148](docs/phase5-coordinate-alignment.md#d148-ordered-portal-products)
extends that scan to the return journey. Share known digit boundaries,
handle signed carries across sparse gaps and check both directions
against independent values. Keep sparse, ordinary and long-input
timings separate when deciding whether to retain the change.

[D151](docs/phase5-coordinate-alignment.md#d151-compact-binary-grid-steps)
uses integer shifts for compact decimal sectors on binary grids.
Start the Nether fraction scan with the local block remainder.
Require canonical signed split and join, including where a compact
value folds to an ordinary integer. Retain the D118 timing screens.

For [D117](docs/phase5-coordinate-alignment.md#d117-compact-paste-scratch) reuse only
the retired ASCII buffer of the same axis. Keep decoded bytes separate
through the full canonical comparison and recheck native readback.

For [D116](docs/phase5-coordinate-alignment.md#d116-packaged-coordinate-reader)
check the signed and checkerboard archive against the packaged parser.
Pair every Nether selection with its own source, including exact Y.
Keep fresh server and independent clipboard checks distinct.

For [D115](docs/phase5-performance-priorities.md#d115-region-durability) retain the dirty index
until its live log covers the indexed prefix and synchronization succeeds. Preserve the
published column through failed staging. Keep the same owner format and eviction budget.

For [D114](docs/phase5-coordinate-alignment.md#d114-exact-paste-ranges) preserve the exact clipboard
grammar while limiting transient copies. Keep both parser and independent native readback controls.

Use the [D113 sparse oracle](docs/phase5-coordinate-alignment.md#d113-sparse-dyadic-reference)
for independent dyadic arithmetic checks alongside P5.1. Keep persisted owners unchanged.

For D112 [guard native noise publication](docs/phase5-performance-priorities.md#d112-raw-noise-ownership)
when an in-flight callback switches frame owners. Keep per-worker storage bounded.

For D111 preserve [distinct reduction refusals](docs/phase5-coordinate-alignment.md#d111-explicit-reduction-refusals)
through the coordinate parser. Leave clipboard grammar, query charging and storage identity unchanged.

For D108 use the [charged divisor shortcut](docs/phase5-coordinate-alignment.md#d108-java-17-divisor-trial)
only for explicit TREE reductions. Preserve the entire lifted width and refusal boundary.

For D107 use the [independent height threshold](docs/phase5-coordinate-alignment.md#d107-binary-tower-threshold)
only for the stated binary tower family. Keep grid shortcuts independent
of the stabilization argument. Keep residue equality out of ownership.

For D106 freeze the [signed selections](docs/phase5-coordinate-alignment.md#d106-frozen-server-selections)
from all eight routes before the verifier starts. Use only the archived
writer and reader files from that gate invocation in the X11 comparison.
[Calculate the 52 expected commands and their axes independently](docs/phase5-clipboard.md#d160-independent-restart-positions)
from each signed login pose and both reopened checkerboard walks.

For D105 combine [scaled anchor phases and independent player fractions](docs/phase5-coordinate-alignment.md#d105-player-fractions-at-scaled-anchors).
Check both signs and exact carries after successive movement and paste.
Verify the extra fraction does not enlarge the modulus needed from the
anchor. Keep numerical queries separate from saved chart identity.

For D104 reduce [command writer allocation](docs/phase5-coordinate-alignment.md#d104-clipboard-to-storage)
for large exact coordinates. Preserve the byte format and prove both X11
input paths reach the independently seeded compact records. Read by XYZ,
write by reconstructed axes, reopen by the original keys, and parse
the saved commands again. Repeat the separate cross-JVM and gameplay checks.

For D103 verify [crash outcomes](docs/phase5-performance-priorities.md#d103-crash-outcomes)
for both pager layouts. Record the writer exit status, last acknowledged
write and unresolved operation before recovery. Require separate evidence
for Linux kills during writes, kills after acknowledgements and damage
above the committed floor. Keep completed writers and interrupted runs
separate from confirmed crash coverage.

For D102 reduce [compact region lookup](docs/phase5-performance-priorities.md#d102-compact-region-lookups)
costs during terrain probes and reload. Check numeric owners, existing
collisions, empty buckets and legacy routes across cache turnover and
reopen. Test both locality and shuffled requests on signed origins.
Replay compact recovery separately from the original legacy crash test.

For D101 encode [short signed leaves](docs/phase5-coordinate-alignment.md#d101-signed-leaf-encoding)
directly in the existing exact stream. Track allocation and latency
for large pastes and mixed integer streams. Cross signed region and slab
widths in both directions and compare clipboard ownership with the
matching compact store. Reopen disposable records in both directions
between the candidate and 5.7.8. Keep user saves untouched.

For D95 share [contiguous fractional endpoints](docs/phase5-coordinate-alignment.md#contiguous-fractional-endpoints)
within one immutable value. Preserve canonical bytes and compare ordered
runs directly. Repeat the mixed heap failure with its original G1 settings.

For D94 [reuse complete low pages](docs/phase5-coordinate-alignment.md#high-zero-padding)
when widening an integer for addition, subtraction or multiplication.
Keep signed arithmetic and the canonical serialized bytes unchanged.

For D93 retain native structure metadata at startup. Defer each
[finite biome search](docs/phase5-performance-priorities.md#native-ring-searches)
until the native position list is requested in a logical dimension.
Compare the complete ordered list to a separate eager calculator.
Keep the [signed diagonal clipboard oracle](docs/phase5-coordinate-alignment.md#signed-diagonal-paste)
independent of the logical grid implementation.

For D92 share [pristine terrain samples](docs/phase5-performance-priorities.md#private-feature-bands)
only within one worker's sweep of a vertical feature band. Hold the
frame and source window fixed. Preserve independent feature writes and
sky island columns. Capture both edited checkerboard chunks immediately
before save and after restart. Check the writer's original and scaled
positions against the reader's return and independently derived keys.

For D91 remove temporary [terrain seam geometry](docs/phase5-performance-priorities.md#mixed-terrain-seams)
from the three sampling paths. Preserve signed offsets, seed ownership,
floating-point order and grid bounds. Reuse both checkerboard fixtures
to test persistence, movement and the fractional clipboard path through
Nether scaling. Keep these measurements separate from vanilla parity.

For D90 profile the [ore floor query](docs/phase5-performance-priorities.md#native-ore-floor-queries)
separately from native vein writes. Keep height access and random draws
in the native loop. Only immutable stock inputs can use a derived search
rectangle. Compare against native vein arguments and run the checkerboard
world on both sides of the change. Reopen both saves on the candidate
and check player movement, exact copies and terrain across the cell edge.

For P5.6 compare the [captured position seed](docs/phase5-performance-priorities.md#shutdown-io-and-numeric-position-seeds)
against the direct encoder across signed carries, page shifts, policy
changes and cache eviction. Retain fixed pre-change outputs and check
the actual biome consumer. Attribute shutdown writes to their owners
before changing any persistence path.

For P5.1 exercise [late entity tracking](docs/phase5-performance-priorities.md#parked-entity-tracking)
during parked travel and dimension returns. Require both holder and entity
drain, including delayed reads and durable writes in the original frame.
An empty chunk count alone cannot authorize a frame change.

Under D58 the current tuning pass is accepted for sequencing. P5.8 remains
open. Implement D46–D50 and D56, remeasure
affected workloads and rerun the entire Phase 5 gate, including P5.8, on
the candidate for the fresh paused review. Do not enter Phase 6 before
Kyoki explicitly accepts that candidate. No Phase 7 cluster work or Phase 8
release work is authorized by this addition.

1. **One numerical space per dimension.** Preserve exact signed axes and
   fractions across ordinary integers, arbitrary precision, paged values,
   compact exponentials, googolplex, TREE(3) and future supported terms.
   Investigate lazy arithmetic, canonical expression DAGs, simplification,
   modular evaluation, symbolic carries and checkable equality certificates.
   Keep local movement independent of magnitude wherever mathematically
   possible. State costs in terms of the live offset and touched expression
   nodes, pages and carries. No artificial magnitude cutoffs, wrapping,
   approximation, separate symbolic worlds or duplicate persistent identities.
   Keep vanilla positions bounded and exact arithmetic in `spatial`.
2. **Separate proof obligations.** An exact symbolic operation preserves the
   value of an expression. Exact local alignment proves offsets and residues
   for specific grids. Continuous numerical progression requires a numerical
   predecessor and successor with actual crossings in both directions.
   Cross-representation equality needs an independent proof of the same
   value and a single canonical persistent owner. Test each separately.
   Unknown equivalence must not allocate an alternate owner or silently
   coalesce data. Record unresolved comparisons and missing proofs precisely.
3. **Independent verification.** Review the definitions, assumptions and
   proofs in [Barstein, version 1, 17 December 2026](https://hexagonmath.org/2612.03285v1).
   Section 9 identifies Lean 4.19.0 and source revision
   `9ee5e48e06eb868be19577b70ce8b858c5b86f43`. Verify source provenance,
   definitions of the game and embedding, theorem dependencies, axioms and
   trust boundaries. Rebuild and check the relevant proofs independently,
   including negative controls. Reproduce the alignment deductions with
   independent arithmetic and manageable finite analogues. Do not use a
   claimed residue or an author's build log as a proof of the full value.
   The paper leaves the numerical height unknown. The independent
   [Lean replay and grid audit](docs/phase5-coordinate-alignment.md)
   linked two derivations of the game theorem to signed residues and
   proved that distinct game values can satisfy the same grid tests.
   Keep production ownership unchanged pending exact identity and migration.
4. **Consumer validation.** Exercise the signed boundary matrix in GATES.md
   on actual worlds, with persistent state, interdimensional transfers and
   independent multiplayer envelopes. In the [signed finite replay](docs/phase5-coordinate-alignment.md#signed-finite-crossings),
   keep the materialized writer independent from the reader's parsed
   expressions. Compare [persisted tick order and effects](docs/phase5-coordinate-alignment.md#signed-restart-consumers)
   in each corner across frames, including timer execution, terrain,
   light, biomes and exact copies of the fractional login position.
   Check both [Nether scaling directions](docs/phase5-coordinate-alignment.md#signed-scaled-selections)
   at every signed step. Verify scaled copies independently after restart.
   Compare both vertical spans of the enrolled flat fixture, including
   stored and generated biome cells. Keep portal traversal as a separate check.
   Exercise repeated local steps with sparse and rational residuals
   while recording allocations separately from matched gameplay.
   Test a decimal alias in the live pager and bound the
   intermediate work of exact conversions. Exercise [small shifts of periodic
   pages](docs/phase5-coordinate-alignment.md#periodic-stronghold-pages)
   in stronghold placement, inverse lookup and translated charts. Check
   signed carries against independent dense integers. Compare
   [signed cancellation and repeated projection](docs/phase5-coordinate-alignment.md#signed-high-cancellation)
   in the arithmetic oracle and in native stronghold sampling. Tie each failure to an exact expression,
   seed, ownership transition, world version and replay. Audit every copy
   action and parser consumer. Require lossless copy and paste, including
   sub-block components, with no dependency on truncated presentation text.
   Retire the previous view before a native position correction or respawn,
   even on the same connection. Reuse an immutable origin only after full
   acknowledgement, with unchanged frame and binding, a new transfer ID
   and a fresh pose. Never revive a pending copy or inspection.
   Keep the inspection tied to its original selection until native write.
   Retire it even when the next inspection misses. Check block state,
   block entity identity or entity binding again at publication. Preserve
   the sampled coordinates if the same entity moves before the reply.
   [Delay native inspection replies and writes](docs/phase5-resume.md#p513-rendered-inspection-ownership)
   in the disposable client. Count every attempted native write, including
   a stale write immediately overwritten by a newer one.
   Bound formatting to one active request and one waiting request.
   Cancel an inspector copy when the screen is removed, including when
   confirmation can reopen the same instance. Admit the corrected view's
   first retry while an obsolete write drains. Keep a live selection.
   Tie page lifetime to the transfer, independent of worker lifetime.
   Keep one buffered page per writer and release it on cancellation.
   Preserve the terminal credit even at an exact page boundary.
   Transport quoted inspection data losslessly through native clipboard
   and chat filters. Decode only inside quoted SNBT strings after the
   outer Brigadier argument has been read. Preserve the command verb,
   relative coordinates and permission checks.
   Decode complete HUD packets without disk writes. Isolate larger
   temporary transfers from each other and from durable address data.
   Verify cancellation and corruption cleanup without following missing links.
   Quote each standalone axis like the arguments of a complete command.
   Check the clipboard after simulated clipping and reject incomplete
   arguments in the inspector, coordinate parser and command dispatcher.
   For inputs beyond vanilla chat, test the inspector's confirmed paste
   through the native clipboard, paged transfer, live permission checks
   and the same durable travel path as the logical command.
   Bind a pending paste to the acknowledged HUD view at confirmation.
   Keep that view during ordinary movement. Retire it on correction or
   respawn even at the same pose. Recheck it before granting credit
   and on delivery of a decoded destination to the server thread.
   Carry an unsubmitted confirmation through a [packaged restart](docs/phase5-resume.md#p513-packaged-restart-and-stale-confirmation).
   Check the restored fraction, stale button and a new confirmed paste.
   Repeat on a single connection across two same-pose corrections. Verify
   the old confirmation cannot move the player, then use a fresh paste
   after delaying [START, a credit and the final decoded destination](docs/phase5-resume.md#p513-delayed-play-messages)
   to [cross dimensions and restart](docs/phase5-resume.md#p513-corrections-and-end-restart).
   Interleave [two players' active uploads](docs/phase5-resume.md#p513-concurrent-pastes).
   A correction retires only its owner's confirmation. Ordinary movement
   preserves the other player's view and remaining upload credits.
5. **Automatic enrollment.** Trace fresh creation, registry freeze, server
   startup, late registration, dimension entry and reopen. Use generator
   capabilities and dimension metadata to select a compatible adapter for
   every new dimension. Preserve seeds, intended terrain and rules, including
   changes from data packs and mods. Surface any unsupported case explicitly
   before bounded state is written. A rejected case still fails coverage.
   Distinguish pre-existing worlds from new dimensions. Preserve old saves,
   provide explicit reversible migration with conflict detection and recovery,
   and test interrupted migration on copies. Bind the live registry key
   to the session directory before opening entities, regions or POI.
   [Recovery and storage ownership](docs/phase5-worldgen.md#storage-ownership-before-enrollment)
   must remain intact as generator support expands beyond the current namespace.
   Test [nested dimension paths](docs/phase5-worldgen.md#nested-dimension-paths)
   in both creation orders, including adding a parent after a saved child.
   Keep separate edits at the same coordinates through restart. Diagnose
   overlap with an active storage directory before opening another store.
   Apply that check to offline copies. Before frame recovery, verify that
   later readers still open the same dimension and storage directories.
   Reject substituted links even when two saves have identical policies.
6. **World generation with enrollment (D48, D56, P5.12).** Follow the
   [world-generation plan and coverage matrix](docs/phase5-worldgen.md).
   [Preserve the six registered plans and placement records](docs/phase5-worldgen.md#d158-registered-placement-restart-evidence)
   before restarting the server. Compare the two lifetimes and check
   vanilla execution order independently for both Nether fixtures.
   Capture the [terrain band and horizontal chunk origin](docs/phase5-performance-priorities.md#frame-local-terrain-projection)
   with each generation frame. Check delayed generation against the
   original owner after a new frame is selected. Compare native and
   authored flat bands with direct exact projection and reopen saves
   written before the optimization.
   Derive [structure offsets](docs/phase5-coordinate-alignment.md#d100-signed-structure-cells)
   from signed sectors without constructing unused quotients. Reuse
   [random-spread candidates](docs/phase5-worldgen.md#d100-random-spread-candidates)
   within the exact generation capture and cell only. Check every
   registered placement and recheck after copying and scaling positions.
   Check [primary save creation](docs/phase5-worldgen.md#primary-save-creation)
   across the startup metadata write. Keep the creation check independent
   of generator eligibility, spawn, portal and dragon controller ownership.
   For a [primary noise world](docs/phase5-worldgen.md#primary-noise-spawn),
   reconcile the spawn in native properties with its logical anchor. Keep
   the entire startup preparation, then release its ticket before travel.
   Verify a remote save, restart and return under the original world key.
   Pair [native Nether storage and portals](docs/phase5-worldgen.md#native-nether-pair)
   only with the logical primary accepted in that save. Keep independent
   ownership for the legacy bundled graph and all other dimensions.
   Budget [portal preload](docs/phase5-performance-priorities.md#native-portal-preload)
   across ticks under both frame checks. Keep the complete vanilla
   search radius, selection order and native portal tickets. Check
   the cold footprint and measure linked travel in both directions.
   Bind the [native End arena](docs/phase5-worldgen.md#native-end-arena)
   to the same save and the original End type. Keep the controller at
   logical zero and preserve its gateway order when the physical frame
   moves. Route native credits back through the player's logical home.
   Validate the [End fountain search](docs/phase5-performance-priorities.md#end-fountain-search-at-first-entry)
   with closed and active fountains, all orientations and the saved
   arena. Measure first-entry backlog separately from time to a live dragon.
   Check [arena readiness](docs/phase5-performance-priorities.md#end-arena-readiness)
   without waiting on chunk futures. Verify the same dragon ticks after
   leaving the arena, moving the frame away and returning.
   Measure [section palette encoding](docs/phase5-performance-priorities.md#repeated-section-palettes)
   in fresh snapshots and ordinary saves. Keep each serialized section
   independently mutable. Check dry native terrain and void regeneration
   beside persisted edits across eviction and a second JVM.
   Trace uniform light from saved snapshots through compression and reload.
   Preserve the serialized bytes and prevent shared storage from escaping
   to third-party output streams or mutable callers.
   [Profile extension placements](docs/phase5-performance-priorities.md#private-placement-pages)
   during spawn preparation separately from save work after join. Replay
   recorded operations through publication. Check scheduled springs,
   delta pools and interrupted strands across page and index boundaries.
   Build per-world plans from the actual modified registries and generator.
   Compare against the [vanilla registration baseline](docs/phase5-worldgen.md#vanilla-registration-baseline).
   Trace selector branches separately from direct biome assignments and
   verify ore eligibility per biome before widening extension adapters.
   Compare the [bound placement plan](docs/phase5-worldgen.md#bound-extension-placements)
   with live biome assignments after Fabric modifications. Repeat on restart.
   Version [Nether glowstone extensions](docs/phase5-worldgen.md#nether-glowstone-extensions)
   in the storage owner. Test both signs of vertical travel, cross-column
   light, placement identity, and old owners with no new extension policy.
   Carry [native lava springs](docs/phase5-worldgen.md#nether-lava-springs)
   and their immediate fluid updates through owner publication. Verify
   their positions, light, scheduling and recovery across revisions.
   Exercise natural spring flow on server ticks after restart and
   profile identical terrain requests under both stored policies.
   Discover [Nether fire placements](docs/phase5-worldgen.md#nether-fire-patches)
   through the full native patch chain. Preserve prior owners and
   verify real generated substrates, activation, lighting and restart
   for ordinary fire and soul fire separately.
   Route [Nether mushroom patches](docs/phase5-worldgen.md#nether-mushroom-patches)
   through native filters. Verify independent height, lighting and floor
   reads from the source band, including writes from preceding stages.
   Preserve the recipe revision on reopen.
   Give [Nether vegetation](docs/phase5-worldgen.md#nether-ground-and-vegetation)
   real supporting terrain. Compare aligned surface samples in column,
   chunk and feature-owner paths. Discover root patches and multilayer
   vegetation by their behavior, including every weighted outcome.
   Bind [basalt pillars](docs/phase5-worldgen.md#nether-basalt-pillars)
   by the registered implementation and bounded placement chain. Use
   native shaft and footing placement. Count generated shafts only where
   independent source columns contained air. Compare their locations
   across translations and restart, preserving prior generation owners.
   Use the native [Nether weeping vines](docs/phase5-worldgen.md#nether-weeping-vines)
   feature in new extension plans. Preserve the full reach of a strand
   across source bands and arbitrate conflicts before writing any part.
   Check translated bodies, tip ages and supports through restart.
   Route natural [huge fungi](docs/phase5-worldgen.md#nether-huge-fungi)
   through vanilla layer searches and growth. Check both forest types,
   interruptions of earlier vines, clipping, cross-chunk cap writes and
   shroomlight propagation across translated frames and restarts.
   Bind the [Basalt Deltas features](docs/phase5-worldgen.md#basalt-deltas)
   by their native placement rules. Compare the full five-biome plan,
   both sizes of basalt column, both rock replacements, lava pools and
   magma rims. Keep still pool lava distinct from scheduled springs.
   Bind [twisting vines](docs/phase5-worldgen.md#nether-twisting-vines)
   to the registered warped forest placement. Keep each earlier owner
   on its recorded rules. Verify upward growth and conflicts independently
   of forest biome selection in standard terrain.
   Select [standard Nether biomes](docs/phase5-worldgen.md#standard-nether-climate)
   from the registered preset in source order. Compare climate values
   across signed frames. Verify the resulting quart palettes, runtime
   lookups, exposed terrain, placement and persistence together.
   Resolve [Nether plant support](docs/phase5-worldgen.md#nether-plant-support)
   against neighboring feature writes before publication, including a
   changed floor just below a visible slice. Keep older terrain reproducible.
   Compare the [two translated plans](docs/phase5-worldgen.md#translated-nether-inventory)
   with the checked vanilla registration ledger, independently of
   the in-process inventory count and the generated terrain.
   In D110 [trace delayed flat layers](docs/phase5-worldgen.md#d110-delayed-flat-layers)
   to the private column and preserve the separate rejection of inline
   biome placements even when their layer settings match exactly.
   Verify [density node identity](docs/phase5-worldgen.md#density-dispatch-in-packaged-worlds)
   in named and intermediary builds. Compare equivalent logical samples
   and FULL chunks before relying on development results for the client.
   [Pin density rules](docs/phase5-worldgen.md#density-provenance-on-reopen)
   before opening any store. Resolve older content provenance on copies.
   Preserve edits and reconstruct omitted pristine terrain with the original
   rules. Compare both sides of the boundary on server and client restart.
   [Compare pristine snapshots](docs/phase5-performance-priorities.md#pristine-snapshot-comparisons)
   before dropping a save. Persist unfamiliar tag implementations and release
   approvals when consumed or at server shutdown.
   [Replay published 5.7.8 storage](docs/phase5-worldgen.md#published-578-storage-replay)
   on the candidate JAR. Check signed frame reads and missing-record detection
   separately from real movement, chunk reconstruction and recovery.
   Preserve each dimension's identity and extend eligible terrain, carvers,
   features and complete structures in all directions. Prove the first
   unfamiliar biome, cross-edge feature, mineshaft and working settlement
   or fortress in FULL chunks, then widen coverage. Keep compatibility
   separate from measured cave, mineshaft and ore changes. Preserve D19
   overlap data and D22 placement. Revalidate performance on the combined
   build, including real modpacks and their matched controls.
   The [fixed-source adapter](docs/phase5-worldgen.md#fixed-source-adapter)
   versions fresh single-biome terrain separately from old saves. Route
   [Single Biome edits](docs/phase5-worldgen.md#single-biome-creation-screen)
   to the played Overworld while preserving the startup generator.
   Follow [Superflat settings](docs/phase5-worldgen.md#custom-superflat-worlds)
   through both the creation screen and dedicated server configuration.
   Match native layers and structure choices, respect intentionally
   empty terrain and keep the starting platform unique. For
   [datapack flat dimensions](docs/phase5-worldgen.md#automatic-flat-dimensions)
   retain the original layer floor, source height and full generator
   configuration when selecting a runtime window. Extend
   discovery beyond this subset without changing old world ownership.
   Exercise [ore conflicts at a mineshaft](docs/phase5-worldgen.md#ore-conflicts-at-a-mineshaft)
   in P5.6. Test other conditional writers, vertical overlap and interrupted
   saves separately. [Explicit logical generators](docs/phase5-worldgen.md#logical-generators-in-other-namespaces)
   use the actual world key even for foreign namespaces. Exercise the
   [automatic noise adapter](docs/phase5-worldgen.md#automatic-noise-enrollment)
   through both P5.1 lifetimes. Preserve ordered and repeated biome entries
   in [checkerboards](docs/phase5-worldgen.md#checkerboard-biome-sources)
   across frame changes, generation stages and restart. Carry authored
   Amplified biomes through [island surfaces and decoration](docs/phase5-worldgen.md#d96-amplified-biome-sources)
   as well as palettes, feature owners and queries. Require a compatible
   surface and decoration rule for every resolved entry.
   Capture [End center eligibility](docs/phase5-worldgen.md#d99-end-center-and-island-sampling)
   once per frame. Reuse only an identical horizontal sample from
   the seeded two-dimensional island leaf. Preserve height-dependent
   biome routers and independently verify signed center crossings.
   Preserve [authored End columns](docs/phase5-worldgen.md#d98-authored-end-biomes)
   inside the native band. Pin source identity, retain void outside it
   and require stable island noise, decoration and storage. Reuse the
   captured projections for native band and authored column lookups,
   preserving the separate Nether feature extent. For automatic
   tag sources, resolve after pack loading and pin the tag ID and ordered
   members to the save. Detect changes on reload and refuse a mismatched
   reopen. For
   [short authored types](docs/phase5-worldgen.md#registered-runtime-windows),
   select a registered runtime window before constructing the world and
   preserve the original registry entry and save definition. Exercise
   real join, respawn, portal and reconnect paths. Preserve native controls
   and protect existing saves. Keep P5.12 open.

#### General exact residue evaluation (D50)

The [first explicit query implementation](docs/phase5-coordinate-alignment.md#d50-explicit-numerical-remainders) uses the verified TREE alignment and checks power periods. Continue toward one representation-neutral
interface for obtaining a certified Euclidean remainder or a precise unresolved
obligation for a requested positive grid modulus. Record the expression,
modulus, proof dependencies and validity conditions. Share exact subresults
through the expression DAG. Never treat an unresolved result as zero or a
matching residue as proof of identity. Keep small local movement and carries
independent of the original expression size wherever possible.

| Expression family | Candidate evaluation and verification |
|---|---|
| Googolplex | Use modular exponentiation for `10^(10^100)` and verify independently against tractable decimal powers. |
| Finite power towers | Recurse over base, exponent and modulus. Check the small-exponent cases and non-coprime factors explicitly before using periodicity. |
| Graham’s number | Specify the arrow convention and recurrence. Investigate specialized hyperoperation residues with certified bounds for every reduction or stabilization. Cross-check small ranks and terms by direct construction. |
| TREE(n) | Validate the paper's precise function, parameter range, height assumptions and formal derivations before using any structural reduction. Handle small n separately. A lower bound on height alone needs a proof of stabilization for the requested modulus. |
| Factorials | Use proved divisibility when applicable and exact modular products otherwise. Test zero factorial and values on both sides of divisibility thresholds. |
| Composite expressions | Normalize signs, simplify with justified identities and evaluate shared subexpressions recursively. Test cancellation, carries, floor division and negative remainders. Keep exact and floor division distinct. |

The proposed families are research targets. Generalize any useful verified
method only over its proven domain and document unresolved cases. Derive
chunk, section, region, storage and portal alignment from the exact
coordinate. Keep a separate proof for canonical equality and ownership.

**Completion statement:** *Normal survival and exact continuous movement work across representations in every enrolled dimension. All new worlds and dimensions enroll automatically. Every copy round-trips exactly, and the full gameplay, performance and human gates pass.*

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
