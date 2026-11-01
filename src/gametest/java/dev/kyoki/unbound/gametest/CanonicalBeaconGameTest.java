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
                logicalPlayer[0] = player(world.getServer(), world, "BeaconLogical", pos.getX() + 2.5, 600, pos.getZ() + .5);
                nativePlayer[0] = player(world.getServer(), c.getWorld(), "BeaconNative", nativePos.getX() + 2.5, nativePos.getY(), nativePos.getZ() + .5);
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
        try {
            body.putString(CanonicalTickMetadata.STORAGE_FRAME, frame.toJson(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey())));
            var stamped = CanonicalIngressStamp.capture(body, frame);
            var worker = ((VersionedChunkStorage)(Object)world.getChunkManager().threadedAnvilChunkStorage).worker;
            return worker.setResult(new ChunkPos(40, 40), stamped);
        } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }
}
