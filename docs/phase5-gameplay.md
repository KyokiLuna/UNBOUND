# Phase 5 gameplay and review

Phase 5 adds survival systems to the logical Overworld, Nether and End. Kyoki recorded human acceptance after playing the prerelease. See the [acceptance record](../acceptance/phase5.md) and [current machine checks](../STATUS.md).

## Coordinates and travel

`/unbound tp <x> <y> <z>` requires cheats or operator permission. It takes
logical coordinates in the current dimension. Use decimal numbers directly.
Quote rational values and symbolic expressions, as in
`/unbound tp -0.125 81.5 "13/3"` or `/unbound tp "10^(10^100)-1" 80 "-10^(10^100)+8"`.
Travel prepares the destination physical frame before placing the player.
**Options → UNBOUND Settings** has independent controls for logical F3
coordinates and the coordinate overlay.

Inside a quoted coordinate, `%` returns a nonnegative remainder. For
example `"(TREE(3)-7)/8%16"` gives 15. Division inside this expression
must be exact, so `"TREE(3)/2%16"` fails. The parser can also reduce
`tower(base,height)`, `graham(index)` and `factorial(n)` in explicit
remainder expressions. See [limits and proofs](phase5-coordinate-alignment.md#d50-explicit-numerical-remainders).
The result identifies an ordinary destination. Direct named travel
still uses the saved chart alignment.

Press **I** to inspect exact integer bits. **Copy axis** copies one quoted
argument including its fraction. Keep both quotes when pasting it into a
command, as in `/unbound tp 4 "80.5" 2`. A missing closing quote tells
the parser that the copy was cut short. Older bare values still work,
but a shortened bare decimal can look like a different valid coordinate.
**Copy XYZ** and **F3+C** prepare a teleport command
that includes the dimension. The command preserves position only. **Save axis**
requests an expanded text file under `unbound-coordinates/` without writing
a path to the clipboard. Very large decimal exports may exceed available disk.

Keep `ub1_` tokens intact. They carry separate exact block and fraction
descriptors in URL-safe Base64 with a CRC32C check for accidental damage.
The format uses existing UNBOUND numerical representations including
the named TREE(3) chart. Copying its descriptor establishes no new
mathematical alignment. The clipboard readback must match the exact text.
Vanilla chat accepts only 256 characters. Never shorten a coordinate to fit.

On a client and server with coordinate paste support, open **I → Paste**.
For a single axis, choose X, Y or Z first. The other two coordinates come
from the position shown when the inspector opened. A **Copy XYZ** command
supplies all three coordinates and the destination dimension. Review the
preview and choose **Teleport** or **Cancel**. Only **Teleport** sends the
destination. The preview can be abbreviated. The transfer uses the exact
values and requires the same permission as `/unbound tp`. Paste accepts the
copy formats above and never executes arbitrary clipboard commands.

**F3+I** copies the targeted block or entity in an UNBOUND frame as an
`/execute in … run unbound inspect` command. The position is captured
when you press the keys. The command keeps the block state or entity type
and includes NBT when permitted. Shift requests local data. Minecraft's
reduced debug setting still disables inspection.

Executing the complete command in chat requires operator permission and
an exact target in a loaded chunk of the current frame for that dimension.
It performs the quoted vanilla setblock or summon action there. Check
the command and its NBT before running it. **I → Paste** reads only the
position and asks whether to teleport there. It never places a block or
summons an entity. The chat length limit still applies to executing actions.

Vanilla `/tp` and `/teleport` retain their native coordinate parser, limits and block centering.
In an UNBOUND dimension their coordinates refer to the active physical frame. If the resolved
Y is outside that frame's height, a single player uses the recoverable travel path from the
current frame origin. The destination may require a visible transition. Multi-target, non-player
and `facing` variants that would place entities outside the window are rejected before moving
anything. For absolute logical destinations across frames use `/unbound tp`.

Exact origin descriptors travel through bounded continuation packets with client acknowledgements; walking updates only the bounded physical displacement. A coordinate is not restricted to one packet or byte array. Persistent addresses use compact descriptors where possible and durable world-local continuation pages otherwise. These formats are independent of HUD transport; finite legacy address records remain readable.

Beds, respawn anchors, world spawn and player saves store exact logical addresses. Returning to a remote bed prepares its frame and then uses native bed or anchor validation and respawn placement. An invalid home falls back to logical world spawn. The fresh standard presets enroll their dimensions in compact coordinate storage with the 4,064-block native build window. Legacy worlds continue to use their original storage format.

Native Nether portals use exact logical ×8/÷8 arithmetic, including the division remainder. Vanilla portal search and creation still choose the actual exit position, so the exit can differ from the mathematically scaled point. End portals enter the native central End arena; its native dragon fight, crystals, gateways and exit portal use the arena's logical origin. The exit portal becomes available after defeating the dragon and returns to the validated logical home or world spawn. The fight pauses when its arena frame is absent and resumes when it returns.

## World presets and vertical terrain

The six default world presets enter their logical worlds automatically. Normal, Large Biomes and Amplified retain their own native central terrain. Normal and Amplified also generate varied sky islands. Single Biome defaults to Plains. Superflat has a mineable dirt/grass surface. Debug retains the native block-state gallery over a mineable glass floor. Nether terrain extends above and below its native band in every preset. Overworld negative Y contains varied underground rock, caves and ores; other presets keep buildable upper void, and the End keeps harmless void above and below its native terrain. Generation removes bedrock; the End fountain uses mineable obsidian so native crystal placement and dragon respawn remain available.

The supported configurations are the defaults: native Superflat layer customization and Single Biome customization currently change only the hidden primary generator, not its embedded logical terrain. Debug gallery generation does not claim the native debug world's tick-suppression/options identity. These limitations remain open rather than being covered by the default-preset claim.

## Compasses and maps

Per [D18](../DECISIONS.md), compasses provide a direction to logical world spawn or a bound logical lodestone. Remote or unloaded lodestones retain their binding; validation occurs when the relevant block is actually loaded. This is directional navigation, with native compass behavior applying across dimensions.

A filled map has a fixed logical chart and slab identity. Native map colors update from the currently addressable local slice. When its chart is outside the active frame or slab, updates pause and its existing colors are retained; returning to the chart resumes updates. Copying and zooming preserve its logical chart identity. Other compass/map uses remain the accepted D18 risk.

## Vertical terrain

New Normal and Amplified worlds enter the logical Overworld automatically. Both have underground strata below the original band and separate, explorable islands above it. Nether terrain continues in both vertical directions in every supported preset. End islands, dragon arena and outer islands remain, with harmless buildable void above and below. Logical builds have no floor or ceiling. Bedrock becomes mineable rock; End fountain blocks become obsidian so native crystal placement and dragon respawn still work.

The original vanilla terrain band stays at its exact logical height. Extension ore placement uses loaded biome, placed-feature and ore definitions. Native ore and scattered-ore recipes use their registered output states, target rules and placement conditions, including datapack and Fabric biome additions. Opaque Java features and placements requiring a native carving mask still rely on their native generation path. Distant underground/Nether slabs have completed dark lighting, and extension terrain uses exact 3D chart addresses. The existing visible frame transition and overlapping-slab edit limitation still apply.

## Empty space and recovery

UNBOUND dimensions suppress vanilla's automatic below-world void kill. Hold **U for 2 seconds** to invoke `/unbound unstick`; release before another use. The key can be rebound in Controls. The command requires no cheats, kills only the caller and has a 30-second cooldown. Native death and respawn rules still apply.

After **15 seconds of falling through empty space**, chat offers a clickable recall. `/unbound recall` uses that offer and returns to the nearest recorded safe location in the same logical dimension. Safe locations are recorded while standing on suitable solid ground and persist across saves. Recall needs an existing safe record; if none exists, unstick remains available. Flying, gliding, riding and falling through water or lava do not count toward the empty-space offer.

## Time away from a chunk

Chunks remember their last actual simulation time and random-tick speed. On activation, elapsed **in-world ticks** advance supported frozen work once. Closing the server does not advance its world clock, so real time while the game is stopped does not count.

- Furnaces, blast furnaces and smokers use native fuel, recipe and inventory transitions. Linear burn/cook intervals can be skipped, while recipe completion and fuel/container boundaries run through native ticks.
- Wheat, carrots, potatoes, beetroot, nether wart, cocoa and sweet berry bushes receive native random growth attempts with the native per-section selection probability and recorded random-tick speed. This preserves the growth probability, not the exact uninterrupted random-number sequence. Other random-tick families are not covered by this catch-up.
- Saved block/fluid tick deadlines retain their original world-time epoch. Overdue work becomes eligible on activation under native scheduler ordering and limits.

Catch-up uses the saved environment and inventory. It does not replay historical redstone changes, hopper deliveries, player actions, weather/light changes or every missed fluid/circuit transition. A farm or furnace can progress using the conditions left in that chunk; it is not a simulation of everything that could have happened while absent.

The [D19 storage limitation](../DECISIONS.md) also remains: vertical slab windows overlap, but edits in the overlap margin stay local to the slab in which they were made. They are not copied to the neighbouring slab.

## Verification applicability

P5.6 compares 1,000 complete translated FULL chunk snapshots per Nether/End profile, checks native profile features and their complete generation bands, performs the occupied 32×32 rebase checksum, and checks far edge edits across two JVM lifetimes. The bulk A/B charts use a test-only 512-block window (Y −128 through 383, 32 sections), as permitted by D17: this includes the complete native 0–255 feature band, Nether terrain extensions on both sides and End void outside the band. This baseline does not volume-test all 254 sections of the production 4,064-block window. Production dimensions, dedicated full-height D2/symbolic FULL checks and two-lifetime persistence charts retain their full 4,064 blocks. The central End spike has an additional actual generated comparison. Both profiles have no skylight; their lighting unit guard checks native block-light propagation and the absence of SKY light. The accepted Overworld regressions continue to cover the shared generation, post-processing, tick and lighting code, but each named P4.1 regression is not individually parameterized through both additional dimensions. The retained gate reports identify what was actually executed; this applicability statement does not add evidence or change any gate threshold.

## Integrated command replay

Coordinate visible launches with Kyoki first. Run `python3 scripts/travel_replay.py` in
a separate session from other workloads. It opens a disposable creative Normal world at
view and simulation distance 8. The fixture starts airborne six blocks above the selected
spawn. After 200 server ticks it sends `/unbound tp 0 60000 0` over the client connection.
It checks exact server and HUD position and rendered terrain, holds for 200 ticks, sends
`/tp ~1 ~ ~`, then holds forward for at least 400 server ticks and measures displacement.

Each invocation writes its inputs, console output and, on normal probe termination, raw
tick intervals and native tick work under `build/gates/phase5/travel-replay-*/`.
Intervals include time outside the tick, including pauses and stalls. The native work
counter covers MinecraftServer.tick. The stage field identifies the stage at tick start.
A replay pass confirms the command sequence and sample coverage only. Review the timing
evidence separately and retain failed runs. D34 still requires the full paired matrix.

## Fresh review client

The development-only review launcher is `./gradlew runReviewClient`. It creates an isolated `build/review-client-<timestamp>/` directory, with render distance 2, simulation distance 5 and a 6 GiB client heap. `-PunboundReviewDir=build/<new-directory>` selects an explicit isolated directory; use a project-relative path with this Loom version. Review code is excluded from the production JAR.

The launcher creates a fresh survival world near logical X/Z ±10^12 and prepares it through production travel. It waits for the native terrain screen to close, the destination to render, the prepared floor to reach the client and the exact HUD position to arrive. It then opens the pause menu and publishes **`READY.txt` only after a later client tick confirms that the game is paused**. Background preparation temporarily disables pause on lost focus and restores your setting before the final pause. It supplies a bed, workbench, furnace, chest, wheat plot, bound lodestone compass, spawn compass, local map, native Nether/End portals and modest gear. Automation stops after setup. The generated **`REVIEW.md` and `READY.txt` in that fresh run directory** record the actual starting coordinates; a written guide is in hotbar slot 9. Existing `run/saves` worlds are not used.

Resume with Escape. The [original checklist](../acceptance/phase5.md) covers survival, portals, death and respawn, navigation, save and reopen, empty-space recovery and returning to a farm or furnace after time away. Preserve that prerelease record. The [new Phase 5 review](../acceptance/phase5-d34.md) requires Kyoki's explicit decision on the tuned build. A [performance playtest](phase5-performance-priorities.md#measuring-a-human-playtest) uses a separate fresh directory and can inform tuning without recording acceptance.

The historical handoff on 2026-10-31 tested production `ed2b94b` and reported `GATE 5: PASS (15 pass, 0 fail, 0 todo) | human gate: PENDING`. That survival client paused at logical `1000000000037.5 64 -1000000000018.5`. Its [guide](../build/review-client-phase5-20261031T194037Z/REVIEW.md), [readiness record](../build/review-client-phase5-20261031T194037Z/READY.txt) and [paused screenshot](../build/review-client-phase5-20261031T194037Z/review-paused.png) refer to the earlier build. The launcher correction used simulation distance 5 and left the tested production source unchanged.
