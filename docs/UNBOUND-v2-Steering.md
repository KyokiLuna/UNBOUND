# UNBOUND v2 | Beyond coordinates

**Steering brief for Fabric 1.20.1 · Java 17 · proposed scope**

Keep the v1 release gates intact. For v2, make a world capable of growing in age, content and complexity without silently losing data at an integer, file, packet or rendering boundary. Keep vanilla gameplay defaults unless the player or pack author opts in to a change.

## Start here

Give the following instruction to Codex when opening the v2 branch.

> Recheck the active branch first. Extend the existing limits scan with a separate ledger for non-coordinate limits. For each entry, identify the authoritative value, every conversion on its way to disk and the client, its failure mode, existing UNBOUND coverage and a reproducing test on the pinned build. Classify it as a representation limit, a compatibility boundary, a resource guard, a scaling cost or a gameplay rule. Preserve the current v1 gates and existing save semantics.
>
> Start with travel statistics as the first end-to-end change. Prove the vanilla saturation case, then preserve the exact accumulated value across a rebase, disconnect, restart and client resync. Use the same design principles for inventories, machine state and timers. Keep the common case cheap. Introduce versioned extensions where vanilla cannot express a value. Give old clients and unsupported mods an explicit compatibility path. Never treat a clipped display as the authority.
>
> Before expanding the registry, test block-state combinations, chunk section encoding and texture stitching together. Add repeatable fixtures for the two window sizes. Measure startup time, server ticks, client frame times, memory, packet bytes and save growth. Keep quotas, validate lengths before allocation and bound concurrent work. Split large logical objects into individually validated pages. Document each unsupported path and preserve a rollback copy of the original world.

## Why this order

The [current plan][1] already covers spatial identity, finite physical windows, cross-frame survival, multiplayer and soak testing. Its [limits scan][2] focuses on spatial constraints. This brief assumes the planned exact arithmetic, text saves, item and tag expansion, automatic dimension support and entity population work. The items below address additional failure modes. They are vanilla findings and proposed tests. Verify which paths the current mixins intercept before reporting a mod defect.

### 1. Keep lifetime records accurate

| Vanilla boundary | First test and v2 direction |
|---|---|
| [Movement][3] awards centimetres to separate categories. [StatsCounter][4] stops at 2,147,483,647. | Seed a disposable walking counter at 2,147,483,640 cm. Award 20 cm. Expect 2,147,483,660 after restart. Verify that a frame shift alone awards zero, and walking, flying and riding stay independent. Preserve vanilla rounding rules. |
| [Score][5] adds signed 32-bit values. Unlike stats, addition can wrap. | Offer a wide objective type. Test MAX + 1, MIN − 1, comparisons, command storage, sorting and two viewers. Preserve legacy objectives for packs that intentionally rely on wrapping. |
| [Total XP][6] adds two ints before clamping. [Orb value][7] and its [spawn packet][8] use a signed short. | Test total XP near the signed maximum. Separately test a custom orb worth 32,768, its pickup, Mending, death and reload. Distinguish total XP from the current level and progress. |
| [Time queries][9] reduce game time and day count modulo 2,147,483,647. [Time arguments][10] parse a float before rounding to int. | Add exact time queries and units. Check 16,777,217 ticks and the query rollover. The underlying world clock continues. |
| [Saved block and fluid ticks][11] narrow remaining delay to a signed int. | Round-trip extended delays of 2³¹−1, 2³¹ and 2³¹+1 ticks. Preserve tie order, pause semantics, rebase and exactly-once delivery. Use a simulated clock. |

### 2. Give automation and modpacks room to grow

| Vanilla boundary | First test and v2 direction |
|---|---|
| [Stack count][12] is a signed byte on disk and in [ordinary item sync][13]. | A count of 128 cannot round-trip as a positive signed byte. Separate logical quantity from the normal survival stack size. Test 127, 128 and 256 through split, merge, hopper, crafting, drop and pickup. |
| [ContainerHelper][14] writes a byte slot index and reads it unsigned. | A custom container using this helper can map slot 256 onto 0. Put distinct named items in 0, 255 and 256. Reopen, shift-click and reconnect two viewers. Use stable logical slot IDs with paged menus. |
| [Furnace timers][15] and [menu data fields][16] use signed shorts. | Compare uninterrupted operation against save and reload at 32,767 and 32,768 ticks. At 20 TPS this boundary is only 27 minutes 18.4 seconds. Keep output, fuel, remaining time and both viewers in agreement. |
| [Tracked entity metadata][17] uses IDs 0–254 across the inheritance chain. [255 ends the list][18]. | Add namespaced extension fields with dirty updates. Test two mods adding data to the same entity, late joins and retracking. More entities and more fields per entity are separate problems. |
| [Runtime entity IDs][19] use an incrementing signed int. [Map IDs][20] also use ints. | Inject counters near rollover. Test stale references, reconnect and live ID reuse. Keep persistent identity separate from short-lived client handles. Crossing into negative IDs alone does not imply a collision. |

