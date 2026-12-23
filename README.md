# Minecraft UNBOUND

Fabric mod for Minecraft 1.20.1 that gives the world unbounded logical coordinates in all six directions, by simulating a bounded
physical frame and rebasing it. Attempt 2 (clean restart; see `SALVAGE.md`).

## Where things are

| File | Purpose |
|---|---|
| `PLAN.md` | Architecture, phase map, completion statements, risks |
| `GATES.md` | The checks that define "done" for every phase |
| `STATUS.md` | Current phase and gate evidence (capped at 150 lines) |
| `DECISIONS.md` | Decided vs provisional choices |
| `LIMITS.md` | Vanilla coordinate chokepoints with source citations (Phase 0) |
| `WALL_OF_SHAME.md` | Failed approaches; read before choosing one |
| `SALVAGE.md` | What was taken from attempt 1 and what was dropped |
| `AGENTS.md` / `CLAUDE.md` | Rules for coding agents |
| `acceptance/` | Human acceptance records (Kyoki only) |

## Clean checkout

Use JDK 17, Python 3 and the checked-in Gradle 8.8 wrapper. The first build resolves the
pinned Minecraft, Fabric and Loom dependencies. The paired P5.8 benchmark uses Linux process
isolation through `/proc` and `SIGSTOP`.

```
./gradlew --version
./gradlew test remapJar               # focused entry point for the unit suite and production JAR
python3 scripts/checks.py jar-clean
./gradlew runGametest                # headless dedicated server running GameTests
python3 scripts/gate.py 0            # run Phase 0 gate (writes gates/results/phase0.json)
python3 scripts/gate.py 1 --only P1.5
python3 scripts/gate.py --list
```

Use `./gradlew downloadAssets` when setting up a graphical review client. The checkout includes
the shader source and the compiled SPIR-V used by a normal build.

## Git sync

Phase 5 resumed on `codex/phase5-resume-phase6` from `v0.0.1-phase5.7.8`. Current evidence lives in
`STATUS.md`. Sync the tracked source, wrapper, plans, acceptance records and gate summaries from
the selected branch. Worktrees, saves, local mods, generated build files, raw benchmark output
and packaged JARs stay in their local directories.

The production JAR is written to `build/libs/`. Record its source commit and SHA-256 when
packaging a checkpoint. The mod metadata declares `All-Rights-Reserved`.

## Travelling to extreme coordinates

`/unbound tp "2^(2147483648)-37" 81 175` uses exact paged binary arithmetic.
Quote each expression. Ordinary numbers and exact powers share the same coordinate grid.

`/unbound tp "TREE(3)-37" 81 175` travels to the named TREE(3) origin with an exact
signed offset. This chart has its own block alignment, with zero at its origin.
Offsets can themselves be paged integers. The game can display and inspect their
bits. The exact tower height is unknown. Explicit remainder expressions
use the [verified numerical phases](docs/phase5-coordinate-alignment.md).
For example, `/unbound tp "TREE(3)%16" 81 "-TREE(3)%16"` goes to X 15
and Z 1. Existing named saves still use chart-local storage alignment.

Use **Options → UNBOUND Settings** to choose logical coordinates in F3 and
toggle the coordinate overlay independently. Press **I** to inspect exact
bits or the offset bits for a named origin.

On the Phase 5 development branch, **Copy axis** includes the exact
fraction. Keep the surrounding quotes when pasting. **Copy XYZ** and
**F3+C** copy a dimension-qualified teleport
command. **F3+I** copies a block or entity inspection with exact logical
coordinates. Press **I → Paste**, review the destination and select **Teleport**
to use a copy of any length that fits your clipboard. Keep compact `ub1_`
arguments intact. See
[coordinates and travel](docs/phase5-gameplay.md#coordinates-and-travel)
for the vanilla chat length limit and file export option.

## Mapping the ground and sky

Hold an unlocked filled map in its original UNBOUND world slice and press **M**.
Ground maps start at Y 60 through 200, so islands above Y 200 stay off the map.
The slider sets the highest block the map can show. Use **Higher** or **Lower**
to change the slider range. Hold either end of the slider or the **Up** or
**Down** arrow to keep scrolling. The heights are relative to the map’s original slice.

Choose **Track player** to follow the holder’s height as they move. Adjusting the
slider turns tracking off. **Ground** restores the original range and its explored
colors. Select **Done** to save changes to that map. Copies with the same map ID
share the setting. The world keeps running while you adjust the map.
