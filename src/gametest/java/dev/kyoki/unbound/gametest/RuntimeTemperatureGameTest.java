package dev.kyoki.unbound.gametest;

import static dev.kyoki.unbound.gametest.RebaseHarness.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.worldgen.GenerationContext;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import dev.kyoki.unbound.worldgen.RuntimeTemperature;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.LightType;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;

/** Installed native ice/snow and World.hasRain hooks; captured charts never change the live frame. */
public final class RuntimeTemperatureGameTest implements FabricGameTest {
    private static final ChunkPos RAIN_COLUMN = new ChunkPos(44, -44);

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void runtimeTemperatureFollowsLogicalAltitude(TestContext c) {
        if (skip(c, "runtimeTemperatureFollowsLogicalAltitude", "single", "verify")) return;
        var server = c.getWorld().getServer();
        var world = server.getWorld(RegistryKey.of(RegistryKeys.WORLD, new Identifier("unbound", "canonical_sections")));
        c.assertTrue(world != null, "canonical logical world exists");
        var generator = (LogicalChunkGenerator)world.getChunkManager().getChunkGenerator();
        FrameState[] live = new FrameState[1];
        CompletableFuture<?>[] ready = new CompletableFuture<?>[1];
        run(c, List.of(once(() -> {
            live[0] = state(world);
            nativeIceAndSnow(c, world, generator);
            ready[0] = world.getChunkManager().getChunkFutureSyncOnMainThread(RAIN_COLUMN.x, RAIN_COLUMN.z, ChunkStatus.FULL, true);
        }), until(() -> ready[0].isDone()), once(() -> {
            ready[0].join();
            nativeRain(c, world, generator);
            c.assertTrue(live[0].equals(state(world)) && GenerationContext.current() == null,
                    "runtime weather queries leave the live frame and thread context unchanged");
        })));
    }

    private static void nativeIceAndSnow(TestContext c, ServerWorld world, LogicalChunkGenerator generator) {
        var registry = world.getRegistryManager().get(RegistryKeys.BIOME);
        var forest = registry.entryOf(BiomeKeys.FOREST).value();
        var frozen = registry.entryOf(BiomeKeys.FROZEN_OCEAN).value();
        var origin = FrameState.zero(new dev.kyoki.unbound.spatial.SpaceId(world.getRegistryKey().getValue().toString()));
        var chunkPos = new ChunkPos(72, -72);
        var ice = chunkPos.getBlockPos(7, 319, 9); var snow = ice.up(2);
        var privateChunk = chunk(world, chunkPos);
        privateChunk.setBlockState(ice, Blocks.WATER.getDefaultState(), false);
        privateChunk.setBlockState(snow.down(), Blocks.STONE.getDefaultState(), false);
        var logicalView = new TemperatureRegion(world, privateChunk);
        for (int page : new int[]{-1, 0, 1}) {
            var context = generator.context(origin.movedPages(page));
            var nativeChunk = chunk(world, chunkPos);
            var nativeIce = ice.up(page * 256); var nativeSnow = snow.up(page * 256);
            nativeChunk.setBlockState(nativeIce, Blocks.WATER.getDefaultState(), false);
            nativeChunk.setBlockState(nativeSnow.down(), Blocks.STONE.getDefaultState(), false);
            var nativeView = new TemperatureRegion(world.getServer().getOverworld(), nativeChunk);
            boolean expectedIce = forest.canSetIce(nativeView, nativeIce, false);
            boolean expectedSnow = forest.canSetSnow(nativeView, nativeSnow);
            c.assertTrue(context.call(() -> forest.canSetIce(logicalView, ice, false)) == expectedIce
                            && context.call(() -> forest.canSetIce(logicalView, ice)) == forest.canSetIce(nativeView, nativeIce)
                            && context.call(() -> forest.canSetSnow(logicalView, snow)) == expectedSnow,
                    "actual native ice/snow eligibility matches the translated native world at signed page" + page);
            c.assertTrue(expectedIce == (page > 0) && expectedSnow == (page > 0),
                    "one unchanged physical slot is warm below and cold above the +256 page");
            privateChunk.setBlockState(ice, Blocks.STONE.getDefaultState(), false);
            privateChunk.setBlockState(snow, Blocks.STONE.getDefaultState(), false);
            c.assertTrue(!context.call(() -> forest.canSetIce(logicalView, ice, false))
                            && !context.call(() -> forest.canSetSnow(logicalView, snow)),
                    "native water and snow-placement geometry still reject invalid blocks");
            privateChunk.setBlockState(ice, Blocks.WATER.getDefaultState(), false);
            privateChunk.setBlockState(snow, Blocks.AIR.getDefaultState(), false);
            for (var position : List.of(ice, new BlockPos(-2049, 127, 2048), new BlockPos(71, 63, -39))) {
                var translated = position.up(page * 256);
                var expected = context.call(() -> context.withCanonicalY(() -> frozen.getPrecipitation(translated)));
                c.assertTrue(context.call(() -> RuntimeTemperature.precipitation(frozen, world, position)) == expected,
                        "actual native frozen modifiers and simplex fields agree at logical XZ and signed altitude");
            }
        }
        var enormous = ExactInteger.parse("2^(10^100)");
        for (var y : new ExactInteger[]{enormous, enormous.negate()}) {
            var frame = new FrameState(origin.origin(), y);
            var context = generator.context(frame);
            c.assertTrue(context.call(() -> forest.canSetIce(logicalView, ice, false)) == (y.signum() > 0),
                    "symbolic altitude eligibility keeps native physical geometry without narrowing Y");
        }
    }