### 3. Stress the whole content pipeline

**State combinations.** [StateDefinition][21] constructs every combination and its transitions. A block with 20 independent Boolean properties has 1,048,576 states. Test controlled sizes under a memory budget. For high-cardinality custom data, keep a small set of visual states and store the remaining properties sparsely. Verify models, drops, predicates and redstone queries before adopting this path.

**Dense chunk transport.** The [section palette][22] switches to global IDs above 256 distinct block states in a section. With 65,537 registered block states, each global ID needs 17 bits. [Packing][23] fits three entries in each 64-bit word. The [vanilla decoder][24] caps the section buffer at 2,097,152 bytes.

| Dense sections | Raw block-state arrays alone | Implication |
|---|---:|---|
| 96, the planned 1,536-block window | 1,049,088 B | Below this limit in this fixture |
| 192 | 2,098,176 B | 1,024 B over before headers and biomes |
| 254, the 4,064-block window | 2,775,712 B | Exceeds the same limit |

Calculation per dense section is ceil(4,096 / 3) × 8 = 10,928 bytes. This is a constructed vanilla encoding case. Ordinary terrain can stay on small palettes. A large item registry alone does not trigger it. Measure the actual transmitted representation, including whether UNBOUND sends whole columns or pages. Test 256 versus 257 local states and 65,536 versus 65,537 global states independently.

**Large transfers.** Vanilla custom payloads cap [client to server][25] at 32,767 bytes and [server to client][26] at 1,048,576 bytes. [Ordinary network NBT reads][27] default to a 2 MiB accounting quota. Test the negotiated Fabric path separately. Bound decoded bytes, incomplete transfers and timeouts. Reject stale pages after a rebase or registry reload.

**Rendering.** [TextureAtlas][28] gets a hardware-dependent maximum. [SpriteLoader][29] must fit sprites into that atlas. Test a deliberately small atlas budget, resource reload, animated sprites and mipmaps with vanilla, Sodium and Iris. Evaluate multiple atlases or on-demand residency while tracking draw calls and missing textures.

### 4. Give players new building and exploration tools

- **Megastructures.** [Structure blocks][30] clamp size to 48 per axis and offsets to ±48 on load. [Jigsaw worldgen][31] permits depth 0–7 and a center range of at most 128 blocks including the adaptation allowance. Build a tiled template format with deterministic connectors and resumable placement. Test a 49-block span, then a kilometre-long build crossing a rebase. Compare reversed generation order and restart halfway through placement.
- **Zoomable maps.** [Map data][32] has a 128×128 canvas, scale 0–4 and a 256 tracked-decoration threshold. Extend the altitude slider with a multiresolution atlas. Keep 128×128 as a viewport. Test zooming out past 2,048 blocks across, locked maps, copied maps, two altitude slices and marker clustering.
- **Long world seeds.** [WorldOptions][33] handles signed long numbers and falls back to a 32-bit Java string hash for other nonempty text. Test “Aa” and “BB”, which both hash to 2,112. Preserve the exact seed text in an opt-in generator version. Use the full identity to derive deterministic per-domain inputs. Test [random-spread placement][34] separately because it uses a [48-bit legacy generator][35]. Preserve existing seed outputs and avoid promising collision-free terrain.
- **Large crafting systems.** The vanilla [shaped parser][36] accepts up to 3×3 and the [shapeless parser][37] accepts nine ingredients. Provide extensible recipe types and matching workstations. Verify recipe viewers, automated crafting and remainder items.

### 5. Keep these opt-in or budgeted

| Vanilla rule | Recommended policy |
|---|---|
| [Pistons][38] move up to 12 blocks. [Wire power][39] uses 0–15. [Light][40] uses four bits per value. | Offer separate pack settings or new components. Changing global defaults can break circuits, mob spawning and lighting compatibility. |
| [Attributes][41] include 1,024 max health, 2,048 attack damage, 30 armor and 20 toughness. [Enchantment reads][42] clamp to 0–255. | Optional RPG support. Verify combat formulas, UI and persistence. A larger number can still have no extra effect. |
| [Forced loading][43] checks 256 chunks per requested rectangle. [Scheduled work][44] processes up to 65,536 block ticks and separately 65,536 fluid ticks per dimension per tick. | Keep resident work bounded. Queue large jobs, define ordering and expose backlog. A per-tick budget does not cap the total queue. |
| [Game rules][45] default to 32,768 modified blocks per command and 65,536 command-chain length. | These are configurable. For massive edits, offer resumable operations with progress, cancellation and safe recovery. |

