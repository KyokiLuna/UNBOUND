package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.World;
import net.minecraft.world.chunk.BelowZeroRetrogen;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.chunk.BlendingData;

/** Installed stage redirect and real native Blender factory, without touching a disk-backed region scan. */
public final class ProjectedBlenderGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void projectedStagesSkipOnlyUnusedLegacyBlenderScans(TestContext c) {
        if (skip(c, "projectedStagesSkipOnlyUnusedLegacyBlenderScans", "single", "verify")) return;
        var world = c.getWorld().getServer().getWorld(RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "canonical_sections")));
        c.assertTrue(world != null && world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator,
                "canonical logical world exists");
        run(c, List.of(once(() -> {
            var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
            GenerationContext context = generator.context(state(world));
            var nativeGenerator = new NoiseChunkGenerator(generator.getBiomeSource(), generator.settings());
            var redirected = Arrays.stream(ChunkStatus.class.getDeclaredMethods())
                    .filter(method -> method.getName().contains("unbound$projectedBlender") && method.getReturnType() == Blender.class)
                    .toList();
            c.assertTrue(redirected.size() == 1, "exact BIOMES/NOISE redirect was installed into the native class");
            Method hook = redirected.get(0); hook.setAccessible(true);
            int loaded = world.getChunkManager().getLoadedChunkCount();
            for (ChunkStatus status : List.of(ChunkStatus.BIOMES, ChunkStatus.NOISE)) {
                var projected = chunk(world, world);
                var region = new CountedRegion(world, projected, status);
                c.assertTrue(invoke(context, hook, region, status, generator, projected) == Blender.getNoBlending()
                                && region.scans == 0,
                        "projected " + status + " avoids even the native needsBlending entrypoint");
                c.assertTrue(invoke(context, hook, region, status, nativeGenerator, projected) == Blender.getNoBlending()
                                && region.scans == 1,
                        "vanilla " + status + " still invokes the real native Blender factory");

                var nativeBand = chunk(world, generator.generationBand());
                var nativeRegion = new CountedRegion(world, nativeBand, status);
                invoke(context, hook, nativeRegion, status, generator, nativeBand);
                c.assertTrue(nativeRegion.scans == 1, "nonprojected logical source band keeps native blending behavior");

                var blend = new NbtCompound(); blend.putInt("min_section", 0); blend.putInt("max_section", 16);
                projected.setBlendingData(BlendingData.CODEC.parse(NbtOps.INSTANCE, blend).result().orElseThrow());
                invoke(context, hook, region, status, generator, projected);
                c.assertTrue(region.scans == 2, "known legacy BlendingData cannot take the fresh projection fast path");
                projected.setBlendingData(null);
                var retro = new NbtCompound(); retro.putString("target_status", "minecraft:full");
                projected.setBelowZeroRetrogen(BelowZeroRetrogen.fromNbt(retro));
                c.assertTrue(projected.hasBelowZeroRetrogen(), "retrogen control contains actual native metadata");
                invoke(context, hook, region, status, generator, projected);
                c.assertTrue(region.scans == 3, "known below-zero retrogen keeps native blending behavior");
            }
            c.assertTrue(world.getChunkManager().getLoadedChunkCount() == loaded,
                    "neither the fast path nor counted native controls load or publish live chunks");
        })));
    }

    private static ProtoChunk chunk(ServerWorld world, HeightLimitView height) {
        return new ProtoChunk(new ChunkPos(3201, -3201), UpgradeData.NO_UPGRADE_DATA, height,
                world.getRegistryManager().get(RegistryKeys.BIOME), null);
    }

    private static Blender invoke(GenerationContext context, Method hook, CountedRegion region, ChunkStatus status,
            ChunkGenerator generator, Chunk chunk) {
        return context.call(() -> {
            try {
                Executor direct = Runnable::run;
                return (Blender)hook.invoke(null, region, status, direct, region.toServerWorld(), generator,
                        region.toServerWorld().getStructureTemplateManager(), region.toServerWorld().getChunkManager().getLightingProvider(),
                        null, List.of(chunk), chunk);
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Installed native Blender redirect failed", failure); }
        });
    }

    private static final class CountedRegion extends ChunkRegion {
        int scans;
        CountedRegion(ServerWorld world, Chunk chunk, ChunkStatus status) { super(world, List.of(chunk), status, -1); }
        @Override public boolean needsBlending(ChunkPos pos, int radius) {
            scans++;
            return false; // Native factory control is observable without asking StorageIoWorker to scan disk.
        }
    }
}