    private static void nativeRain(TestContext c, ServerWorld world, LogicalChunkGenerator generator) {
        var chunk = world.getChunk(RAIN_COLUMN.x, RAIN_COLUMN.z);
        var pos = RAIN_COLUMN.getBlockPos(8, 319, 8);
        var forest = world.getRegistryManager().get(RegistryKeys.BIOME).entryOf(BiomeKeys.FOREST);
        int first = chunk.getSectionIndex(304), second = chunk.getSectionIndex(320);
        var firstBiomes = chunk.getSection(first).getBiomeContainer();
        var secondBiomes = chunk.getSection(second).getBiomeContainer();
        float rain = world.getRainGradient(1), previousRain = world.getRainGradient(0);
        try {
            // Uniform registered palettes isolate the actual native rain predicate from biome jitter.
            // Both candidate quart-Y sections are restored immediately in this server-thread callback.
            fill(chunk.getSection(first), forest, 304);
            fill(chunk.getSection(second), forest, 320);
            world.setRainGradient(1);
            c.assertTrue(world.isSkyVisible(pos) && world.getTopPosition(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, pos).getY() <= pos.getY(),
                    "rain oracle uses an actually exposed native source-band position");
            var origin = FrameState.zero(new dev.kyoki.unbound.spatial.SpaceId(world.getRegistryKey().getValue().toString()));
            for (int page : new int[]{-1, 0, 1, 0, 1}) {
                var context = generator.context(origin.movedPages(page));
                var expected = context.call(() -> context.withCanonicalY(() -> forest.value().getPrecipitation(pos.up(page * 256))));
                c.assertTrue(context.call(() -> world.hasRain(pos)) == (expected == Biome.Precipitation.RAIN),
                        "actual World.hasRain agrees with native logical-altitude precipitation without stale physical cache");
            }
        } finally {
            chunk.getSection(first).populateBiomes((x, y, z, sampler) -> firstBiomes.get(x & 3, y & 3, z & 3), null,
                    RAIN_COLUMN.getStartX() / 4, 304 / 4, RAIN_COLUMN.getStartZ() / 4);
            chunk.getSection(second).populateBiomes((x, y, z, sampler) -> secondBiomes.get(x & 3, y & 3, z & 3), null,
                    RAIN_COLUMN.getStartX() / 4, 320 / 4, RAIN_COLUMN.getStartZ() / 4);
            world.setRainGradient(rain);
            try {
                var field = World.class.getDeclaredField("rainGradientPrev"); field.setAccessible(true); field.setFloat(world, previousRain);
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot restore exact native rain interpolation", failure); }
        }
    }

    private static ProtoChunk chunk(ServerWorld world, ChunkPos pos) {
        return new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, world, world.getRegistryManager().get(RegistryKeys.BIOME), null);
    }
    private static void fill(net.minecraft.world.chunk.ChunkSection section, RegistryEntry<Biome> biome, int y) {
        section.populateBiomes((x, by, z, sampler) -> biome, null, RAIN_COLUMN.getStartX() / 4, y / 4, RAIN_COLUMN.getStartZ() / 4);
    }
    private static final class TemperatureRegion extends ChunkRegion {
        private final ProtoChunk geometry;
        TemperatureRegion(ServerWorld world, ProtoChunk geometry) {
            super(world, List.of(geometry), ChunkStatus.FEATURES, -1); this.geometry = geometry;
        }
        @Override public int getBottomY() { return geometry.getBottomY(); }
        @Override public int getHeight() { return geometry.getHeight(); }
        @Override public int getLightLevel(LightType type, BlockPos pos) { return 0; }
    }
}
