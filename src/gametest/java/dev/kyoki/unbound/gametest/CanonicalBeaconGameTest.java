package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.pager.mc.CanonicalBeacon;
import dev.kyoki.unbound.pager.mc.CanonicalIngressStamp;
import dev.kyoki.unbound.pager.mc.CanonicalTickMetadata;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BeaconBlockEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.storage.VersionedChunkStorage;

/** Actual native ticker/effect application beside an opaque saved owner outside the physical window. */
public final class CanonicalBeaconGameTest implements FabricGameTest {
    private static final RegistryKey<World> WORLD = RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "canonical_sections"));
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void canonicalBeaconSavedRoof(TestContext c) {
        if (skip(c, "canonicalBeaconSavedRoof", "single", "verify")) return;
        ServerWorld world = c.getWorld().getServer().getWorld(WORLD);
        c.assertTrue(world != null, "canonical1536 fixture exists");
        var pos = new BlockPos(40 * 16 + 8, 600, 40 * 16 + 8);
        var nativePos = c.getAbsolutePos(new BlockPos(2, 8, 2));
        ServerPlayerEntity[] logicalPlayer = new ServerPlayerEntity[1], nativePlayer = new ServerPlayerEntity[1];
        var logicalSounds = new BeaconSoundConnection(); var nativeSounds = new BeaconSoundConnection();
        BeaconBlockEntity[] logicalBeacon = new BeaconBlockEntity[1], nativeBeacon = new BeaconBlockEntity[1];
        CompletableFuture<?>[] operation = new CompletableFuture<?>[1];
        NbtCompound[] empty = new NbtCompound[1]; FrameState[] remote = new FrameState[1];
        var manager = world.getServer().getPlayerManager(); int view = manager.getViewDistance(), simulation = manager.getSimulationDistance();
        var steps = new java.util.ArrayList<Step>(List.of(
            once(() -> {
                calm(world.getServer()); manager.setViewDistance(2); manager.setSimulationDistance(2);
                operation[0] = world.getChunkManager().getChunkFutureSyncOnMainThread(40, 40, ChunkStatus.FULL, true);
            }),
            until(() -> operation[0].isDone()),
            once(() -> {
                operation[0].join();
                logicalBeacon[0] = build(world, pos); nativeBeacon[0] = build(c.getWorld(), nativePos);
                logicalPlayer[0] = soundPlayer(world, "BeaconLogical", logicalSounds, pos.getX() + 2.5, 600, pos.getZ() + .5);
                nativePlayer[0] = soundPlayer(c.getWorld(), "BeaconNative", nativeSounds, nativePos.getX() + 2.5, nativePos.getY(), nativePos.getZ() + .5);
                logicalPlayer[0].setNoGravity(true); nativePlayer[0].setNoGravity(true);
                remote[0] = state(world).movedPages(16);
                empty[0] = ChunkSerializer.serialize(world, world.getChunk(40, 40));
                empty[0].put("block_entities", new NbtList());
                for (var element : empty[0].getList("sections", NbtElement.COMPOUND_TYPE)) {
                    var section = (NbtCompound)element;
                    if (section.contains("block_states")) section.put("block_states", palette("minecraft:air"));
                }
            }),
            until(() -> {
                tick(world, pos, logicalBeacon[0]); tick(c.getWorld(), nativePos, nativeBeacon[0]);
                return ((CanonicalBeacon.Tracked)logicalBeacon[0]).unbound$beacon().allows()
                        && logicalPlayer[0].hasStatusEffect(StatusEffects.SPEED) && nativePlayer[0].hasStatusEffect(StatusEffects.SPEED);
            }),
            once(() -> {
                c.assertTrue(!logicalBeacon[0].getBeamSegments().isEmpty() && !nativeBeacon[0].getBeamSegments().isEmpty(), "real native and logical beacon effects start open");
                logicalPlayer[0].removeStatusEffect(StatusEffects.SPEED);
                var roof = empty[0].copy();
                for (var element : roof.getList("sections", NbtElement.COMPOUND_TYPE)) {
                    var section = (NbtCompound)element;
                    if (section.getByte("Y") == 40) section.put("block_states", palette("minecraft:stone"));
                }
                operation[0] = publish(world, roof, remote[0]);
                c.assertTrue(!((CanonicalBeacon.Tracked)logicalBeacon[0]).unbound$beacon().allows(), "exact pending far-roof owner closes the live beam before disk publication");
            }),
            until(() -> operation[0].isDone() && world.getTime() % 80 == 0),
            once(() -> {
                operation[0].join(); logicalPlayer[0].removeStatusEffect(StatusEffects.SPEED);
                tick(world, pos, logicalBeacon[0]); tick(world, pos, logicalBeacon[0]);
                c.assertTrue(logicalBeacon[0].getBeamSegments().isEmpty() && !logicalPlayer[0].hasStatusEffect(StatusEffects.SPEED), "saved opaque exterior roof suppresses actual native ticker effects and visible beam");
                operation[0] = publish(world, empty[0].copy(), remote[0]);
            }),
            until(() -> {
                tick(world, pos, logicalBeacon[0]);
                return operation[0].isDone() && ((CanonicalBeacon.Tracked)logicalBeacon[0]).unbound$beacon().allows()
                        && logicalPlayer[0].hasStatusEffect(StatusEffects.SPEED);
            }),
            once(() -> {
                operation[0].join();
                c.assertTrue(!logicalBeacon[0].getBeamSegments().isEmpty(), "removing the exact saved roof restores real native effects without reloading the beacon");
                int logicalBefore = logicalSounds.deactivations, nativeBefore = nativeSounds.deactivations;
                world.setBlockState(pos, Blocks.AIR.getDefaultState()); c.getWorld().setBlockState(nativePos, Blocks.AIR.getDefaultState());
                int nativeDelta = nativeSounds.deactivations - nativeBefore;
                c.assertTrue(nativeDelta > 0 && logicalSounds.deactivations - logicalBefore == nativeDelta,
                        "ordinary native removal emits its real deactivation packet and logical authority cleanup preserves that native sound");
            })
        ));
        Runnable cleanup = () -> {
            if (logicalPlayer[0] != null) disconnect(world.getServer(), logicalPlayer[0]);
            if (nativePlayer[0] != null) disconnect(world.getServer(), nativePlayer[0]);
            world.setBlockState(pos, Blocks.AIR.getDefaultState()); c.getWorld().setBlockState(nativePos, Blocks.AIR.getDefaultState());
            manager.setViewDistance(view); manager.setSimulationDistance(simulation);
        };
        steps.add(once(cleanup));
        var guarded = new java.util.ArrayList<Step>();
        for (var step : steps) guarded.add(() -> {
            try { return step.run(); }
            catch (Exception | Error failure) { cleanup.run(); throw failure; }
        });
        run(c, guarded);
    }
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void canonicalBeaconBelowWindowBase(TestContext c) {
        if (skip(c, "canonicalBeaconBelowWindowBase", "single", "verify")) return;
        ServerWorld world = c.getWorld().getServer().getWorld(WORLD);
        var chunk = new ChunkPos(42, 42); var pos = new BlockPos(chunk.getStartX() + 8, world.getBottomY() + 1, chunk.getStartZ() + 8);
        var nativePos = c.getAbsolutePos(new BlockPos(2, 8, 2));
        BeaconBlockEntity[] beacon = new BeaconBlockEntity[1], control = new BeaconBlockEntity[1];
        ServerPlayerEntity[] logicalPlayer = new ServerPlayerEntity[1], nativePlayer = new ServerPlayerEntity[1];
        CompletableFuture<?>[] operation = new CompletableFuture<?>[1];
        var manager = world.getServer().getPlayerManager(); int view = manager.getViewDistance(), simulation = manager.getSimulationDistance();
        var steps = new java.util.ArrayList<Step>(List.of(
            once(() -> {
                calm(world.getServer()); manager.setViewDistance(2); manager.setSimulationDistance(2);
                operation[0] = world.getChunkManager().getChunkFutureSyncOnMainThread(chunk.x, chunk.z, ChunkStatus.FULL, true);
            }),
            until(() -> operation[0].isDone()),
            once(() -> {
                operation[0].join(); var saved = emptySnapshot(world, chunk);
                var previous = state(world).movedPages(-1);
                int sourceSection = Math.floorDiv(world.getBottomY() - 1 + 256, 16);
                for (var element : saved.getList("sections", NbtElement.COMPOUND_TYPE)) {
                    var section = (NbtCompound)element;
                    if (section.getByte("Y") == sourceSection) section.put("block_states", palette("minecraft:iron_block"));
                }
                operation[0] = publish(world, saved, previous, chunk);
                for (int y = pos.getY(); y < world.getTopY(); y++) world.setBlockState(new BlockPos(pos.getX(), y, pos.getZ()), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                // Only the first native layer fits in the body. The other155 cells exist solely in the saved lower owner.
                beacon[0] = build(world, pos); control[0] = build(c.getWorld(), nativePos);
                for (int depth = 1; depth <= 4; depth++) for (int dx = -depth; dx <= depth; dx++) for (int dz = -depth; dz <= depth; dz++)
                    c.getWorld().setBlockState(nativePos.add(dx, -depth, dz), Blocks.IRON_BLOCK.getDefaultState(), Block.NOTIFY_LISTENERS);
                for (var entity : new BeaconBlockEntity[]{beacon[0], control[0]}) {
                    var nbt = entity.createNbt(); nbt.putInt("Secondary", net.minecraft.entity.effect.StatusEffect.getRawId(StatusEffects.SPEED)); entity.readNbt(nbt);
                }
                logicalPlayer[0] = player(world.getServer(), world, "BeaconBoundary", pos.getX() + 2.5, pos.getY(), pos.getZ() + .5);
                nativePlayer[0] = player(world.getServer(), c.getWorld(), "BeaconBoundaryNative", nativePos.getX() + 2.5, nativePos.getY(), nativePos.getZ() + .5);
                logicalPlayer[0].setNoGravity(true); nativePlayer[0].setNoGravity(true);
            }),
            until(() -> {
                tick(world, pos, beacon[0]); tick(c.getWorld(), nativePos, control[0]);
                return operation[0].isDone() && logicalPlayer[0].hasStatusEffect(StatusEffects.SPEED) && nativePlayer[0].hasStatusEffect(StatusEffects.SPEED);
            }),
            once(() -> {
                operation[0].join();
                c.assertTrue(beacon[0].createNbt().getInt("Levels") == 4 && control[0].createNbt().getInt("Levels") == 4,
                        "actual native updateLevel reads all four real iron layers, including155 cells below the physical window");
                c.assertTrue(logicalPlayer[0].getStatusEffect(StatusEffects.SPEED).getAmplifier() == nativePlayer[0].getStatusEffect(StatusEffects.SPEED).getAmplifier(),
                        "outside-window base grants the same actual native level4 effect amplifier");
                var saved = beacon[0].createNbt();
                c.assertTrue(saved.getList("unbound_beacon_base", NbtElement.COMPOUND_TYPE).size() == 155,
                        "client native level computation receives only the155 relative outside-base cells");
            })
        ));
        Runnable cleanup = () -> {
            if (logicalPlayer[0] != null) disconnect(world.getServer(), logicalPlayer[0]);
            if (nativePlayer[0] != null) disconnect(world.getServer(), nativePlayer[0]);
            world.setBlockState(pos, Blocks.AIR.getDefaultState()); c.getWorld().setBlockState(nativePos, Blocks.AIR.getDefaultState());
            manager.setViewDistance(view); manager.setSimulationDistance(simulation);
        };
        steps.add(once(cleanup)); var guarded = new java.util.ArrayList<Step>();
        for (var step : steps) guarded.add(() -> { try { return step.run(); } catch (Exception | Error failure) { cleanup.run(); throw failure; } });
        run(c, guarded);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void canonicalBeaconNetherProceduralRoof(TestContext c) { proceduralRoof(c, "canonical_beacon_nether", "canonicalBeaconNetherProceduralRoof"); }
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void canonicalBeaconAmplifiedProceduralRoof(TestContext c) { proceduralRoof(c, "canonical_beacon_amplified", "canonicalBeaconAmplifiedProceduralRoof"); }
    private static void proceduralRoof(TestContext c, String dimension, String name) {
        if (skip(c, name, "single", "verify")) return;
        ServerWorld world = c.getWorld().getServer().getWorld(RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", dimension)));
        var pos = dimension.equals("canonical_beacon_amplified")
                ? skyIslandBeaconPosition(world)
                : new BlockPos(32 * 16 + 8, world.getTopY() - 32, 32 * 16 + 8);
        var column = new ChunkPos(pos);
        BeaconBlockEntity[] beacon = new BeaconBlockEntity[1];
        CompletableFuture<?>[] loading = new CompletableFuture<?>[1];
        @SuppressWarnings("unchecked") CompletableFuture<dev.kyoki.unbound.spatial.ExactInteger>[] oracle = new CompletableFuture[1];
        var steps = new java.util.ArrayList<Step>(List.of(
            once(() -> { calm(world.getServer()); loading[0] = world.getChunkManager().getChunkFutureSyncOnMainThread(column.x, column.z, ChunkStatus.FULL, true); }),
            until(() -> loading[0].isDone()),
            once(() -> {
                loading[0].join(); var captured = state(world); int top = world.getTopY();
                var generator = (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
                oracle[0] = CompletableFuture.supplyAsync(() -> {
                    // Independent direct view in the original chart; production uses exact per-page row frames.
                    for (int row = 0; row < 32; row++) {
                        int bottom = top + row * 16;
                        var generated = generator.unpublishedGeometry(captured, column, net.minecraft.world.HeightLimitView.create(bottom, 16));
                        for (int y = bottom; y < bottom + 16; y++) {
                            var query = new BlockPos(pos.getX(), y, pos.getZ()); var state = generated.getBlockState(query);
                            if (!(state.getBlock() instanceof net.minecraft.block.Stainable) && !state.isOf(Blocks.BEDROCK) && state.getOpacity(generated, query) >= 15)
                                return dev.kyoki.unbound.spatial.LogicalSectionKey.inFrame(captured.origin(), captured.verticalOrigin(), column.x, Math.floorDiv(bottom, 16) + 1, column.z).y();
                        }
                    }
                    throw new AssertionError("fixture must have an actual generated opaque exterior blocker in its independently checked32 rows");
                }, net.minecraft.util.Util.getMainWorkerExecutor());
                for (int y = pos.getY(); y < world.getTopY(); y++) world.setBlockState(new BlockPos(pos.getX(), y, pos.getZ()), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                beacon[0] = build(world, pos);
            }),
            until(() -> { tick(world, pos, beacon[0]); return oracle[0].isDone() && (oracle[0].isCompletedExceptionally() || completedRay(beacon[0])); }),
            once(() -> {
                var expected = oracle[0].join(); var observed = rayCursor(beacon[0]);
                c.assertTrue(expected.equals(observed), "saved-first procedural ray resolves its first actual opaque section at the independent native geometry location");
                c.assertTrue(beacon[0].getBeamSegments().isEmpty(), "actual generated exterior obstruction suppresses native beam instead of declaring a preset permanently unknown");
            })
        ));
        steps.add(once(() -> world.setBlockState(pos, Blocks.AIR.getDefaultState()))); run(c, steps);
    }
    private static BlockPos skyIslandBeaconPosition(ServerWorld world) {
        var generator = (dev.kyoki.unbound.worldgen.LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        var frame = state(world);
        var origin = new dev.kyoki.unbound.spatial.SimulationOrigin(
                new dev.kyoki.unbound.spatial.SpaceId(generator.logicalDimension().toString()),
                frame.origin().sectorX(), frame.origin().sectorZ());
        int top = world.getTopY();
        var islands = dev.kyoki.unbound.spatial.SkyIslands.map(generator.worldSeed(), origin, frame.verticalOrigin(), 0, 0, 0);
        for (int z = 520; z < 2048; z += 32) {
            for (int x = 520; x < 2048; x += 32) {
                var column = islands.column(x, top + 128, z);
                if (column.bottom() >= top && column.surface() - column.bottom() > 18) {
                    return new BlockPos(x, top - 32, z);
                }
            }
        }
        throw new AssertionError("fixture requires an upper island outside the native window");
    }

    private static Object rayField(BeaconBlockEntity beacon, String name) {
        try { var field = CanonicalBeacon.State.class.getDeclaredField(name); field.setAccessible(true); return field.get(((CanonicalBeacon.Tracked)beacon).unbound$beacon()); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
    }
    private static boolean completedRay(BeaconBlockEntity beacon) { return rayField(beacon, "phase").toString().equals("COMPLETE"); }
    private static Object rayCursor(BeaconBlockEntity beacon) { return rayField(beacon, "cursor"); }

    private static NbtCompound emptySnapshot(ServerWorld world, ChunkPos pos) {
        var nbt = ChunkSerializer.serialize(world, world.getChunk(pos.x, pos.z)); nbt.put("block_entities", new NbtList());
        for (var element : nbt.getList("sections", NbtElement.COMPOUND_TYPE)) {
            var section = (NbtCompound)element; if (section.contains("block_states")) section.put("block_states", palette("minecraft:air"));
        }
        return nbt;
    }
    private static final class BeaconSoundConnection extends net.minecraft.network.ClientConnection {
        int deactivations;
        BeaconSoundConnection() { super(net.minecraft.network.NetworkSide.SERVERBOUND); }
        @Override public void send(net.minecraft.network.packet.Packet<?> packet, net.minecraft.network.PacketCallbacks callbacks) {
            if (packet instanceof net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket sound
                    && sound.getSound().value() == net.minecraft.sound.SoundEvents.BLOCK_BEACON_DEACTIVATE) deactivations++;
        }
    }
    private static ServerPlayerEntity soundPlayer(ServerWorld world, String name, BeaconSoundConnection connection, double x, double y, double z) {
        var player = new ServerPlayerEntity(world.getServer(), world, new com.mojang.authlib.GameProfile(java.util.UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)), name));
        world.getServer().getPlayerManager().onPlayerConnect(connection, player); player.teleport(world, x, y, z, 0, 0); return player;
    }
    private static BeaconBlockEntity build(ServerWorld world, BlockPos pos) {
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) world.setBlockState(pos.add(x, -1, z), Blocks.IRON_BLOCK.getDefaultState(), Block.NOTIFY_LISTENERS);
        world.setBlockState(pos, Blocks.BEACON.getDefaultState(), Block.NOTIFY_LISTENERS);
        var beacon = (BeaconBlockEntity)world.getBlockEntity(pos); var nbt = beacon.createNbt();
        nbt.putInt("Primary", net.minecraft.entity.effect.StatusEffect.getRawId(StatusEffects.SPEED)); beacon.readNbt(nbt); return beacon;
    }
    private static void tick(ServerWorld world, BlockPos pos, BeaconBlockEntity beacon) { BeaconBlockEntity.tick(world, pos, world.getBlockState(pos), beacon); }
    private static NbtCompound palette(String name) {
        var result = new NbtCompound(); var palette = new NbtList(); var state = new NbtCompound(); state.putString("Name", name); palette.add(state); result.put("palette", palette); return result;
    }
    private static CompletableFuture<Void> publish(ServerWorld world, NbtCompound body, FrameState frame) {
        return publish(world, body, frame, new ChunkPos(40, 40));
    }
    private static CompletableFuture<Void> publish(ServerWorld world, NbtCompound body, FrameState frame, ChunkPos pos) {
        try {
            body.putString(CanonicalTickMetadata.STORAGE_FRAME, frame.toJson(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey())));
            var stamped = CanonicalIngressStamp.capture(body, frame);
            var worker = ((VersionedChunkStorage)(Object)world.getChunkManager().threadedAnvilChunkStorage).worker;
            return worker.setResult(pos, stamped);
        } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }
}