## Release evidence

For each adopted change, record a failing baseline, exact boundary cases on both sides, the corrected round trip, ordinary-range compatibility, resource deltas and recovery after interruption. Check dedicated and integrated servers. Test legacy reads on disposable copies. Preserve unknown mod data and reject unsupported downgrades before writing. Keep gameplay changes separate from required correctness work.

**Source scope.** Links pin the [UNBOUND branch snapshot][46] and a [Java 1.20.1 source mirror][47] using Mojang names. The project uses Yarn names. Cross-check with [Fabric Yarn 1.20.1 build 10 constants][48] and regenerate the relevant local evidence from the project's pinned dependencies. These are source-derived cases. No new gameplay test was run for this brief.

[1]: https://github.com/KyokiLuna/UNBOUND/blob/650fc254f2f3107c1166f2033f854e0b608b7eaf/PLAN.md
[2]: https://github.com/KyokiLuna/UNBOUND/blob/650fc254f2f3107c1166f2033f854e0b608b7eaf/LIMITS.md
[3]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/entity/player/Player.java#L1504-L1527
[4]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/stats/StatsCounter.java#L15-L20
[5]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/scores/Score.java#L18-L52
[6]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/entity/player/Player.java#L1633
[7]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/entity/ExperienceOrb.java#L200-L210
[8]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/network/protocol/game/ClientboundAddExperienceOrbPacket.java#L27-L36
[9]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/server/commands/TimeCommand.java#L37-L44
[10]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/commands/arguments/TimeArgument.java#L44-L51
[11]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/ticks/SavedTick.java#L52-L76
[12]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/item/ItemStack.java#L263
[13]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/network/FriendlyByteBuf.java#L610-L635
[14]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/ContainerHelper.java#L30-L48
[15]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity.java#L216-L232
[16]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/network/protocol/game/ClientboundContainerSetDataPacket.java#L17-L27
[17]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/network/syncher/SynchedEntityData.java#L55-L80
[18]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/network/protocol/game/ClientboundSetEntityDataPacket.java#L10-L28
[19]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/entity/Entity.java#L129-L147
[20]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/saveddata/maps/MapIndex.java#L38-L42
[21]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/block/state/StateDefinition.java#L42-L68
[22]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/chunk/PalettedContainer.java#L336-L360
[23]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/util/SimpleBitStorage.java#L249-L262
[24]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/network/protocol/game/ClientboundLevelChunkPacketData.java#L46-L60
[25]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/network/protocol/game/ServerboundCustomPayloadPacket.java#L8-L25
[26]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/network/protocol/game/ClientboundCustomPayloadPacket.java#L8-L44
[27]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/network/FriendlyByteBuf.java#L583-L595
[28]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/client/renderer/texture/TextureAtlas.java#L36-L45
[29]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/client/renderer/texture/SpriteLoader.java#L48-L90
[30]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/block/entity/StructureBlockEntity.java#L87-L93
[31]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/levelgen/structure/structures/JigsawStructure.java#L22-L55
[32]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/saveddata/maps/MapItemSavedData.java#L35-L45
[33]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/levelgen/WorldOptions.java#L71-L81
[34]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/levelgen/structure/placement/RandomSpreadStructurePlacement.java#L76-L78
[35]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/levelgen/LegacyRandomSource.java#L10-L38
[36]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/item/crafting/ShapedRecipe.java#L246-L259
[37]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/item/crafting/ShapelessRecipe.java#L95
[38]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/block/piston/PistonStructureResolver.java#L13
[39]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/block/state/properties/BlockStateProperties.java#L114
[40]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/chunk/DataLayer.java#L11-L60
[41]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/entity/ai/attributes/Attributes.java#L8-L31
[42]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/item/enchantment/EnchantmentHelper.java#L50
[43]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/server/commands/ForceLoadCommand.java#L141-L143
[44]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/server/level/ServerLevel.java#L337-L339
[45]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/blob/39cf080c749058613d9456c53ccdbe74111345ef/minecraft/src/net/minecraft/world/level/GameRules.java#L102-L105
[46]: https://github.com/KyokiLuna/UNBOUND/blob/650fc254f2f3107c1166f2033f854e0b608b7eaf/STATUS.md
[47]: https://github.com/MCFireworkDev/MinecraftDeobfuscated-Mojang/tree/39cf080c749058613d9456c53ccdbe74111345ef
[48]: https://maven.fabricmc.net/docs/yarn-1.20.1%2Bbuild.10/constant-values.html
