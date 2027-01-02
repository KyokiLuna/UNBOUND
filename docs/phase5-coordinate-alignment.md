# P5.10 verified grid alignment and unresolved identity

The [December 17 preprint](https://hexagonmath.org/2612.03285v1)
reports a connection between a finite coloured-tree game and a tower
family. This audit separates the arithmetic of the family from the
game theorem. Explicit numerical queries now use the checked results.
Persistent ownership and direct travel to named charts retain their old alignment.

## Independent arithmetic

Let \(b_0=2\), \(b_{i+1}=2^{b_i}\), and \(L_i=4b_i-1\).
For \(i\ge4\), \(L_i+1=2^{2+b_{i-1}}\) has an even exponent of at
least 20. Use \(M=3\cdot 2^{20}\). Starting with \(2^{20}\), every
two extra exponent steps multiply the residue by four. The difference
from the old residue is \(3\cdot 2^{20}=M\). Induction therefore gives
\(L_i\bmod M=2^{20}-1\). This argument does not reduce a non-coprime
base by an unjustified period. Dropping the parity premise changes
the answer for widths divisible by three.

[ConditionalGrid.lean](../proofs/coordinates/ConditionalGrid.lean)
uses the Lean standard library. The result concerns the explicit family
above, independently of its proposed interpretation. Euclidean phases
are listed for positive and negative members.

| Grid width | Positive | Negative |
|---:|---:|---:|
| 8 | 7 | 1 |
| 16 | 15 | 1 |
| 192 | 63 | 129 |
| 256 | 255 | 1 |
| 512 | 511 | 1 |
| 1,536 | 1,023 | 513 |
| 2,048 | 2,047 | 1 |
| 12,288 | 4,095 | 8,193 |
| 131,072 | 131,071 | 1 |
| 1,048,576 | 1,048,575 | 1 |

For example, the positive member already sits at the last block of
a chunk. Its next block belongs to a different chunk. The negative
member sits one block into its chunk. For a known phase \(r\) and width
\(w\), the cell shift from the anchor after an exact displacement \(d\)
is \(\lfloor (r+d)/w \rfloor\). A negative fractional step across
the boundary changes the owner immediately. Eightfold lifts cover the
corresponding pre-scaling boundaries. These facts give relative shifts
without supplying the anchor's absolute quotient.

## Consequences for UNBOUND

- **Symbolic arithmetic.** TreeAddress tracks a coefficient and offset.
  It divides by changing the coefficient and using only the local offset
  for the remainder. TreeAddressTest explicitly checks this behavior.
- **Local alignment.** For the checked order-tree game, an unshifted
  named anchor's zero phase disagrees with every width in this table.
  A split that reconstructs the original symbolic expression can still
  select the wrong chunk. The residues above concern the unscaled integer.
  A rational multiple requires a suitable lifted modulus and exact carry.
- **Continuous progression.** The independent small example materializes
  \(L_4=2^{65538}-1\). Crossing either side of its signed cell boundaries
  is feasible. This cannot witness movement from a separately constructed
  numerical predecessor of TREE(3).
- **Identity.** Congruence at any listed width is shared by every member
  with index at least four. It cannot prove equality of members, identify
  the unknown height or authorize merging, splitting or moving saved data.
  An existing chart needs an explicit migration and collision audit.

## Formal source boundary

[Section 9 of the paper](https://hexagonmath.org/pdf/2612.03285v1#page=20)
identifies edition 1.0.0-rc1, commit
`9ee5e48e06eb868be19577b70ce8b858c5b86f43`, Lean 4.19.0, a pinned
Mathlib and a [companion archive](https://tree-arithmetic-barstein.barstein.chatgpt.site/).
The replay scope includes the embedding and size-budget
definitions, bridge between tree models, attainment, both height
bounds, axiom dependencies, the exact tower statement, signed
grid derivations and rejection of the changed-boundary control.
The author's own logs cannot discharge these checks.

### Source audit and reproduction

Download the [v1 Lean supplement](https://tree-arithmetic-barstein.barstein.chatgpt.site/TREE-Lean.zip).
The outer SHA-256 was
`98c4356f588fc19410d8c2b7b73f00662cb8d592b4a86d3055f067ecbd73a8b1`.
The nested proof archive digest was
`7a8d4ee88b2e283c991f480ce075fff0fd23c32e06f92b641927198b43bf142a`.
The [independent archive reader](../proofs/coordinates/audit_archive.py)
checks both artifacts, all 168 module hashes, the separate inspection
driver and all 147 excerpts against the indicated source lines. It never
invokes the supplement's Python. These checks establish consistency with
the published files. The nested ZIP contains no independent Git history
to authenticate the named revision.

```sh
python3 proofs/coordinates/audit_archive.py TREE-Lean.zip --stage replay
python3 scripts/memory_reserve.py --peak-mib 1024 -- bash proofs/coordinates/check.sh
```

Use a fresh output directory. The second command needs only Lean with
Std on PATH or an explicit LEAN executable. For the separate game proof,
use the staged Lean 4.19.0 specification and Mathlib commit
`c44e0c8ee63ca166450922a373c7409c5d26b00b`. Build TreeResults in
isolation, then run `proofs/coordinates/check_tree.sh` with the absolute
path to the staged `controls/ChangedBoundary.lean` and the rebuilt
modules and dependencies on LEAN_PATH. Check the boundary failure
itself. An import failure is inconclusive.

The local replay used a private toolchain, Lean 4.19.0 commit
`6caaee842e94`. Only the 930 cache entries needed by the four imported
Mathlib modules and their dependencies were fetched, using the pinned
project's cache hash calculation. Run one Lean compiler at a time
with `-j1` in a network-isolated namespace using read-only source,
toolchain and dependency mounts and a fresh object directory. This
trusts the Lean distribution and precompiled dependency objects.
It is a rebuild of the supplied tree sources, without an independent
kernel implementation or a source rebuild of Mathlib.

### Interpreting the definitions

The root in `FriedmanOrderBridge.Rooted` witnesses nonemptiness. Its
ancestor order is reflexive, antisymmetric and transitive with linearly
ordered principal downsets. The finite label count is the input.
`Emb` is injective, preserves labels exactly and preserves pairwise
infima. A root may map to a non-root. The two-colour `movement`
example forces that distinction. In `Indexed`, index zero has size
budget one when called by `playable`. Every earlier-to-later embedding
is forbidden. The table and order conversions prove both directions of
`spectrum` for every sequence length, and `maximumIff` transports
attainment as well as the upper bound. Lean checked `StandardTree.attained`,
`FriedmanOrderBridge.orderMaximum` and `TREE_eq_native` with only
`propext`, `Classical.choice` and `Quot.sound` reported.

A concrete storage issue is `TREE(3)/2`. The current integer parser
retains it as an affine chart coordinate. Every candidate tower value
is odd, so a numerical half has a nonzero sub-block component. The
two interpretations cannot be exchanged by just changing a remainder
function. Preserve serialized input, recover its interpretation and
inspect owner collisions before any conversion.

### Replay result on 2026-12-22

Under `build/gates/phase5/restart/requirements/grid/`, `audit.log`,
`bridge.log`, `full.log` and `link2.log` record the source checks,
14 initial modules and 155 remaining modules including the inspection
driver, followed by our linked proof. Direct compilation in import
order from those sources succeeded. The archive's earlier verification
logs were excluded. Lean rejected the unmodified negative control at
line 5 because the cited declaration has threshold \(k+4\) and the
control asks for \(k+3\). The independent proof's zero-phase control
failed in the grid deduction itself.

[TreeGrid.lean](../proofs/coordinates/TreeGrid.lean) proves the following
statements for the archive's order-tree game. Its two routes share
dependencies, so count one replay of that development.

- For every \(n\ge3\), both `TREEn.friedman` and
  `AllTreeArithmetic.orderIdentity` give a height large enough to
  apply the independent tower calculation. The two lower bounds
  differ by three. Both exceed the necessary threshold. Induction
  identifies the two tower definitions exactly.
- The table of twenty signed remainders applies to the game values.
  The checked small cases are \(\mathrm{TREE}(1)=1\) and
  \(\mathrm{TREE}(2)=3\).
- [AffineGrid.lean](../proofs/coordinates/AffineGrid.lean) proves that
  to recover the block modulo \(w\) and fractional numerator of
  \((ax+b)/d\), a residue of \(x\) modulo \(wd\) suffices for positive
  \(w,d\) and arbitrary signed integers \(a,b,x\). A second theorem
  handles signed relative cell carries. `scaledPage` links this result
  to the game for \(w=1536,d=8\) using the phase 4095 modulo 12288.
  A phase modulo 16 alone, for example, cannot distinguish 15 and
  31 when dividing by eight and choosing a block within a chunk.
- The linked `gridCannotIdentify` proves strict inequality for
  \(\mathrm{TREE}(3)\) and \(\mathrm{TREE}(4)\) while both satisfy
  every signed grid test. The only reported axioms of the linked
  results and the suffix theorems are `propext`, `Classical.choice`
  and `Quot.sound`. No unknown height was instantiated numerically.

The [finite tests](../scripts/test_conditional_grid.py) independently
exercise direct towers, an odd-exponent counterexample, opposite
boundary traversals and signed affine lifts. The proof over an
arbitrary displacement supplies local owner changes given the proper
phase. It gives no efficient absolute quotient for arbitrary scales,
no equality procedure for independent expressions, no migration
decision and no evidence of numerical entry through live movement.
Do not use the named anchor as a second world key.

The standalone suite passed with both Lean 4.19.0 and 4.36.0.
The initial affine proof used names that changed between versions.
The current proof derives the decomposition directly from Euclidean
remainder and uses the same source in both runs. The linked check
was repeated with 4.19.0 after this change.

## D50 explicit numerical remainders

The parser now handles modular expressions before expanding the left
operand. This path is selected only under an explicit `%` with a
`TREE`, `tower`, `graham` or `factorial` term. The result is an ordinary
nonnegative integer strictly smaller than the requested positive width.
The example `/unbound tp "(TREE(3)-7)/8%16" "80+(graham(64)%8)" "-TREE(3)%16"`
targets exactly (15, 83, 1). None of these operations turns a grid
remainder into a unique absolute address for an unevaluated expression.

| Term | Meaning and conditions |
|---|---|
| `10^(10^100)` | Existing exact decimal-power representation. Check mixed expressions against direct modular exponentiation using the materialized exponent. |
| `tower(a,h)` | Positive numerical base and nonnegative height. Height zero is one. Each step raises the same base to the preceding value. |
| `graham(k)` | Positive index. The first term is three with four up arrows applied to three. Each subsequent term uses the preceding term as the arrow count. Graham's number is term 64. |
| `TREE(n)` | Positive colour count in the checked order-tree definition. One and two colours use the separately proven values. Three or more use the tower theorem. |
| `factorial(n)` | Nonnegative numerical input. Zero factorial is one. A width at most the input divides the product. Otherwise multiply modulo the width, stopping if a prefix is already divisible. |
| Composite | Signed sums, differences, products, powers with nonnegative numerical exponents, nested remainders and exact division by nonzero numerical integers. Each divisor lifts the modulus by its absolute value before checking divisibility. |

The base, height, index, factorial argument, exponent and divisor must
themselves be supported numerical inputs. A raw symbolic chart as one
of these arguments leaves an unresolved obligation. The new functions
are evaluated in remainder queries. General persistent representations
of factorials, iterated arrows or arbitrary towers are still missing.

### Why the reduction works

For modulus \(m\), the solver proposes a period \(p\) from Euler's
totient by exact trial division. Prime factors shared with the base
must be handled too. For a threshold \(t\) equal to the original
modulus bit length, check \(a^{t+p}\equiv a^t\pmod m\) directly at
each step that reduces a large exponent. Multiplication by further
powers preserves the equality. Thus if \(e\ge t\), the lifted
exponent \(e\bmod p+pt\) is in the same class and beyond the
threshold. If \(e<t\), use the exact exponent. The capped calculation
retains exactly \(\min(e,t)\) for this decision, even when a small
exponent is zero modulo the candidate period.

For towers descend the width chain to one or height zero. Reconstruct
the residues in reverse order. Bases of one are handled explicitly.
Every tower with base at least two and height \(h\) exceeds \(h\).
For a checked chain with \(k\) steps, heights at least \(k+t\) therefore
have the same residue by induction from modulus one. The stable queries
use a common representative height \(3^{27}\), with an explicit check
that it exceeds the maximum admitted chain length plus the threshold.
The verified TREE formula uses height \(i+1\) in this convention.
Its lower bound exceeds this representative because already
\(b_4=2^{65536}\). A tower of threes of height three is \(3^{27}\).
Three triple-arrow three is a tower of threes of that height. The
recurrence for larger ranks never reduces the resulting tower height.

Every query has its own cache keyed by subexpression and modulus.
Repeated TREE terms share the unscaled anchor residue. Periods are
shared by requested width. No cache outlives the query. The current
262,144-unit work budget charges for width expansion, trial divisions
and factorial steps. A refusal is an error. No missing period, invalid
argument, fractional quotient or exhausted search returns a guessed
phase. This is a partial evaluator. The budget does not govern the
existing general integer parser's recursion or intermediate expressions.
Expensive arguments, proof-independent simplification, cross-form
equality and moving large synchronous evaluations off the tick thread
remain open. Modulus one cannot bypass a divisibility check.

### Implementation and evidence

[TowerReduction.lean](../proofs/coordinates/TowerReduction.lean)
proves the period lift, conditional stability for a finite chain ending
at width one and the height theorem for every positive Graham index.
Its internal arrow rank zero is one up arrow. Its internal Graham index
zero is the first term. `grahamGrid` reports only `propext` and
`Quot.sound`. [TreeGrid.lean](../proofs/coordinates/TreeGrid.lean)
identifies the paper's tower with the evaluator's one-level shift.
`reducedTree` proves the reduction for every colour count at least
three and every checked chain satisfying the stated depth bound.
It also uses `Classical.choice`. The direct period test is essential.
For example \(2^4\bmod 8=0\), whereas blindly reducing the exponent
modulo four returns \(2^0\bmod 8=1\). The theorems verify the
mathematical rules. They do not certify the Java implementation.

[GridResidueTest](../src/test/java/dev/kyoki/unbound/spatial/GridResidueTest.java)
compares finite towers with directly expanded powers, factorials with
exact products, googolplex with modular exponentiation, and the linked
game result with the 100-digit suffix printed by the rebuilt driver.
The separate Graham decimal check verifies the period at full precision
before iterating powers of three and checking stabilization. It also
checks refusal on work exhaustion, unproved arguments and inexact
division. Both claims about the named anchor are tested side by side.
The numerical phase of half the positive anchor modulo 16 is block 15
plus one half. The legacy sector and chunk split still uses the chart
offset. Nether conversion stores a coefficient divided by eight there.
The test recovers the numerical phase of the resulting affine term,
checks the sign and fractional numerator, then checks return travel.
A separately stored gameplay fraction must still be added before using
such a phase for an absolute position. Neither this test nor the
command that goes to an ordinary remainder constitutes entry into the
anchor from an independent numerical predecessor.

Evidence under `build/gates/phase5/restart/requirements/residues/`
includes the three initial failures in `red-junit/`, the arithmetic
proofs in `standalone-*.log`, the linked replay in `link2.log` and
the GPU-enabled regular suite in `regular-junit/`. All 954 tests
in 201 suites passed with zero skips. The separate slow suite and
D34 benchmarks were outside this run. All 10,000 sampled terrain
boundaries agreed exactly for fields and reconstructed surfaces,
including 628 corner cases. The Java suite used a 1,024 MiB worker
heap. The minimum passing sample after slab was 3,853 MiB. The JAR
in `regular-tested/` has SHA-256
`f1af0640756cd5a875b64ea9026cc030696d6fc576ad7ebc8d094bf526574c6c`.

P5.1 in `run-m8xkmy6h/` on December 22–23 passed the eight
`GridResidueTest` methods and the eleven required native cases.
The writer executed the two compact cases plus the boot harness.
The verifier executed all eleven plus boot. Both used isolated
1,536 MiB heaps and the minimum after slab was 4,636 MiB. The
teleport test dispatched the mixed query to (15, 83, 1) and rejected
a fractional query without changing the player or leaving a pending
travel intent. Both compact worlds reopened with the expected frame,
native player and saved edit. The recovery fixture deliberately threw
after restoring players. Server lag warnings were 2,189 ms on write
and 2,598 ms on verify. Timing parity remains open.

## Signed finite crossings

`SignedBoundaryGameTest` runs in a fresh datapack Superflat dimension.
Each case selects a window with no player present. The player starts
at the numerical predecessor. Movement then crosses the boundary,
reaches the successor and reverses in quarter-block steps on X, Z
and Y. No positioning command selects the boundary during a crossing.
The test supplies native velocity and compares each server position to
materialized integers plus quarter fractions. Arithmetic right shifts
of the independent signed integers give the expected chunk, section
and region indices. Each endpoint also passes through the exact
command writer and paste parser.

| Absolute boundary | Independent construction | Obligation |
|---|---|---|
| 2^63 | Shift one left by 63 | Both sides of the signed long range |
| 2^4096 | Shift one left by 4,096 | Carry and borrow between dense and paged storage |
| 10^4120 | Materialize a power of ten in the writer | Recover the same edits through a compact expression in the reader |
| 2^65538 − 1 | Four times 2^65536 minus one | L4 analogue with signed offsets relative to a power-of-two origin |

The initial two-process run in
`build/gates/phase5/restart/requirements/connections/boundaries-d8f2e1b/layers-launch/`
passed all eight signed routes. The first compact reader took about
124 seconds from join to completion, the second about 119 seconds.
Both thread samples (`decimal-stack.txt`, `decimal-stack2.txt`)
landed in the independent check's calls to `toBigIntegerExact`.
These times include the oracle and cannot measure ordinary player TPS.

### Bounded exact conversion

The compact form is (c × 10^e + a) / d. If w bounds the magnitude
bit lengths of c, a and d, then w + 4e + 1 bounds the numerator
including signed addition, since 10^e ≤ 2^(4e). D84 checks this
bound against the existing 65,536-bit arithmetic budget before
constructing the power and requires exact division. Otherwise the
paged algorithm remains available. The conversion does not modify
the source or cache the expanded digits. In `conversion-red.log`
and `conversion-green.log` the single 10^4120 − 1 conversion changed
from 402,567,712 to 22,480 allocated bytes on the calling thread.
These are allocation samples from a targeted test, separate from
process RSS, frame rate and the matched vanilla gate.

### Server evidence after D84

`vehicle-launch/{write,verify}-console.log` records eight writer
receipts with 49 movements each and eight verifier receipts with 97.
The expanded test passed on two isolated 768 MiB servers. Positive
and negative decimal readers joined at 22:18:20 and 22:18:22 and
finished at 22:18:21 and 22:18:25 respectively, to log precision.
The expanded suite adds mounted movement and floor collisions.
It is a functional comparison with a different workload.

Each writer checks native ground collision and creative flight before
saving a quarter-step offset. The second JVM connects at that offset,
moves back, repeats both crossings and submits 48 vehicle packets per
route to the play handler with a mounted player. The boat has gravity
disabled. The test drives the packet coordinates, including vertical
movement, and calls the native passenger positioning method. This
covers server acceptance, collision and rider position. It does not
simulate paddle input or exercise a remote client camera. There are
1,168 movements total, including 384 vehicle packets.

Four corner chunks per route retain distinct marker heights. Each
preserves the expected block and queued tick across restart. The
test also requires lit chunks and matching live, generator and chunk
biomes for the lower plains and upper void. Execution at the scheduled
deadline remains unverified. The actual clipboard,
independent multiplayer envelopes, crash replay, complete terrain
and light equality, dimension travel and navigation still need their
own evidence across these boundaries. A finite L4 test cannot supply
TREE(3)'s unknown numerical predecessor. P5.10–11 remain open.

### Broader arithmetic replay

The first combined spatial and P5.1 JUnit run exhausted a 256 MiB
test heap in `ExactInteger.range` during the huge diagonal stronghold
case. See `broader-red-xml/`. Keeping the same suite selection with
a 512 MiB test heap, direct memory capped at 128 MiB, metaspace at
256 MiB and code cache at 96 MiB passed 369 tests in 67 suites with
zero skips (`coverage-xml/`). D55 recorded at least 4,401 MiB
available after slab. All 131 Python checks passed. The remapped
JAR has SHA-256
`366596c110a3463a192c2574938f7a019313bd7b136b1372539f026fab31ef7f`.

P5.1 passed in `run-s2qvfkfc/` with an 896 MiB heap per server.
The archived reports contain 10 writer and 20 verifier cases including
boot. Both contain the signed routes. The verifier also passed
`logicalTravelRecoveryAtomic` after the deliberate players-restored
fault. D55 sampled at least 4,174 MiB after slab. The largest logged
backlog was 27,605 ms on the writer. The gate covers travel correctness.
The matched performance requirements remain open.

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

The D84 JAR also reopened all 36 published 5.7.8 storage records twice
in `packaged-storage-n35u4gaa/`, rejected a missing region and preserved
all 91 original and 93 copied file hashes. M4, M5 and M6 passed individually.

## Periodic stronghold pages

D85 addresses a real consumer of paged arithmetic. For a diagonal chart
near `2^(10^100)`, the ring index is the floor of that power divided
by 192. Its repeating binary quotient shares subtrees. Creating the
third face base by shifting `q = ring + 3` left one bit used to split
unaligned intervals all the way down the tree. The isolated baseline
allocated 375,756,384 bytes for this operation. The complete diagonal
test alone passed in 19.931 seconds under sampling on a 256 MiB heap.

For a positive shift s through 30, the factor F = 2^s fits the existing
positive signed integer multiplier. Extend the magnitude from b bits to
b + s with high zeros. For a page of width w and value x, emit the low
w bits of F x + carry and propagate the quotient by 2^w. Since x < 2^w
and the incoming carry is less than F, so is the outgoing carry. The
extra s bits absorb the last carry. Shared pages with equal incoming
carries reuse their results. Restore the original sign. Larger shifts
still use the exact range path. There is no change to storage or seeds.

The new checks compare both signs of 40 paged inputs at seven shift
counts against BigInteger, including the 30/31 transition, and reverse
the shifts. The periodic face regression checks independent doubling
and caps cumulative allocation at 16 MiB for the measured shift. The
existing exhaustive rational oracle, inverse queries at all corners
and translated charts remain required in StrongholdRingTest.

In `build/gates/phase5/restart/requirements/connections/rings-937bb43/`,
`broad-xml/` records 371 passes across 67 suites, with zero skips, on
the original 256 MiB worker heap. The diagonal case took 14.689 seconds.
Sampling and suite order differed from the isolated run. Allocation for
the one-bit shift was 10,390,328 bytes, down 97.2% in this comparison.
D55 recorded a minimum 4,309 MiB available after slab. All 131 Python
checks passed. M4, M5, M6 and M8 passed individually. The remapped JAR
`f5284f93d4be6cee94e1cc59668e49e1f045ff049655ba0a9b24a24759089d85`
reopened 36 published records twice, detected a missing region and
preserved all 91 original and 93 copy hashes in `packaged-storage-jt936apk/`.
These results leave peak gameplay memory, matched performance and
general numerical continuity open.

The expanded P5.1 gate passed in `run-r53ywv61/`. The writer and
verifier archived 10 and 20 selected cases including boot, with
signed boundary travel on both, and command dispatch, occupied
rebase and interrupted travel recovery on the verifier. Both saved
all dimensions before shutdown. The single-worker Gradle exporter
retired before each 896 MiB server. D55 budgeted 2,336 MiB including
1,280 MiB for non-heap use and 160 MiB for supervision. Minimum
availability after slab was 4,013 MiB. The writer logged 23,931 ms
behind and the verifier 2,903 ms. This is a correctness replay only.

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

## Signed restart consumers

The D86 artifacts are under
`build/gates/phase5/restart/requirements/connections/deadlines-14a34f6/`.
In `identity-small/GAMETEST_JUNIT.xml` the first four edits retained
their deadline of 10,000,015. Their sub-tick orders collapsed from
0, 1, 2, 3 to four copies of −1. The native world scheduler compares
priority and order across ready chunk queues. Position and deadline
alone cannot preserve that comparison.

### Native lifecycle

In the pinned 1.20.1 sources, WorldAccess creates an OrderedTick with
the world's next order. ChunkTickScheduler.scheduleTick calls queueTick
only when its type and position are new. WorldTickScheduler installs
a consumer at registration and removes it at detach. Native serialization
writes a relative delay and priority. Native activation otherwise starts
at minus the pending list length **in each chunk**. The existing section
format preserves assigned deadlines and order. The format 4 slab path
was missing those stamps.

Use the accepted enqueue branch on installed schedulers, excluding
initial generation callbacks. Retain the flag across detach and reload.
Read the scheduler pair that vanilla serializes, including through a
read-only WrapperProtoChunk. Keep the existing section path and
unstamped legacy activation. At addChunkTickSchedulers on the server
thread, advance the world's next order beyond both the saved assignments
and unpacked queues. Never lower that counter. Standalone metadata tests
also cover fluids, rejected duplicates, detached work, negative pending
orders, missing entries and overflow. This does not establish a global
order for new work submitted **before** a later chunk is admitted,
or reconstruct historic order numbers absent from older saves.

The first attempt relied on a simulation tag at a separate return hook.
In `columns-nbt.log`, 30 sampled lamp saves had a clock and 19 did not.
No sampled record had order stamps. After tracking actual admission,
`assigned-nbt.log` contained 54 sampled two-update records with both
stamps per update, including 18 without a clock. These are counts of
compressed records including successive saves, not unique positions.

### Focused replay

The `assigned/` writer and fresh verifier passed on 640 MiB heaps.
The minimum observed after slab was 4,263 MiB. The writer reported
2,009 ms behind, the verifier 2,602 ms. These accelerated runs cannot
establish sustained tick rate. The later read-only wrapper and local
movement changes require a separate integrated replay.

Each of the eight routes writes four exact queue receipts independent
of the pager. In addition, four lit unpowered lamps receive staggered
deadlines just before departure. The writer retires the last window too.
The reader checks initial block state and membership, waits for actual
native chunk readiness and checks the off state and removal by the next
eligible pass. It rearms the four lamps with later order values and
observes the transition on the exact game tick. This checks visible
effects and queue state, without counting idempotent callbacks.

The writer records one full command and three quoted axis tokens per
route. The new JVM reconstructs the fractional login position from zero
through both paste paths, including materialized-to-compact decimal
aliases. All 32 final-character truncations must be rejected. This
isolates the parser and persisted gameplay position. OS readback and
live multiplayer remain separate gates.

In the seed-zero datapack world, four full sections per route contribute
131,072 states and both light levels. The reader compares their exact
bytes, including the registry and property palette, and checks all 2,048
biome cells against the expected biome and generator. The first negative
sample was entirely air. A second check compares each aligned corner
column with the generator outside the fixture band, 15,872 positions per
route. All four upper samples remained void. The lower samples had
12,286, 12,278, 11,392 and 13,374 non-air blocks in both lifetimes.
These two consumers share the terrain field. This is evidence for the
enrolled Superflat generator and the saved windows, leaving independent
regeneration, other dimensions, crash and multiplayer coverage open.

### Integrated restart checks

P5.1 passed in `build/gates/phase5/run-qgoww42b/`, including command
travel, occupied returns, interruption recovery and the eight signed
routes. Both server lifetimes completed the signed test. Together they
checked 1,168 movement steps, the deadlines and orders of 32 edits,
32 restored lamp transitions and 32 fresh transitions. P5.7 passed in
`run-o3zjg93f/` for furnace and crop catch-up, unloaded simulation
after restart and pending piston events. Each isolated command reported

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

The 896 MiB heaps had explicit native limits. The guard observed at
least 3,809 MiB and 4,303 MiB respectively after slab. The worst
backlogs were 24,998 ms and 3,071 ms. See the console logs and the
[bounded profile](phase5-performance-priorities.md#bounded-restart-server).

### Signed X11 selections

For P5.13, point `UNBOUND_SIGNED_RECEIPTS` at the P5.1 writer's
disposable `runtime/world/dimensions/unbound_test/crossing/` directory
before running `python3 scripts/clipboard/run.py`. It reads only the
eight numbered coordinate receipts and, since D89, the eight corresponding
scaled receipts. Without the directory it still
replays the compact forms, without the cross-process comparison.

In `deadlines-14a34f6/x11.log` all eight lines report writer receipts
present, from `run-qgoww42b/gametest-1ebm638s-launch/`. The hidden
GLFW window wrote the full command and all three quoted axes for each
compact position. A separate xclip process read each native selection.
The paste path and Brigadier arguments recovered the exact login pose
including the quarter block. Both rejected all 32 final-character
cuts. The same run covered independent selections through 1,217,289
characters, superseded writes and inspection data. This used the
private-display wrapper with a 256 MiB Gradle heap, 256 MiB test heap
and one worker. The observed minimum after slab was 4,030 MiB.
Native tests on other platforms and multiplayer remain open.

### Copied page edges

D87 extends the same private X11 replay. Each point straddles the
chunk edges at physical X16 and Z−16 and a 256-block page boundary
that also carries into a different vertical sector. Use both signs
of sector 1, 2^63, 10^4120, googolplex and TREE(3). A separate reader
retrieves 20 full commands and 60 axis selections. Parse via both
the paste and command paths, retain three distinct fractions, then
check the containing voxel in the two overlapping pages.

All 80 selections passed in `owners-b495dc7/native.log`, as did the
32 selections compared with D86 writer receipts from `run-rr893dbx/`.
The test ran under the private display wrapper using the Gradle
worker classpath with standalone JUnit 1.10.2 and a 256 MiB heap.
The desktop clipboard remained separate. This covers exact local
chart positions and parser round trips. It does not prove numerical
alignment of TREE(3), live movement or platform-wide coverage.

### Independent block and fluid queues

The initial integrated checks above preceded a failure in
`generation/GAMETEST_JUNIT.xml`. P4.1's pending-neighbor control
schedules ordinary block work in only one of two worlds. The generated
water queues had the same two five-tick delays in both worlds, but
one serialized list also carried a deadline of 63 and orders −2, −1.
The slab writer had checked whether **either** scheduler had accepted
gameplay work before marking both. Check each scheduler separately
on slabs. Keep both for canonical section assembly.

The original two generation controls passed unchanged in
`split/GAMETEST_JUNIT.xml` alongside the eight signed restart routes.
Both writer and verifier executed the signed routes. Only the verifier
ran the generation controls. The 512 MiB server replays retained at
least 4,162 MiB after slab and reached 13,357 ms behind in verification.
The two independently created worlds in `run-qgoww42b/` and
`split-launch/` matched byte for byte on all eight terrain and eight
coordinate files (`split-compare.log`). This covers the sampled
seed-zero windows across two builds. It does not establish equivalence
of arbitrary generator implementations or unsampled regions.

P5.7 previously omitted both generation controls
(`pending-selector-red.log`). Require them alongside catch-up and
piston tests. All 133 Python checks passed in `split-python.log`.

### Corrected travel replay

With separate block and fluid capture, P5.1 passed in `run-rr893dbx/`
on both 896 MiB servers with the reduced metadata pool. Archived
reports contained 10 writer and 20 verifier entries including the
boot control in each. The expected players-restored fault exercised
journal recovery. All eight signed routes ran in both lifetimes.
The terrain and coordinate receipts also matched the earlier X11
source across all eight routes (`final-compare.log`). P5.2 and the
expanded P5.7 passed separately. Each isolated gate reported

```
GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING
```

Minimum memory after slab was 3,638 MiB in the travel run. The writer
logged 25,695 ms behind, the verifier 2,797 ms. Full Phase 5, matched
performance and human approval remain outstanding.

### Signed position seed fields

D88 preserves both legacy and numeric position streams. An axis
captures the exact numeric field only if both extreme signed int
offsets keep the same nonzero sign, wide encoding and magnitude bit
length. The absolute value is monotone on this interval. All interior
values therefore have the same sign and width. For base b, offset d
and either existing modulus m, the magnitude residue equals
`(|b| mod m + sign(b) * d) mod m`. The offset has smaller magnitude
than either modulus, so a single addition or subtraction of m suffices.
The worker hashes the original domain, sign, bit-length digest and
the same fixed-width residues. The field digest is separate from the
in-progress position digest. Workers share only immutable captured
inputs and the previously bounded 512-entry field cache.

Any change of width or marker takes the ordinary exact path. Named
charts retain their established serialization. Position seeds never
authorize ownership or establish mathematical equality. The local
TREE(3) cases leave its numerical alignment and continuous entry open.

In `build/gates/phase5/restart/requirements/connections/writes-c22fc23/`,
`comparison.log` compares c22fc23 with the D88 classes in separate
processes. Fourteen bases under both policies with 640 offsets each
produced identical bytes for 35,840 routing fields and 17,920 seeds.
The bases include 10^5000 materialized and compact, a divided
googolplex expression, a local named chart, and multiples of both
field moduli and their predecessors. Both output files have SHA-256
`18e076a2669fa8182ec30666d1328f4723a03f03683d044a43d3250ba2762a58`.
Five original extreme-offset outputs are pinned in
`GenerationSeedPolicyTest`. See the [allocation comparison](phase5-performance-priorities.md#shutdown-io-and-numeric-position-seeds).

The new Gradle build ran `logicalSignedBoundaryTravel` on a fresh
writer and verifier (`signed/write.xml`, `signed/verify.xml`).
D55 supervised each JVM directly at 1,312 MiB with no concurrent
launcher. The heap was 512 MiB, direct buffer, metadata and code
pools were 64, 128 and 64 MiB, and 544 MiB remained budgeted for
other native use. Minimum available after slab was 3,641 and 3,832
MiB respectively. The console still reported 2,096 and 2,428 ms
of backlog around startup. This is one restart selector only.

All eight signed routes completed 49 writer and 97 reader steps
each. Both signs of 10^4120 opened compactly on the reader after
materialized writes. The test compares light, terrain, biome keys,
column occupancy, copied player positions and native tick order,
including the lamp and vehicle checks. All eight terrain and eight
coordinate receipts also matched the earlier D86 writer byte for byte
(`world-match.log`). A private X11 replay using this new writer
matched all 32 selections and the 80 overlapping-page selections
(`native.log`). This does not cover multiplayer or numerical entry
into a named chart.

The production JAR SHA-256 is
`aaec933aa86bb93ebc7da88493262e9406a2f4ccd73c7d98657b0f9312d14a58`.
In `packaged-storage-v5e8zt70/` two new readers retrieved all 36
records per restart from published 5.7.8 and caught the missing-region
control. All 91 original and 93 copied file hashes were unchanged.

### Signed scaled selections

D89 adds two independent oracles for P5.10 and P5.11. In
`PortalScalingTest` select X at exactly one third above a signed
integer and Z at two thirds above its opposite. Hold Y at five
sevenths above the same integer. Test offsets −9 through 9 at
2^63, 2^4096, 10^4120 and 2^65538. Use materialized integer
numerators, Euclidean remainders and denominators 24 and 3
to check the compact implementation, including both inverses and
whole-command paste.

In `logicalSignedBoundaryTravel`, read the real player's position
at login and at every checked movement step. For each horizontal
axis independently form q = 4 × expected floor + residual quarters.
Division by eight must have floor ⌊q/32⌋ with residual (q mod 32)/32.
Multiplication by eight must give exactly 2q. Require unchanged Y
and both inverses. Store the original and divided commands and
their quoted axes under separate names. Read them on fresh login,
reject clipped text and recombine the three axes from zero.

For the [private X11 replay](#signed-x11-selections), divide each
aligned compact magnitude by eight before applying the small binary
offsets. This avoids reusing the server's sector split. The command
parser and paste consumer must recover the original and scaled
selections. The scaled destination is a test label. Native dimension
transfer, multiplayer, general proof of independent equality and
continuous entry into TREE(3) remain separate obligations.

In `build/gates/phase5/restart/requirements/connections/copied-eb3b261/`
the 15 focused tests passed in `thirds.log`. The disposable
`signed/write.xml` and `signed/verify.xml` runs passed across all eight
routes with 49 writer and 97 verifier steps each, 1,168 total.
The verifier used compact decimal frames for both signed 10^4120
routes. Each lifetime checked [126,976 column samples](phase5-worldgen.md#signed-flat-columns-and-light),
including 31,744 biome comparisons. All eight original terrain
and all eight original coordinate files matched the D88 writer
byte for byte in `world-match.log`. These selected 512 MiB heap runs
retained 3,784 and 3,718 MiB after slab at the lowest samples.
Startup backlog was 2,049 and 2,738 ms. D55 stayed enabled. The
combined P5.1 replay and TPS gate still require separate runs.

All 16 comparisons in `native.log` used the new server writer's
receipts, covering 32 original and 32 scaled selections, including
rejection of every final-character cut. All 80 page-edge selections
also passed. The JUnit launcher ran the clipboard suite directly
on private Xvfb with a 256 MiB heap. Minimum available memory after
slab was 4,230 MiB. This covers Linux X11 only.

The remapped JAR has SHA-256
`a48157945493073f4bea10673c83eff8ea20b478601698b8f4ddf04258f9c0a9`.
In `build/gates/phase5/packaged-storage-a64rzxxp/` two new readers
each recovered 36 records from the published 5.7.8 writer. All 91
source and 93 copied file hashes stayed unchanged. The missing-region
control was detected. This replay exercises storage only.

All 581 tests across 101 selected Java suites passed in `broad.log`
on the Gradle worker classpath. All 135 Python checks passed in
`python.log`. A subsequent 29-test focused replay in `eighths.log`
included an additional googolplex case. For e = 10^100, compare
the scaled 10^e with 125 × 10^(e−3) under both signs. Move by
quarter-block offsets around the inputs mapping to −512, 0 and 512
relative to the divided origin. Check the pasted value, section key
and hash, exact region, local slots and compact filename digest.
Equality is checked before routing. These are arithmetic and parser
checks with known offsets, independent of the live server movement.

### Reopened checkerboard selections

D91 uses the [reopened checkerboard walk](phase5-worldgen.md#reopened-checkerboard-columns).
The fresh reader saves commands and three quoted axes at each quarter
step in the original dimension and with Nether scaling. Recover each
position from zero and reject the last-character cuts in both formats.

Set `UNBOUND_BOARD_RECEIPTS` and `UNBOUND_TAGGED_BOARD_RECEIPTS` to the
respective reader directories ending in `dimensions/unbound_test/valley/board`
and `dimensions/unbound_test/valley/tagged_board` for the private X11
diagnostic. Retain `UNBOUND_SIGNED_RECEIPTS` for the eight earlier routes.
Without each directory the corresponding independent cases still run,
but no server comparison is possible for that fixture.

For P = 10^(10^100), independently construct the scaled magnitude
125 × 10^(10^100−3). Keep Y = P + 80 and scale Z = −P + 131,080 to
−P/8 + 16,385. The eight X offsets in quarters become thirty-seconds.
Send both the independent pose and the pose parsed from the server
command through the clipboard worker, GLFW and an independent xclip
reader. Compare both parsers, quoted axes and complete commands.
This exercises a local return at known coordinates. It does not prove
numerical entry into an arbitrary symbolic chart or physical portal transit.

In `connections/veins-1c9e0b7/final-x11.log`, all 48 positions had
server receipts. The 32 new positions came from the two D91 reader
archives. The other 16 came from the D89 signed writer. For each,
two inputs × four clipboard actions gave 384 native readbacks, with
each last-character cut rejected. The isolated Xvfb test used a
160 MiB heap and retained 4,046 MiB minimum available after slab.
Neither the system clipboard nor a visible Minecraft client was used.
This covers only the Linux X11 path.

### Clipboard ownership after restart

D92 adds the writer's step zero to each checkerboard, in its own
dimension and in Nether units. The GameTest reader must recover those
selections at login from a zero base. It must reject clipped forms.
The harness freezes the original four-line files beside the writer XML
before the reader can replace any files. Use each complete archive for
its corresponding board receipt variable in the private X11 diagnostic.

Let P = 10^(10^100). For each k used here P/2^k equals
5^k × 10^(10^100−k). Use this second expression to construct the
expected section, slab and region coordinates without calling grid
division. In original units use k = 4 for the horizontal sections
and 9 for the regions. After Nether scaling add three to k for X
and Z. Y stays at section P/16 + 5 and coarse sector P/2048. The
Z section displacement is 8,192 or 1,024 and its region displacement
is 256 or 32. One to four quarter steps west borrow exactly one X
section and one region, even when the scaled displacement is only
1/32 of a block. Region-local X must be 31 on the west and zero at
the start and return. Compare the exact keys before comparing routing
digests. Check the inverse scaling on the pasted values.

These identities apply to the specified decimal power. This is local
movement and numeric storage routing evidence. It cannot determine
the height in the TREE formula, prove general equality or substitute
for a real interdimensional transfer.

In `connections/columns-e008067/final-x11.log`, all 52 cases had
actual receipts. There were 36 checkerboard cases from the new
writers and readers, and 16 from the earlier signed writer. Across
both independently constructed and server sources the private X11
diagnostic passed 416 readbacks with clipped-text rejection. The new
ownership and inverse checks use the 36 checkerboard positions after
single-axis reconstruction. The independent run without either board
archive in `compact-x11.log` is separate and earns no server credit.

## Signed diagonal paste

D93 checks the eight P5.1 login positions and their scaled forms
after external X11 reads. Use independent signed integers for 2^63,
2^4096, 10^4120 and 4 × 2^65536 − 1. At boundary B the saved
quarter counts are 4B minus 3 for X and 4B minus 4 for Y and Z.
Shift the counts right by two for blocks. In the Nether shift both
horizontal counts by five instead. Take nonnegative remainders to
verify all fractions. Compute section, sector, slab, region and slot
directly from these floors. Compare the entire key before checking
the numeric routing digest.

From each pasted login pose start a separate diagnostic at
(B−1, B−1, B+1). Advance in quarter steps to (B+1, B+1, B−1)
and return. Reconstruct each next position from three independent
pasted axes and a bounded physical displacement. Check command paste,
the scaled position and inverse at every step. The 17 points per
route include both endpoints and the repeated start.

In `connections/climate-f18e9b6/x11-wrong-z.log` a deliberately
reversed scaled Z expectation failed on the first route. With the
correct oracle `final-x11.log` passed 1,088 new readbacks over 272
positions, plus 416 readbacks for the original 52 server-backed cases
using D89 signed and D92 checkerboard receipts. Clipped selections
were rejected. The diagonal trace uses synthetic motion. Only the
login and board poses here have server receipts. This does not prove
general expression equality, numerical TREE entry, native diagonal
travel or clipboard behavior on other platforms.

## High zero padding

A D93 thread sample caught the signed diagonal stronghold case in
ExactInteger.resize during addition. D94 tests q + q for
q = floor(2^(10^100) / 192) + 3. This is the position of the
third face in that ring's local enumeration. The existing small
shift test computes the same result by carrying through pages.

The low width of an internal node with total width n is the greatest
power of two strictly below n. Widening to m ≥ n never shrinks that
split. With an unchanged split the entire low child remains valid.
Otherwise the new low width is at least twice the old low width,
hence at least n. The original node fits wholly in the low child
and the high child is zero. The recursive target is smaller in
both branches. Use the existing general range operation for shorter
spans and for nonzero leaf or fill nodes. The rule extends only
the magnitude. It leaves signed arithmetic, general range extraction,
the page format and the rules for symbolic equality unchanged.

The oracle covers 144 signed sums at widths 4,097 through 32,769,
including both sides of an 8,192-bit root change, gaps around the
256-bit page boundary and widely separated widths. Compare integer
results in both operand orders, exact bytes built separately from
BigInteger, and subtraction after deserialization.

In `connections/padding-4a7b4c6/` the standalone A/B probe compared
three adjacent choices of q (displacements −3, 0 and 3) for all four
faces. All 12 sums agreed with small-factor multiplication in each
build. The zero base allocated nothing. For the other nine operations
allocation fell from 11,100,880–20,319,152 bytes to 900,808–1,535,256.
The independent regression in StrongholdRingTest failed at 20,108,296
bytes (`red.log`) and passed at 977,160 (`green.log`) against a new
4 MiB limit. All 20 tests in ExactIntegerTest and StrongholdRingTest
passed on a 192 MiB heap. Replaying D89 and D92 receipts on private
X11 with the new arithmetic passed the 416 receipt-backed reads and
1,088 additional signed trace reads (`final-x11.log`). These are
allocation totals per operation and local routing checks. They cannot
establish whole-client RSS parity or numerical alignment for TREE.

In total 179 Java cases passed across four separate workers. In
addition to the 20 arithmetic cases, 78 coordinate cases and 71
registry and storage cases passed on separate 208 MiB Serial GC
heaps. The mixed G1 failure in `affected.log` remains recorded.
All ten native stronghold adapter cases passed on a 224 MiB heap
in 161.072 seconds. The tenured space was still full at 144 seconds.
The change reduces individual temporary allocations without resolving
overall heap pressure. All 142 Python tests and M2 and M4 through
M8 passed individually.

The remapped D94 JAR has SHA-256
`251ce07b9c4bd257390aedb56e53dd39b7d30a0f28b51262d6f08c2a4a1a46ce`.
In `packaged-storage-e99isd_w/` it reopened 36 published 5.7.8 records
twice, detected the missing region and preserved all 91 original and
93 copied file hashes. The installed-tag server test and the full
performance and acceptance gates still need separate runs.

## Contiguous fractional endpoints

D95 follows the D94 mixed-worker failure in the megabyte paste case.
The text reader creates a position once per digit. The next run can
use that same immutable endpoint. The binary reader consumes both
indices as before. A dense start can reuse the previous dense end
only when their signed bytes agree exactly. The previous end has
already passed the canonical decoder. All other starts take the
normal path. Neither numeric equality nor a hash can replace this
check. No cache retains copied coordinates.

The reader still requires ordered nonzero digits, positive lengths,
nonoverlap and merged adjacent equal digits. Freeze the validated
list directly. Adding or subtracting an integer shifts only the
floor. In two finite values of equal floor the first differing
nonzero run determines order. If it starts earlier it wins against
zero. At equal starts, compare digits. At unequal ends of matching
digits the shorter run has either zero or a different digit there
by canonicality. This also works at negative floors. Rational
comparisons retain their separate path.

Evidence under `connections/decimal-fc4fd67/`:

- `red.log` failed the shared endpoint check and allocated 49,078,840
  bytes on the third 1,219,082-character command round trip. In
  `extra.log` the same operation allocated 39,543,568 bytes
  (12,471,712 write, 27,071,856 paste). The tighter 40 MiB check
  replaces 48 MiB. All 17 cases passed, including 240 signed pairs
  in both orders, a digit at 10^100 decimal places, unchanged wire
  bytes and six malformed run controls.
- `affected.log` repeated all 22 D94 mixed suites together on
  208 MiB G1, with immediate VM exit on heap failure. All 149 passed
  in 37.728 seconds. No change to the copy size or order. This
  establishes one successful replay, not a whole-game RSS result.
- `final-x11.log` passed 1,088 synthetic crossing reads and 416
  reads against prior server receipts using the new arithmetic.
  Private X11 is separate from native player movement.

Gradle built the JAR plus both test source sets in one launcher
JVM (`compact.log`, 256 MiB heap, 148 MiB metadata, 16 MiB direct,
24 MiB code, one active processor). SHA-256
`1a49611598a8d0fff61354b975a9387877bfa679ced01ef5f40a99358c249b77`.
In `packaged-storage-ci51ch57/` it read all 36 published 5.7.8
records twice, detected the missing region and preserved all 91
original and 93 copied file hashes. All 142 Python tests passed.
M2 and M4 through M8 passed individually.

## Signed high cancellation

D97 follows samples from the extended D96 mixed run. The validator
subtracts the length q of a stronghold face from a candidate index.
Trimming the leading zeros of the answer took the general range path.
A second sample found trimming during repeated chunk projection from
a distant sector in a preferred-biome search.

For a canonical branch of width n and low width L, L is a power of two
and L < n ≤ 2L. If its last set bit lies below L, only the low child
matters. Otherwise the surviving width is still in (L, 2L], so keep
the entire low child and trim the high child. An exact shorter leaf
keeps its unsigned payload and passes through the usual fill check.
The all-zero case returns zero before descent. This rule cannot trim
an arbitrary slice. Nonzero starts still use the range operation.

For a radix magnitude with a single set bit k and a positive small
borrow b, 2^k − b is the k-bit complement of b − 1. The small offset
fits the low page and the original magnitude exceeds the dense cutoff.
The result cannot change sign. The low child of an extended offset
always has power-of-two length, hence two equal halves until the
bounded leaf. A nonzero bounded limb and uniform high fill cannot
merge across this split. Precompute the page width and reproduce the
existing five-field hash with integer arithmetic. Keep weak references
and check full keys on every hit.

A generation worker can reuse the exact X and Z chunk bases only for
the identical immutable SimulationOrigin. The one-entry hint is weak.
A different origin or a collected entry recomputes both products.
The ordinary dense path bypasses the hint. This reuses no mutable
world, biome result or reduced coordinate. The physical halo and
cross-space checks still guard the conversion.

Evidence in `build/gates/phase5/restart/requirements/connections/trim-bf1ae3f/`:

- The two new signed controls check 78 cancellation and 56 borrow
  cases against independent integers, canonical bytes and recovery or
  inverse operations. They include both sides of the dense cutoff.
- `red.log` recorded 1,726,448 bytes to subtract q from 2q − 1 and
  35,062,888 bytes for 16 corner queries at signed 2^(10^100) chunk
  offsets. The intermediate `green.log`, `borrow.log` and `pages.log`
  each missed the 8 MiB projection limit. In `hash.log` subtraction
  used 990,288 bytes and the same queries used 6,335,232 bytes.
  Across twelve combinations of face and adjacent ring, `ProbeTrim`
  compared subtraction with the independently formed preceding index.
  These are single-thread allocation totals. They do not establish
  server RSS, gameplay frame rate or continuous numerical entry.

### Live page metadata

The first 24-class replay after trimming still ran out of heap on G1
at 208 MiB (`affected.log`). A full collection retained 205 MiB.
The same 24 suites passed all 170 cases on G1 at 256 MiB in 60.087 s
(`larger.log`). This larger run did not resolve the 208 MiB failure.

To measure the live data, `Live.java` builds all 224 local candidates
in the signed diagonal test, holds the ring object and list through
two collections and interner drains, then takes a live heap histogram.
The initial `live.log` included 406,023 plain WeakReference objects,
125,984 ExactInteger objects and 124,573 radix nodes. Most of the
widths repeat across the nodes. The lookup keys allocated fresh weak
references for children which already had registered weak references.

Reuse the child's registered weak reference. The parent still owns the
child strongly for its entire lifetime. The lookup metadata cannot
keep the child alive. A queued removal still uses the exact key and
reference pair. Intern ordinary dense widths using weak keys and weak
values under the existing lock. This excludes composite and symbolic
widths so an equality decision cannot change their encoding.
`width-red.log` failed the shared-width assertion. `width.log` checks
distinct low children, shared high child and width, both round trips,
790,544 bytes per measured subtraction and 5,002,984 bytes per 16
lookups. After the change `shared.log` measured 27,048,384 total live
bytes versus 59,726,456 in the initial standalone process. The histogram
includes JVM infrastructure and differences in collection timing.

### Final D97 validation

The original 208 MiB G1 mixed load passed all 170 cases in the
24 classes in `affected.txt` with the candidate classes first on
the classpath (`weak.log`, 53.742 s). This preserves the complete
stronghold corner enumeration and both native adapters. No tests
were removed to fit.

Gradle built the remapped JAR and both test source sets in one JVM
(`compact.log`). SHA-256
`b7e23e9b64680d9fc47dbb75b47658c9d936f2da1fc2b88995d0d98a639c8023`.
All 104 cases from 13 further compiled suites passed in `land.log`
with a 208 MiB G1 heap. The magnitude fuzz suite checks three million
axis samples and one million frame projections over five ordinary
and arbitrary-precision magnitude groups, both signs. Across 10,000
production terrain boundaries including 628 corners, maximum field
and reconstructed surface disagreements were both zero. The run
also covers vertical generation, translated Amplified islands, native
sparse lighting and lighting serialization.

The private X11 replay (`final-x11.log`) passed 1,088 synthetic reads
and 416 reads against 52 prior receipt sets. No visible client or new
server receipt was involved. The packaged reader in
`packaged-storage-x6h8vp0j/` reopened all 36 prerelease records twice,
preserved 91 original and 93 copied file hashes, and detected the
missing region. All 142 Python tests and individual M2 and M4–M8
checks passed. These results cover isolated cases. The installed-tag
server test, live movement and clipboard matrix, unproven symbolic
identities, dimension compatibility and matched vanilla comparison
remain open.

The Gradle classpath replay in `final.log` repeated all 170 cases at
208 MiB G1 in 50.026 s, with zero skips and failures. The guard's
minimum passing sample after slab was 3,320 MiB. Across the 16
queries the worker allocated 5,003,360 bytes. Face subtraction used
746,208 bytes. The 1,219,082-character command round trip still
allocated 39,543,568 bytes in the third measurement.

## D98 signed End clipboard crossings

The [End adapter checks](phase5-worldgen.md#d98-authored-end-biomes)
exercise the generator with opposing sector magnitudes. The clipboard
test deliberately uses the same sign on both axes so the high terms
cannot cancel in the cell oracle. Take P from 10², 10^4120 and
10^(10^100), and s from ±1. At sectors sP and sP + 1 there are 8,192
chunks per sector. P has residue one modulo three. In the three-cell
scale-zero checkerboard, the expected index is therefore
`floorMod((2s + 1) × 8192 + 2b, 3)`, where b is −1 for the quarter
step below the corner and zero otherwise.

At Y 0 and 256 take simultaneous XYZ offsets −¼, 0, +¼, 0, −¼.
Continue each displacement from the axes restored by an independent
X11 reader. Parse the command too, reject clipped selections, check
exact section and storage ownership, then recover each fractional
pose and checkerboard cell in three translated frames. This checks
six signed sector values and 60 positions including both return paths.
It does not establish live entry from ordinary coordinates, independently
constructed TREE equality or physical multiplayer continuity.

`build/gates/phase5/restart/requirements/connections/end-e5bbe07/final-x11.log`
passed 240 new selections, the previous 1,088 signed trace selections
and 416 checks tied to 52 prior server receipt sets. The new End poses
are synthetic, with no new server receipt. Keyboard, rendered-client
and restart coverage remain open.

## D99 signed End center crossings

A signed displacement reaches the central End biome through different
faces on each side. On the X or Z axis, chunk −64 begins at −1,024
and chunk +64 ends before +1,040. At each face paste steps −¼, 0,
+¼, 0, −¼, 0 relative to the boundary. Retain the other horizontal
axis at ½ and Y at 64⅛. Use the restored axes for the next step.
The expected inside half is inclusive on the negative face and
exclusive on the positive one.

Repeat with a signed sector displacement of 2^32, 2^4096 and
10^(10^100). Each has the same low word as zero. All must miss
both the central disk and the native island square. At every pose
test the [actual projection](phase5-worldgen.md#d99-end-center-and-island-sampling)
under three horizontal and vertical frame shifts.

`build/gates/phase5/restart/requirements/connections/end-sampling-9cf0003/final-x11.log`
passed 384 new selections at 96 positions, 240 authored End board
reads, 1,088 signed trace reads and 416 reads checked against the
52 saved server receipt sets. This verifies local signed arithmetic,
exact paste and finite center selection. It supplies no live movement,
numerical entry or universal equality proof.

## D100 signed structure cells

A random-spread grid needs the physical block at the lower corner of
the containing placement cell. Let C = 8,192 chunks per sector, s be
the sector index, x the physical chunk offset and w the spacing.
For ordinary numerical coordinates the cell offset is
`floorMod(C × s + x, w)`. Replacing s by its Euclidean residue modulo
`w / gcd(C, w)` changes the input by a multiple of w. Since C is a
power of two the gcd is the smaller of C and the lowest set bit of w.
All powers of two through 4,096 therefore share the zero displacement.
For other native spacings, even the largest reduced index times C plus
a physical query including its halo fits in a signed int. Keep checked
arithmetic and validate the tighter query limit before a cache hit.

For paged magnitudes with dense page lengths, grid widths through
32,768 can use one temporary table of binary place values. Entry i
is 2 raised to 2^i modulo the requested width. The initial entry is
2 modulo the width and each subsequent entry squares its predecessor.
Combine a low page and a high page by scaling the latter by the
place value for the low length. A run of ones contributes the place
value of its full span minus one. A zero run contributes zero.
Compute shared page residues once per query. Even the largest product
of two residues plus a residue is below 2^30. Apply Euclidean sign
correction only to the completed magnitude. The existing dyadic and
tripled-dyadic routes remain. Larger widths use the existing general
operation. No coordinate or width becomes invalid at this switch.

Named sectors continue using the existing saved chart offset.
In particular, this optimization does not establish the numerical
origin of an independently constructed TREE expression. It neither
moves persisted cells nor assigns a new persistent identity.

Evidence in
`build/gates/phase5/restart/requirements/connections/spread-feded8c/`

- `red.log` used 9,838,336 thread-allocated bytes in the third
  construction of a fresh grid and five first-use lookups at sectors
  2^(10^100) + 37 and −2^(10^100) − 3. Reducing the sectors before
  projection brought this to 1,857,680 in `green.log`. Reusing place
  values brought it to 548,968 in `weights.log`.
- At 2^(10^100) − 3 the seven remainder queries allocated 7,921,736
  bytes (`weight-red.log`) and then 130,672 (`weights.log`). Their
  oracle uses BigInteger directly. Both signs of a 16,385-bit integer
  with a mixed lower tail match all 4,096 spacings. The compact
  googolplex case crosses both X and Z faces and returns at each
  spacing, checking 20,480 positions against independent residues.
- Keep the [registered candidate comparisons](phase5-worldgen.md#d100-random-spread-candidates)
  separate from actual structure eligibility and persistent ownership.

The expanded eleven-suite run (`verified.log`) passed 48 cases,
including 50 signed placement controls on scaled TREE chart offsets.
The private X11 test used the candidate overlay in `weights/` and
checked four placement widths from each pasted pair of sectors and
local chunks. The reference divides the original unsplit positions
by sixteen with signed floor rounding. The 16 receipt-based signed
poses and 272 synthetic signed poses give 1,152 two-axis placement
comparisons. The complete replay (`final-x11.log`) passed 1,088 signed
synthetic reads, 416 reads from 52 earlier server receipt sets,
240 authored End reads and 384 End center reads. No live gameplay
or fresh server receipts were collected.

## D101 signed leaf encoding

The same exact stream carries compact storage owners, fractional run
endpoints and binary clipboard payloads. A 70,000-digit fraction can
write 140,000 endpoints, read them and write them again for canonical
verification. Even one temporary array per endpoint matters here.

A dense integer with BigInteger bit length b needs 1 + floor(b / 8)
signed bytes. For negative values b measures the complement, so −128
fits in one byte and +128 needs two. Only after proving the length is
at most four bytes can the writer extract a checked signed word.
The three-byte reader sign-extends the high byte and appends an
unsigned short. All four widths use the same minimal-length check
before a previous endpoint may be reused. Longer leaves, radix DAGs,
decimal powers and named addresses keep their old formats. Neither
disk records nor command syntax have a new version.

Evidence under
`build/gates/phase5/restart/requirements/connections/leaves-663a686/`

- `red.log` failed the new 32 MiB check at 39,543,568 bytes. The
  signed byte oracle compares all values from −32,770 to 32,769 and
  seven neighbors at each sign of 2^k for k in 7, 15, 23, 31, 39, 63,
  127, 255 and 4,095. It checks exact bytes, independent input, full
  consumption, endpoint reuse and adjacent distinct values. Sign-padded
  or incomplete forms must fail even when the previous endpoint matches.
- `LeafBatch.java` and `batch.sh` used fresh JVMs in old, new, new,
  old order with a 124 MiB serial heap. Each JVM ran ten passes on
  65,536 seeded signed values spanning one to five bytes plus a
  1,219,082-character command. Compare the final streams and commands
  byte for byte across all four JVMs. The 393,002-byte binary stream
  had SHA-256 `12d6b2decfcf6c80e72f7c0ffa83e4e738bc6470149afb9791737fdabdd3bd99`.
  The command had SHA-256 `060fb762b71a7188823e7348791f1254bbbcdcad34ee9b25b3f8cf7b73788bf7`.

Medians of passes four through ten pooled by build in `batch.log`.
Bytes measure calling-thread allocation. Read time includes copying
the output buffer and checking every decoded integer.

| Operation | Bytes at 663a686 | Bytes at D101 | ms at 663a686 | ms at D101 |
|---|---:|---:|---:|---:|
| Write signed integers | 1,572,864 | 313,296 | 3.62 | 3.34 |
| Read and compare | 14,013,992 | 10,337,440 | 4.55 | 3.53 |
| Command copy and paste | 39,543,408 | 26,100,872 | 42.10 | 39.27 |

`steps.log` covers eight signed region and slab edges, with 17 poses
each. Each movement starts from the previous pasted axes. The sparse
residual at 10 raised to the negative absolute index survives opposite
quarter steps, whole-block carries and return. The reference uses
independent block floors and region slots. This is a displacement test.
It supplies no native walking, flight, vehicle or multiplayer evidence.

`final-x11.log` covers 48 poses at the predecessor, boundary and
successor for both signs of 2^7, 2^15, 2^23 and 2^31. At each index
test slots (0,31) and (31,0) with the same signed region and slab
indices as the compact stores. All 192 independent reads, axis and XYZ
parses, slot checks and clipping controls passed. The full private
display run also repeated the 52 prior receipt sets, signed diagonal
traces, both End fixtures and the large selections.

### D101 cross-version storage

The isolated JAR has SHA-256
`cc663b4cf538a0387c9f1f4ea9131c9f45f58ef8c97e423e8631cf726744c4a9`.
Java 17 compiled the changed class and its nested classes. Remapping
the complete named archive through TinyRemapper 0.10.3 changed only
the ExactInteger family relative to the D100 direct remap. Verify
the previous bytes against the D100 package before replacing this
family and every retained entry after assembly (`overlay.log`).
Archive integrity, jar-clean, palette-refmap and density-remap passed.
`jargrid.log` passed 84 cases in nine suites on the diagnostic JAR.
`final.log` passed 146 cases across 21 named suites, including the
new movement trace. Counts overlap. `python.log` passed 142 checks.

In `build/gates/phase5/packaged-storage-ertuf1bf/` the original 5.7.8
writer's 36 region, entity and POI records matched through both
candidate reopens. All 91 original and 93 copied file hashes stayed
unchanged. The missing End region was detected. On two separate
disposable stores each version wrote two opposite slots for each of
24 signed owners. In fresh JVMs the other version verified all 48
payloads, generator versions and absence from neighboring slabs and
unscoped columns. Each store held 24 owner files and 24 bodies.
All file hashes remained unchanged on reopen.

Repeat this on the normal Gradle output before review. The isolated
measurements do not establish whole-game RSS, generation time, live
recovery, compatibility with every generator or general equivalence.

## D104 clipboard to storage

The D102 third pass in
`build/gates/phase5/restart/requirements/connections/routes-dc2fcc8/final.log`
allocated 9,111,496 bytes for the 1,219,082-character command and
16,988,656 for paste. The old writer cloned the full binary payload
before Base64 and built an extra quoted string for each axis. The new
writer passes the live byte interval, including the CRC, to the JDK
encoder and adds the three sets of quotes during final concatenation.
Standalone selections retain their own quotes. The writer goal is
under 8 MiB within the existing 32 MiB total on pass three. Compare
latency separately. This measures thread allocation, not client RSS.

The new parser control uses 50 signed inputs around five byte widths,
including the dense-to-paged transition. Each has a residual of
10 raised to the power −2,147,483,649. Frame the public binary values
independently of the writer and compare the complete command strings.
Test all three encoded tail lengths, the inspection grammar and paste.

Previously the private X11 selections and the 48 cross-version records
used matching positions in separate tests. The new display test builds
a disposable store from signed chunk integers. After closing it, use
each actual X11 command to read a unique marker and the three separate
selections to write that complete command. Only one index can stay open.
Close the editor and read by the original integer keys. Compare every
command and both parsed positions, check isolation in Y and require
24 owner descriptors and 24 bodies. This exercises pager lifetimes in
one JVM. The separate process, server, crash and multiplayer gates remain
open. No live crossing or mathematical equivalence follows from this test.

D55 refused both targeted compiler jobs and the private display replay.
See `recovery-f588c16/{old-writer-admission,new-writer-admission,x11-resumed}.log`
under the same connections directory. See the subsequent [replay](#replay-at-de3e00d).

## D105 player fractions at scaled anchors

The earlier [affine result](#replay-result-on-2026-12-22)
addresses the anchor itself. A gameplay axis also retains an independent
sub-block displacement. For example, for the tower family above the
positive half-anchor has phase 15½ in a 16-block chunk. A displacement
of ½ reaches block zero in the next chunk. Keeping only the stored ½
or only the anchor phase misses this carry. Treating the initial legacy
chart block as a numerical floor would also be incorrect.

For signed integers \(x,a,b,c\), positive integers \(d,e,w\), and
\(r=x\bmod(wd)\), consider the exact position

\[
p=(ax+b)/d+c/e,\qquad N(x)=(ax+b)e+cd.
\]

Write \(x=r+qwd\). Then \(N(x)=N(r)+(aqw)de\). Dividing by \(de\)
changes the integer quotient by a multiple of \(w\) and preserves the
Euclidean remainder. Thus the same anchor modulus \(wd\) suffices even
when the player's denominator \(e\) is large. This deduction is
independent of how the anchor residue was obtained. It requires no
equality judgment between two candidate anchors.

The new [standalone theorem](../proofs/coordinates/AffineGrid.lean)
`affineWithResidual` expresses both equalities. The
[linked specialization](../proofs/coordinates/TreeGrid.lean)
`scaledPageWithResidual` uses \(w=1536,d=8,r=4095\). The previous
`build/gates/phase5/restart/requirements/residues/link2.log` checked
`scaledPage` and rejected a changed precision boundary. It predates
both new statements. The archived v1 supplement still matches the
SHA-256 in [source audit](#source-audit-and-reproduction).

The three-argument `GridMath.numericalPhase` performs this as a local
query. The integer component supplies a phase including any hidden
fraction. Add the axis residual, propagate at most one carry, and
retain the exact fractional part. For ordinary anchors reuse the
residual directly. The query never feeds a pager key or changes a
frame. The proof bounds the required anchor modulus only. Mixed
nonterminating rational and sparse decimal operations can still
require expensive conversion inside ExactDecimal. There is no new
bound on total arithmetic cost or claim of vanilla performance.

The finite Python control compares exact rational floors and fractions
against the expanded integer \(2^{65538}-1\). The Java test carries
each previous clipboard parse into the next displacement. It exercises
both signs of the scaled anchor, 17 positions per sign, all three axes
and widths 1, 16, 512, 1,536, 2,048 and 131,072. The largest required
dyadic lift is 1,048,576. Y is supplied already divided by eight to
test vertical carries because the portal leaves Y unchanged. A separate
cut at ½ uses displacements of \(10^{-2147483649}\) on each side.
The finite analogue shares these phases. The test cannot establish
a numerical predecessor of TREE(3), independent equality, live
movement, or safe migration of legacy charts.

D55 refused `finite.log`, `replay.log` and `standalone.log` before
launch under `build/gates/phase5/restart/requirements/connections/residual-d6665da/`.
The [resumed run](#replay-at-de3e00d) below supersedes these admission results.

### Replay at de3e00d

Evidence under `build/gates/phase5/restart/requirements/connections/resume-de3e00d/`.
The archived v1 supplement hash still matched. The two standalone Lean
runs passed with 4.19.0 and 4.36.0, including the incorrect zero phase
and five finite checks (`lean419.log`, `lean436.log`). The linked 4.19.0
run used the earlier rebuilt objects. It checked `affineWithResidual`
with propext and Quot.sound and `scaledPageWithResidual` with those
axioms plus Classical.choice. The altered precision boundary was
rejected at the expected type mismatch (`linked.log`). This extends the
local arithmetic proof. It supplies no mechanism to decide independent
equality or move an existing chart.

All 41 focused Java checks passed. Gradle ran 1,255 regular tests with
zero skips and failures including the AMD physical GPU checks, with
13 compiler warnings. The 10,000-boundary terrain scan included 628
corners. See `replay.log`, `gradle.log` and `totals.log`. The third
1,219,082-character copy allocated 6,978,328 bytes in the writer and
16,988,576 on paste, taking 43,247,236 ns together. The writer used
23.4% fewer bytes than the earlier focused D102 observation. The runs
used different JVM profiles. No paired latency or process RSS claim
follows. The production JAR SHA-256 is
`7659405094003b0ae14cdb0f68deef48ed4505b27891f5b5983183394e86ced2`.
In `build/gates/phase5/packaged-storage-sat1_9e1/` both reopens
matched 36 records, all 91 original and 93 copied file hashes stayed
unchanged and the missing End region was detected. Each JAR read all
48 signed records from the other version's standalone store.

### D106 frozen server selections

The original archive retained the checkerboard files but left
`Crossing0` through `Crossing7` in the disposable world. A matching
XML report alone could pass without any original signed selections.
The negative controls failed four times in `receipts-red.log`.
The new archive requires exclusive creation of all 16 files before
the second JVM starts and checks the same bytes after it exits.
The gate checks both XML lifetimes, route uniqueness, the exact XYZ
envelope and axis agreement, dimension names and unchanged Y. It
leaves numerical interpretation to the server and independent X11
reader. Set all three selection directories to the same fresh
GameTest report directory. Both controls passed in `receipts-green.log`
and all 153 Python tests passed in `python.log`.

At `0b6a863` the standalone P5.1 replay passed both lifetimes in
`build/gates/phase5/run-2ccch9so/gametest-gdvc5ger/` using the normal
3 GiB server heap. Ten writer and twenty verifier cases ran, including
boot checks. The eight signed routes each reported 49 writer steps and
97 verifier steps. All signed copies survived verification. The archive
held 16 signed and 36 checkerboard files. The writer logged backlogs
of 2,982, 18,218 and 14,182 ms, and the reader logged 2,518 ms.
This pass establishes no sustained TPS or load-time result.

`private.log` in `resume-de3e00d/` matched all 52 selections from that
archive. The independent display replay also completed all 192 reads
across 48 signed slots, then reloaded all 48 edits across 24 owners.
P5.2 and M2, M4–M8 passed individually. These checks used the production
sources at de3e00d. The archive update changed only Python checks.

The first packaged launch `package-rndt19x7/` exited at step zero because
xdotool was missing from PATH. The existing executable and libxdo under
`build/gates/phase5/restart/requirements/debug-copy/usr/` were added to
PATH and LD_LIBRARY_PATH respectively for a new disposable package.
In `package-9jvgtrqn/` the same production JAR passed three integrated
lifetimes, all seven inspection races, both same-pose corrections,
delayed START, credit and decode, End restart and Overworld return.
The independent X replacement preserved all 70,094 characters of Z.
The client peak sample was 1,638,384 KiB. The server logged 10,037 ms
behind on startup. This private software-rendered test used a 30 FPS cap.
It cannot supply the hardware playtest or performance result. Other
platforms, independent live players and the human review remain open.

## D107 binary tower threshold

The January 1 brief asks whether we can bound the height independently
of the grid shortcut. [Theorem 2 and Lemma 3 on page 3 of the December
19 paper](https://hexagonmath.org/pdf/2612.04253v1#page=3) concern the
sequence beginning at two. The evaluator begins at one. The independent
[Lean proof](../proofs/coordinates/TowerThreshold.lean) imports only
the project's two Std-based arithmetic modules. It uses no definitions
or proof objects from the December 19 supplement. That supplement and
the paper's other results are outside this audit.

For a modulus m ≥ 2, fold nonzero powers of two modulo m by identifying
opposite signs. The first ⌊m/2⌋ + 1 powers either contain zero or two
powers in the same one of ⌊m/2⌋ bins. In the latter case multiplying
both powers by their intervening factor repeats the same sign change.
This gives an exponent a ≤ ⌊m/2⌋ and period 2q with 1 ≤ q ≤ ⌊m/2⌋.
Induct on k for moduli below 2^(k+1), tracking half the tower modulo m.
The base modulus is one. The previous halves agree modulo q, so the
previous full towers less one agree modulo 2q. The growth bound puts
both exponents past a. Apply the certified period and double the
result. The proof uses no assumption that two is invertible modulo m.

The resulting `stableHeight` proves agreement at evaluator heights
i+1 and j+1 when i and j are at least m.log2, for every positive m.
This is a sufficient threshold. It does not compute the residue.
For Lemma 3, if the difference between two successive chosen exponents
divides the later difference, telescoping equal exponent steps shows
the same divisibility after exponentiation. At the initial zero term
this reduces to divisibility of powers. Thus a repeated residue persists
from its **second** occurrence. This argument is separate from the
Lean threshold proof. The finite suite evaluates b0 through b4 directly
and b5 by modular exponentiation for m = 1 through 63. The modulo-31
sequence begins 2, 4, 16, 2, 2, disproving persistence from the first
occurrence. The evaluator still uses its existing height and budget.

Evidence relative to `build/gates/phase5/research/0b6a863/tree/`.
The initial proof failed at both modulus-one simplifications. Using
the explicit remainder lemma closed them. In `standalone419.log` and
`standalone436.log` both compilers checked indexTranslation without
axioms and stableHeight with propext, Classical.choice and Quot.sound.
All six finite tests passed. Both runs rejected zero phase. The
December 17 archive SHA-256 matched the pinned digest above. Using
the previously rebuilt objects with the same Lean 4.19.0 and Mathlib
revision, `linked.log` checked treeDivisor with the same three axioms,
gridCannotIdentify and the separate small cases, and rejected the
changed precision boundary. The new treeDivisor theorem combines
the earlier tower-family result and the pinned Friedman game bridge
with reduction by a divisor. It does not depend on stableHeight.

No new equality, absolute owner, continuous numerical entry or migration
follows from these results. In particular the linked proof still orders
TREE(3) and TREE(4) strictly despite their common local phases.

## D108 Java 17 divisor trial

Question B2 of the January steering brief. Does the D107 divisor
result reduce calling-thread allocation and median elapsed time in
both eligible-heavy queries and the teleport argument parser without
changing the accepted language? Reject if a single signed answer,
residual, refusal or budget changes. The numerical implementation
control is 0b6a863. The candidate is the GridResidues change against
d368ab0. See `build/gates/phase5/research/0b6a863/tree/` for intent,
the precise source of each variant, raw runs and integration patch.
[Replay procedure](../scripts/phase_probe/README.md).

The first proposed fast path tested divisibility and returned directly.
It admitted a new compound expression at modulus 1,048,576. After the
21-unit width, the existing period chain spends 2 + ... + 21 = 230
units. Its last nested width can then have at most 261,893 bits.
The original implementation accepted an inner 2^261892 and refused
2^261893. The direct return accepted both. The regression also combines
two distinct TREE indices and a repeated subexpression. The first
version of this control tried to spend work using a factorial and
failed to distinguish the variants because the factorial reached zero
early. See `control.log`, `control2.log`, `naive.log` and the three
`JUnit-*.log` files. The original and charged implementations passed
20/20, the uncharged variant passed 19/20.

The selected implementation reuses the existing per-query period map
and walks exactly the original chain on the first TREE request at each
eligible width. This preserves both spending and cache hits for other
terms. The shortcut avoids the backward tower evaluation. The full
modulus after all denominator lifts must divide 3,145,728. Wider and
nondividing widths take the earlier path. 1,536 × 8 is eligible while
1,048,576 × 8 is not. No Graham, generic tower, small TREE or direct
chart operator changes. In particular `((TREE(3)+1)/8)%16` yields zero
through explicit modular evaluation. Direct chart division of
`(TREE(3)+1)/8` still refuses a nonzero local remainder. Negative
floors and extra player residuals retain D105 behavior.

Java 17.0.21.1, 192 MiB heap, two active processors, eight fresh JVMs
in ABBA BAAB order. Each JVM compared block and fractional results
against separately expanded signed 2^65538 − 1 analogues, 42 divisor
widths and nine nondividing powers. Also checked the decimal suffix,
the repeated-residue trap, integer division, refusal and chart offsets.
The favorable mix uses the supplied 2,000 positions with 1,850 hits.
The second trace replaces nine of every ten widths with higher powers
of two. `abba/summary.log` takes the median of four JVM medians per
variant. Each JVM discards 20 batches then measures 15 batches of
2,000 calls per workload.

| Workload | Control µs | Charged µs | Control B/call | Charged B/call |
|---|---:|---:|---:|---:|
| 92.5% eligible | 16.877 | 8.070 | 43,503 | 12,799 |
| 10% eligible | 35.303 | 34.451 | 96,721 | 95,590 |
| Teleport arguments | 16.928 | 11.414 | 46,196 | 19,560 |

First parser call including class loading rose from 36.74 to 37.32 ms
with overlapping ranges. Treat cold and fallback performance as
inconclusive. Production has no caller of the public numericalPhase
API outside GridMath itself. The implementation is also reached through
ExactInteger.mod on a named value and through ResidueExpression from
ExactInteger.parse. The measured strings come from teleportCommandDispatch.
That test exercises Brigadier, movement and refusal independently.
There is no evidence here for a gain in ordinary walking, chunk creation,
client RSS or presentation speed.

### Charged candidate replays

The Gradle build passed 1,256 regular tests in 236 XML reports with
zero skipped, failed or errored cases. Slow-tag tests are separate.
All four base-noise profiles and terrain ran on AMD RADV VANGOGH.
10,000 boundaries included 628 corners with no disagreement. The
remapped JAR SHA-256 is
`b7ebaefc8e6dde13b5faaa338c33d07ebbd01249ebfe4f24cf8ef636d378412f`.
It passed both 2,000-case controls with the JAR alone on the probe
classpath. The prior published 5.7.8 binary remained separate. In
`packaged-storage-gzl1ahei/` all 48 signed owner records matched per
direction, 36 records survived both restarts, the withheld End control
failed as required and all 91 original and 93 copied files remained
unchanged. 154 Python tests passed.

P5.1 in `run-89xrvgiw/gametest-6vs4wzsr/` passed both server lifetimes
with 10 and 20 executed XML entries including boot. The dispatch test
rejects invalid widths, a fractional quotient at modulus one, an
unsupported argument and exhausted work while checking position and
pending travel. P5.2 passed independently. Private X11 matched 52
reopened server selections and 48 edits across 24 signed owners.
The writer logged 22,742 ms behind and the verifier 2,982 ms behind.
This is a gameplay correctness result only. A backlog remains open.

P5.4 passed in `run-_xn6163q/` and P5.5 in `run-idr1idoc/`. P5.9
passed all nine D35 lifetimes in `d35-g3owgfg4/`, covering both
sky-island restarts, preservation of the portal residual, signed
portal walking and both googolplex walking cases. The largest D35
backlog warning was 22,244 ms. M1, M2, M4–8 and P5.1, P5.2, P5.4,
P5.5 and P5.9 each reported the following when run individually.

`GATE 5: PASS (1 pass, 0 fail, 0 todo) | human gate: PENDING`

This covers the charged arithmetic checkpoint only. Keep P5.8 and
P5.10–13 open. Recheck the remaining gameplay gates, matched
performance, complete Phase 5 and the fresh D43 review. To revert
the optimization independently, restore GridResidues.java from
d368ab0. The proof, tests and command grammar need no rollback.

## Signed portal counterexamples at 8f016a6

D3 and D6 of the January 1 brief. Reproduce via
`scripts/test_conditional_grid.py`, `GridResidueTest` and the isolated
clipboard runner. See `build/gates/phase5/research/8f016a6/portal/` for
inputs, logs and the rejected first fixture. Production storage,
parser grammar and coordinate evaluation stay at 842fa04.

For widths 16, 256, 512, 1,536, 2,048 and 12,288, independently
divide the exact rational `a/d + r/32` into cell, local block and
fraction. Enumerate d in {2, 8}, r from 0 to 31 and a from −17 to 17
plus both signed lifted faces ±dw and their immediate neighbors. In
each of 15,744 cases, first reduce a modulo dw, add the residual in
units of 1/(32d), carry into the coarse cell and compare all parts.
Check the three 512-block subcells of 1,536 explicitly. This search
is bounded. See `bounded.log` for the seven Python checks.

The first disagreements at each width w are reproducible with
one negative numerator. With a = −1, d = 2 and r = 0 the correct
block is w−1. Truncation returns zero and a reduction modulo w before
division gives w/2−1. With r = 16 the result wraps to zero. Dropping
the carry leaves w−1. The Java regressions use a finite portal input
of −4 and a named expression with the same local phase.

The first Java control assumed that T/2 alone represented the same
phase as −1/2 on every width. At 1,536 it returned 511.5. The test was
wrong. See `direct.log`. D108 shows T+1 divisible by 2^20, so 3(T+1)
is divisible by all six doubled widths. Therefore 3T/2 + 1 works for
this local comparison. Keep the raw T/2 result as a separate assertion.
The corrected Java 17 run passed all 20 grid and portal tests. The
named and finite values still have separate absolute owners.

For each sign, trace ±T by quarter steps from zero to −1, then +1,
then back to zero. Compare scaling each pose to moving by 1/32 per
step after scaling X and Z. Keep Y in quarter steps. Check Y identity
through scaling, inverse travel, command paste and 576 axis phases
against the expanded finite analogue 2^65538−1. These are synthetic
positions in the original chart. The trace supplies neither an
independent numerical predecessor nor vehicle or player transit
through a live portal.

### Private clipboard and hardware checks

The same trace continued from the actual pasted axes on **both** sides
of scaling. For each of 64 poses a private X11 reader recovered XYZ and
the three axes. Each of the 256 selections had to survive both parsers
and fail after clipping. The X phase was checked independently in
thirty-seconds from the signed residue modulo 128. Separately, all 52
selections from `run-89xrvgiw/gametest-6vs4wzsr` matched, and the
existing 48 edits reopened across 24 owners. Keep this new synthetic
trace distinct from the 52 server-backed selections.

The initial wrapper lacked Xvfb on PATH. D55 refused the Gradle retry.
The separate Java 17 runner used the current test classpath and the
repository's private Xvfb and xclip tools without a Gradle process.
See `direct.sh`, `standalone.py` and `isolated.log`. No desktop
selection or player save was touched. The default Gradle suite passed
1,255 tests in 234 reports without skips, including 10,000 boundaries
with 628 corners and zero field or surface differences. A separate
Java 17 replay passed all five physical GPU checks for terrain and the
four base-noise profiles on AMD RADV VANGOGH. Python discovery passed
155 tests. See `java-count.log`, `regular/`, `gpu.log` and `python.log`.

P5.10, P5.11, P5.12 and P5.13 remain without complete executable gates.
Each returned `GATE 5: FAIL (0 pass, 0 fail, 1 todo) | human gate: PENDING`.
D55 refused P5.8 before launch, with 7,512 MiB after the slab deduction
and 11,776 required for the server and client job. See `matched.log`.
No new matched timings, frame rate or aggregate phase result.

## D2 finite product owners on D109

Question for P5.10 and P5.11. Can a game save use the same compact
region after edits through independently constructed equal coordinates,
even when unrelated owners have the same lookup hash? Require exactly
eight changed logs across two stores, immutable descriptors, both
legacy paths readable and two fresh read-only reopens. Reject any
other changed file, alias, new owner, wrong build or stale edit.

For the tested powers, 100 = 10², 2 × 5 = 10 and 2 × 2060 = 4120.
The ordinary integer laws (aᵐ)ⁿ = aᵐⁿ and aⁿbⁿ = (ab)ⁿ for natural
exponents prove this family equal. Parse `10^4120`, `100^2060` and
`2^4120*5^4120` separately. Construct 5^4120 with BigInteger then
shift left 4,120 bits. Compare to the decimal digit 1 followed by
4,120 zeros. Require the first and fourth representations to remain
compact decimal and paged respectively. For each sign and each offset
±1 let V be the signed result after displacement. Check the exact
X chunk 32V + 31, Z chunk −32V and slab V independently.

Run from the repository root with the D109 production JAR and Java 17.

```sh
base=build/gates/phase5/research/fbdc0ff
python3 scripts/memory_reserve.py --peak-mib 768 -- python3 scripts/product_owner_replay.py \
  "$base/light/minecraft-unbound-0.0.1-phase5.7.8.jar" "$base/products"
```

At `products/products-_lq5bsf3/` the production JAR SHA-256 was
`39e7898cfec35b3ea203efef74abc775644c51ee8ee0d7062093339ceaef9e2d`.
The fixture and driver hashes are in verified.json. The wrapper
used a single open log per store, synchronous durability, worldgen
version 11 and five fresh processes with 192 MiB heaps. Each process
checked its code source. Both default and forced digest routing
preserved all 20 owners apiece. For each target, the controls were
a Java region hash twin (X + 1 and Z − 31 in regions), the adjacent
slab, another dimension and a one-exponent change on X alone. Retain
the same local slot. Charge each store separately. Use the packaged
storage classes directly without launching a game.

The first process wrote through 10^4120. A verifier before the edit
failed specifically at payload 15 (stale.log), with an unchanged
file manifest. A third process read through all spellings, edited
through the factored form, evicted and reread through each alias.
Only four bodies changed per compact store. Neither legacy spelling
changed. Two independent verifier processes matched 40 compact
records plus two distinct legacy payloads with unchanged manifests.
The earlier `products-kjnjefvu/` run changed X, Z and slab together
in the exponent control. Keep its weaker observation separate.

This covers the stated finite equality, slot arithmetic and storage
ownership under ordinary closure. It supplies no general comparison
algorithm for symbolic sums, no TREE predecessor, no crash proof,
no terrain, player movement or legacy migration. Keep the current
identity policies, P5.10 and P5.11 open. The fixture is diagnostic
and is outside the production JAR and the aggregate gate.

### Product selections through X11

P5.13 uses the same V, with X = 512V + 496 + 7/8, Y = 2048V + 1/2
and Z = −512V + 1/4. For each of the three expressions, reopen a
separate temporary test store shared across the three passes. Copy
the four signed and displaced positions through CoordinateClipboard,
the GLFW clipboard on private Xvfb and an independent X11 reader.
Compare every fraction to an expanded oracle. Parse the actual XYZ
via paste and command arguments. Use that command to read the previous
version. Reconstruct the same key from three standalone axis selections
and edit through that key. Reject every clipped selection in both
parsers. Finally reopen through the independent oracle and require
version three in all four records and exactly four owners and bodies.

On D109 (42d174c) with the new test, the mutant adding 497 instead
of 496 failed at the first comparison, X block 131057 versus 131056.
The correct test passed all 48 new readbacks across 12 poses. See
`products/x11/{mutated,real}.log`, direct.sh, standalone.py,
SelectionTest.java and intent.txt. D55 peak 1,536 MiB, Java 17
with 384 MiB heap. The full private suite also matched all 52 earlier
server selections from `run-89xrvgiw/gametest-6vs4wzsr`, 1,088 signed
diagonal readbacks, 256 scaled chart readbacks and selections up
to 1,217,289 characters. The new poses use a synthetic store reopened
within this process. They are separate from the multi-JVM package
check and from live F3 actions, multiplayer or automatic migration.

Python discovery passed 155 cases (products/python.log). Individual
P5.10 through P5.13 reports in products/todo-P5.*.log each returned
`GATE 5: FAIL (0 pass, 0 fail, 1 todo) | human gate: PENDING`.
Do not wire these diagnostic subsets as complete gate commands.

### Signed server replay on 68b50a9

P5.1 `run-x_yzwsnp/gametest-_2ndioks` completed 97 steps on each
of eight finite signed routes in each process. Both reopened 32,512
cell checkerboard captures matched their originals. Before running
the independent reader, freeze hashes for exactly 52 coordinate
and Nether files. Use direct.sh in `research/68b50a9/gameplay/`
with a 1,536 MiB D55 job. All 52 server comparisons passed and
all input hashes were unchanged afterwards (frozen.sha256,
unchanged.txt and clip.log). This run repeats the 48 product reads
on a private X server with the new P5.1 evidence. The finite routes
and symbolic chart regressions remain separate from independent
entry into TREE(3).

The published 5.7.8 and D109 production JARs also passed the existing
storage replay in `packaged-storage-us1wcl1x/`. Use the pinned release
and [intermediary classpath](phase5-worldgen.md#published-578-storage-replay).
Both candidate restarts read all 36 records. All 91 original and
93 copied files remained intact and the withheld region was detected.
Signed slab checks agreed on 48 records in each direction, using
separate disposable stores. See cross.log and verified.json.
This is a storage result. General migration and terrain equivalence
remain open.

### D111 explicit reduction refusals

Steering D5, P5.1 and P5.10–13. The grid evaluator used the same
ArithmeticException for a fractional whole-block quotient, an
unsupported symbolic height and an exhausted query. Recovering the
reason required interpreting prose. Keep successful values exact and
the current public grammar. In the explicit numerical evaluator keep
syntax errors as NumberFormatException and ordinary domain errors as
ArithmeticException. Use package-private ArithmeticException subtypes
for unsupported evaluation and exhausted work or width. Retain the
original exception messages and command boundary. CoordinateText
preserves the cause. The client must never recover by substituting
zero or a shortened location.

A missing proof, an unchecked symbolic argument and an exceeded
budget provide no answer about equality or cell ownership. The
classification concerns the first refusal encountered during an
explicit query. It does not decide the domain of an arbitrary mixed
expression. The general integer parser, its storage representation,
charged reductions and the supported magnitude families stay fixed.
Pasted clipboard tokens still require the writer grammar. They cannot
become a way to evaluate user expressions. A valid exact zero from
a modulus-one reduction remains distinct from an unresolved value.

In `build/gates/phase5/research/b6fd3e2/refusals/` the unchanged
classes failed only reductionRefusalsRemainDistinctThroughAllThreeAxes
in red.log. The new subtypes passed all 26 cases in GridResidueTest,
CoordinateTextTest and CoordinatePasteTest (green.log). The fixtures
include a fractional quotient under modulus one, a missing tower
argument, symbolic heights, named widths, signed fractional base,
oversized width, repeated exhaustion and a successful query after
each refusal. Each rejected expression is tried on all axes and as
an untrusted clipboard token.

Using the D110 development classes with the D111 replacements,
`gameplay/reports/GAMETEST_JUNIT.xml` validated teleportCommandDispatch,
coordinatePasteIsolation, coordinatePasteTravel and exactInspectionDispatch
in one fresh Java 17 server (896 MiB heap, D55 2688 MiB). Repeated
failed requests must leave player position unchanged and travel idle.
The paste fixtures separately exercise transfer authorization and
stale views. This run provides no new OS clipboard, restart, independent
TREE entry, fixed-rank inverse operations or packaged performance evidence.

## D113 sparse dyadic reference

D1 of the January 1 brief. DyadicReferenceTest keeps a test-only
sum of signed coefficients times powers of two. Each exponent is a
BigInteger, so a shift by 2^100 needs the exponent alone. On insertion
move the factors of two in a coefficient into the exponent. If terms
collide, add the coefficients and repeat. Each collision consumes a
stored term. A nonempty result has an odd coefficient at its lowest
exponent, so dividing out that power leaves an odd integer. This gives
a zero test. It does not require identical maps for equal sums.

Right shifts reduce the low terms in ascending order. Between terms
at a and b, floor the carry by 2^(b−a), then add the coefficient at b.
Discarded fractions stay below one unit at b, even for a negative
carry. Every subsequent operation adds integers and floors by a
positive integer. A gap beyond the last non-sign bit leaves 0 or −1,
which bounds the Java shift distance exactly. High terms move by
subtracting the full distance from their exponents.

The fixtures compare 2^(2^k)−1 from subtraction, paired half powers
and, through k=16, a descending sum against expanded BigInteger.
Both signs of 2^63, 2^256, 2^4096, 2^65536, 2^(2^64) and 2^(2^100)
cross ±1 in both orders. Check the block, chunk and region floors,
local offsets and block reconstruction on X and Z. For the largest
two, cancel the high part with two separate half powers and compare
the bounded remainder. This uses production subtraction and powers
on the observed side. The independent side has no dependency on
ExactInteger or its page representation. Test signed shift distances
one before, at and after the full exponent.

Evidence under `build/gates/phase5/research/4cfd12c/dyadic/` includes
intent.txt, test.sh, gate-red.log, gate-green.log and compressed.log.
The initial int shift API failed to compile the compressed test.
The extended oracle passed alongside ExactIntegerTest and
GridResidueTest, 34/34. The runner test rejected the missing P5.1
suite before registration. All 50 runner tests passed afterward.
In truncate-all.log truncation in place of floor failed three
tests, including the compressed gap. In neighbor.log a one-block
change to the owner input at 2^(2^100)−1 failed with 0 instead of −1.

For the reference only, meter.py measured 12 batches of 4,096 steps
after 12 warm-up batches, moving +1,+1,−1,−1 across the predecessor
and computing the chunk floor each time. The two live sums held
at most four terms total. Each is a flat map, at most two tree
levels in this workload, with no nested expression traversal.
Per step the averages were 3 term insertions including zero attempts,
0.5 collisions, 1.5 term visits and 1.5 carry floors. Calling-thread
allocation including the temporary quotient averaged 284, 284, 284,
316 and 292 bytes at k=6,12,16,64,100. See measured.log for the
unrounded counters. No retained heap or gameplay speed claim follows.

This is a restricted arithmetic oracle. It neither derives TREE
heights nor proves independent entry, covers native player motion
or chooses a persistent identity. The old storage grid is unchanged.

### Combined D113 selection

target.sh checked the D112 main and regular test source hashes,
compiled the additional test and enumerated both junit-passed lists
from gate_defs.py. The Java 17 launcher ran all 62 distinct classes
in the P5.1 and P5.6 selections. All 479 cases passed in 120.361 s,
zero skips or aborts. See focused/targets and focused.log. The minimum
D55 sample after slab was 5,205 MiB. This direct launcher does not
write Gradle reports or cover server, remap and inventory subchecks.

## D114 exact paste ranges

P5.2, P5.8 and P5.13. A compact axis may be larger than one MiB.
CoordinateText formerly copied the entire quoted field out of the
regular expression or standalone selection, then copied again to
remove the ub1_ prefix. Pass the original string and exclusive
range to the decoder instead. Check every character fits ASCII
before writing one decoder input array. Read the final Base64
quantum relative to that field's end. Keep the unpadded spelling,
CRC32C, full binary comparison, literal threshold, inspection
escapes and parser distinction for legacy bare arguments. No
writer, persistence or networking changes.

The failure control changed one high byte in the first, middle
and last body character on each axis. Removing the ASCII check
admitted an altered selection with the same bytes and checksum.
CoordinatePasteTest requires rejection for bare and quoted tokens,
complete commands and native inspections. The private display test
also changes the last symbol while writing, requires verification
failure, reads the actual retained selection in another process
and checks rejection through both the inspector and the command
arguments. Six native mutations cover all standalone axes and the
three corresponding fields inside XYZ.

### Allocation and latency

Evidence in `build/gates/phase5/research/c86192c/ranges/`.
On Java 17, compare c86192c to the isolated trial/CoordinateText.java.
See intent.txt, Meter.java, bench.sh, A1–4 and B1–4 logs, analyze.py
and stats.log. Eight fresh processes in ABBA BAAB order, 384 MiB
heap, four processors, MALLOC_ARENA_MAX=2, D55 1,408 MiB. Prebuild
the selections, rotate order and require exact equality following
each sample. Per process discard 16 rounds, then measure 20. For
the 29-character axis, one observation averages 2,048 pastes.
Other rows are single calls. Each arm has 80 samples per row.
Keep if large allocations fall by at least 2 million bytes, large
XYZ and axis median CPU and p95 wall grow at most 5%, small median
CPU at most 10%, and the correctness and consumer checks hold.

| Paste | Bytes before | Bytes after | Median CPU ms before → after | p95 wall ms before → after |
|---|---:|---:|---:|---:|
| XYZ | 16,987,792 | 14,549,592 | 25.905 → 26.209 | 28.075 → 27.302 |
| Z | 16,980,368 | 14,542,376 | 17.883 → 18.163 | 22.268 → 19.119 |
| Inspection | 16,988,264 | 14,550,064 | 26.071 → 26.324 | 32.679 → 32.621 |
| Short Z | 2,648 | 2,552 | 0.000845 → 0.000837 | 0.001033 → 0.001088 |

Large median CPU rose by 0.97–1.57%. The small p95 rose 5.32%.
Thread allocation fell 14.35% on XYZ. This does not measure
retained memory, client RSS, generation or FPS. The third pass of
the existing 70,000-digit case used 16,988,656 paste bytes on the
control and 14,550,320 on the candidate, with 6,978,328 writer
bytes. Keep the new paste check below 15 MiB in addition to the
existing 8 MiB writer and 32 MiB total checks. See red.log,
green.log, alias.log and verified.log. A failed control or the
performance numbers alone cannot grant phase credit.

### D114 consumer evidence

The same range change ran in the development server (server.py,
changes, consumer.log), a fresh standalone production compile
(package/classes.log), and an isolated diagnostic remap. The
production compile matched the server CoordinateText class bytes.
The six selected live cases passed in one disposable server.
The two paste replays checked transport, travel and isolation.
The same run executed exactInspectionDispatch, bigTeleportExact,
teleportCommandDispatch and vanillaVerticalTeleport. See
[the timing limits](phase5-performance-priorities.md#d114-server-observations).

The writer in restart/ passed logicalSignedBoundaryTravel and both
checkerboards, 49 steps at each of eight signed boundaries and
2,080,768 samples in each saved checkerboard. It archived 16 signed
and four first-pose selections. D55 stopped the fresh verifier
before launch (verify.log and verify2.log). Retain the writer
and require its own verifier and full receipt checks before any
restart claim. The six-case server is a separate fresh job.

The direct launcher ran all 109 tests from the P5.2, P5.4 and
P5.5 Java lists, none skipped or aborted (package/focused.log).
The X11 process used the newly compiled sources with the complete
52 selections from run-x_yzwsnp. See package/x11-prior-repaired.log
for six altered selections, 1,088 diagonal reads, sparse fractional
edits, 48 signed owner reopens, missed inspection and stale view
checks, and the 1,217,289-character command. This uses older
server inputs and does not replace the new lifetime pair.

The diagnostic archive is SHA-256
`809ccb77c50834444e76c2be3742e35a1b9cce74940f1af6547bb73f98416d39`.
The D112 standalone procedure now covers the same six source
families plus CoordinateText. See package/{build.py,pack.log,
checks.log} for the original-family check and remap assertions.
The ordinary Gradle artifact remains unchanged. The new diagnostic
reader passed the published 5.7.8 storage fixture, including the
withheld-region control and both signed directions, under
`build/gates/phase5/packaged-storage-5khi999c/`.

Separately, package/Reader.java checks the code source of each
reader and compares XYZ, arguments, reconstructed axes, signed
Nether scaling and its inverse. The D112 and D114 diagnostic JARs
each read the 20 new writer selections and 52 earlier selections,
and rejected 80 and 208 clipped copies respectively. Each input
manifest remained unchanged (reader-fresh.log and reader-old.log).
The published 5.7.8 storage pass does not imply clipboard support
in that release. The current Gradle build, rendered client and
remaining P5.13 evidence are outstanding.

### D116 packaged coordinate reader

P5.1, P5.11–13. Two checkerboard fixtures accepted a consistent but
wrong Nether Y in the Python audit. Each independently kept the same
height over its return walk. The corrected audit also requires identical
canonical Y selections between the source and destination. This detects
a uniform shift even when the command agrees with its quoted arguments.
The new regression failed for both boards at −80.125 versus −80.25 and
passed after the change, including the valid control.

Use the following from the repository root with a built JAR and complete
P5.1 report directory. Keep the build, server and X11 evidence separately.

```sh
python3 scripts/memory_reserve.py --peak-mib 1024 -- python3 scripts/packaged_coordinate_replay.py "$JAR" "$REPORTS"
```

The driver requires the signed and both checkerboard cases exactly once
in each lifetime. It checks the complete source and reopened columns,
hashes 74 inputs including the [D129 scheduler records](phase5-coverage.md#d129-signed-scheduler-records),
and compiles a standalone reader against the chosen
JAR. Reader classes verify their code sources. Compare all 52 archived
commands with parsed arguments, independently pasted axes, canonical
re-exports, scaled destinations and inverse travel. Reject 208 clipped
commands and axes through paste, plus the 156 clipped axes through
three-argument parse. In a disposable negative control swap scaled
steps 1 and 2 and their return partners 7 and 6. This preserves the
walk shape. Require the exact first forward-scale mismatch, then
recheck input digests before writing verified.json.

**Compatibility run.** D115 diagnostic JAR
`d08fa495d385d26220ce6b1e047e53f004fa3503b0d01492dff410ffab27ecb3`
and earlier `run-x_yzwsnp/gametest-_2ndioks` reports passed. See
`build/gates/phase5/packaged-coordinates-qbtppd1s/` and
`build/gates/phase5/research/89878b6/writer/package/` for selected-reader,
negative-recheck and all-py logs. Missing, mismatched altitude, skipped,
duplicate, damaged gzip, clipped, truncated XML and duplicated route
copies all failed. The Python suite passed 156 tests. The earlier
body-only compression trial also passed 52 focused spatial tests. That
performance experiment was rejected.

After restoring the D115 production sources, checked their hashes and
ran the private native clipboard replay using the same earlier receipts.
See `build/gates/phase5/research/419f410/barrier/package/x11-previous.log`.
One suite passed with 1,088 diagonal reads, 256 scaled chart reads,
48 reopened edits and a 1,217,289-character command. This checks an
older archive. It cannot certify fresh matching server lifetimes,
rendered input, numerical entry into a named chart or general equality.
P5.13 stays open.

### D117 compact paste scratch

P5.2, P5.8 and P5.13. The D114 reader held the ASCII input and
decoded bytes, then allocated a third array proportional to the
payload to verify the decoded block and fraction. Java 17's
Base64.Decoder.decode(byte[]) returns a separate array. After that
call the private input is dead. Use it as the initial buffer of
the canonical serializer. Compare its live range against the
unchanged original payload, excluding the checksum. No pool or
cross-request ownership. Keep the wire format and literal policy.

Evidence in `build/gates/phase5/research/2d95fd2/paste/`. See
intent.txt, env.txt, change.patch, check.sh and control.log. The
preliminary 14 MiB bound passed the old code (red.log). At
14,000,000 bytes the old third paste failed at 14,550,256 and
the trial used 13,636,016 (green.log, 53 tests, none skipped).
The third write rose from 6,978,328 to 6,978,376 bytes. Retain
the existing write and combined checks.

Repeat D114's Java 17 Meter.java, bench.sh and analyze.py against
the D115 production classes with only CoordinateText replaced.
The class bytes from all eight forks match their respective
production families. See A1–4, B1–4, stats.log and package/stage.sh.
The same workload, fork order, JDK settings and sample counts
apply. Require at least 850,000 bytes saved per large field,
at most 5% higher median CPU and p95 elapsed on XYZ and Z and
at most 10% higher median CPU on short Z.

| Selection | Median allocated bytes before → after | Median CPU ms before → after | p95 elapsed ms before → after |
|---|---:|---:|---:|
| XYZ | 14,549,556 → 13,635,280 | 26.247 → 26.175 | 30.874 → 27.550 |
| Z | 14,542,356 → 13,628,132 | 18.182 → 18.103 | 18.891 → 18.697 |
| Inspection | 14,550,028 → 13,635,752 | 26.280 → 26.319 | 33.025 → 32.059 |
| Short Z | 2,556 → 2,528 | 0.000841 → 0.000848 | 0.001145 → 0.000971 |

The diagnostic remap preserves D115's nine-family procedure.
The prior named classes were reused after checking all 516
source hashes, with only CoordinateText changed. See package/
for the isolated JAR, remap, clean JAR, palette and density
checks. SHA-256
`3269b99b958e7cea7a72b5115228b06776153c51edbf703a1368962ccd1901ac`.
Under `build/gates/phase5/`, packaged-coordinates-vjv2grq2
matched all 52 earlier positions and refused 208 clipped fields
and 156 clipped arguments. packaged-storage-pgibieoq passed
two 36-record reopens, 48 signed records in each direction and
the missing-region control. Original and copied files retained
their hashes. These are separate compatibility tests.

The D114 writer's 20 selections also passed in both D115 and
D117 with 80 clipped forms rejected per JAR (partial.log). That
writer still needs its own verifier. The private X11 test ran
against the staged named classes and the earlier 52 selections.
It rejected all six non-ASCII mutations, made 1,088 diagonal
and 256 scaled reads, reopened 48 edits across 24 owners and
read back the 1,217,289-character XYZ command. See clipboard.log.
All 17 P5.2 test classes were recompiled against the staged
production tree and passed 86 tests on a separate 512 MiB
launcher (hud.sh and hud.log).

Keep for the measured temporary allocation reduction. No evidence
of reduced process RSS, faster terrain or higher FPS follows.
To roll back, restore the D114 private serialization buffer and
investigate the D117 allocation regression. Keep the full
comparison, mutation controls and acceptance targets. Fresh
server lifetimes, normal Gradle packaging and D34/D57 are open.

### D118 ordered Nether division

P5.4, P5.8, P5.10–11 and P5.13. PortalTravel passes the exact
position to PortalScaling before native exit lookup. Its Nether
path divides the horizontal block remainders plus their fractions
by eight and retains Y. The finite terminating branch of
ExactDecimal.divideSmall rebuilt an ordered tree of endpoints,
searched the input for every interval, then sorted output runs.
Instead read immutable digits once, explicitly processing the
implicit zero span before each run. Keep the same exact cursor
at the join.

For a constant digit d, remainder r and positive divisor v,
long division emits floor((10r+d)/v) with next remainder
(10r+d) mod v. If the remainder stays r the entire span has
the same output by induction. Otherwise advance exactly one
place. A zero gap with a nonzero incoming carry follows the
same rule. Finish the terminating tail as before. This emits
ordered disjoint intervals, and append excludes zeros and
merges adjacent equal digits before freezing the list. Preserve
signed floor division, rational fallback, multiplication, origin
and serialization. This supplies no new symbolic owner proof.

Evidence in `build/gates/phase5/research/7240d8e/nether/`.
See intent.txt, env.txt, verified.patch, check.sh and red.log.
At 7240d8e the adjacent endpoint check failed at digit three
and the two horizontal divisions allocated 31,980,880 bytes.
The 70,000-place input repeats 12. After division its fraction
is a leading zero and 35,000 copies of 15. Check independently
at floors −8 and 8, then check identical Y, inverse and paste.
Require under 26,000,000 bytes on both axes combined. In
verified.log the test used 22,989,408 bytes. All 84 tests
passed, including 100,000 signed portal round trips, compact
and paged owners and 96 new signed BigDecimal comparisons with
canonical byte checks. The selected Java launcher used 512 MiB
heap, D55 1,856 MiB. This excludes native exit placement.

**Mixed measurement.** As in D117, use eight Java 17 forks
in ABBA BAAB order, 384 MiB heap, four processors and D55
1,408 MiB. Retain 20 rounds per fork after 16 warm-ups.
Meter.java checks the inverse and exact coordinates and
analyze.py checks all four command hashes across forks.
Keep if large median thread allocation and CPU each improve
at least 15% and ordinary and sparse median CPU regress by
at most 10%. See stats.log. Each number is per call. Elapsed
p95 for batches is the percentile of per-batch averages.

| Input | Batch | Median allocated B | Median CPU ns | Median elapsed ns | p95 elapsed ns |
|---|---:|---:|---:|---:|---:|
| 70,000 digits | 1 | 31,980,608 → 22,989,344 | 80,819,179 → 8,793,718 | 82,255,184 → 9,015,408 | 88,678,221 → 13,377,384 |
| Ordinary fractions | 2,048 | 5,384 → 3,992 | 2,159 → 1,000 | 2,164 → 1,008 | 2,396 → 1,283 |
| Sparse | 128 | 9,544 → 8,492 | 3,946 → 3,206 | 3,960 → 3,235 | 5,414 → 7,432 |
| Integral | 2,048 | 3,712 → 3,072 | 953 → 692 | 955 → 694 | 1,183 → 950 |

**Sparse follow-up.** Mixed sparse p95 grew 37.27%. The two
middle candidate JVMs had 10,121 and 7,432 ns p95 versus 3,839
and 3,598 in the others. The cause is unresolved. In sparse/
run the same prepared sparse input alone against the two remapped
JARs. See intent.txt, jar.sh, Meter.java, A1–4, B1–4 and stats.log.
Keep the fork order and heap, warm up 60 batches, measure 120
batches per fork, 2,048 calls each. For 480 observations per arm,
median allocated bytes fell from 9,912 to 8,728, CPU 3,484 to
3,090 ns, elapsed 3,589 to 3,142 ns and p95 elapsed 4,537 to
4,314 ns. This passed the separate 10% p95 regression screen.
Larger batches can smooth individual stalls. Keep provisionally
for the measured CPU and allocation results. Retain both reports.

**Consumers.** See package/ for the D117 procedure extended to
the ExactDecimal family. The only source change since the prior
diagnostic production build is ExactDecimal. All eight mixed
forks matched the respective class bytes. Clean JAR, palette
and density checks passed. Diagnostic SHA-256
`78442ce3cb9f03ee0e3c6338c23f2cb8d9890904c659f2ec9931f67ca0cde6c1`.
The D114 writer's 20 positions and 80 clipped forms passed in
both readers. Under `build/gates/phase5/` the new diagnostic
passed packaged-coordinates-vx2og13s (52 positions, 208 fields
and 156 arguments rejected when clipped) and
packaged-storage-lwi2ip7t (two fresh reopens, signed records and
missing-region detection). The 17 recompiled P5.2 classes passed
87 tests. The private named X11 process rejected six mutations,
checked 1,088 signed diagonal and 256 scaled reads and reopened
48 edits. See hud.log and clipboard.log. These use older server
inputs. Fresh gameplay, restart, normal Gradle build, global
continuity, D34 and D57 remain outstanding. The benchmark only
times the scaling operation within portal travel.

### D107 fresh index control and rebuild

2027-01-01. See `build/gates/phase5/research/6df44f5/lean/`.
The old standalone transcript passed the existing zero-phase test
but failed index-before.log because it had no unshifted-height
rejection. The standalone runner now feeds both actual tower definitions
to Lean and deliberately equates their zero indices. Require the
proposition itself and the false result. A broken import or a timeout
cannot earn this rejection. In index419.log and index436.log Lean
4.19.0 and 4.36.0 rejected the equality by decision, with 2 on the
paper side and 1 in the evaluator. They checked the correct i + 1
translation without axioms and stableHeight with propext, Classical.choice
and Quot.sound. Both rejected the zero-phase control. All seven finite
checks passed in each run.

The independent reader verified both pinned ZIP digests, the 168 module
hashes, driver and 147 excerpts in verify-archive.log. In a disposable
isolated filesystem Lean 4.19.0 built all 169 modules from that new
staging directory with the local Mathlib dependencies, one job at a
time. See full.sh and closure.log. The first linked launch was refused
by D55 in linked.log. Keep the closure and linked checks separate.

When D55 readmitted the **same** 3,072 MiB job, linked-retry.log
checked the freshly rebuilt dependencies. The proof checked treeDivisor,
scaledPageWithResidual and gridCannotIdentify with propext,
Classical.choice and Quot.sound. It rejected the changed k + 3
boundary at JointReview.common, whose statement requires k + 4.
These are statements about the pinned formal definitions. Agreement
on a grid does not identify a coordinate. No independent TREE(3)
predecessor, general equality or migration follows from this replay.
The focused P5.10 result in stale.log remains TODO. The same is true
of P5.11–13 in outstanding-P5.*.log. D55 refused another full P5.8
attempt before launch in d34-attempt.log.

### D148 ordered portal products

P5.4, P5.8, P5.10–11 and P5.13. PortalTravel hands the exact
point to PortalScaling before looking up the physical exit.
To return, multiply the X and Z fractions by eight, carry each
floor into its local block and sector and reuse Y. The reverse
operation divides the block remainder plus the fraction by eight.
No origin, storage key, logical axis width or native exit rule changes.

For a finite fraction, traverse nonzero runs from right to left,
including zero gaps up to the decimal point. For digit d, factor f
and carry c, put v = df + c. Emit v − 10 floor(v / 10) and carry
floor(v / 10). Floor division handles borrowing for negative f.
Starting at zero, the carry stays between min(0,f) and max(0,f)
by induction. Thus |v| ≤ 10 × 2³¹, even for the most negative int.
An unchanged carry on a constant digit repeats to the start of
the span. With no incoming carry an entire gap contributes zero.
Finish with the original floor times f plus the carry. Omit zero
digits, coalesce neighbors in reverse, then reverse the list once
before freezing. Preserve rational dispatch.

Both directions reuse an immutable endpoint when two positive
dense digit indices fit in signed int and differ by exactly one.
Otherwise use the exact cursor step. The fast comparison never
converts a logical axis. Terminating division also passes each
new tail endpoint directly to its successor.

**Evidence.** Local archive `build/gates/phase5/research/ebbeaf3/scaling/`.
At ebbeaf3 red.log failed at 51,021,520 calling-thread bytes
returning. The tightened division check failed at 22,989,328 in
downRed.log. In tailRed.log 1/8 had distinct objects at the same
digit boundary. reportRed.log caught the missing method requirements.
See wide.log for 114 passing spatial tests, including signed random
portal round trips, 140 signed product comparisons to BigDecimal
with canonical bytes, sparse gaps around 2³¹ and at 10¹⁰⁰,
and the independent D118 12/15 repeated-digit pair both ways.
The two horizontal axes allocated 5,041,024 bytes going to the
Nether and 5,041,456 returning. The budget is now strictly under
8,000,000 in each direction. scripts.log has 190 passing tests.

In archived.log 74 files matched the original signed and board
archive. pack.py substitutes just the rebuilt spatial families
in a diagnostic spatial JAR. archiveRead.log matched 52 selections
including both portal transforms and rejected 208 clipped fields
and 156 clipped parser arguments. archiveSwap.log caught the
swapped board-1 destination. relayRead.log checked 223 previously
transferred X11 texts and their clipped forms. This is an archived
replay. Fresh client, server, remapped mod and native clipboard
evidence remains required. No new numerical TREE alignment follows.

**Mixed timings.** Both.java uses the D118 scenes and batches in
eight fresh Java 17 processes per direction, ABBA BAAB. The return
starts at the independently checked outbound result, so the integral
source becomes fractional eighths. Check inverse and command digests.
Use two processors, Serial GC, 76 MiB heap and D55 656 MiB. Retain
20 rounds per process after 16 warmups, 80 observations per arm.
Each value is per call. Elapsed p95 uses the nearest rank of batch
averages. Compare only within this profile. The original mixed run
in down/ and back/ missed ordinary outbound CPU by +30.68% and
sparse CPU by +68.37% outbound and +18.61% returning. The table
uses the revised tail/down/ and tail/back/ after sharing tail
endpoints and avoiding duplicate sparse cursor steps.

| Route and source | Median allocated B | Median CPU ns | Median elapsed ns | p95 elapsed ns |
|---|---:|---:|---:|---:|
| Nether, 70,000 digits | 22,989,336 → 5,040,992 | 5,852,457 → 3,743,061 | 41,208,734 → 4,076,761 | 85,976,511 → 17,002,006 |
| Nether, ordinary | 4,008 → 2,480 | 1,114 → 1,143 | 1,246 → 1,217 | 17,540 → 5,930 |
| Nether, sparse | 8,920 → 8,160 | 6,739 → 7,935 | 6,834 → 8,312 | 9,627 → 13,592 |
| Nether, integral | 3,152 → 2,432 | 842 → 905 | 913 → 970 | 16,605 → 3,073 |
| Return, 70,000 digits | 51,021,504 → 5,041,424 | 81,740,749 → 3,178,931 | 129,040,526 → 3,204,041 | 181,465,485 → 6,690,882 |
| Return, ordinary | 7,560 → 2,248 | 2,660 → 873 | 17,970 → 912 | 18,877 → 1,238 |
| Return, sparse | 11,216 → 7,224 | 4,499 → 5,542 | 4,554 → 5,563 | 52,340 → 8,085 |
| Return, integral | 3,968 → 1,840 | 1,096 → 648 | 1,122 → 674 | 21,986 → 1,065 |

**Performance screen failed.** Large allocation and CPU beat the
15% criterion, but mixed sparse CPU increased 17.75% and 23.18%,
both over the D118 10% limit. Sparse outbound p95 grew 41.19%.
Keep the candidate under investigation. Do not promote it on the
strength of the large fixture. D55 declined separate sparse forks
in sparse/back/A4.log and isolated/back/A2.log. Exclude both
incomplete sets. Neither caller bytes nor time in these JVMs
establishes a gameplay, RSS or vanilla comparison.

M2 and M4–M8 passed individually. M4 used the previous JAR.
D55 refused M1, P5.4, P5.8, full Phase 5 and the timed D146
queue probe before launch. The original group source, JNI and
library digests matched in verifiedFinal.log.

### D151 compact binary grid steps

PortalTravel scales logical X and Z before exit lookup. In D148 the
sparse Z input crosses two binary grids, first 131,072 blocks per
sector and then eight sectors per Nether sector. Repeated general
normalization on this path does more work than a signed split needs.

For normalized c × 10^e + o, divisor 2^k, 1 ≤ k ≤ 30 and e > k,
the leading term is divisible by the entire grid width. Let
a = min(k, v₂(|c|)) and d = k − a. The quotient has coefficient
(c / 2^a) × 5^d, exponent e − d and offset floor(o / 2^k).
The remainder is the low k bits of o, including for negative offsets.
If d is positive the reduced coefficient is odd. Otherwise removing
twos cannot introduce a factor of ten. For multiplication take
b = min(k, v₅(|c|)). Use (c / 5^b) × 2^(k − b), exponent e + b
and offset o × 2^k. An even normalized coefficient has b = 0.
These steps preserve normalized terms before the usual fold.

The lazy table retains 31 powers of five, independent of position.
Other widths and non-unit denominators keep the general arithmetic.
The local block remainder r lies in [0,7]. For fraction f in [0,1),
(r + f) / 8 has integer part zero, so seed terminating long division
with r. Keep rational division separate. No origin, numeric identity,
persisted encoding, TREE alignment or exit placement changes.

Evidence under `build/gates/phase5/research/1db2d57/powers/`.
In red.log the first oracle assumed an expanded value must recompact
on rejoining. Require equal value, hash and expanded digits even
when it stays expanded. Compare normalized terms directly on split
and product. Cover 1,470 signed expanded cases and a compact third
of ten to the googol minus one. At 102 other positions check both
signs, tiny fractions, Y, command paste, inverse and storage owners
around the ExactInteger fold at exponent 4,096. See joined.log for
30 passing tests. The 70,000-place pair allocated 5,040,736 bytes
outbound and 5,041,488 returning. On the same JVM settings the
whole-block test went from 2,496 (blockRed2.log) to 1,456 bytes.
On the separate uncompressed class pointer profile sector round
trips fell from 7,736 to 1,648 bytes (oracle.log and powers.log).
The final joined.log sector measurement was 1,464 bytes.

Clean spatial-only compilation and archive replay matched all 74
input files, 52 selections and 223 prior X11 texts. The reader
rejected 208 clipped fields, 156 clipped arguments and swapped
board-1 destinations. See archive.log, freshRead.log and
negativeRelay.log. The independent single-processor consumer
run passed 122 tests in dependent.log, including map geometry,
region addressing and structure placement. The report coverage
test failed before adding the four P5.4 methods. The focused
Python set passed 87 tests in consumersPy.log. These checks
exclude a fresh game, remapped mod and native clipboard session.

**Performance remains provisional.** Use D148's fork order, fixtures,
sample sizes and JVM settings, one malloc arena per process and a
464 MiB address limit. D55 supervises each series at 512 MiB.
The intermediate grid change reduced mixed sparse median CPU
24.99% outbound and 40.14% returning against pre-D148. Outbound
whole blocks rose 15.76%. Against D148 alone, isolated sparse CPU
fell 20.40% and 21.82%, but outbound p95 rose from 3,784 to
7,660 ns, failing the 10% limit. See paired-summary.log and
isolated-summary.log. Keep all measurements. In B1 and B3, CPU
medians for the first 30 measured batches were 7,536 and 6,587 ns
against 2,152 and 2,077 ns for the remaining 90.

In earlyRead.log compare the same sparse outbound input in nine
separate single-processor, 56 MiB, C1-only JVMs, rotating A B C,
B C A, C A B. For each arm use all 360 measured batches after
60 warmups per fork. Match all four command digests. Per-call
results below use batch averages. This isolates a different
compiler profile and does not establish the cause of the slow
batches or replace the two-direction D118 timing comparison.

| Version | Median allocated B | Median CPU ns | Median elapsed ns | p95 elapsed ns |
|---|---:|---:|---:|---:|
| A D148 | 9,488 | 5,784 | 5,988 | 6,379 |
| B Grid only | 6,080 | 4,069 | 4,211 | 4,422 |
| C Grid and local remainder | 4,928 | 3,670 | 3,814 | 4,027 |

M2 and M4–M8 passed individually in reporting.log. M4 used the
existing mod JAR. D55 refused full Python discovery, M1, P5.4,
P5.8, Phase 5 and the combined change's matched timing before
launch. Initial reader compilation and negative control also met
preflight refusals. Both ran later under their original budget.
Keep D148 and D151 local pending matched results. No conclusion
about vanilla, frame times, process RAM or gameplay acceptance.
