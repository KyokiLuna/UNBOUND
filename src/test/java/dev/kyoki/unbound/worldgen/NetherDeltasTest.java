package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Xoroshiro128PlusPlusRandom;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.NetherConfiguredFeatures;
import org.junit.jupiter.api.Test;

class NetherDeltasTest {
    @Test void poolPublicationQueuesOnlyMagmaPostProcessingAtActualRecipientCoordinates() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new net.minecraft.registry.SimpleRegistry<>(RegistryKeys.BIOME, com.mojang.serialization.Lifecycle.stable());
        lookup.streamEntries().forEach(e -> net.minecraft.registry.Registry.register(registry, e.registryKey(), e.value()));
        var chunk = new net.minecraft.world.chunk.ProtoChunk(new net.minecraft.util.math.ChunkPos(-3, 2),
                net.minecraft.world.chunk.UpgradeData.NO_UPGRADE_DATA, net.minecraft.world.HeightLimitView.create(-64, 128),
                registry, null);
        NetherDeltas.publish(chunk, 15, -17, 0, Blocks.MAGMA_BLOCK.getDefaultState());
        NetherDeltas.publish(chunk, 14, -17, 0, Blocks.LAVA.getDefaultState());
        var rim = chunk.getPos().getBlockPos(15, -17, 0);
        assertTrue(chunk.getBlockState(rim).isOf(Blocks.MAGMA_BLOCK));
        assertTrue(chunk.getBlockState(rim.west()).isOf(Blocks.LAVA));
        var pending = chunk.getPostProcessingLists()[chunk.getSectionIndex(-17)];
        assertEquals(1, pending.size());
        assertEquals(rim, net.minecraft.world.chunk.ProtoChunk.joinBlockPos(pending.getShort(0), -2, chunk.getPos()));
        assertFalse(chunk.getFluidTickScheduler().isQueued(rim.west(), net.minecraft.fluid.Fluids.LAVA));
    }

    @Test void nativeDeltaFeatureWritesMatchIndependentStorageAcrossEveryEdge() {
        var lookup = WorldgenSampling.registries();
        var settings = lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(ChunkGeneratorSettings.NETHER);
        var generator = new NoiseChunkGenerator(new FixedBiomeSource(lookup.getWrapperOrThrow(RegistryKeys.BIOME)
                .getOrThrow(BiomeKeys.BASALT_DELTAS)), settings);
        var registry = lookup.getWrapperOrThrow(RegistryKeys.CONFIGURED_FEATURE);
        for (var key : List.of(NetherConfiguredFeatures.DELTA, NetherConfiguredFeatures.SMALL_BASALT_COLUMNS,
                NetherConfiguredFeatures.SMALL_BASALT_COLUMNS_TEMP, NetherConfiguredFeatures.BASALT_BLOBS,
                NetherConfiguredFeatures.BLACKSTONE_BLOBS)) {
            var feature = registry.getOrThrow(key).value();
            boolean pool = feature.feature() == Feature.DELTA_FEATURE;
            boolean blob = feature.feature() == Feature.NETHERRACK_REPLACE_BLOBS;
            int edges = 0, changes = 0, rims = 0, lava = 0, below = 0, above = 0;
            for (int seed = 0; seed < 64; seed++) {
                int y = seed < 32 ? 3 : 127;
                var origin = new BlockPos((seed & 1) * 15, y, (seed & 2) == 0 ? 0 : 15);
                OreContribution.Host host = (x, h, z) -> h < y || pool && h == y || blob && h <= y + 8
                        ? Blocks.NETHERRACK.getDefaultState() : Blocks.AIR.getDefaultState();
                var expected = new HashMap<BlockPos, BlockState>();
                var overlay = new OreWrites(host);
                var reference = new Xoroshiro128PlusPlusRandom(seed);
                var random = new Xoroshiro128PlusPlusRandom(seed);
                boolean placed = feature.generate(region(host, expected, null, pool), generator, reference, origin);
                assertEquals(placed, feature.generate(region(host, null, overlay, pool), generator, random, origin));
                assertEquals(reference.nextLong(), random.nextLong());
                var frozen = overlay.freeze(0);
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    int column = OreContribution.column(dx, dz);
                    for (int i = frozen.start(column); i < frozen.end(column); i++) {
                        var pos = new BlockPos(16 * dx + frozen.x(i), frozen.y(i), 16 * dz + frozen.z(i));
                        assertSame(host.at(pos.getX(), pos.getY(), pos.getZ()), frozen.host(i));
                        assertSame(expected.remove(pos), frozen.state(i));
                        assertEquals(pool, frozen.delta(i));
                        assertFalse(frozen.spring(i));
                        if (dx != 0 || dz != 0) edges++;
                        if (pos.getY() < 0) below++;
                        if (pos.getY() >= 128) above++;
                        if (frozen.state(i).isOf(Blocks.MAGMA_BLOCK)) rims++;
                        if (frozen.state(i).isOf(Blocks.LAVA)) lava++;
                        changes++;
                    }
                }
                assertTrue(expected.isEmpty(), expected::toString);
            }
            System.out.println("UNBOUND_DELTAS " + key.getValue() + " changes=" + changes + " edges=" + edges
                    + " rims=" + rims + " lava=" + lava + " below=" + below + " above=" + above);
            assertTrue(changes > 0 && edges > 0);
            if (pool) assertTrue(rims > 0 && lava > 0);
            if (blob) assertTrue(below > 0);
            if (!pool) assertTrue(above > 0);
        }
    }

    private static StructureWorldAccess region(OreContribution.Host host, HashMap<BlockPos, BlockState> expected,
                                                OreWrites writes, boolean pool) {
        var limits = net.minecraft.world.HeightLimitView.create(0, 128);
        var type = StructureWorldAccess.class;
        return (StructureWorldAccess)Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            // WorldView overrides the height defaults to query a live dimension.
            if (method.getParameterCount() == 0 && method.getReturnType() == int.class)
                return net.minecraft.world.HeightLimitView.class.getMethod(method.getName()).invoke(limits);
            if (method.isDefault()) return InvocationHandler.invokeDefault(self, method, args);
            var pos = (BlockPos)args[0];
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            assertTrue(x >= -16 && x < 32 && z >= -16 && z < 32 && y >= -16 && y < 144);
            if (args.length == 4 && args[1] instanceof BlockState state) {
                if (writes == null) expected.put(pos.toImmutable(), state);
                else if (pool) writes.setDelta(x, y, z, state);
                else writes.setFeature(x, y, z, state, false);
                return true;
            }
            if (method.getReturnType() == BlockState.class)
                return writes == null ? expected.getOrDefault(pos, host.at(x, y, z)) : writes.read(x, y, z);
            throw new AssertionError(method);
        });
    }
}
