package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.pager.mc.CanonicalSkyLight;
import dev.kyoki.unbound.pager.mc.CanonicalIoAccess;
import dev.kyoki.unbound.pager.mc.UnboundStorage;
import dev.kyoki.unbound.perf.NativeGenerationProbe;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.storage.VersionedChunkStorage;

/** Actual native FULL admission and a durable edit through two overlapping 256-block destination windows. */
public final class CanonicalSectionWindowGameTest implements FabricGameTest {
    private static final RegistryKey<World> WORLD = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "canonical_sections"));
    private static final ChunkTicketType<ChunkPos> FRESH_RESIDENCY = ChunkTicketType.create(
            "unbound_fresh_light_restart", java.util.Comparator.comparingLong(ChunkPos::toLong));

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void canonicalFreshLightWrite(TestContext c) {
        if (skip(c, "canonicalFreshLightWrite", "write")) return;
        freshLightRestart(c, false);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void canonicalFreshLightReload(TestContext c) {
        if (skip(c, "canonicalFreshLightReload", "verify")) return;
        freshLightRestart(c, true);
    }

    /** Ordinary native FULL/save/restart, including all dependency work observed by the existing probe. */
    private static void freshLightRestart(TestContext c, boolean reload) {
        ServerWorld world = c.getWorld().getServer().getWorld(WORLD);
        c.assertTrue(world != null, "explicitly opted-in native1536 world exists");
        List<ChunkPos> columns = freshColumns();
        List<ChunkPos> retained = new ArrayList<>();
        List<CompletableFuture<Optional<NbtCompound>>> stored = new ArrayList<>();
        long[] drainStarted = {0};
        Runnable release = () -> {
            for (ChunkPos pos : retained) world.getChunkManager().removeTicket(FRESH_RESIDENCY, pos, 0, pos);
            retained.clear();
        };
        List<Step> steps = new ArrayList<>();
        steps.add(once(() -> {
            calm(world.getServer());
            c.assertTrue(world.getBottomY() == -768 && world.getHeight() == 1536 && state(world).isZero(),
                    "fresh LIGHT fixture uses the unchanged zero-frame native1536 window");
            c.assertTrue(UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), WORLD)),
                    "fresh LIGHT fixture uses canonical section ownership");
            for (ChunkPos pos : columns) {
                c.assertTrue(world.getChunkManager().getWorldChunk(pos.x, pos.z) == null,
                        "restart target must begin without a resident FULL owner: " + pos);
                if (!reload) stored.add(world.getChunkManager().threadedAnvilChunkStorage.getNbt(pos));
            }
        }));
        if (!reload) {
            steps.add(until(() -> stored.stream().allMatch(CompletableFuture::isDone)));
            steps.add(once(() -> {
                for (int index = 0; index < columns.size(); index++)
                    c.assertTrue(stored.get(index).join().isEmpty(), "first native FULL target is absent on disk: " + columns.get(index));
                stored.clear();
            }));
        }
        steps.add(once(() -> {
            for (ChunkPos pos : columns) {
                // Native radius zero retains FULL33 without enabling block/entity simulation.
                world.getChunkManager().addTicket(FRESH_RESIDENCY, pos, 0, pos);
                retained.add(pos);
            }
            var probe = NativeGenerationProbe.begin(world, columns.get(0).x, columns.get(0).z);
            try {
                // All nine are completed before the first explicit save, so neighboring first-save
                // publication cannot be hidden by sequential write/read fixture preparation.
                for (int index = 0; index < columns.size(); index++) {
                    ChunkPos pos = columns.get(index);
                    WorldChunk chunk = world.getChunk(pos.x, pos.z);
                    c.assertTrue(chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn(),
                            "real native FULL returns complete light: " + pos);
                    var proof = CanonicalSkyLight.attached(chunk);
                    c.assertTrue(proof != null && proof.matches(state(world), pos,
                                    chunk.getBottomSectionCoord(), chunk.getTopSectionCoord()),
                            "real native FULL carries exact cached LIGHT authority: " + pos);
                    if (reload) {
                        c.assertTrue(chunk.getInhabitedTime() == freshMarker(index),
                                "saved FULL simulation state survives an actual JVM restart: " + pos);
                        c.assertTrue(!proof.nbt().contains(CanonicalSkyLight.FRESH_BASELINE),
                                "temporary first-save baseline is absent from reopened authority: " + pos);
                    } else {
                        c.assertTrue(proof.nbt().contains(CanonicalSkyLight.FRESH_BASELINE, NbtElement.COMPOUND_TYPE),
                                "original fresh LIGHT supplies its own first-save baseline: " + pos);
                        // Keep these ordinary native FULL chunks on disk instead of pristine elision.
                        chunk.setInhabitedTime(freshMarker(index));
                        chunk.setNeedsSaving(true);
                    }
                }
            } finally {
                NativeGenerationProbe.end(probe);
                System.out.println("UNBOUND_CANONICAL_FRESH_LIGHT_" + (reload ? "RELOAD:" : "WRITE:") + probe.result());
            }
            if (reload) c.assertTrue(probe.stages.isEmpty(),
                    "all nine saved FULL requests, including native halos/private preparation, execute zero generation stages: " + probe.result());
            else c.assertTrue(probe.targetNoise.get() > 0, "fresh first target really executed native generation: " + probe.result());
            world.save(null, true, false); // Original native holder save, flush and canonical IO barrier.
            if (!reload) for (ChunkPos pos : columns)
                stored.add(world.getChunkManager().threadedAnvilChunkStorage.getNbt(pos));
        }));
        if (!reload) {
            steps.add(until(() -> stored.stream().allMatch(CompletableFuture::isDone)));
            steps.add(once(() -> {
                for (int index = 0; index < columns.size(); index++) {
                    ChunkPos pos = columns.get(index);
                    NbtCompound saved = stored.get(index).join().orElseThrow(
                            () -> new IllegalStateException("First native FULL save is missing: " + pos));
                    c.assertTrue(saved.getLong("InhabitedTime") == freshMarker(index) && saved.getBoolean("isLightOn"),
                            "first native save persists complete reusable LIGHT and simulation state: " + pos);
                    c.assertTrue(saved.contains(CanonicalSkyLight.TAG, NbtElement.COMPOUND_TYPE)
                                    && !saved.getCompound(CanonicalSkyLight.TAG).contains(CanonicalSkyLight.FRESH_BASELINE),
                            "first native save keeps validated authority and strips only its temporary baseline: " + pos);
                }
            }));
        }
        if (reload) {
            ChunkPos editedColumn = columns.get(4);
            BlockPos roof = new BlockPos(editedColumn.getStartX() + 8, 400, editedColumn.getStartZ() + 8);
            CompletableFuture<?>[] editLight = new CompletableFuture<?>[1];
            List<ChunkPos> lightGeometry = new ArrayList<>();
            for (int z = editedColumn.z - 2; z <= editedColumn.z + 2; z++)
                for (int x = editedColumn.x - 2; x <= editedColumn.x + 2; x++) lightGeometry.add(new ChunkPos(x, z));
            List<CompletableFuture<UnboundStorage.WindowRead>> savedGeometry = new ArrayList<>();
            steps.add(once(() -> {
                // Relighting each of the original nine consumes its own native3x3. Their
                // union is5x5; the earlier nine-only JVM restart assertion stays unchanged.
                for (int index = 0; index < lightGeometry.size(); index++) {
                    ChunkPos pos = lightGeometry.get(index);
                    if (!retained.contains(pos)) {
                        world.getChunkManager().addTicket(FRESH_RESIDENCY, pos, 0, pos); retained.add(pos);
                    }
                    WorldChunk chunk = world.getChunk(pos.x, pos.z);
                    c.assertTrue(chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn(),
                            "edited-light geometry is actual native FULL before saving: " + pos);
                    if (!columns.contains(pos)) chunk.setInhabitedTime(2000000L + index);
                    chunk.setNeedsSaving(true);
                }
                world.save(null, true, false);
                var worker = ((VersionedChunkStorage)(Object)world.getChunkManager().threadedAnvilChunkStorage).worker;
                var io = (CanonicalIoAccess)(Object)worker;
                for (ChunkPos pos : lightGeometry) savedGeometry.add(io.unbound$inspectCaptured(state(world), pos));
            }));
            steps.add(until(() -> savedGeometry.stream().allMatch(CompletableFuture::isDone)));
            steps.add(once(() -> {
                for (int index = 0; index < lightGeometry.size(); index++) {
                    var saved = savedGeometry.get(index).join(); ChunkPos pos = lightGeometry.get(index);
                    c.assertTrue(saved.nbt() != null && saved.missingSections().isEmpty()
                                    && "minecraft:full".equals(saved.nbt().getString("Status"))
                                    && saved.pageMetadata().size() == world.countVerticalSections(),
                            "all25 saved light inputs have96 authoritative FULL bodies: " + pos);
                    for (int section = world.getBottomSectionCoord(); section < world.getTopSectionCoord(); section++)
                        c.assertTrue(saved.pageMetadata().containsKey(section)
                                        && "minecraft:full".equals(saved.pageMetadata().get(section).getString("Status")),
                                "saved native light input owns every exact visible section: " + pos + " section=" + section);
                }
                savedGeometry.clear();
            }));
            steps.add(once(() -> {
                c.assertTrue(world.getBlockState(roof).isAir(), "saved native source has upper-void space for a real roof edit");
                world.setBlockState(roof, Blocks.STONE.getDefaultState());
                editLight[0] = world.getChunkManager().getLightingProvider().light(world.getChunk(editedColumn.x, editedColumn.z), true);
            }));
            steps.add(until(() -> editLight[0].isDone()));
            steps.add(once(() -> {
                editLight[0].join();
                c.assertTrue(world.getLightLevel(LightType.SKY, roof.down()) == 14,
                        "actual native upper-void roof casts the expected shadow before saving");
                world.save(null, true, false);
                release.run(); drainStarted[0] = c.getTick();
            }));
            steps.add(() -> {
                boolean empty = world.getChunkManager().getLoadedChunkCount() == 0
                        && !world.getChunkManager().threadedAnvilChunkStorage.shouldDelayShutdown();
                c.assertTrue(empty || c.getTick() - drainStarted[0] <= 1200,
                        "edited native source retires without extending the existing unload deadline");
                return empty;
            });
            steps.add(once(() -> {
                for (ChunkPos pos : columns) {
                    world.getChunkManager().addTicket(FRESH_RESIDENCY, pos, 0, pos); retained.add(pos);
                }
                var probe = NativeGenerationProbe.begin(world, editedColumn.x, editedColumn.z);
                try {
                    for (int index = 0; index < columns.size(); index++) {
                        ChunkPos pos = columns.get(index); WorldChunk chunk = world.getChunk(pos.x, pos.z);
                        c.assertTrue(chunk.isLightOn() && chunk.getInhabitedTime() == freshMarker(index),
                                "saved bodies and clocks survive relighting an edited source: " + pos);
                    }
                } finally {
                    NativeGenerationProbe.end(probe);
                    System.out.println("UNBOUND_CANONICAL_EDITED_LIGHT_RELOAD:" + probe.result());
                }
                c.assertTrue(probe.stages.isEmpty(),
                        "complete saved geometry needs no public/private generation during relighting: " + probe.result());
                c.assertTrue(world.getBlockState(roof).isOf(Blocks.STONE)
                                && world.getLightLevel(LightType.SKY, roof.down()) == 14,
                        "real edited roof and native shadow survive saved-body relighting");
            }));
        }
        steps.add(once(() -> { release.run(); drainStarted[0] = c.getTick(); }));
        steps.add(() -> {
            boolean empty = world.getChunkManager().getLoadedChunkCount() == 0
                    && !world.getChunkManager().threadedAnvilChunkStorage.shouldDelayShutdown();
            c.assertTrue(empty || c.getTick() - drainStarted[0] <= 1200,
                    "native fresh LIGHT fixture retires its actual tickets, chunks and pending writes");
            return empty;
        });
        run(c, steps.stream().<Step>map(step -> () -> {
            try { return step.run(); }
            catch (Exception | Error failure) {
                try { release.run(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
        }).toList());
    }

    private static List<ChunkPos> freshColumns() {
        List<ChunkPos> columns = new ArrayList<>();
        for (int z = 64; z < 67; z++) for (int x = 64; x < 67; x++) columns.add(new ChunkPos(x, z));
        return List.copyOf(columns);
    }

    private static long freshMarker(int index) { return 1000000L + index; }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void canonicalNativeWindowOverlap(TestContext c) {
        if (skip(c, "canonicalNativeWindowOverlap", "single", "verify")) return;
        ServerWorld world = c.getWorld().getServer().getWorld(WORLD);
        c.assertTrue(world != null, "explicitly opted-in native1536 world exists");
        FrameState[] before = new FrameState[1];
        CompletableFuture<RebaseEngine.Result>[] move = new CompletableFuture[1];
        CompletableFuture<?>[] load = new CompletableFuture[1];
        ChunkPos pos = new ChunkPos(20, 20);
        BlockPos chest = new BlockPos(pos.getStartX() + 3, 300, pos.getStartZ() + 4);
        BlockPos light = chest.east();
        run(c, List.of(
                once(() -> {
                    calm(world.getServer()); before[0] = state(world);
                    c.assertTrue(world.getBottomY() == -768 && world.getHeight() == 1536, "bounded native window is1536");
                    c.assertTrue(UnboundStorage.canonicalSections(RebaseEngine.dimensionDir(world.getServer(), WORLD)), "marker was created before first entity/region IO owner opened");
                    c.assertTrue(before[0].isZero(), "fresh owned canonical world starts at origin");
                    load[0] = world.getChunkManager().getChunkFutureSyncOnMainThread(pos.x, pos.z, ChunkStatus.FULL, true);
                }),
                until(() -> load[0].isDone()),
                once(() -> {
                    load[0].join(); WorldChunk chunk = world.getChunk(pos.x, pos.z);
                    c.assertTrue(chunk.getStatus() == ChunkStatus.FULL && chunk.isLightOn(), "initial target reaches actual native FULL and light");
                    world.setBlockState(chest, Blocks.CHEST.getDefaultState(), 3);
                    ((ChestBlockEntity)world.getBlockEntity(chest)).setStack(0, new ItemStack(Items.DIAMOND, 7));
                    world.setBlockState(light, Blocks.GLOWSTONE.getDefaultState(), 3);
                    chunk.setNeedsSaving(true);
                    move[0] = engine(world).requestUnoccupied(world, before[0].movedPages(1));
                }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "save/drain/commit actual one-page destination");
                    load[0] = world.getChunkManager().getChunkFutureSyncOnMainThread(pos.x, pos.z, ChunkStatus.FULL, true);
                }),
                until(() -> load[0].isDone()),
                once(() -> {
                    load[0].join(); BlockPos shifted = chest.down(256);
                    c.assertTrue(world.getChunk(pos.x, pos.z).isLightOn(), "merged destination crosses native LIGHT barrier");
                    c.assertTrue(world.getBlockState(shifted).isOf(Blocks.CHEST), "saved overlap geometry overrides regenerated candidate");
                    c.assertTrue(((ChestBlockEntity)world.getBlockEntity(shifted)).getStack(0).getCount() == 7, "block entity inventory survives logical page owner projection");
                    c.assertTrue(world.getBlockState(light.down(256)).isOf(Blocks.GLOWSTONE), "saved emitter survives preparation");
                    ((ChestBlockEntity)world.getBlockEntity(shifted)).setStack(0, new ItemStack(Items.EMERALD, 11));
                    world.getChunk(pos.x, pos.z).setNeedsSaving(true);
                    move[0] = engine(world).requestUnoccupied(world, before[0]);
                }),
                until(() -> move[0].isDone()),
                once(() -> {
                    c.assertTrue(move[0].join().ok(), "return through real save/drain and reload");
                    load[0] = world.getChunkManager().getChunkFutureSyncOnMainThread(pos.x, pos.z, ChunkStatus.FULL, true);
                }),
                until(() -> load[0].isDone()),
                once(() -> {
                    load[0].join();
                    c.assertTrue(world.getBlockState(chest).isOf(Blocks.CHEST), "original frame resolves the same logical edited owner");
                    ItemStack stack = ((ChestBlockEntity)world.getBlockEntity(chest)).getStack(0);
                    c.assertTrue(stack.isOf(Items.EMERALD) && stack.getCount() == 11, "second-window edit survives return rather than reverting a slab copy");
                    c.assertTrue(world.getChunk(pos.x, pos.z).getStatus() == ChunkStatus.FULL && world.getChunk(pos.x, pos.z).isLightOn(), "returned native FULL is genuinely lit");
                })
        ));
    }
}
