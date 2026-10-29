# STATUS (cap: 150 lines — `M2`)

**Phase:** 3 — Frame & rebase engine · **State:** machine-complete; **waiting for Kyoki's human check P3.H** (`acceptance/phase3.md`, PENDING) before Phase 4 (`DECISIONS.md` D5).
Update this file with evidence pointers, not prose. Run `python3 scripts/gate.py <N>` and paste the summary line.

## Phase table

| Phase | Machine | Human gate | Evidence |
|---|---|---|---|
| 0 Ground truth & harness | **PASS** (14 pass, 0 fail, 0 todo) | n/a | `gates/results/phase0.json` |
| 1 Logical core | **PASS** (16 pass, 0 fail, 0 todo) | n/a | `gates/results/phase1.json` |
| 2 Pager | **PASS** (15 pass, 0 fail, 0 todo) | n/a | `gates/results/phase2.json`, `crash_fuzz.json` |
| 3 Frame & rebase engine | **PASS** (16 pass, 0 fail, 0 todo) | **PENDING** (Kyoki) | `gates/results/phase3.json`, `build/gates/phase3/` |
| 4 Worldgen over logical coords | not started | n/a | — |
| 5 Gameplay systems | not started | pending | — |
| 6 Seamless client | not started | pending | — |
| 7 Multiplayer | not started | pending | — |
| 8 Soak & release | not started | pending | — |

## Last gate summary

`GATE 3: PASS (16 pass, 0 fail, 0 todo) | human gate: PENDING` — 2026-10-28. (Gates 0-2 passed earlier: 14/16/15.)

- Stamp-based translate-on-read: every stored chunk carries the physical chunk it was written at; reads shift by the difference. Storage key comes from the live frame.
- Rebase flow: journal, park players in `unbound_limbo:limbo`, clear forced chunks, drain, flush, commit, purge, re-force, restore, delete journal. Single commit point `LiveFrame.commit`.
- Killed (SIGKILL) and recovered at all 10 journal boundaries (P3.5). 100 random rebases (P3.3). Vertical rebase while falling (P3.7). Reopen at nonzero frame, 8/8 loops (P3.4).
- Real bug found and fixed: a chunk save queued before a rebase could run after the commit and land under the wrong key (~1 in 4 reopen runs). `drain()` now waits until the chunk storage reports nothing pending.
- Production mixins: see M3 line in the gate output (budget 60).

## Needs Kyoki's decision

- Run `acceptance/phase3.md` and write `STATUS: ACCEPTED` yourself if happy. Agents never write it.
- Its steps mention `/unbound tp`, which does not exist. Use `/unbound frame`, `/unbound rebase <sectorsX> <sectorsZ> [slabs]` (op 2) and vanilla `/tp`.
- D19 (slab design) and D20 (known gaps) are new in `DECISIONS.md`. Compass/map steer is in D18.

## Known gaps (not hidden)

- Vertical slab windows overlap in logical Y; edits in the overlap margin are frame-local (D19).
- Tall dimensions cost ~10x memory per chunk; heap ran out at -Xmx2g with ~1024 tall chunks (D17).
- A visible rebase parks players in a limbo dimension for its duration (no seamless client until Phase 6).
- Auto-rebase has an off switch (`RebaseEngine.setAutoEnabled`), used by tests.
- One unexplained `ConcurrentModificationException` in an IO worker seen in two gate runs (not failing; see `WALL_OF_SHAME.md`).
- Test fixtures use ruined portals (not villages) and compare sentinel entities only (see `WALL_OF_SHAME.md`).
- Pristine elision only proven at Pager API (D14); ARCHIVE tier not built; edge writes beyond +-30M dropped (D15).
- Gates were run in a JDK 21 container; please re-run `python3 scripts/gate.py 3` on your JDK 17.

## Next action

Kyoki does the Phase 3 human check. Then Phase 4 (worldgen over logical coords).
